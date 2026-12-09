package legend.severedchains.android;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Saves to and from a zip file the player picks (SD card, Downloads, cloud folder). Only used from the disc screen,
 * before the game starts, so no save is open while files change.
 */
final class SaveBackup {
    private static final String PREFIX = "saves/";

    private SaveBackup() { }

    /** Writes every file under {@code saves} into the zip; returns the number of files */
    static int export(final File saves, final OutputStream target) throws IOException {
        int count = 0;
        try(ZipOutputStream zip = new ZipOutputStream(target)) {
            count = addTree(zip, saves, PREFIX);
        }
        return count;
    }

    private static int addTree(final ZipOutputStream zip, final File dir, final String path) throws IOException {
        int count = 0;
        final File[] children = dir.listFiles();
        if(children == null) {
            return 0;
        }
        java.util.Arrays.sort(children);
        for(final File child : children) {
            if(child.isDirectory()) {
                count += addTree(zip, child, path + child.getName() + '/');
            } else {
                zip.putNextEntry(new ZipEntry(path + child.getName()));
                try(InputStream in = new FileInputStream(child)) {
                    in.transferTo(zip);
                }
                zip.closeEntry();
                count++;
            }
        }
        return count;
    }

    /**
     * Restores a zip made by {@link #export}. The current saves are first moved aside to {@code saves-before-restore-<time>}
     * next to them, so nothing is lost. Returns the number of files restored.
     */
    static int restore(final File saves, final InputStream source) throws IOException {
        // Read into a fresh folder first: a broken zip leaves the current saves untouched
        final File parent = saves.getParentFile();
        final File incoming = new File(parent, "saves-incoming");
        deleteTree(incoming);
        if(!incoming.mkdirs()) {
            throw new IOException("Cannot create " + incoming);
        }
        int count = 0;
        final String base = incoming.getCanonicalPath() + File.separator;
        try(ZipInputStream zip = new ZipInputStream(source)) {
            for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if(entry.isDirectory() || !entry.getName().startsWith(PREFIX)) {
                    continue;
                }
                final File out = new File(incoming, entry.getName().substring(PREFIX.length()));
                // Never write outside the folder (entries like ../../x)
                if(!out.getCanonicalPath().startsWith(base)) {
                    throw new IOException("Unsafe path in the zip: " + entry.getName());
                }
                final File dir = out.getParentFile();
                if(dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                    throw new IOException("Cannot create " + dir);
                }
                try(OutputStream os = new FileOutputStream(out)) {
                    zip.transferTo(os);
                }
                count++;
            }
        } catch(final IOException | RuntimeException e) {
            deleteTree(incoming);
            throw e instanceof IOException io ? io : new IOException(e);
        }
        if(count == 0) {
            deleteTree(incoming);
            throw new IOException("No saves in this file (was it made with Back up saves?)");
        }

        final File aside = new File(parent, "saves-before-restore-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date()));
        if(saves.exists() && !saves.renameTo(aside)) {
            deleteTree(incoming);
            throw new IOException("Cannot move the current saves aside");
        }
        if(!incoming.renameTo(saves)) {
            aside.renameTo(saves);
            throw new IOException("Cannot put the restored saves in place");
        }
        return count;
    }

    private static void deleteTree(final File file) {
        final File[] children = file.listFiles();
        if(children != null) {
            for(final File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }
}
