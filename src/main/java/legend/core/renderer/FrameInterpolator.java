package legend.core.renderer;

import legend.core.QueuePool;
import org.joml.Math;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders several frames for each game tick by blending the models and camera queued by the last two ticks. Game logic isn't involved at all, it
 * keeps running at its own rate and always sees un-blended values.
 * <p>
 * The last frame of each tick is drawn exactly as the tick queued it, so blended motion trails the game by less than one tick.
 * <p>
 * From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, AGPL-3.0).
 */
class FrameInterpolator {
  /** Movement below these limits is always blended (world units, native pixels, radians) */
  private static final float WORLD_JUMP = 300.0f;
  private static final float SCREEN_JUMP = 24.0f;
  private static final float ANGLE_JUMP = Math.toRadians(8.0f);
  /** Movement above these limits is never blended */
  private static final float WORLD_JUMP_MAX = 3000.0f;
  private static final float SCREEN_JUMP_MAX = 120.0f;
  private static final float ANGLE_JUMP_MAX = Math.toRadians(45.0f);
  /** The limits above are for battles. Everything else ticks up to three times as often, so it moves that much less per tick. */
  private static final float FIELD_WORLD_JUMP = WORLD_JUMP / 3.0f;
  private static final float FIELD_WORLD_JUMP_MAX = WORLD_JUMP_MAX / 3.0f;
  /** In between those limits, movement is a jump if it's this many times faster than it was during the last tick */
  private static final float JUMP_ACCELERATION = 3.0f;

  /** Vertex layout used by the Obj builders */
  private static final int VERTEX_SIZE = 16;
  private static final int VERTEX_TPAGE = 9;
  private static final int VERTEX_COLOUR = 11;
  private static final int VERTEX_FLAGS = 15;
  private static final int VERTICES_PER_QUAD = 6;

  static final int MAX_TEXTURE_SCROLLS = 10;

  private int requestedFrames = 1;
  private int requestedFps;

  /** Number of frames to render for the current tick */
  private int frames = 1;
  private int frame;

  private Map<Group, List<Snapshot>> previous = new HashMap<>();
  private Map<Group, List<Snapshot>> current = new HashMap<>();
  private final List<Blend> blends = new ArrayList<>();
  private final List<RenderBatch> blendedBatches = new ArrayList<>();
  private final Map<Object, Body> bodies = new IdentityHashMap<>();
  /** Objs that were built just for this tick */
  private final Map<Obj, Geometry> geometries = new IdentityHashMap<>();
  private final List<Geometry> blendedGeometries = new ArrayList<>();

  private final List<TextureScroll> queuedTextureScrolls = new ArrayList<>();
  /** VRAM is only updated when the next tick starts, so textures don't scroll until the tick after the one that queued it */
  private final List<TextureScroll> nextTextureScrolls = new ArrayList<>();
  private final List<TextureScroll> textureScrolls = new ArrayList<>();

  /** False in battles */
  private boolean field;
  /** The engine state that's being drawn */
  @Nullable
  private Object scene;
  private final Scroll previousScroll = new Scroll();
  private final Scroll scroll = new Scroll();

  private boolean hasPrevious;
  private boolean cameraCut;
  private final CameraState previousCamera = new CameraState();
  private final CameraState currentCamera = new CameraState();

  private final Quaternionf tempRotation = new Quaternionf();
  private final Vector3f tempTranslation = new Vector3f();
  private final Matrix3f tempShape = new Matrix3f();
  private final Matrix3f tempAxes = new Matrix3f();
  private final float[] tempValues = new float[32];

  /** Must be called each tick that should be interpolated, before models are queued. {@code fps} is the frame rate required to do so. */
  void request(final int frames, final int fps) {
    this.requestedFrames = frames;
    this.requestedFps = fps;
    this.field = false;
    this.previousScroll.set(this.scroll);
    this.scroll.background = null;
  }

