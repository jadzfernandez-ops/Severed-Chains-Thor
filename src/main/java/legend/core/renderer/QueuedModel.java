package legend.core.renderer;

import legend.core.gpu.Rect4i;
import legend.core.gte.MV;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.Arrays;

import static legend.core.GameEngine.GPU;

public abstract class QueuedModel<Options extends ShaderOptionsBase, T extends QueuedModel<Options, T>> {
  protected final RenderBatch batch;
  protected final Shader<Options> shader;
  protected final Options shaderOptions;

  final Matrix4f modelView = new Matrix4f();

  Obj obj;
  int sequence;
  final Matrix4f transforms = new Matrix4f();
  final Vector3f screenspaceOffset = new Vector3f();
  final Vector3f colour = new Vector3f();
  final Vector2f clutOverride = new Vector2f();
  final Vector2f tpageOverride = new Vector2f();
  final Vector2f uvOffset = new Vector2f();

  final Rect4i worldScissor = new Rect4i();
  final Rect4i modelScissor = new Rect4i();

  private final Vector3f tempColour = new Vector3f();

  int startVertex;
  int vertexCount;

  final Texture[] textures = new Texture[32];
  boolean texturesUsed;

  DepthComparator opaqueDepthComparator;
  DepthComparator translucentDepthComparator;

  // Note: mods copy these reflectively, so they can't be final
  /** What this model belongs to, used to recognise it when it's queued again next tick */
  @Nullable
  Object interpolationOwner;
  /** Which of the owner's models this is, if it has several that use the same {@link Obj} */
  @Nullable
  Object interpolationKey;
  InterpolationMode interpolationMode = InterpolationMode.INDIVIDUAL;

  public QueuedModel(final RenderBatch batch, final Shader<Options> shader, final Options shaderOptions) {
    this.batch = batch;
    this.shader = shader;
    this.shaderOptions = shaderOptions;
  }

  public T screenspaceOffset(final Vector2f offset) {
    this.screenspaceOffset.x = offset.x;
    this.screenspaceOffset.y = offset.y;
    //noinspection unchecked
    return (T)this;
  }

  public T screenspaceOffset(final float x, final float y) {
    this.screenspaceOffset.x = x;
    this.screenspaceOffset.y = y;
    //noinspection unchecked
    return (T)this;
  }

  public T depthOffset(final float z) {
    this.screenspaceOffset.z = z;
    //noinspection unchecked
    return (T)this;
  }

  public T colour(final Vector3f colour) {
    this.colour.set(colour);
    //noinspection unchecked
    return (T)this;
  }

  public T colour(final float r, final float g, final float b) {
    this.colour.set(r, g, b);
    //noinspection unchecked
    return (T)this;
  }

  public T monochrome(final float shade) {
    this.colour.set(shade);
    //noinspection unchecked
    return (T)this;
  }

  public T clutOverride(final float x, final float y) {
    this.clutOverride.set(x, y);
    legend.core.gpu.HdVram.wantClut((int)x, (int)y);
    //noinspection unchecked
    return (T)this;
  }

  public T tpageOverride(final float x, final float y) {
    this.tpageOverride.set(x, y);
    //noinspection unchecked
    return (T)this;
  }

  public T uvOffset(final float x, final float y) {
    this.uvOffset.set(x, y);
    //noinspection unchecked
    return (T)this;
  }

  /**
   * Note: origin is top-left corner
   */
  public T scissor(final int x, final int y, final int w, final int h) {
    this.modelScissor.set(x, y, w, h);
    //noinspection unchecked
    return (T)this;
  }

  /**
   * Note: origin is top-left corner
   */
  public T scissor(final Rect4i scissor) {
    this.modelScissor.set(scissor);
    //noinspection unchecked
    return (T)this;
  }

  public T vertices(final int startVertex, final int vertexCount) {
    this.startVertex = startVertex;
    this.vertexCount = vertexCount;
    //noinspection unchecked
    return (T)this;
  }

  public T texture(final Texture texture, final int textureUnit) {
    this.textures[textureUnit] = texture;
    this.texturesUsed = true;
    //noinspection unchecked
    return (T)this;
  }

  public T texture(final Texture texture) {
    return this.texture(texture, 0);
  }

  public T opaqueDepthComparator(final DepthComparator comparator) {
    this.opaqueDepthComparator = comparator;
    //noinspection unchecked
    return (T)this;
  }

  public T translucentDepthComparator(final DepthComparator comparator) {
    this.translucentDepthComparator = comparator;
    //noinspection unchecked
    return (T)this;
  }

