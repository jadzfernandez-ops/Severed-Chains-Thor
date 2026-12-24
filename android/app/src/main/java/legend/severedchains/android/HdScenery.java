package legend.severedchains.android;

import android.util.Log;

import java.nio.file.Files;
import java.util.List;
import java.util.function.Supplier;

/**
 * Repainted HD scenery from Limitless Dragoon (qmqz, AGPL-3.0): field backgrounds per map and the title background, read
 * straight from the pack's zips in {@code <data root>/Dragoon4K} (Disc1-4K, Discs2-4-4K, Packs). Maps the pack doesn't have
 * keep our own upscaled backgrounds (HdBackgrounds), and the HD Scenery option turns both off.
 */
public final class HdScenery {
    private static final String TAG = "HdScenery";

    /** Hand-made city packs first: whoever supplies a map's background first wins */
    private static final List<Supplier<Object>> READERS = List.of(
        seraphim.title.TitleBackground::new,
        seraphim.seles.SelesVillage::new,
        seraphim.seles.SelesOverlook::new,
        seraphim.seles.SelesParents::new,
        seraphim.fletz.FletzEntrance::new,
        seraphim.fletz.FletzCanalBridge::new,
        seraphim.fletz.FletzCrystalShop::new,
        seraphim.fletz.FletzCity::new,
        seraphim.donau.DonauCity::new,
        seraphim.disc1.Disc1Scenery::new,
        seraphim.later.LaterScenery::new,
        // Repainted townspeople and field Dart (HD Townspeople option). They turn character polygons to 24-bit textures:
        // TmdObjTable1c keeps the texture size for lazy rebuilds of shared models (crash in towns on 2026-12-24)
        seraphim.seles.character.SelesDart::new,
        seraphim.seles.residents.Residents::new,
        seraphim.fletz.residents.Residents::new,
        seraphim.donau.residents.Residents::new,
        seraphim.disc1.npcs.Disc1Npcs::new,
        seraphim.later.npcs.LaterNpcs::new
    );

    /** The event manager holds listeners weakly: the readers must be kept here or a garbage collection silently drops them */
    private static final java.util.List<Object> LIVE = new java.util.ArrayList<>();
    private static boolean hdMenusStarted;
    private static Object hdMenus;

    private HdScenery() { }

    private static boolean hdMenusWanted() {
        try {
            return !Boolean.FALSE.equals(legend.core.GameEngine.CONFIG.getConfig(legend.game.modding.coremod.CoreMod.HD_MENUS_CONFIG.get()));
        } catch(final RuntimeException e) {
            return true;
        }
    }

    /** Called on every mod boot (the event listeners are cleared each time) */
    public static void boot() {
        LIVE.clear();
        if(hdMenus != null) {
            LIVE.add(hdMenus);
        }
        if(!Files.isDirectory(seraphim.pixel.Art.ROOT)) {
            Log.i(TAG, "No repainted scenery (" + seraphim.pixel.Art.ROOT + " missing)");
            return;
        }

        final long start = System.nanoTime();
        int started = 0;
        for(final Supplier<Object> reader : READERS) {
            try {
                LIVE.add(reader.get());
                started++;
            } catch(final RuntimeException | LinkageError e) {
                Log.w(TAG, "A scenery reader failed to start", e);
            }
        }
        Log.i(TAG, "Repainted scenery: " + started + " of " + READERS.size() + " readers in " + (System.nanoTime() - start) / 1_000_000 + " ms");

        // Reflective town water and smoother overlay water (Limitless Dragoon's WaterFX, data from its jar)
        if(seraphim.water.WaterFX.available()) {
            try {
                LIVE.add(new seraphim.water.WaterFX());
                Log.i(TAG, "HD water on");
            } catch(final RuntimeException | LinkageError e) {
                Log.w(TAG, "HD water failed to start", e);
            }
        } else {
            Log.i(TAG, "No HD water (" + seraphim.water.WaterFX.jar() + " missing)");
        }

        // Menus: parchment, frames, item icons, portraits and lettering (Limitless Dragoon's HDMenus, data from its jar).
        // Started once: it replaces the default font and menu sprites for the whole run.
        if(!hdMenusStarted && seraphim.hdmenus.HDMenus.available() && hdMenusWanted()) {
            hdMenusStarted = true;
            try {
                hdMenus = new seraphim.hdmenus.HDMenus();
                LIVE.add(hdMenus);
                Log.i(TAG, "HD menus on");
            } catch(final RuntimeException | LinkageError e) {
                Log.w(TAG, "HD menus failed to start", e);
            }
        } else if(hdMenus != null) {
            legend.core.GameEngine.EVENTS.register(hdMenus); // listeners are cleared on every mod boot
        }

        // World-map sea, clouds, snow and smoke (Limitless Dragoon's WorldFX, data from its jar)
        if(seraphim.world.WorldFX.available()) {
            try {
                LIVE.add(new seraphim.world.WorldFX());
                Log.i(TAG, "HD world map water on");
            } catch(final RuntimeException | LinkageError e) {
                Log.w(TAG, "HD world map water failed to start", e);
            }
        }
    }
}