  /** Same as {@link #request}, but for anything that isn't a battle */
  void requestField(final int frames, final int fps) {
    this.request(frames, fps);
    this.field = true;
  }

  /** Forgets the last tick if it was drawn by something else */
  void setScene(@Nullable final Object scene) {
    if(this.scene != scene) {
      this.scene = scene;
      this.hasPrevious = false;
    }
  }

  /** Must be called each tick that draws a background which scrolls independently of the camera */
  void scroll(final Object background, final float x, final float y) {
    this.scroll.background = background;
    this.scroll.x = x;
    this.scroll.y = y;
  }

  /**
   * Must be called when part of a texture is about to be scrolled vertically in VRAM
   *
   * @param rows how far the texture is about to move, positive for down
   * @param ticks how long it's going to be until it's scrolled again
   */
  void scrollTexture(final int x, final int y, final int w, final int h, final int rows, final int ticks) {
    if(this.isRequested()) {
      this.queuedTextureScrolls.add(new TextureScroll(x, y, w, h, rows, ticks));
    }
  }

  /**
   * Puts how far each scrolling texture still has to go into the buffer. The first vector is the number of scrolls, the rest are the X and Y
   * position, size, and distance in rows of each of them.
   */
  void storeTextureScrolls(final FloatBuffer buffer, final int offset) {
    int count = 0;

    if(this.frames > 1) {
      final float ratio = (this.frame + 1.0f) / this.frames;

      for(int i = 0; i < this.textureScrolls.size() && count < MAX_TEXTURE_SCROLLS; i++) {
        final TextureScroll scroll = this.textureScrolls.get(i);
        final float remaining = scroll.rows * (1.0f - (scroll.age + ratio) / scroll.ticks);

        if(remaining != 0.0f) {
          count++;
          buffer.put(offset + count * 4, scroll.x);
          buffer.put(offset + count * 4 + 1, scroll.y);
          buffer.put(offset + count * 4 + 2, scroll.w * 1024 + scroll.h);
          buffer.put(offset + count * 4 + 3, remaining);
        }
      }
    }

    buffer.put(offset, count);
  }

  private void updateTextureScrolls() {
    for(int i = 0; i < this.textureScrolls.size(); i++) {
      this.textureScrolls.get(i).age++;
    }

    this.textureScrolls.removeIf(scroll -> scroll.age >= scroll.ticks || this.nextTextureScrolls.stream().anyMatch(scroll::isSameTexture));
    this.textureScrolls.addAll(this.nextTextureScrolls);
    this.nextTextureScrolls.clear();
    this.nextTextureScrolls.addAll(this.queuedTextureScrolls);
    this.queuedTextureScrolls.clear();
  }

  boolean isRequested() {
    return this.requestedFrames > 1;
  }

  /** True if there are frames left to render before the game needs to tick again */
  boolean hasPendingFrame() {
    return this.frame + 1 < this.frames;
  }

  void nextFrame() {
    this.frame++;
  }

  /** Stop interpolating, and don't blend from anything that was queued before this */
  void reset() {
    this.requestedFrames = 1;
    this.frames = 1;
    this.frame = 0;
    this.hasPrevious = false;
    this.previous.clear();
    this.current.clear();
    this.blends.clear();
    this.blendedBatches.clear();
    this.geometries.clear();
    this.blendedGeometries.clear();
    this.queuedTextureScrolls.clear();
    this.nextTextureScrolls.clear();
    this.textureScrolls.clear();
  }

