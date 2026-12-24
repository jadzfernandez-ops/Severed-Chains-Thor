package seraphim.water;

import android.opengl.GLES30;
import legend.core.renderer.Mesh;
import legend.core.renderer.MeshObj;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.modding.coremod.CoreMod;
import legend.game.submap.EnvironmentRenderingMetrics24;
import legend.game.submap.RetailSubmap;
import legend.game.submap.SMap;
import legend.game.tmd.TmdMeshObj;
import legend.game.types.Model124;
import legend.severedchains.android.AndroidGlesRenderApi;
import legend.severedchains.android.AndroidGlesShaderResource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.RENDERER;
import static legend.game.EngineStates.currentEngineState_8004dd04;
import static legend.game.tmd.TmdObjLoader.QUAD_FLAG;
import static legend.game.tmd.TmdObjLoader.VERTEX_SIZE;

/**
 * Reflections on painted water. The plate is drawn with one extra step in its fragment stage;
 * the plate and cutout textures, depth and drawing order stay exactly as the game made them.
 * <p>
 * From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, bundled-mods/src/WaterFX-v04/TownWater.java, AGPL-3.0).
 * Android port: the program is gfx/shaders/town_standard.fsh (made by android/tools/make-town-shader.py and converted to
 * GLSL ES with the other shaders), pictures come from the mod's jar on the device, only on repainted backgrounds (ours
 * keep filler colours under their cut-outs), and the extra textures use units 6-10 because our HD lookups use 2-5.
 */
final class TownWater {
    private static final Logger LOG = LogManager.getLogger(TownWater.class);
    private static final String[] FLOATS = {"modelIndex", "discardTranslucency", "translucency", "alpha", "useTextureAlpha"};
    private static final String[] VECTORS = {"clutOverride", "tpageOverride", "uvOffset"};
    /** Sampler units: the engine's own (tex24, tex15, our HD lookups) then the water's */
    private static final String[] UNITS = {"tex24", "tex15", "hdCells", "hdTable", "hdAtlas", "hdClut", "townMirror", "townMask", "townSlopes", "townPlate", "townNet"};
    private static final int MIRROR_UNIT = 6;

    /** Plate size at half resolution, the part the maps cover, camera, look, cutouts that repeat some of the water */
    private record Area(int art, int w, int h, int left, int top, int right, int bottom, float distance, float pitch,
                        float width, float strength, float lamps, float waves, float red, float green, float blue, float most, Set<Integer> cutouts) { }

    /** Faces of the game's own water that lie on the new water: first vertex of each, per mesh of the scene's effect model */
    private record Old(int primitives, int slot, int vertices, int[] faces) { }

    private final Map<Integer, Area> areas = new HashMap<>();
    private final Map<Integer, float[]> foam = new HashMap<>();
    private final Map<Integer, List<Old>> old = new HashMap<>();
    private final List<Runnable> restore = new ArrayList<>();
    private final List<Texture> loaded = new ArrayList<>();
    private final float[] floats = new float[FLOATS.length];
    private final float[] vector = new float[4];
    private final int[] ints = new int[1];
    private final int[] fromFloats = new int[FLOATS.length];
    private final int[] toFloats = new int[FLOATS.length];
    private final int[] fromVectors = new int[VECTORS.length];
    private final int[] toVectors = new int[VECTORS.length];
    private Texture mirror, mask, slopes, net, plate;
    private RetailSubmap map;
    private Area area;
    @Nullable
    private AndroidGlesShaderResource<?> shader;
    private int cut = -1, source, program, fromColour, toColour, time;
    private long last;
    private double seconds;
    private boolean failed, reported, hidden;

    TownWater() throws IOException {
        for(final String line : lines("old.txt")) {
            final int[] a = java.util.Arrays.stream(line.trim().split("\\s+")).mapToInt(TownWater::num).toArray();
            this.old.computeIfAbsent(a[0], k -> new ArrayList<>()).add(new Old(a[1], a[2], a[3], java.util.Arrays.copyOfRange(a, 4, a.length)));
        }
        for(final String line : lines("foam.txt")) {
            final String[] a = line.trim().split("\\s+");
            this.foam.put(num(a[0]), new float[] {real(a[1]), real(a[2]), real(a[3])});
        }
        for(final String line : lines("areas.txt")) {
            final String[] a = line.trim().split("\\s+");
            final Set<Integer> cutouts = new HashSet<>();
            for(int i = 18; i < a.length; i++) cutouts.add(num(a[i]));
            this.areas.put(num(a[0]), new Area(num(a[1]), num(a[2]), num(a[3]), num(a[4]), num(a[5]), num(a[6]), num(a[7]),
                real(a[8]), (float)Math.toRadians(real(a[9])), real(a[10]), real(a[11]), real(a[12]), real(a[13]),
                real(a[14]), real(a[15]), real(a[16]), real(a[17]), cutouts));
        }
        LOG.info("Town water: {} scenes", this.areas.size());
    }

