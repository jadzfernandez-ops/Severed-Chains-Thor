package seraphim.hdmenus;

import legend.core.gpu.Bpp;
import legend.core.renderer.Obj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.game.Menus;
import legend.game.types.RenderableMetrics14;

import java.io.IOException;
import java.lang.reflect.Field;

/** One sheet for both halves of the Background control. */
final class Parchment {
    private static Texture sheet;
    private static Obj quads;
    private static int vertexCount;
    private static boolean unavailable;

    private static Texture loadSheet() throws IOException {
        try (var stream = Res.open("sheet.png")) {
            if (stream == null) throw new IOException("Missing parchment sheet");
            byte[] png = stream.readAllBytes();
            var data = java.nio.ByteBuffer.allocateDirect(png.length);
            try {
                data.put(png);
                data.flip();
                Texture tex = Texture.create("HD menu parchment", builder -> {
                    builder.png(data);
                    builder.minFilter(true);
                    builder.magFilter(true);
                    builder.wrapS(false);
                    builder.wrapT(false);
                });
                tex.persistent = true;
                return tex;
            } finally {
            }
        }
    }

    private static void build() {
        var entries = Menus.uiFile_800bdc3c.uiElements_0000().entries_08;
        var builder = new QuadBuilder("HD menu parchment");
        // SItem.buildUiRenderable numbers vertices in slot order. Keep its
        // coordinates, including Menus' 1-pixel offset for each reflected axis.
        for (int half = 0; half < 2; half++) {
            for (var part : entries[0x45 + half].metrics_00()) {
                boolean flipX = part.widthScale_10 < 0;
                boolean flipY = part.heightScale_12 < 0;
                int u = half * 188 + part.x_02 - 1 + (flipX ? part.width_08 + 1 : 0);
                int v = part.y_03 + (flipY ? part.height_0a + 1 : 0);
                int w = flipX ? -part.width_08 : part.width_08;
                int h = flipY ? -part.height_0a : part.height_0a;
                // The uppermost tiles start on row one. Extend just their top
                // edge over the bare row, preserving every existing sample.
                int extra = v == 1 && h > 0 ? 1 : 0;
                float rise = (float)extra / h;
                builder.add().bpp(Bpp.BITS_24).pos(0, -rise, 0).posSize(1, 1+rise)
                    .uv(u / 380f, (v-extra) / 240f).uvSize(w / 380f, (h+extra) / 240f);
                vertexCount += 4;
            }
        }
        quads = builder.build();
        quads.persistent = true;
    }

    static boolean draw(RenderableMetrics14 part, QueuedModelStandard model, Field mesh)
        throws IllegalAccessException {
        if (unavailable) return false;
        var entries = Menus.uiFile_800bdc3c.uiElements_0000().entries_08;
        int start = part.vertexStart - entries[0x45].metrics_00()[0].vertexStart;
        if (start < 0) return false;
        if (sheet == null) {
            try {
                sheet = loadSheet();
                build();
            } catch (IOException | RuntimeException e) {
                System.err.println("HD menus: falling back to original parchment. " + e);
                unavailable = true;
                return false;
            }
        }
        if (start >= vertexCount) return false;
        mesh.set(model, quads);
        // Depth-write once, including where the original tiles overlap.
        model.vertices(start, 4).texture(sheet).translucency(null);
        return true;
    }
}