  /** Called after a tick has queued everything it's going to draw */
  void capture(final RenderBatch mainBatch, final List<RenderBatch> batches, final Camera camera, final int fps) {
    // If something else took over the frame rate during the tick (e.g. an FMV started) our timing no longer applies
    if(!this.isRequested() || fps != this.requestedFps) {
      this.reset();
      return;
    }

    this.frames = this.requestedFrames;
    this.requestedFrames = 1;
    this.frame = 0;
    this.blends.clear();
    this.blendedBatches.clear();
    this.geometries.clear();
    this.blendedGeometries.clear();

    final Map<Group, List<Snapshot>> oldest = this.previous;
    this.previous = this.current;
    this.current = oldest;
    this.current.clear();

    this.updateTextureScrolls();

    this.previousCamera.set(this.currentCamera);
    this.currentCamera.capture(camera.getView(), mainBatch.projectionDepth);
    this.cameraCut = !this.hasPrevious || this.currentCamera.jumpedFrom(this.previousCamera);

    this.scroll.update(this.previousScroll);
    if(this.scroll.cut) {
      // 3D models are scrolled in screen space too, everything has to stay lined up
      this.hasPrevious = false;
      this.cameraCut = true;
    }

    for(int i = 0; i < batches.size(); i++) {
      this.captureBatch(batches.get(i));
    }

    this.captureBatch(mainBatch);

    for(final Blend blend : this.blends) {
      final Geometry geometry = blend.to.geometry;
      if(geometry != null && geometry.from == null) {
        geometry.blendFrom(blend.from.geometry, blend.ortho ? SCREEN_JUMP_MAX : WORLD_JUMP_MAX);
        this.blendedGeometries.add(geometry);
      }
    }

    this.hasPrevious = true;
  }

  private void captureBatch(final RenderBatch batch) {
    final int firstBlend = this.blends.size();
    this.capturePool(batch.modelPool, false);
    this.capturePool(batch.orthoPool, true);

    final List<Blend> batchBlends = this.blends.subList(firstBlend, this.blends.size());

    // Bodies either blend or snap as a whole. The part that moved the least tells us how far the body itself went, limbs can be a lot faster.
    this.bodies.clear();
    for(final Blend blend : batchBlends) {
      // Objs that are rebuilt each tick have their position in their vertices, their transforms don't say anything about the body
      if(blend.model.interpolationMode == InterpolationMode.RIGID && !blend.onlyScrolls && blend.to.geometry == null) {
        final Body body = this.bodies.computeIfAbsent(blend.model.interpolationOwner, k -> new Body());
        body.motion = Math.min(body.motion, blend.to.motion);
        body.previousMotion = Math.min(body.previousMotion, blend.from.motion);
      }
    }

    batchBlends.removeIf(blend -> {
      if(blend.onlyScrolls) {
        return false;
      }

      if(blend.model.interpolationMode == InterpolationMode.RIGID) {
        final Body body = this.bodies.get(blend.model.interpolationOwner);
        if(body == null) {
          return blend.jumped;
        }

        return this.field ?
          jumped(body.motion, body.previousMotion, FIELD_WORLD_JUMP, FIELD_WORLD_JUMP_MAX) && !this.keepScrolling(blend) :
          jumped(body.motion, body.previousMotion, WORLD_JUMP, WORLD_JUMP_MAX);
      }

      return blend.jumped && !this.keepScrolling(blend);
    });

    this.blendedBatches.add(batch);
  }

  /** Whether a model moves along with the scrolling background */
  private boolean isScrolled(final QueuedModel<?, ?> model, final boolean ortho) {
    return this.scroll.background != null && model.interpolationOwner != null && (!ortho || model.interpolationMode == InterpolationMode.SCROLLING);
  }

  /** For models that can't be blended from what they were last tick, returns true if they have been set up to at least scroll */
  private boolean keepScrolling(final Blend blend) {
    if(!this.hasPrevious || !blend.scrolled) {
      return false;
    }

    blend.from = new Snapshot(blend.model);
    blend.from.offsetX -= this.scroll.x - this.previousScroll.x;
    blend.from.offsetY -= this.scroll.y - this.previousScroll.y;
    blend.onlyScrolls = true;
    return true;
  }