    private static int num(final String s) { return Integer.parseInt(s); }
    private static float real(final String s) { return Float.parseFloat(s); }

    private static List<String> lines(final String name) throws IOException {
        try(InputStream in = WaterData.open("town/" + name)) {
            if(in == null) throw new IOException("Missing " + name);
            final List<String> lines = new ArrayList<>();
            for(final String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\r?\\n")) {
                if(!line.trim().isEmpty()) lines.add(line);
            }
            return lines;
        }
    }

    private static boolean enabled() {
        try {
            return !Boolean.FALSE.equals(CONFIG.getConfig(CoreMod.HD_TOWN_WATER_CONFIG.get()));
        } catch(final RuntimeException e) {
            return false;
        }
    }

    void enter(final RetailSubmap entered) {
        this.leave();
        this.area = this.areas.get(entered.cut);
        if(this.area == null) return;
        this.cut = entered.cut;
        this.map = entered;
    }

    /** True while the reflections replace the older moving highlights on this cut. */
    boolean covers(final int c) {
        return c == this.cut && this.map != null && this.map.isModBackground() && this.mirror != null && !this.failed && enabled();
    }

    void tick() {
        this.refresh();
        if(this.map != null && this.hidden != this.covers(this.cut)) this.hide(!this.hidden);
    }

    /** The game's own water would run on top of the new one. Fog, light and spray in the same model stay. */
    private void hide(final boolean on) {
        this.hidden = on;
        if(!on) {
            this.restore.forEach(Runnable::run);
            this.restore.clear();
            return;
        }
        final Model124 effects = this.map.getSubmapModel();
        final var parts = effects.modelParts_00;
        if(parts == null || parts.length != 1 || !(parts[0].tmd_08.getObj() instanceof final TmdMeshObj obj)) return;
        for(final Old o : this.old.getOrDefault(this.cut, List.of())) {
            if(parts[0].tmd_08.n_primitive_14 != o.primitives || o.slot >= obj.meshes.length) continue;
            final Mesh mesh = obj.meshes[o.slot];
            final float[] v = mesh.vertices();
            if(v.length != o.vertices * VERTEX_SIZE) continue;
            final float[] before = v.clone();
            for(final int face : o.faces) {
                final int corners = ((int)v[face * VERTEX_SIZE + VERTEX_SIZE - 1] & QUAD_FLAG) != 0 ? 4 : 3;
                for(int i = face; i < face + corners; i++) v[i * VERTEX_SIZE] = v[i * VERTEX_SIZE + 1] = v[i * VERTEX_SIZE + 2] = 0;
            }
            mesh.update();
            this.restore.add(() -> {
                System.arraycopy(before, 0, v, 0, v.length);
                mesh.update();
            });
        }
    }

    private void refresh() {
        if(this.area == null || this.failed) return;
        if(!(currentEngineState_8004dd04 instanceof SMap)) {
            this.leave();
            return;
        }
        // Our own upscaled backgrounds keep flat filler colours under their cut-outs, which the reflections would show
        if(!enabled() || !this.map.isModBackground()) return;
        try {
            if(this.mirror == null) {
                this.mirror = this.image(this.area.art + "-mirror.jpg");
                this.mask = this.image(this.area.art + "-mask.png");
                this.slopes = this.image("slopes.png");
                this.net = this.foam.containsKey(this.cut) ? this.image("foam.png") : this.slopes;
            }
        } catch(final IOException | RuntimeException ex) {
            this.failed = true;
            LOG.warn("Town water unavailable on cut " + this.cut, ex);
            this.leave();
            return;
        }
        final long now = System.nanoTime();
        if(this.last != 0) this.seconds = (this.seconds + Math.min(.1, (now - this.last) / 1e9)) % 2310;
        this.last = now;

        // The map draws after this event, so swap the objects it will draw rather than its queue.
        this.plate = this.map.getBackgroundTexture();
        if(this.plate == null) return;
        if(this.map.getBackgroundObj() instanceof final MeshObj o && !(o instanceof Surface)) this.map.setBackgroundObj(new Surface(o));
        final EnvironmentRenderingMetrics24[] pieces = this.map.getEnvRenderMetrics();
        if(this.plate.width < 1000) return; // original art hides filler colours behind its cutouts, so those stay as they are
        for(final EnvironmentRenderingMetrics24 piece : pieces) {
            if(piece != null && piece.obj instanceof final MeshObj o && !(o instanceof Surface) && this.cutout(o.name)) piece.obj = new Surface(o);
        }
    }

