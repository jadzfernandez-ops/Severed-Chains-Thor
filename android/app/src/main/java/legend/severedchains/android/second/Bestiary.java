package legend.severedchains.android.second;

import android.util.Log;
import legend.game.characters.Element;
import legend.game.combat.bent.MonsterBattleEntity;
import legend.game.combat.types.CombatantStruct1a8;
import legend.game.i18n.I18n;
import legend.lodmod.LodMod;
import org.legendofdragoon.modloader.registries.RegistryId;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static legend.core.GameEngine.REGISTRIES;

/**
 * Every enemy met in battle, with what the battle panel shows about it, kept in a small file so it lasts between
 * sessions (all campaigns share it). Filled on the GL (game) thread, read on the UI thread.
 */
final class Bestiary {
    private static final String TAG = "SecondScreen";
    private static final String FILE = "bestiary.tsv";
    private static final int VERSION = 1;

    /** One enemy. Drop chances are the game's own; the page applies the Enemy Drop Rate option when it draws them. */
    record Entry(int id, String name, int hp, int attack, int defence, int magicAttack, int magicDefence, int speed,
                 String element, int elementColour, String weakness, int xp, int gold, List<Drop> drops, int met) {
        Entry withMet(final int count) {
            return new Entry(this.id, this.name, this.hp, this.attack, this.defence, this.magicAttack, this.magicDefence, this.speed,
                this.element, this.elementColour, this.weakness, this.xp, this.gold, this.drops, count);
        }
    }

    record Drop(String item, int chance) { }