  private void capturePool(final QueuePool<QueuedModel<?, ?>> pool, final boolean ortho) {
    final int firstBlend = this.blends.size();

    for(int i = 0; i < pool.size(); i++) {
      final QueuedModel<?, ?> model = pool.get(i);

      // Objs that are already deleted were built just for this tick, so their vertices have to be blended as well. Unowned 2D models are the UI,
      // which has to show the actual state of the game.
      final boolean scrolled = this.isScrolled(model, ortho);
      final Geometry geometry = this.getGeometry(model.obj);
      if(model.interpolationMode == InterpolationMode.NONE || model.obj.deleted && geometry == null && !scrolled || ortho && model.interpolationOwner == null) {
        continue;
      }

      final Group group = new Group(pool, model.interpolationOwner, model.interpolationKey, geometry != null ? geometry.name : model.obj);
      final List<Snapshot> snapshots = this.current.computeIfAbsent(group, k -> new ArrayList<>(1));
      final Snapshot snapshot = new Snapshot(model);
      snapshot.geometry = geometry;
      final Blend blend = new Blend(model, group, snapshots.size(), snapshot);
      blend.scrolled = scrolled;
      blend.ortho = ortho;
      blend.flat = ortho && this.field;
      this.blends.add(blend);
      snapshots.add(snapshot);
    }

    final boolean canBlend = this.hasPrevious && !(ortho && this.cameraCut);

    // If the number of identical models in a group has changed we can't tell which is which
    int kept = firstBlend;
    for(int i = firstBlend; i < this.blends.size(); i++) {
      final Blend blend = this.blends.get(i);
      final List<Snapshot> old = canBlend ? this.previous.get(blend.group) : null;

      if(old != null && old.size() == this.current.get(blend.group).size() && canBlend(old.get(blend.index).geometry, blend.to.geometry)) {
        blend.from = old.get(blend.index);
        blend.to.motion = blend.to.pose.translation.distance(blend.from.pose.translation);
        blend.jumped = jumped(blend.to.motion, blend.from.motion, ortho ? SCREEN_JUMP : WORLD_JUMP, ortho ? SCREEN_JUMP_MAX : WORLD_JUMP_MAX);

        if(this.field) {
          if(ortho) {
            // Depth is only used for sorting, and scrolling isn't movement
            final float dx = blend.scrolled ? this.scroll.x - this.previousScroll.x : 0.0f;
            final float dy = blend.scrolled ? this.scroll.y - this.previousScroll.y : 0.0f;
            blend.to.motion = blend.from.pose.translation.distance(blend.to.pose.translation.x - dx, blend.to.pose.translation.y - dy, blend.from.pose.translation.z);
            blend.jumped = jumped(blend.to.motion, blend.from.motion, SCREEN_JUMP, SCREEN_JUMP_MAX);
          } else {
            blend.jumped = jumped(blend.to.motion, blend.from.motion, FIELD_WORLD_JUMP, FIELD_WORLD_JUMP_MAX);
          }
        }

        this.blends.set(kept++, blend);
      } else if(this.keepScrolling(blend)) {
        this.blends.set(kept++, blend);
      }
    }

    this.blends.subList(kept, this.blends.size()).clear();
  }

  @Nullable
  private Geometry getGeometry(final Obj obj) {
    if(this.field || !obj.deleted || !(obj instanceof final MeshObj meshObj)) {
      return null;
    }

    Geometry geometry = this.geometries.get(obj);
    if(geometry == null) {
      // Mods can have their own meshes, we don't know what's in those
      for(final Mesh mesh : meshObj.meshes) {
        if(mesh.stride() != VERTEX_SIZE) {
          return null;
        }
      }

      geometry = new Geometry(meshObj);
      this.geometries.put(obj, geometry);
    }

    return geometry;
  }

  private static boolean canBlend(@Nullable final Geometry from, @Nullable final Geometry to) {
    if(from == null || to == null) {
      return from == to;
    }

    if(from.vertices.length != to.vertices.length) {
      return false;
    }

    for(int i = 0; i < to.vertices.length; i++) {
      final int fromLength = from.vertices[i].length;
      final int toLength = to.vertices[i].length;

      if(fromLength != toLength && !(to.growing && fromLength != 0 && fromLength % (VERTICES_PER_QUAD * VERTEX_SIZE) == 0 && toLength % (VERTICES_PER_QUAD * VERTEX_SIZE) == 0)) {
        return false;
      }
    }

    return true;
  }