    private boolean cutout(final String name) {
        final String prefix = "CutoutTexture (index ";
        if(!name.startsWith(prefix) || !name.endsWith(")")) return false;
        try {
            return this.area.cutouts.contains(num(name.substring(prefix.length(), name.length() - 1)));
        } catch(final NumberFormatException e) {
            return false; // our own HD cut-outs ("index N, HD") never come with repainted backgrounds
        }
    }

    private Texture image(final String name) throws IOException {
        final int[] size = new int[2];
        final byte[] rgba = WaterData.rgba("town/" + name, size);
        final ByteBuffer data = ByteBuffer.allocateDirect(rgba.length);
        data.put(rgba).flip();
        final boolean tiled = name.equals("foam.png");
        final Texture t = Texture.create("Town water " + name, b -> {
            b.data(data, size[0], size[1]);
            b.minFilter(true);
            b.magFilter(true);
            if(tiled) {
                b.wrapS(true);
                b.wrapT(true);
            }
        });
        if(tiled) {
            t.mipmaps(true);
        }
        t.persistent = true;
        this.loaded.add(t);
        return t;
    }

    void leave() {
        for(final Texture t : this.loaded) t.delete();
        this.loaded.clear();
        this.mirror = this.mask = this.slopes = this.net = this.plate = null;
        this.map = null;
        this.restore.clear(); // the scene takes its model with it
        this.hidden = false;
        this.area = null;
        this.cut = -1;
        this.last = 0;
        if(this.shader != null) {
            this.shader.delete();
            this.shader = null;
        }
        this.program = this.source = 0;
    }

    private void draw(final Mesh mesh, final int start, final int count) {
        if(this.plate == null || !this.covers(this.cut)) {
            mesh.draw(start, count);
            return;
        }
        GLES30.glGetIntegerv(GLES30.GL_CURRENT_PROGRAM, this.ints, 0);
        final int active = this.ints[0];
        if(active != 0 && (this.program == 0 || active != this.source)) {
            try {
                this.prepare(active);
                if(!this.reported) LOG.info("Town water reflections active on cut {}", this.cut);
                this.reported = true;
            } catch(final IOException | RuntimeException ex) {
                this.failed = true;
                LOG.warn("Town water kept the original plate", ex);
            }
        }
        if(this.failed || this.program == 0) {
            mesh.draw(start, count);
            return;
        }
        for(int i = 0; i < FLOATS.length; i++) {
            if(this.toFloats[i] >= 0) {
                GLES30.glGetUniformfv(this.source, this.fromFloats[i], this.vector, 0);
                this.floats[i] = this.vector[0];
            }
        }
        try {
            GLES30.glGetUniformfv(this.source, this.fromColour, this.vector, 0);
            final float r = this.vector[0], g = this.vector[1], b = this.vector[2];
            GLES30.glUseProgram(this.program);
            GLES30.glUniform3f(this.toColour, r, g, b);
            for(int i = 0; i < FLOATS.length; i++) if(this.toFloats[i] >= 0) GLES30.glUniform1f(this.toFloats[i], this.floats[i]);
            for(int i = 0; i < VECTORS.length; i++) {
                if(this.toVectors[i] >= 0) {
                    GLES30.glGetUniformfv(this.source, this.fromVectors[i], this.vector, 0);
                    GLES30.glUniform2f(this.toVectors[i], this.vector[0], this.vector[1]);
                }
            }
            GLES30.glUniform1f(this.time, (float)this.seconds);
            this.mirror.use(MIRROR_UNIT);
            this.mask.use(MIRROR_UNIT + 1);
            this.slopes.use(MIRROR_UNIT + 2);
            this.plate.use(MIRROR_UNIT + 3);
            this.net.use(MIRROR_UNIT + 4);
            mesh.draw(start, count);
        } finally {
            GLES30.glUseProgram(this.source);
            this.plate.use(0); // leave the engine's texture cache on its usual unit
        }
    }

