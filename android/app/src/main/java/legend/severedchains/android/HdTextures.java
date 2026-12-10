package legend.severedchains.android;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import legend.core.gpu.Bpp;
import legend.core.gpu.HdVram;
import legend.core.gpu.Rect4i;
import legend.game.modding.coremod.CoreMod;
import legend.game.submap.SubmapHdPictures;
import legend.game.tim.Tim;
import legend.game.unpacker.FileData;
import legend.game.unpacker.Loader;

import static legend.core.GameEngine.CONFIG;

/**
 * HD battle arena and world map textures on Android (see {@link HdVram}).
 *
 * <p>Pack: {@code <data root>/hd-textures/<image>-<palette>-<bits>.png}, a whole multiple of the original size (4x from
 * tools/upscale). Export: an empty file {@code <data root>/hd-textures/EXPORT}; once the game has started, every arena
 * and world map texture of the discs is written to {@code <data root>/hd-textures-export/}, one picture per palette.
 */
public final class HdTextures implements HdVram.Pictures {
    private static final String TAG = "HdTextures";
    /** DRGN0 folders: battle arenas 2497 + stage (file 2), world map 5695 and 5697 + continent (every file) */
    private static final int STAGE_FIRST = 2497;
    /** The game's own arena table: only arena folders are read */
    private static final int STAGE_COUNT = legend.game.combat.SBtld._8011517c.length;
    private static final int WORLD_SHARED = 5695;
    private static final int WORLD_FIRST = 5697;
    private static final int WORLD_COUNT = 8;

    private final File pack;
    private final File export;
    private volatile boolean exportChecked;

    private static volatile HdTextures instance;

    public static HdTextures get() {
        return instance;
    }

    public HdTextures(final File root) {
        this.pack = new File(root, "hd-textures");
        this.export = new File(root, "hd-textures-export");
        this.pack.mkdirs();
        instance = this;
    }

    @Override
    public boolean enabled() {
        try {
            return Boolean.TRUE.equals(CONFIG.getConfig(CoreMod.HD_BACKGROUNDS_CONFIG.get()));
        } catch(final RuntimeException e) {
            return true;
        }
    }