  static boolean jumped(final float motion, final float previousMotion, final float limit, final float max) {
    // Previous motion is capped so that a jump doesn't excuse another one right after it
    return motion > max || motion > limit && motion > Math.min(previousMotion, max / JUMP_ACCELERATION) * JUMP_ACCELERATION;
  }

  /** Moves everything into place for the current frame. {@link #restoreCamera} has to be called after rendering. */
  void apply(final RenderBatch mainBatch, final Camera camera) {
    if(this.frames <= 1) {
      return;
    }

    final float ratio = (this.frame + 1.0f) / this.frames;

    for(int i = 0; i < this.blends.size(); i++) {
      this.blends.get(i).apply(ratio, this);
    }

    for(int i = 0; i < this.blendedGeometries.size(); i++) {
      this.blendedGeometries.get(i).apply(ratio);
    }

    for(int i = 0; i < this.blendedBatches.size(); i++) {
      this.blendedBatches.get(i).needsSorting = true;
    }

    if(!this.cameraCut && ratio < 1.0f) {
      this.blend(this.previousCamera.world, this.currentCamera.world, ratio, camera.getView()).invertAffine();

      if(this.previousCamera.projectionDepth != this.currentCamera.projectionDepth) {
        mainBatch.setProjectionDepth(Math.lerp(this.previousCamera.projectionDepth, this.currentCamera.projectionDepth, ratio));
      }
    }
  }

  /** The game reads the camera while ticking, so it must never see a blended one */
  void restoreCamera(final RenderBatch mainBatch, final Camera camera) {
    if(this.frames <= 1) {
      return;
    }

    camera.getView().set(this.currentCamera.view);

    if(mainBatch.projectionDepth != this.currentCamera.projectionDepth) {
      mainBatch.setProjectionDepth(this.currentCamera.projectionDepth);
    }
  }

  private Matrix4f blend(final Pose from, final Pose to, final float ratio, final Matrix4f out) {
    from.translation.lerp(to.translation, ratio, this.tempTranslation);

    if(from.rigid && to.rigid && from.mirrored == to.mirrored) {
      from.rotation.slerp(to.rotation, ratio, this.tempRotation);
      // Rotation times shape is exactly the original matrix. Rebuilding it from only the scale would move everything for just the frames in between.
      this.tempShape.set(from.shape).lerp(to.shape, ratio);
      return out.set(this.tempAxes.rotation(this.tempRotation).mul(this.tempShape)).setTranslation(this.tempTranslation);
    }

    // Skewed or flattened, there's no rotation to speak of
    return from.matrix.lerp(to.matrix, ratio, out).setTranslation(this.tempTranslation);
  }

  private static class Body {
    private float motion = Float.MAX_VALUE;
    private float previousMotion = Float.MAX_VALUE;
  }

  private record Group(Object pool, @Nullable Object owner, @Nullable Object key, Object shape) {
    @Override
    public boolean equals(final Object other) {
      return other instanceof final Group g && this.pool == g.pool && this.owner == g.owner && this.key == g.key && this.shape.equals(g.shape);
    }

    @Override
    public int hashCode() {
      return ((System.identityHashCode(this.pool) * 31 + System.identityHashCode(this.owner)) * 31 + System.identityHashCode(this.key)) * 31 + this.shape.hashCode();
    }
  }

  /** The vertices of an Obj that was built just for one tick */
  private static class Geometry {
    private final MeshObj obj;
    private final String name;
    private final boolean growing;
    private final float[][] vertices;
    @Nullable
    private float[][] from;

