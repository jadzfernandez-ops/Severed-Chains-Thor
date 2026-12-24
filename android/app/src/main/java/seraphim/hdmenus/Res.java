package seraphim.hdmenus;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The HD menus' pictures and letter shapes, from the mod's jar on the device ({@code <data root>/Dragoon4K/mods}); its classes are never loaded */
public final class Res {
    static final Path JAR = legend.core.GamePaths.root().resolve("Dragoon4K/mods/HDMenus-v09-android.jar");
    private static ZipFile zip;

    private Res() { }

    static boolean available() {
        return Files.isRegularFile(JAR);
    }

    /** Like Class.getResourceAsStream from seraphim.hdmenus: a relative name is below seraphim/hdmenus/, "/x" is from the root. Null if missing. */
    public static synchronized InputStream open(final String name) {
        try {
            if(zip == null) {
                zip = new ZipFile(JAR.toFile());
            }
            final ZipEntry entry = zip.getEntry(name.startsWith("/") ? name.substring(1) : "seraphim/hdmenus/" + name);
            if(entry == null) {
                return null;
            }
            try(InputStream in = zip.getInputStream(entry)) {
                final byte[] bytes = new byte[(int)entry.getSize()];
                new DataInputStream(in).readFully(bytes);
                return new ByteArrayInputStream(bytes);
            }
        } catch(final IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