    private final File file;
    private final Map<Integer, Entry> entries = new LinkedHashMap<>();
    /** Enemies already counted in the battle that is running */
    private final Set<Integer> thisBattle = new HashSet<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "SecondScreenBestiary");
        thread.setDaemon(true);
        return thread;
    });
    private boolean loaded;
    private boolean dirty;
    private volatile List<Entry> snapshot = List.of();

    Bestiary(final File dir) {
        this.file = new File(dir, FILE);
    }

    /** UI thread: the entries in the order they were first met */
    List<Entry> entries() {
        return this.snapshot;
    }

    /** GL thread: records the enemies of the running battle (each counted once per battle) */
    void see(final List<MonsterBattleEntity> monsters) {
        this.load();
        for(final MonsterBattleEntity m : monsters) {
            final Entry seen;
            try {
                seen = describe(m);
            } catch(final RuntimeException e) {
                Log.w(TAG, "Bestiary entry unavailable", e);
                continue;
            }
            final boolean first = this.thisBattle.add(seen.id);
            final Entry old = this.entries.get(seen.id);
            final int met = (old != null ? old.met : 0) + (first ? 1 : 0);
            final Entry next = seen.withMet(met);
            if(old == null || first || !next.equals(old)) {
                this.entries.put(seen.id, next);
                this.dirty = true;
            }
        }
        if(this.dirty) {
            this.snapshot = List.copyOf(this.entries.values());
        }
    }

    /** GL thread: the battle ended; writes the file if anything changed */
    void battleEnded() {
        this.thisBattle.clear();
        if(!this.dirty) {
            return;
        }
        this.dirty = false;
        final List<Entry> copy = List.copyOf(this.entries.values());
        this.writer.execute(() -> this.save(copy));
    }

    private static Entry describe(final MonsterBattleEntity m) {
        String element = null;
        int colour = 0;
        String weakness = null;
        final Element e = m.getElement();
        if(e != null && e != LodMod.NO_ELEMENT.get()) {
            element = BattleSnapshot.elementName(e);
            colour = 0xff000000 | Math.round(e.colour.x * 255) << 16 | Math.round(e.colour.y * 255) << 8 | Math.round(e.colour.z * 255);
            for(final RegistryId id : REGISTRIES.elements) {
                final Element other = REGISTRIES.elements.getEntry(id).get();
                if(other.isStrongAgainst(e)) {
                    weakness = weakness == null ? BattleSnapshot.elementName(other) : weakness + ", " + BattleSnapshot.elementName(other);
                }
            }
        }

        final List<Drop> drops = new ArrayList<>();
        int xp = 0;
        int gold = 0;
        if(m.combatant_144 != null) {
            xp = m.combatant_144.xp_194;
            gold = m.combatant_144.gold_196;
            for(final CombatantStruct1a8.ItemDrop drop : m.combatant_144.drops) {
                if(drop.item() != null && drop.chance() > 0) {
                    drops.add(new Drop(I18n.translate(drop.item().getNameTranslationKey()), drop.chance()));
                }
            }
        }

        String name;
        try {
            name = m.getName();
        } catch(final RuntimeException ex) {
            name = null;
        }
        return new Entry(m.charId_272, name != null && !name.isEmpty() ? name : "Enemy #" + m.charId_272,
            m.stats.getStat(LodMod.HP_STAT.get()).getMax(),
            m.stats.getStat(LodMod.ATTACK_STAT.get()).getRaw(),
            m.stats.getStat(LodMod.DEFENSE_STAT.get()).getRaw(),
            m.stats.getStat(LodMod.MAGIC_ATTACK_STAT.get()).getRaw(),
            m.stats.getStat(LodMod.MAGIC_DEFENSE_STAT.get()).getRaw(),
            m.stats.getStat(LodMod.SPEED_STAT.get()).getRaw(),
            element, colour, weakness, xp, gold, List.copyOf(drops), 0);
    }

    // ---------------------------------------------------------------- file: one tab-separated line per enemy

    private static String clean(final String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\u001f', ' ').replace('\u001e', ' ');
    }

    private void load() {
        if(this.loaded) {
            return;
        }
        this.loaded = true;
        if(!this.file.isFile()) {
            return;
        }
        try(BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(this.file), StandardCharsets.UTF_8))) {
            final String header = in.readLine();
            if(header == null || !header.equals("bestiary\t" + VERSION)) {
                Log.w(TAG, "Bestiary file has an unknown format; starting a new one");
                return;
            }
            String line;
            while((line = in.readLine()) != null) {
                final String[] f = line.split("\t", -1);
                if(f.length < 15) {
                    continue;
                }
                try {
                    final List<Drop> drops = new ArrayList<>();
                    if(!f[13].isEmpty()) {
                        for(final String d : f[13].split("\u001e")) {
                            final String[] parts = d.split("\u001f");
                            if(parts.length == 2) {
                                drops.add(new Drop(parts[0], Integer.parseInt(parts[1])));
                            }
                        }
                    }
                    final Entry e = new Entry(Integer.parseInt(f[0]), f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]),
                        Integer.parseInt(f[5]), Integer.parseInt(f[6]), Integer.parseInt(f[7]), f[8].isEmpty() ? null : f[8], (int)Long.parseLong(f[9], 16),
                        f[10].isEmpty() ? null : f[10], Integer.parseInt(f[11]), Integer.parseInt(f[12]), List.copyOf(drops), Integer.parseInt(f[14]));
                    this.entries.put(e.id, e);
                } catch(final RuntimeException ex) {
                    Log.w(TAG, "Skipped a bestiary line", ex);
                }
            }
            this.snapshot = List.copyOf(this.entries.values());
            Log.i(TAG, "Bestiary: " + this.entries.size() + " enemies");
        } catch(final IOException e) {
            Log.w(TAG, "Bestiary could not be read", e);
        }
    }

    private void save(final List<Entry> list) {
        final File temp = new File(this.file.getPath() + ".new");
        try(Writer out = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            out.write("bestiary\t" + VERSION + "\n");
            for(final Entry e : list) {
                final StringBuilder drops = new StringBuilder();
                for(final Drop d : e.drops) {
                    if(drops.length() > 0) {
                        drops.append('\u001e');
                    }
                    drops.append(clean(d.item)).append('\u001f').append(d.chance);
                }
                out.write(e.id + "\t" + clean(e.name) + "\t" + e.hp + "\t" + e.attack + "\t" + e.defence + "\t" + e.magicAttack + "\t" +
                    e.magicDefence + "\t" + e.speed + "\t" + clean(e.element) + "\t" + Integer.toHexString(e.elementColour) + "\t" +
                    clean(e.weakness) + "\t" + e.xp + "\t" + e.gold + "\t" + drops + "\t" + e.met + "\n");
            }
        } catch(final IOException e) {
            Log.w(TAG, "Bestiary could not be saved", e);
            return;
        }
        if(!temp.renameTo(this.file)) {
            // Some file systems won't rename over an existing file
            if(!this.file.delete() || !temp.renameTo(this.file)) {
                Log.w(TAG, "Bestiary could not be saved (rename failed)");
            }
        }
    }
}