    private Geometry(final MeshObj obj) {
      this.obj = obj;
      this.name = obj.name;
      this.growing = obj.growing;
      this.vertices = new float[obj.meshes.length][];
      for(int i = 0; i < this.vertices.length; i++) {
        this.vertices[i] = obj.meshes[i].vertices().clone();
      }
    }

    private void blendFrom(final Geometry other, final float maxMotion) {
      this.from = new float[this.vertices.length][];
      for(int i = 0; i < this.vertices.length; i++) {
        this.from[i] = getStart(other.vertices[i], this.vertices[i], maxMotion);
      }
    }

    /** Gets the vertices to blend from. Primitives that turned into something else or that jumped start where they end. */
    private static float[] getStart(final float[] from, final float[] to, final float maxMotion) {
      final float[] start = to.clone();
      final int vertexCount = to.length / VERTEX_SIZE;
      final int primitiveSize = vertexCount % VERTICES_PER_QUAD == 0 ? VERTICES_PER_QUAD : vertexCount % 4 == 0 ? 4 : Math.max(1, vertexCount);
      final int common = Math.min(from.length, to.length);

      for(int offset = 0; offset < common; offset += primitiveSize * VERTEX_SIZE) {
        float x = 0.0f;
        float y = 0.0f;
        float z = 0.0f;
        boolean same = true;

        for(int vertex = 0; vertex < primitiveSize; vertex++) {
          final int i = offset + vertex * VERTEX_SIZE;
          x += to[i] - from[i];
          y += to[i + 1] - from[i + 1];
          z += to[i + 2] - from[i + 2];
          same = same && to[i + VERTEX_TPAGE] == from[i + VERTEX_TPAGE] && to[i + VERTEX_FLAGS] == from[i + VERTEX_FLAGS];
        }

        if(same && Math.sqrt(x * x + y * y + z * z) / primitiveSize <= maxMotion) {
          System.arraycopy(from, offset, start, offset, primitiveSize * VERTEX_SIZE);
        }
      }

      // Anything that was added to the end unfolds from the edge of what used to be the last quad
      final int lastQuad = from.length - VERTICES_PER_QUAD * VERTEX_SIZE;
      for(int offset = from.length; offset < to.length; offset += VERTEX_SIZE) {
        final int corner = (offset - from.length) / VERTEX_SIZE % VERTICES_PER_QUAD;
        final int edge = corner == 0 || corner == 1 || corner == 3 ? 1 : 5;
        System.arraycopy(from, lastQuad + edge * VERTEX_SIZE, start, offset, 3);
      }

      return start;
    }

    private void apply(final float ratio) {
      for(int i = 0; i < this.vertices.length; i++) {
        final float[] from = this.from[i];
        final float[] to = this.vertices[i];
        final float[] out = this.obj.meshes[i].vertices();

        if(ratio >= 1.0f) {
          System.arraycopy(to, 0, out, 0, to.length);
        } else {
          for(int vertex = 0; vertex < to.length; vertex += VERTEX_SIZE) {
            for(int n = 0; n < 3; n++) {
              out[vertex + n] = Math.lerp(from[vertex + n], to[vertex + n], ratio);
            }

            for(int n = VERTEX_COLOUR; n < VERTEX_FLAGS; n++) {
              out[vertex + n] = Math.lerp(from[vertex + n], to[vertex + n], ratio);
            }
          }
        }

        this.obj.meshes[i].update();
      }
    }
  }

  private static class TextureScroll {
    private final int x;
    private final int y;
    private final int w;
    private final int h;
    private final int rows;
    private final int ticks;
    private int age;

    private TextureScroll(final int x, final int y, final int w, final int h, final int rows, final int ticks) {
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.rows = rows;
      this.ticks = ticks;
    }

    private boolean isSameTexture(final TextureScroll other) {
      return this.x == other.x && this.y == other.y && this.w == other.w && this.h == other.h;
    }
  }

