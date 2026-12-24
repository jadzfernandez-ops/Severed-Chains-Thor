package legend.severedchains.android.second;

import android.util.Log;
import legend.game.submap.RetailSubmap;
import legend.game.submap.SubmapCutInfo;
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

import static legend.game.SItem.submapNames_8011c108;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;

/**
 * Chests and Stardust per area (a town or dungeon: every submap cut the game files under the same area name), for the
 * world map on the second screen. Scans the area's map scripts in the background with the same rules as the field map,
 * the first time an area is asked for; counts what is still left from the save's flags on each call.
 */
final class AreaTreasure {
    private static final String TAG = "SecondScreenMap";

    /** Chest flags with what each chest holds, Stardust flags, and the disc (1-4) the area's first map comes from */
    record Area(int[] chestFlags, int[] chestItems, int[] stardustFlags, int disc) { }

    /** One line of the collection checklist, with the names of the chests still closed */
    record Row(int disc, String name, int chestsOpened, int chests, int stardustFound, int stardust, List<String> closedChests) {
        /** Same disc and name: the key that keeps a row opened when the list is rebuilt */
        String key() {
            return this.disc + "\u0000" + this.name;
        }
    }

    private static final Map<Integer, Area> AREAS = new ConcurrentHashMap<>();
    private static final Map<Integer, Boolean> QUEUED = new ConcurrentHashMap<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "SecondScreenAreaScan");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    private static volatile NewRootStruct newRoot;

    private AreaTreasure() { }

    /** {chests left, Stardust left} for an area, or null while it is still being scanned */
    static int[] remaining(final int area) {
        if(area <= 0) {
            return null;
        }
        final Area found = request(area);
        if(found == null) {
            return null;
        }
        return new int[] {found.chestFlags.length - openedChests(found), found.stardustFlags.length - foundStardust(found)};
    }

    /** Every area with something to collect, ordered by disc and name; areas still being scanned are left out */
    static List<Row> checklist(final int[] progress) {
        final int count = Math.min(RetailSubmap.areaCount(), submapNames_8011c108.length);
        final Map<String, int[]> rows = new LinkedHashMap<>();
        final Map<String, List<String>> closed = new LinkedHashMap<>();
        int done = 0;
        int total = 0;
        for(int area = 1; area < count; area++) {
            if(submapNames_8011c108[area] == null || submapNames_8011c108[area].isEmpty()) {
                continue;
            }
            total++;
            final Area found = request(area);
            if(found == null) {
                continue;
            }
            done++;
            if(found.chestFlags.length == 0 && found.stardustFlags.length == 0) {
                continue;
            }
            // Some names are used by several areas (two "Forest"s): one line per disc and name
            final String key = found.disc + "\u0000" + submapNames_8011c108[area];
            final int[] row = rows.computeIfAbsent(key, k -> new int[5]);
            final List<String> names = closed.computeIfAbsent(key, k -> new ArrayList<>());
            for(int c = 0; c < found.chestFlags.length; c++) {
                if(!MapSampler.isChestOpened(found.chestFlags[c])) {
                    names.add(MapSampler.contentsName(found.chestItems[c]));
                }
            }
            row[0] = found.disc;
            row[1] += openedChests(found);
            row[2] += found.chestFlags.length;
            row[3] += foundStardust(found);
            row[4] += found.stardustFlags.length;
        }
        progress[0] = done;
        progress[1] = total;
        final List<Row> out = new ArrayList<>();
        for(final Map.Entry<String, int[]> e : rows.entrySet()) {
            final int[] r = e.getValue();
            out.add(new Row(r[0], e.getKey().substring(e.getKey().indexOf('\u0000') + 1), r[1], r[2], r[3], r[4], List.copyOf(closed.get(e.getKey()))));
        }
        out.sort((a, b) -> a.disc != b.disc ? Integer.compare(a.disc, b.disc) : 0);
        return out;
    }

    private static int openedChests(final Area area) {
        int opened = 0;
        for(final int flag : area.chestFlags) {
            if(MapSampler.isChestOpened(flag)) {
                opened++;
            }
        }
        return opened;
    }

    private static int foundStardust(final Area area) {
        int found = 0;
        if(gameState_800babc8 == null || gameState_800babc8.scriptFlags2_bc == null) {
            return 0; // no save loaded yet (title screen)
        }
        for(final int flag : area.stardustFlags) {
            if(gameState_800babc8.scriptFlags2_bc.get(flag)) {
                found++;
            }
        }
        return found;
    }

    private static Area request(final int area) {
        final Area found = AREAS.get(area);
        if(found == null && QUEUED.putIfAbsent(area, Boolean.TRUE) == null) {
            WORKER.execute(() -> scan(area));
        }
        return found;
    }

    /**
     * Reads every map of the area, early and late version (some maps change from a later chapter, like Fletz's docks),
     * each from the disc NEWROOT names. Flags are global, so the same chest seen twice counts once.
     */
    private static void scan(final int area) {
        try {
            if(newRoot == null) {
                newRoot = new NewRootStruct(Loader.loadFileSync("SUBMAP/NEWROOT.RDT"));
            }

            final Map<Integer, Integer> chests = new LinkedHashMap<>(); // flag -> contents
            final Map<Integer, MapSampler.Stardust> stardust = new LinkedHashMap<>();
            int maps = 0;
            int disc = 0;
            for(int cut = 0; cut < RetailSubmap.cutCount(); cut++) {
                if(RetailSubmap.areaOfCut(cut) != area) {
                    continue;
                }
                final SubmapCutInfo info = newRoot.submapCutInfo_0000[cut];
                final int[] files = info.lateGameFile_02 == info.earlyGameFile_00 ? new int[] {info.earlyGameFile_00} : new int[] {info.earlyGameFile_00, info.lateGameFile_02};
                for(final int packed : files) {
                    // Same arithmetic as NewRootStruct.getDrgnFile
                    final int drgn = packed >>> 13;
                    if(drgn < 0 || drgn > 3) {
                        continue;
                    }
                    final int file = (packed & 0x1fff) * 3 + 4;
                    final List<FileData> scripts;
                    try {
                        scripts = Loader.loadDirectorySync("SECT/DRGN2" + (drgn + 1) + ".BIN/" + (file + 2));
                    } catch(final RuntimeException e) {
                        continue; // that disc wasn't added
                    }
                    if(scripts == null || scripts.isEmpty()) {
                        continue;
                    }
                    maps++;
                    if(disc == 0 || packed == info.earlyGameFile_00 && drgn + 1 < disc) {
                        disc = drgn + 1;
                    }
                    for(int i = 0; i < scripts.size(); i++) {
                        final FileData data = scripts.get(i);
                        if(data == null || data.size() < 8) {
                            continue;
                        }
                        final int[] words = MapSampler.words(data.getBytes());
                        // File 0 is the map controller, 1.. are the map objects (chests live in objects)
                        if(i > 0) {
                            final int[] chest = MapSampler.chestInfo(words);
                            if(chest != null) {
                                chests.putIfAbsent(chest[1], chest[0]);
                            }
                        }
                        MapSampler.readStardustTable(words, stardust);
                    }
                }
            }

            final int[] chestFlags = chests.keySet().stream().mapToInt(Integer::intValue).toArray();
            final int[] chestItems = chests.values().stream().mapToInt(Integer::intValue).toArray();
            final List<Integer> starFlags = new ArrayList<>(stardust.keySet());
            final Area result = new Area(chestFlags, chestItems, starFlags.stream().mapToInt(Integer::intValue).toArray(), Math.max(1, disc));
            AREAS.put(area, result);
            Log.i(TAG, "Area " + area + ": " + maps + " map(s), " + chestFlags.length + " chest(s), " + result.stardustFlags.length + " Stardust, disc " + result.disc);
        } catch(final RuntimeException e) {
            Log.w(TAG, "Area scan failed for " + area, e);
            AREAS.put(area, new Area(new int[0], new int[0], new int[0], 1));
        }
    }
}
