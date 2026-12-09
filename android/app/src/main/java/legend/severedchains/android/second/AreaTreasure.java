package legend.severedchains.android.second;

import android.util.Log;
import legend.core.memory.types.IntRef;
import legend.game.submap.RetailSubmap;
import legend.game.types.NewRootStruct;
import legend.game.unpacker.FileData;
import legend.game.unpacker.Loader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static legend.game.DrgnFiles.drgnBinIndex_800bc058;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;

/**
 * Chests and Stardust per area (a town or dungeon: every submap cut the game files under the same area name), for the
 * world map on the second screen. Scans the area's map scripts in the background with the same rules as the field map,
 * the first time an area is asked for; counts what is still left from the save's flags on each call.
 */
final class AreaTreasure {
    private static final String TAG = "SecondScreenMap";

    record Area(int[] chestFlags, int[] stardustFlags) { }

    private static final Map<Integer, Area> AREAS = new ConcurrentHashMap<>();
    private static final Map<Integer, Boolean> QUEUED = new ConcurrentHashMap<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "SecondScreenAreaScan");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    private static volatile NewRootStruct newRoot;
    private static int scannedDisc = -1;

    private AreaTreasure() { }

    /** {chests left, Stardust left} for an area, or null while it is still being scanned */
    static int[] remaining(final int area) {
        if(area <= 0) {
            return null;
        }
        final int disc = drgnBinIndex_800bc058;
        if(disc != scannedDisc) {
            // Maps are read from the current disc, like the game does: start over after a disc change
            scannedDisc = disc;
            AREAS.clear();
            QUEUED.clear();
        }

        final Area found = AREAS.get(area);
        if(found == null) {
            if(QUEUED.putIfAbsent(area, Boolean.TRUE) == null) {
                WORKER.execute(() -> scan(area, disc));
            }
            return null;
        }

        int chests = 0;
        for(final int flag : found.chestFlags) {
            if(!MapSampler.isChestOpened(flag)) {
                chests++;
            }
        }
        int stardust = 0;
        for(final int flag : found.stardustFlags) {
            if(!gameState_800babc8.scriptFlags2_bc.get(flag)) {
                stardust++;
            }
        }
        return new int[] {chests, stardust};
    }

    private static void scan(final int area, final int disc) {
        try {
            if(newRoot == null) {
                newRoot = new NewRootStruct(Loader.loadFileSync("SUBMAP/NEWROOT.RDT"));
            }

            final Map<Integer, Boolean> chests = new LinkedHashMap<>();
            final Map<Integer, MapSampler.Stardust> stardust = new LinkedHashMap<>();
            final IntRef drgnIndex = new IntRef();
            final IntRef fileIndex = new IntRef();
            int cuts = 0;
            for(int cut = 0; cut < RetailSubmap.cutCount(); cut++) {
                if(RetailSubmap.areaOfCut(cut) != area) {
                    continue;
                }
                newRoot.getDrgnFile(cut, drgnIndex, fileIndex);
                if(drgnIndex.get() < 1 || drgnIndex.get() > 4) {
                    continue;
                }
                final List<FileData> scripts;
                try {
                    scripts = Loader.loadDirectorySync("SECT/DRGN2" + disc + ".BIN/" + (fileIndex.get() + 2));
                } catch(final RuntimeException e) {
                    continue;
                }
                if(scripts == null || scripts.isEmpty()) {
                    continue;
                }
                cuts++;
                for(int i = 0; i < scripts.size(); i++) {
                    final FileData file = scripts.get(i);
                    if(file == null || file.size() < 8) {
                        continue;
                    }
                    final int[] words = MapSampler.words(file.getBytes());
                    // File 0 is the map controller, 1.. are the map objects (chests live in objects)
                    if(i > 0) {
                        final int[] chest = MapSampler.chestInfo(words);
                        if(chest != null) {
                            chests.put(chest[1], Boolean.TRUE);
                        }
                    }
                    MapSampler.readStardustTable(words, stardust);
                }
            }

            final int[] chestFlags = chests.keySet().stream().mapToInt(Integer::intValue).toArray();
            final List<Integer> starFlags = new ArrayList<>(stardust.keySet());
            final Area result = new Area(chestFlags, starFlags.stream().mapToInt(Integer::intValue).toArray());
            if(disc == scannedDisc) {
                AREAS.put(area, result);
            }
            Log.i(TAG, "Area " + area + ": " + cuts + " map(s), " + chestFlags.length + " chest(s), " + result.stardustFlags.length + " Stardust");
        } catch(final RuntimeException e) {
            Log.w(TAG, "Area scan failed for " + area, e);
            AREAS.put(area, new Area(new int[0], new int[0]));
        }
    }
}