  private static class Snapshot {
    private final Pose pose = new Pose();
    private float offsetX;
    private float offsetY;
    private final int scissorLeft;
    private final int scissorRight;
    @Nullable
    private final Matrix4f lightDirection;
    private final float[] values;
    /** Only if the Obj was built just for this tick */
    @Nullable
    private Geometry geometry;
    /** Distance travelled since the last tick */
    private float motion;

    private Snapshot(final QueuedModel<?, ?> model) {
      this.pose.set(model.transforms);
      this.offsetX = model.screenspaceOffset.x;
      this.offsetY = model.screenspaceOffset.y;
      this.scissorLeft = model.worldScissor.x;
      this.scissorRight = model.worldScissor.x + model.worldScissor.w;
      final Matrix4f lightDirection = model.getLightDirection();
      this.lightDirection = lightDirection != null ? new Matrix4f(lightDirection) : null;
      this.values = new float[model.getValueCount()];
      model.getValues(this.values);
    }
  }

  private static class Blend {
    private final QueuedModel<?, ?> model;
    private final Group group;
    private final int index;
    private final Snapshot to;
    private Snapshot from;
    private boolean jumped;
    private boolean ortho;
    /** Moves along with the scrolling background, see {@link InterpolationMode#SCROLLING} */
    private boolean scrolled;
    private boolean onlyScrolls;
    /** Drawn in 2D. In between depths could put it on the wrong side of something. */
    private boolean flat;

    private Blend(final QueuedModel<?, ?> model, final Group group, final int index, final Snapshot to) {
      this.model = model;
      this.group = group;
      this.index = index;
      this.to = to;
    }

    private void apply(final float ratio, final FrameInterpolator interpolator) {
      if(ratio >= 1.0f) {
        this.model.transforms.set(this.to.pose.matrix);
      } else {
        interpolator.blend(this.from.pose, this.to.pose, ratio, this.model.transforms);
      }

      if(this.flat) {
        this.model.transforms.m32(this.to.pose.matrix.m32());
      }

      if(this.scrolled) {
        // Backgrounds are cut off at their edges, which scroll as well
        final int left = Math.round(Math.lerp(this.from.scissorLeft, this.to.scissorLeft, ratio));
        this.model.worldScissor.x = left;
        this.model.worldScissor.w = Math.round(Math.lerp(this.from.scissorRight, this.to.scissorRight, ratio)) - left;
      }

      this.model.screenspaceOffset.x = Math.lerp(this.from.offsetX, this.to.offsetX, ratio);
      this.model.screenspaceOffset.y = Math.lerp(this.from.offsetY, this.to.offsetY, ratio);

      final Matrix4f lightDirection = this.model.getLightDirection();
      if(lightDirection != null && this.from.lightDirection != null && this.to.lightDirection != null) {
        this.from.lightDirection.lerp(this.to.lightDirection, ratio, lightDirection);
      }

      if(interpolator.blendValues(this.from.values, this.to.values, ratio)) {
        this.model.setValues(interpolator.tempValues);
      }
    }
  }

  /** @return false if there's nothing to blend */
  private boolean blendValues(final float[] from, final float[] to, final float ratio) {
    if(from.length != to.length || Arrays.equals(from, to)) {
      return false;
    }

    for(int i = 0; i < to.length; i++) {
      // -1 means unset
      this.tempValues[i] = ratio >= 1.0f || from[i] == -1.0f || to[i] == -1.0f ? to[i] : Math.lerp(from[i], to[i], ratio);
    }

    return true;
  }

  /** A transformation matrix split up into parts that can be blended without distorting the model */
  static class Pose {
    final Matrix4f matrix = new Matrix4f();
    final Vector3f translation = new Vector3f();
    final Quaternionf rotation = new Quaternionf();
    final Vector3f scale = new Vector3f();
    /** Everything but the rotation: the scale, and the slight skew that the cameras of some submaps have */
    final Matrix3f shape = new Matrix3f();
    /** False if the matrix can't be represented as a rotation and scale */
    boolean rigid;
    boolean mirrored;