  /** For mods compiled into the Android app (seraphim.world): the drawn object, which they may swap, and the colour */
  public Obj getObj() {
    return this.obj;
  }

  public void setObj(final Obj obj) {
    this.obj = obj;
  }

  public Vector3f getColour() {
    return this.colour;
  }

  /** Identifies this model among others from the same owner so that its motion can be smoothed, see {@link InterpolationMode} */
  public T interpolationKey(final Object key) {
    this.interpolationKey = key;
    //noinspection unchecked
    return (T)this;
  }

  void acquire(final Obj obj, final int sequence, final MV transforms) {
    this.transforms.set(transforms).setTranslation(transforms.transfer);
    this.acquire(obj, sequence);
  }

  void acquire(final Obj obj, final int sequence, final Matrix4f transforms) {
    this.transforms.set(transforms);
    this.acquire(obj, sequence);
  }

  void acquire(final Obj obj, final int sequence) {
    this.obj = obj;
    this.sequence = sequence;
    this.screenspaceOffset.zero();
    this.colour.set(1.0f, 1.0f, 1.0f);
    this.clutOverride.zero();
    this.tpageOverride.zero();
    this.uvOffset.zero();
    this.modelScissor.set(0, 0, 0, 0);
    this.vertexCount = 0;
    Arrays.fill(this.textures, null);
    this.texturesUsed = false;
    this.worldScissor.set(this.batch.engine.scissorStack.top());
    this.opaqueDepthComparator = DepthComparator.LESS;
    this.translucentDepthComparator = DepthComparator.LESS_THAN_OR_EQUAL;
    this.interpolationOwner = null;
    this.interpolationKey = null;
    this.interpolationMode = InterpolationMode.INDIVIDUAL;
  }

  /** The model-space light direction, or null if this model isn't lit */
  @Nullable
  Matrix4f getLightDirection() {
    return null;
  }

  /** Number of values returned by {@link #getValues} */
  int getValueCount() {
    return 3;
  }

  /** Gets everything that can be faded between ticks */
  void getValues(final float[] out) {
    out[0] = this.colour.x;
    out[1] = this.colour.y;
    out[2] = this.colour.z;
  }

  void setValues(final float[] values) {
    this.colour.set(values[0], values[1], values[2]);
  }

  void setTransforms(final MV transforms) {
    this.transforms.set(transforms).setTranslation(transforms.transfer);
  }

  void setTransforms(final Matrix4f transforms) {
    this.transforms.set(transforms);
  }

  void useTexture() {
    if(this.texturesUsed) {
      for(int i = 0; i < this.textures.length; i++) {
        if(this.textures[i] != null) {
          this.textures[i].use(i);
        }
      }
    } else {
      GPU.useVramTexture();
    }
  }

  public Rect4i worldScissor() {
    return this.worldScissor;
  }

  public Rect4i modelScissor() {
    return this.modelScissor;
  }

  public boolean hasTranslucency() {
    return this.obj.hasTranslucency();
  }

  public boolean hasTranslucency(final int index) {
    return this.obj.hasTranslucency(index);
  }

  public void useShader(final int modelIndex, final int discardMode) {
    this.shader.use();
    this.shaderOptions.discardMode(discardMode);
    this.shaderOptions.modelIndex(modelIndex);
    this.shaderOptions.clut(this.clutOverride);
    this.shaderOptions.tpage(this.tpageOverride);
    this.shaderOptions.uvOffset(this.uvOffset);
    this.shaderOptions.hd(!this.texturesUsed && legend.core.gpu.HdVram.ready());
  }

  public boolean shouldRender(@Nullable final Translucency translucency) {
    return this.obj.shouldRender(translucency);
  }

  public boolean shouldRender(@Nullable final Translucency translucency, final int layer) {
    return this.obj.shouldRender(translucency, layer);
  }

  protected void updateColours(@Nullable final Translucency translucency) {
    if(translucency == Translucency.B_PLUS_QUARTER_F) {
      this.shaderOptions.colour(this.colour.mul(0.25f, this.tempColour));
    } else {
      this.shaderOptions.colour(this.colour);
    }
  }

  void storeTransforms(final int modelIndex, final FloatBuffer transforms2Buffer) {
    this.transforms.get(modelIndex * 20, transforms2Buffer);
    this.screenspaceOffset.get(modelIndex * 20 + 16, transforms2Buffer);
  }

  int getLayers() {
    return this.obj.getLayers();
  }

  void render(@Nullable final Translucency translucency, final int layer) {
    this.updateColours(translucency);
    this.obj.render(translucency, layer, this.startVertex, this.vertexCount);
  }

  @Override
  public String toString() {
    return this.obj.toString();
  }
}
