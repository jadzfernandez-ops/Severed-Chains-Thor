package seraphim.world;

import android.opengl.GLES30;
import legend.core.renderer.Mesh;
import legend.severedchains.android.AndroidGlesRenderApi;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;

import static legend.core.GameEngine.RENDERER;

/**
 * Extends the TMD stages with map-local position and eye position.
 * <p>
 * From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, bundled-mods/src/WorldFX-v06/OceanShader.java, AGPL-3.0).
 * Android port: the stages are gfx/shaders/ocean_tmd.* (made by android/tools/make-limitless-shaders.py, converted with the
 * other shaders), samplers on fixed units (engine 0-1, our HD lookups 2-5, ocean 6-8), the sea reflects the sky only.
 */
final class OceanShader {
    private static final Logger LOG = LogManager.getLogger(OceanShader.class);
    private static final String[] FLOAT_UNIFORMS = {"modelIndex", "discardTranslucency"};
    private static final String[] INT_UNIFORMS = {"usePs1Depth", "tmdTranslucency"};
    private static final String[] UNITS = {"tex24", "tex15", "hdCells", "hdTable", "hdAtlas", "hdClut", "oceanCoast", "oceanSlopes", "oceanScene"};
    private final int[] sourceFloats = new int[FLOAT_UNIFORMS.length];
    private final int[] targetFloats = new int[FLOAT_UNIFORMS.length];
    private final int[] sourceInts = new int[INT_UNIFORMS.length];
    private final int[] targetInts = new int[INT_UNIFORMS.length];
    private final float[] floats = new float[4];
    private final int[] ints = new int[1];
    private int source, program, sourceColour, targetColour, phase, reflectionViewport;
    private boolean failed;

    boolean available() {
        return !this.failed;
    }

    void draw(final Mesh mesh, final int start, final int count, final float time) {
        GLES30.glGetIntegerv(GLES30.GL_CURRENT_PROGRAM, this.ints, 0);
        final int active = this.ints[0];
        if(!this.failed && active != 0 && active != this.source) {
            this.delete();
            try {
                this.prepare(active);
                LOG.info("World map sea shader active");
            } catch(final IOException | RuntimeException ex) {
                this.delete();
                this.failed = true;
                LOG.warn("World map sea: using the plain material", ex);
            }
        }
        if(this.program == 0 || active != this.source) {
            mesh.draw(start, count);
            return;
        }
        GLES30.glGetUniformfv(this.source, this.sourceColour, this.floats, 0);
        final float r = this.floats[0], g = this.floats[1], b = this.floats[2];
        try {
            GLES30.glUseProgram(this.program);
            for(int i = 0; i < this.targetFloats.length; i++) {
                if(this.targetFloats[i] >= 0) {
                    GLES30.glGetUniformfv(this.source, this.sourceFloats[i], this.floats, 0);
                    GLES30.glUniform1f(this.targetFloats[i], this.floats[0]);
                }
            }
            for(int i = 0; i < this.targetInts.length; i++) {
                if(this.targetInts[i] >= 0) {
                    GLES30.glGetUniformiv(this.source, this.sourceInts[i], this.ints, 0);
                    GLES30.glUniform1i(this.targetInts[i], this.ints[0]);
                }
            }
            GLES30.glUniform3f(this.targetColour, r, g, b);
            GLES30.glUniform1f(this.phase, time);
            GLES30.glUniform4f(this.reflectionViewport, 0, 0, 0, 0);
            mesh.draw(start, count);
        } finally {
            GLES30.glUseProgram(this.source);
        }
    }

    private void prepare(final int active) throws IOException {
        this.program = ((AndroidGlesRenderApi)RENDERER.api()).rawProgram("gfx/shaders/ocean_tmd.vsh", "gfx/shaders/ocean_tmd.gsh", "gfx/shaders/ocean_tmd.fsh");
        GLES30.glGetProgramiv(this.program, GLES30.GL_ACTIVE_UNIFORM_BLOCKS, this.ints, 0);
        final int blocks = this.ints[0];
        for(int i = 0; i < blocks; i++) {
            final String name = GLES30.glGetActiveUniformBlockName(this.program, i);
            final int index = GLES30.glGetUniformBlockIndex(active, name);
            if(index == GLES30.GL_INVALID_INDEX) throw new IOException("Missing TMD block " + name);
            GLES30.glGetActiveUniformBlockiv(active, index, GLES30.GL_UNIFORM_BLOCK_BINDING, this.ints, 0);
            GLES30.glUniformBlockBinding(this.program, i, this.ints[0]);
        }

        this.locate(active, FLOAT_UNIFORMS, this.sourceFloats, this.targetFloats);
        this.locate(active, INT_UNIFORMS, this.sourceInts, this.targetInts);
        this.sourceColour = GLES30.glGetUniformLocation(active, "recolour");
        this.targetColour = GLES30.glGetUniformLocation(this.program, "recolour");
        this.phase = GLES30.glGetUniformLocation(this.program, "oceanPhase");
        this.reflectionViewport = GLES30.glGetUniformLocation(this.program, "oceanSceneViewport");
        try {
            GLES30.glUseProgram(this.program);
            for(int i = 0; i < UNITS.length; i++) {
                final int location = GLES30.glGetUniformLocation(this.program, UNITS[i]);
                if(location >= 0) GLES30.glUniform1i(location, i);
            }
        } finally {
            GLES30.glUseProgram(active);
        }
        this.source = active;
    }

    private void locate(final int active, final String[] names, final int[] from, final int[] to) throws IOException {
        for(int i = 0; i < names.length; i++) {
            from[i] = GLES30.glGetUniformLocation(active, names[i]);
            to[i] = GLES30.glGetUniformLocation(this.program, names[i]);
            if(to[i] >= 0 && from[i] < 0) throw new IOException("Missing TMD uniform " + names[i]);
        }
    }

    void delete() {
        if(this.program != 0) GLES30.glDeleteProgram(this.program);
        this.source = this.program = 0;
    }
}