    void set(final Matrix4f matrix) {
      this.matrix.set(matrix);
      matrix.getTranslation(this.translation);
      matrix.getScale(this.scale);
      this.mirrored = matrix.determinant3x3() < 0.0f;
      this.rigid = false;

      if(this.scale.x < 1.0e-6f || this.scale.y < 1.0e-6f || this.scale.z < 1.0e-6f) {
        return;
      }

      if(this.mirrored) {
        this.scale.x = -this.scale.x;
      }

      final Matrix3f axes = new Matrix3f(matrix);
      axes.m00(axes.m00 / this.scale.x).m01(axes.m01 / this.scale.x).m02(axes.m02 / this.scale.x);
      axes.m10(axes.m10 / this.scale.y).m11(axes.m11 / this.scale.y).m12(axes.m12 / this.scale.y);
      axes.m20(axes.m20 / this.scale.z).m21(axes.m21 / this.scale.z).m22(axes.m22 / this.scale.z);

      final float xy = axes.m00 * axes.m10 + axes.m01 * axes.m11 + axes.m02 * axes.m12;
      final float xz = axes.m00 * axes.m20 + axes.m01 * axes.m21 + axes.m02 * axes.m22;
      final float yz = axes.m10 * axes.m20 + axes.m11 * axes.m21 + axes.m12 * axes.m22;

      if(Math.abs(xy) < 0.01f && Math.abs(xz) < 0.01f && Math.abs(yz) < 0.01f) {
        this.rotation.setFromNormalized(axes).normalize();
        this.shape.rotation(this.rotation).transpose().mul(new Matrix3f(matrix));
        this.rigid = true;
      }
    }

    void set(final Pose other) {
      this.matrix.set(other.matrix);
      this.translation.set(other.translation);
      this.rotation.set(other.rotation);
      this.scale.set(other.scale);
      this.shape.set(other.shape);
      this.rigid = other.rigid;
      this.mirrored = other.mirrored;
    }
  }

  private static class Scroll {
    /** Null if nothing scrolls */
    @Nullable
    private Object background;
    private float x;
    private float y;
    private float motion;
    private boolean cut;

    private void set(final Scroll other) {
      this.background = other.background;
      this.x = other.x;
      this.y = other.y;
      this.motion = other.motion;
    }

    private void update(final Scroll previous) {
      this.cut = this.background != previous.background;
      this.motion = 0.0f;

      if(this.background != null && !this.cut) {
        this.motion = Vector2f.distance(this.x, this.y, previous.x, previous.y);
        this.cut = jumped(this.motion, previous.motion, SCREEN_JUMP, SCREEN_JUMP_MAX);
      }
    }
  }

  private static class CameraState {
    private final Matrix4f view = new Matrix4f();
    /** The camera's position and rotation in the world, i.e. the inverse of the view */
    private final Pose world = new Pose();
    private final Matrix4f temp = new Matrix4f();
    private float projectionDepth;
    private float motion;
    private float rotation;

    private void capture(final Matrix4f view, final float projectionDepth) {
      this.view.set(view);
      this.world.set(view.invertAffine(this.temp));
      this.projectionDepth = projectionDepth;
      this.motion = 0.0f;
      this.rotation = 0.0f;
    }

    private void set(final CameraState other) {
      this.view.set(other.view);
      this.world.set(other.world);
      this.projectionDepth = other.projectionDepth;
      this.motion = other.motion;
      this.rotation = other.rotation;
    }

    private boolean jumpedFrom(final CameraState previous) {
      this.motion = this.world.translation.distance(previous.world.translation);
      final float dot = Math.abs(this.world.rotation.dot(previous.world.rotation));
      this.rotation = 2.0f * Math.safeAcos(dot);

      return
        jumped(this.motion, previous.motion, WORLD_JUMP, WORLD_JUMP_MAX) ||
        jumped(this.rotation, previous.rotation, ANGLE_JUMP, ANGLE_JUMP_MAX);
    }
  }
}