    private void prepare(final int active) throws IOException {
        if(this.shader != null) {
            this.shader.delete();
            this.shader = null;
        }
        this.program = 0;
        final AndroidGlesShaderResource<?> made = ((AndroidGlesRenderApi)RENDERER.api()).shader("gfx/shaders/standard.vsh", "gfx/shaders/town_standard.fsh");
        final int id = made.program();
        try {
            GLES30.glGetProgramiv(id, GLES30.GL_ACTIVE_UNIFORM_BLOCKS, this.ints, 0);
            final int blocks = this.ints[0];
            for(int i = 0; i < blocks; i++) {
                final int index = GLES30.glGetUniformBlockIndex(active, GLES30.glGetActiveUniformBlockName(id, i));
                if(index == GLES30.GL_INVALID_INDEX) throw new IOException("Unknown shader block");
                GLES30.glGetActiveUniformBlockiv(active, index, GLES30.GL_UNIFORM_BLOCK_BINDING, this.ints, 0);
                GLES30.glUniformBlockBinding(id, i, this.ints[0]);
            }
            locate(active, id, FLOATS, this.fromFloats, this.toFloats);
            locate(active, id, VECTORS, this.fromVectors, this.toVectors);
            this.fromColour = GLES30.glGetUniformLocation(active, "recolour");
            this.toColour = GLES30.glGetUniformLocation(id, "recolour");
            this.time = GLES30.glGetUniformLocation(id, "townTime");
            GLES30.glUseProgram(id);
            for(int i = 0; i < UNITS.length; i++) {
                final int location = GLES30.glGetUniformLocation(id, UNITS[i]);
                if(location >= 0) GLES30.glUniform1i(location, i);
            }
            final float w = this.area.w, h = this.area.h;
            GLES30.glUniform4f(GLES30.glGetUniformLocation(id, "townArea"), this.area.left / w, this.area.top / h, (this.area.right - this.area.left) / w, (this.area.bottom - this.area.top) / h);
            GLES30.glUniform4f(GLES30.glGetUniformLocation(id, "townView"), this.area.width, this.area.width * h / w, this.area.distance, this.area.pitch);
            GLES30.glUniform4f(GLES30.glGetUniformLocation(id, "townLight"), this.area.strength, this.area.lamps, this.area.waves, this.area.most);
            final float[] white = this.foam.getOrDefault(this.cut, new float[3]);
            GLES30.glUniform3f(GLES30.glGetUniformLocation(id, "townFoam"), white[0], white[1], white[2]);
            GLES30.glUniform3f(GLES30.glGetUniformLocation(id, "townTint"), this.area.red, this.area.green, this.area.blue);
        } catch(final IOException | RuntimeException ex) {
            GLES30.glUseProgram(active);
            made.delete();
            throw ex;
        }
        GLES30.glUseProgram(active);
        this.shader = made;
        this.program = id;
        this.source = active;
    }

    private static void locate(final int active, final int made, final String[] names, final int[] from, final int[] to) throws IOException {
        for(int i = 0; i < names.length; i++) {
            from[i] = GLES30.glGetUniformLocation(active, names[i]);
            to[i] = GLES30.glGetUniformLocation(made, names[i]);
            if(to[i] >= 0 && from[i] < 0) throw new IOException("Missing uniform " + names[i]);
        }
    }

    private final class Surface extends MeshObj {
        private final MeshObj original;

        Surface(final MeshObj original) {
            super(original.name, original.meshes, original.useBackfaceCulling());
            this.original = original;
        }

        @Override
        public void render(final int layer, final int start, final int count) {
            TownWater.this.draw(this.meshes[layer], start, count);
        }

        @Override
        public void render(@Nullable final Translucency mode, final int layer, final int start, final int count) {
            final Mesh mesh = this.meshes[layer];
            if(!mesh.translucent() && mode == null || mesh.translucent() && mesh.translucencyMode() == mode) {
                TownWater.this.draw(mesh, start, count);
            }
        }

        @Override
        public void delete() {
            super.delete();
            this.original.delete();
        }

        // The original releases the shared mesh.
        @Override
        protected void performDelete() { }
    }
}