    @Override
    public HdVram.Picture find(final String key, final int width, final int height) {
        final File file = new File(this.pack, key + ".png");
        if(!file.isFile()) {
            return null;
        }
        final SubmapHdPictures.Picture picture = HdBackgrounds.load(file, width, height);
        return picture != null ? new HdVram.Picture(picture.width(), picture.height(), picture.rgba()) : null;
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
        final Thread thread = new Thread(() -> this.exportAll(trigger), "HdTextureExport");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void exportAll(final File trigger) {
        if(!this.export.isDirectory() && !this.export.mkdirs()) {
            Log.w(TAG, "Cannot make " + this.export);
            return;
        }
        int tims = 0;
        int pictures = 0;
        int skies = 0;
        for(int stage = 0; stage < STAGE_COUNT; stage++) {
            final List<FileData> files = folder(STAGE_FIRST + stage);
            if(files != null && files.size() > 1 && this.exportSky(files.get(1))) {
                skies++;
            }
            if(files != null && files.size() > 2) {
                final int n = this.exportTim(files.get(2));
                if(n > 0) {
                    tims++;
                    pictures += n;
                }
            }
        }
        Log.i(TAG, "Export: arenas done, " + tims + " textures, " + skies + " skies");
        final List<Integer> world = new ArrayList<>();
        world.add(WORLD_SHARED);
        for(int i = 0; i < WORLD_COUNT; i++) {
            world.add(WORLD_FIRST + i);
        }
        for(final int index : world) {
            final List<FileData> files = folder(index);
            if(files == null) {
                continue;
            }
            for(final FileData file : files) {
                final int n = this.exportTim(file);
                if(n > 0) {
                    tims++;
                    pictures += n;
                }
            }
        }
        // Menu artwork and item icons (DRGN0/6665; the character portraits in it are skipped, see SItem.MENU_HD_SLICES)
        try {
            final FileData menu = Loader.loadFileSync("SECT/DRGN0.BIN/6665");
            int menuPictures = 0;
            for(final int offset : legend.game.SItem.MENU_HD_SLICES) {
                if(offset < menu.size()) {
                    menuPictures += this.exportTim(menu.slice(offset));
                }
            }
            pictures += menuPictures;
            Log.i(TAG, "Export: menus done, " + menuPictures + " pictures");
        } catch(final RuntimeException e) {
            Log.w(TAG, "Menu textures could not be exported", e);
        }
        Log.i(TAG, "Export done: " + tims + " textures, " + pictures + " pictures, in " + this.export);
        if(!trigger.delete()) {
            Log.w(TAG, "Could not remove " + trigger);
        }
    }

    private static List<FileData> folder(final int index) {
        try {
            return Loader.loadDirectorySync("SECT/DRGN0.BIN/" + index);
        } catch(final RuntimeException e) {
            return null;
        }
    }

    /** The sky behind an arena (file 1, MCQ) as one picture, {@code <hash>-sky.png}; false if there is none */
    private boolean exportSky(final FileData file) {
        try {
            if(file == null || !file.hasVirtualSize() || file.size() < 0x2c) {
                return false;
            }
            final int magic = file.readInt(0);
            if(magic != (int)legend.game.types.McqHeader.MAGIC_1 && magic != (int)legend.game.types.McqHeader.MAGIC_2) {
                return false;
            }
            final legend.game.types.McqHeader mcq = new legend.game.types.McqHeader(file);
            final File out = new File(this.export, HdVram.skyKey(mcq) + ".png");
            if(out.isFile()) {
                return true;
            }
            final int[] rgba = HdVram.decodeSky(mcq);
            if(rgba == null) {
                Log.w(TAG, "Sky does not fit: " + mcq.screenWidth_14 + "x" + mcq.screenHeight_16 + " in " + mcq.vramWidth_08 + "x" + mcq.vramHeight_0a);
                return false;
            }
            HdBackgrounds.write(out, rgba, mcq.screenWidth_14, mcq.screenHeight_16);
            return true;
        } catch(final IOException | RuntimeException e) {
            Log.w(TAG, "Sky could not be exported", e);
            return false;
        }
    }

    /** One PNG per palette of a TIM, named like the game looks them up; 0 if the file is not a usable TIM */
    private int exportTim(final FileData file) {
        try {
            if(file == null || file.size() < 20 || file.readInt(0) != 0x10) {
                return 0;
            }
            final Tim tim = new Tim(file);
            final Bpp bpp = tim.getBpp();
            if(bpp == Bpp.BITS_24 || (bpp != Bpp.BITS_15 && !tim.hasClut())) {
                return 0;
            }
            final Rect4i rect = tim.getImageRect();
            if(rect.w <= 0 || rect.h <= 0 || rect.x + rect.w > 1024 || rect.y + rect.h > 512) {
                return 0;
            }
            final int[] image = HdVram.words(tim.getImageData(), rect.w * rect.h);
            final long imageHash = HdVram.hash(image);
            final int width = rect.w * bpp.widthDivisor;
            final List<HdVram.Palette> palettes = bpp == Bpp.BITS_15 ? List.of(new HdVram.Palette(-1, -1, new int[0])) :
                HdVram.palettes(bpp, tim.getClutRect(), HdVram.words(tim.getClutData(), tim.getClutRect().w * tim.getClutRect().h));
            int written = 0;
            for(final HdVram.Palette palette : palettes) {
                final String key = HdVram.key(imageHash, bpp == Bpp.BITS_15 ? 0 : HdVram.hash(palette.colours()), bpp);
                final File out = new File(this.export, key + ".png");
                if(out.isFile()) {
                    continue;
                }
                final int[] rgba = HdVram.decode(bpp, rect.w, rect.h, image, palette.colours());
                // A palette that leaves the whole picture clear is unused
                boolean visible = false;
                for(final int c : rgba) {
                    if(c != 0) {
                        visible = true;
                        break;
                    }
                }
                if(!visible) {
                    continue;
                }
                HdBackgrounds.write(out, rgba, width, rect.h);
                written++;
            }
            return written;
        } catch(final IOException | RuntimeException e) {
            Log.w(TAG, "Texture could not be exported", e);
            return 0;
        }
    }
}
