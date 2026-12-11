package legend.severedchains.android;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import legend.core.gpu.Rect4i;
import legend.game.submap.RetailSubmap;
import legend.game.submap.SubmapCutInfo;
import legend.game.submap.SubmapHdPictures;
import legend.game.types.NewRootStruct;
import legend.game.unpacker.FileData;
import legend.game.unpacker.Loader;

/**
 * HD field backgrounds on Android.
 *
 * <p>Pack: {@code <data root>/hd-backgrounds/<key>-bg.png} and {@code <key>-fg<N>.png}, a whole multiple of the original
 * size (4x from tools/upscale). The owner makes it on the PC from pictures this class exports from their own discs.
 *
 * <p>Export: create an empty file {@code <data root>/hd-backgrounds/EXPORT}; once the game has started, every map of
 * the added discs is written to {@code <data root>/hd-backgrounds-export/} (the trigger file is removed when done).
 */
public final class HdBackgrounds implements SubmapHdPictures {
    private static final String TAG = "HdBackgrounds";

    private final File pack;
    private final File export;
    private volatile boolean exportChecked;

    private static volatile HdBackgrounds instance;

    public static HdBackgrounds get() {
        return instance;
    }

    public HdBackgrounds(final File root) {
        this.pack = new File(root, "hd-backgrounds");
        this.export = new File(root, "hd-backgrounds-export");
        this.pack.mkdirs();
        instance = this;
    }

    // ---------------------------------------------------------------- loading

    @Override
    public Picture background(final String key, final int width, final int height) {
        return this.load(picture(this.pack, key + "-bg"), width, height);
    }

    @Override
    public Picture foreground(final String key, final int index, final int width, final int height) {
        return this.load(picture(this.pack, key + "-fg" + index), width, height);
    }

    /** The pack file for a name: the WebP (much smaller) if there is one, else the PNG */
    static File picture(final File pack, final String name) {
        final File webp = new File(pack, name + ".webp");
        return webp.isFile() ? webp : new File(pack, name + ".png");
    }

    /** A picture scaled by a whole number from {@code width} x {@code height}; a few pixels' crop is tolerated (map fixes) */
    static Picture load(final File file, final int width, final int height) {
        if(width <= 0 || height <= 0 || !file.isFile()) {
            return null;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inPremultiplied = false;
        final Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
        if(bitmap == null) {
            Log.w(TAG, "Cannot read " + file.getName());
            return null;
        }
        try {
            final int scale = bitmap.getWidth() / width;
            if(scale < 1 || bitmap.getHeight() / scale < height - 2 || bitmap.getWidth() / scale > width + 2) {
                Log.w(TAG, file.getName() + " is " + bitmap.getWidth() + "x" + bitmap.getHeight() + ", expected a multiple of " + width + "x" + height);
                return null;
            }
            final int w = width * scale;
            final int h = height * scale;
            final int[] argb = new int[w * h];
            bitmap.getPixels(argb, 0, w, 0, 0, Math.min(w, bitmap.getWidth()), Math.min(h, bitmap.getHeight()));
            // ARGB -> the game's RGBA ints; texels that are mostly transparent become fully clear (the game's shader
            // drops only all-zero texels), the rest fully opaque like the original
            for(int n = 0; n < argb.length; n++) {
                final int c = argb[n];
                if(c >>> 24 < 128) {
                    argb[n] = 0;
                } else {
                    final int r = c >> 16 & 0xff;
                    final int g = c >> 8 & 0xff;
                    final int b = c & 0xff;
                    final int rgba = 0xff000000 | b << 16 | g << 8 | r;
                    argb[n] = rgba == 0xff000000 ? 0xff000001 : rgba; // keep pure black opaque
                }
            }
            return new Picture(w, h, argb);
        } finally {
            bitmap.recycle();
        }
    }

    // ---------------------------------------------------------------- export

    /** Call from the game thread once the game runs; starts the export if the owner asked for one */
    public void maybeExport() {
        if(this.exportChecked) {
            return;
        }
        this.exportChecked = true;
        final File trigger = new File(this.pack, "EXPORT");
        if(!trigger.isFile()) {
            return;
        }
        final Thread thread = new Thread(() -> this.exportAll(trigger), "HdBackgroundExport");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void exportAll(final File trigger) {
        try {
            if(!this.export.isDirectory() && !this.export.mkdirs()) {
                Log.w(TAG, "Cannot make " + this.export);
                return;
            }
            final NewRootStruct root = new NewRootStruct(Loader.loadFileSync("SUBMAP/NEWROOT.RDT"));
            final Set<String> folders = new LinkedHashSet<>();
            for(int cut = 0; cut < RetailSubmap.cutCount(); cut++) {
                final SubmapCutInfo info = root.submapCutInfo_0000[cut];
                for(final int packed : new int[] {info.earlyGameFile_00, info.lateGameFile_02}) {
                    final int drgn = packed >>> 13;
                    if(drgn < 0 || drgn > 3) {
                        continue;
                    }
                    // Same arithmetic as NewRootStruct.getDrgnFile
                    folders.add("DRGN2" + (drgn + 1) + '/' + ((packed & 0x1fff) * 3 + 4));
                }
            }

            int maps = 0;
            int pictures = 0;
            int skipped = 0;
            for(final String folder : folders) {
                final String key = folder.replace('/', '-');
                final String[] parts = folder.split("/");
                final List<FileData> files;
                try {
                    files = Loader.loadDirectorySync("SECT/" + parts[0] + ".BIN/" + parts[1]);
                } catch(final RuntimeException e) {
                    skipped++; // disc not added
                    continue;
                }
                final RetailSubmap.EnvPictures env;
                try {
                    env = RetailSubmap.buildEnvPictures(files);
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Map " + key + " could not be read", e);
                    skipped++;
                    continue;
                }
                if(env == null) {
                    skipped++;
                    continue;
                }
                maps++;
                write(new File(this.export, key + "-bg.png"), env.background(), env.width(), env.height());
                pictures++;
                for(int i = 0; i < env.foregrounds().length; i++) {
                    final Rect4i place = env.foregroundPlaces()[i];
                    if(env.foregrounds()[i] != null && place != null) {
                        write(new File(this.export, key + "-fg" + i + ".png"), env.foregrounds()[i], place.w, place.h);
                        pictures++;
                    }
                }
                if(maps % 50 == 0) {
                    Log.i(TAG, "Export: " + maps + " maps so far");
                }
            }
            Log.i(TAG, "Export done: " + maps + " maps, " + pictures + " pictures, " + skipped + " folders skipped, in " + this.export);
            if(!trigger.delete()) {
                Log.w(TAG, "Could not remove " + trigger);
            }
        } catch(final IOException | RuntimeException e) {
            Log.w(TAG, "Export failed", e);
        }
    }

    /** RGBA ints (game) -> PNG with alpha */
    static void write(final File file, final int[] rgba, final int width, final int height) throws IOException {
        final int[] argb = new int[width * height];
        for(int n = 0; n < argb.length && n < rgba.length; n++) {
            final int c = rgba[n];
            argb[n] = c & 0xff00ff00 | (c & 0xff) << 16 | c >>> 16 & 0xff;
        }
        final Bitmap bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888);
        try(OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            bitmap.recycle();
        }
    }
}
