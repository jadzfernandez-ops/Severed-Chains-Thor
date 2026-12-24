package seraphim.water;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The water's pictures and wave data, read from Limitless Dragoon's WaterFX-v05.jar on the device
 * ({@code <data root>/Dragoon4K/mods}). Only data entries are read; the jar's classes are never loaded.
 */
final class WaterData {
    static final Path JAR = legend.core.GamePaths.root().resolve("Dragoon4K/mods/WaterFX-v05.jar");
    private static final String PREFIX = "seraphim/water/";
    private static ZipFile zip;

    private WaterData() { }

    static boolean available() {
        return Files.isRegularFile(JAR);
    }

    /** An entry below seraphim/water/, or null if the jar doesn't have it */
    static synchronized InputStream open(final String name) throws IOException {
        if(zip == null) {
            zip = new ZipFile(JAR.toFile());
        }
        final ZipEntry entry = zip.getEntry(PREFIX + name);
        if(entry == null) {
            return null;
        }
        try(InputStream in = zip.getInputStream(entry)) {
            return new ByteArrayInputStream(in.readAllBytes());
        }
    }

    /** Decodes a picture to opaque RGBA bytes (alpha always 255, as the desktop mod does) */
    static byte[] rgba(final String name, final int[] size) throws IOException {
        final byte[] encoded;
        try(InputStream in = open(name)) {
            if(in == null) throw new IOException("Missing " + name);
            encoded = in.readAllBytes();
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        options.inPremultiplied = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        final Bitmap bitmap = BitmapFactory.decodeByteArray(encoded, 0, encoded.length, options);
        if(bitmap == null) throw new IOException("Unreadable " + name);
        try {
            final int w = bitmap.getWidth();
            final int h = bitmap.getHeight();
            final int[] argb = new int[w * h];
            bitmap.getPixels(argb, 0, w, 0, 0, w, h);
            final byte[] out = new byte[w * h * 4];
            for(int i = 0; i < argb.length; i++) {
                final int c = argb[i];
                out[i * 4] = (byte)(c >> 16);
                out[i * 4 + 1] = (byte)(c >> 8);
                out[i * 4 + 2] = (byte)c;
                out[i * 4 + 3] = (byte)255;
            }
            size[0] = w;
            size[1] = h;
            return out;
        } finally {
            bitmap.recycle();
        }
    }
}
