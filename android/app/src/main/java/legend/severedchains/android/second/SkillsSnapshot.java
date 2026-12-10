package legend.severedchains.android.second;

import android.util.Log;
import legend.game.additions.Addition;
import legend.game.characters.AdditionLevelUnlockCriterion;
import legend.game.characters.AdditionMasteryUnlockCriterion;
import legend.game.characters.AdditionUnlockCriterion;
import legend.game.characters.CharacterAdditionInfo;
import legend.game.characters.CharacterData2c;
import legend.game.characters.CharacterSpellInfo;
import legend.game.characters.SpellDragoonLevelUnlockCriterion;
import legend.game.characters.SpellUnlockCriterion;
import legend.game.i18n.I18n;
import legend.game.inventory.SpellStats0c;
import org.legendofdragoon.modloader.registries.RegistryId;
import legend.lodmod.LodMod;

import java.util.ArrayList;
import java.util.List;

import static legend.core.GameEngine.REGISTRIES;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;

/**
 * Additions and Dragoon spells of every character who can join the party (party first), for the second screen's Skills
 * page. Only what the game state holds; names of things not learned yet are left out. Game thread builds, UI thread draws.
 */
public final class SkillsSnapshot {
    /** One Addition. Not learned: name null, unlockLevel = character level that unlocks it (0 = after mastering the others, -1 unknown). */
    public record AdditionRow(String name, boolean learned, boolean selected, int level, int maxLevel, int presses, int uses, int usesNext, int unlockLevel) { }
    /** One Dragoon spell. Not learned: name null, unlockDragoonLevel = Dragoon level that unlocks it (-1 unknown). */
    public record SpellRow(String name, boolean learned, int mp, int unlockDragoonLevel) { }
    public record Character(String name, boolean inParty, int level, boolean hasDragoon, int dragoonLevel, int dxp, int dxpNext,
                            int sp, int maxSp, List<AdditionRow> additions, List<SpellRow> spells) { }

    public static final SkillsSnapshot EMPTY = new SkillsSnapshot(List.of());

    public final List<Character> characters;

    private SkillsSnapshot(final List<Character> characters) {
        this.characters = characters;
    }

    static SkillsSnapshot sample() {
        if(gameState_800babc8 == null) {
            return EMPTY;
        }
        final List<Integer> order = new ArrayList<>();
        for(int slot = 0; slot < gameState_800babc8.charIds_88.size(); slot++) {
            final int id = gameState_800babc8.charIds_88.getInt(slot);
            if(id >= 0 && id < gameState_800babc8.charData_32c.size() && !order.contains(id)) {
                order.add(id);
            }
        }
        final int partyCount = order.size();
        for(int id = 0; id < gameState_800babc8.charData_32c.size(); id++) {
            final CharacterData2c c = gameState_800babc8.charData_32c.get(id);
            if(!order.contains(id) && (c.partyFlags_04 & (CharacterData2c.IN_PARTY | CharacterData2c.CAN_BE_IN_PARTY)) != 0) {
                order.add(id);
            }
        }

        final List<Character> out = new ArrayList<>();
        for(int i = 0; i < order.size(); i++) {
            final CharacterData2c c = gameState_800babc8.charData_32c.get(order.get(i));
            try {
                out.add(character(c, i < partyCount));
            } catch(final RuntimeException e) {
                Log.w("SecondScreen", "Skills of a character unavailable", e);
            }
        }
        return new SkillsSnapshot(List.copyOf(out));
    }

    private static Character character(final CharacterData2c c, final boolean inParty) {
        final List<AdditionRow> additions = new ArrayList<>();
        final List<RegistryId> learned = c.getUnlockedAdditions();
        for(final RegistryId id : learned) {
            additions.add(addition(c, id, true));
        }
        for(final RegistryId id : c.getAllAdditions()) {
            if(!learned.contains(id)) {
                final AdditionRow row = addition(c, id, false);
                if(row != null) {
                    additions.add(row);
                }
            }
        }
        additions.removeIf(java.util.Objects::isNull);
        // Not learned yet: soonest first, "after mastering the others" last
        additions.sort((a, b) -> a.learned() != b.learned() ? (a.learned() ? -1 : 1) : a.learned() ? 0 : Integer.compare(rank(a.unlockLevel()), rank(b.unlockLevel())));

        final List<SpellRow> spells = new ArrayList<>();
        if(c.hasDragoon()) {
            final List<RegistryId> known = c.getUnlockedSpells();
            for(final RegistryId id : known) {
                final SpellStats0c spell = REGISTRIES.spells.getEntry(id).get();
                spells.add(new SpellRow(I18n.translate(spell), true, spell.mp_06, -1));
            }
            final List<SpellRow> later = new ArrayList<>();
            for(final RegistryId id : c.getAllSpells()) {
                if(known.contains(id)) {
                    continue;
                }
                final CharacterSpellInfo info = c.getSpellInfo(id);
                int dlevel = -1;
                if(info != null) {
                    for(final SpellUnlockCriterion criterion : info.getUnlockCriteria()) {
                        if(criterion instanceof final SpellDragoonLevelUnlockCriterion d) {
                            dlevel = d.dragoonLevel();
                        }
                    }
                }
                later.add(new SpellRow(null, false, 0, dlevel));
            }
            later.sort((a, b) -> Integer.compare(rank(a.unlockDragoonLevel()), rank(b.unlockDragoonLevel())));
            spells.addAll(later);
        }

        int dxpNext;
        try {
            dxpNext = c.hasDragoon() ? c.getDxpToNextLevel() : 0;
        } catch(final RuntimeException e) {
            dxpNext = 0;
        }
        return new Character(I18n.translate(c.template), inParty, c.level_12, c.hasDragoon(), c.dlevel_13, c.dlevelXp_0e, dxpNext,
            c.stats.getStat(LodMod.SP_STAT.get()).getCurrent(), c.stats.getStat(LodMod.SP_STAT.get()).getMax(),
            List.copyOf(additions), List.copyOf(spells));
    }

    /** Unknown (-1) after everything with a level, 0 (mastery) after that */
    private static int rank(final int level) {
        return level > 0 ? level : level == 0 ? 10_000 : 20_000;
    }

    private static AdditionRow addition(final CharacterData2c c, final RegistryId id, final boolean learned) {
        final Addition a = REGISTRIES.additions.getEntry(id).get();
        final CharacterAdditionInfo info = c.getAdditionInfo(id);
        if(info == null) {
            return null;
        }
        if(!learned) {
            int unlock = -1;
            for(final AdditionUnlockCriterion criterion : info.getUnlockCriteria()) {
                if(criterion instanceof final AdditionLevelUnlockCriterion l) {
                    unlock = Math.max(unlock, l.level());
                } else if(criterion instanceof AdditionMasteryUnlockCriterion && unlock < 0) {
                    unlock = 0;
                }
            }
            return new AdditionRow(null, false, false, 0, 0, 0, 0, 0, unlock);
        }
        final int maxLevel = a.getMaxLevel(c, info);
        return new AdditionRow(a.getName(), true, id.equals(c.selectedAddition_19), info.level, maxLevel, a.getHitCount(c, info), info.xp,
            info.level < maxLevel ? a.getXpToNextLevel(c, info) : 0, -1);
    }
}
