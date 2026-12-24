package legend.severedchains.android.second;

import android.util.Log;
import legend.game.additions.Addition;
import legend.game.characters.CharacterAdditionInfo;
import legend.game.characters.CharacterData2c;
import legend.game.i18n.I18n;
import legend.lodmod.LodMod;

import java.util.ArrayList;
import java.util.List;

import static legend.core.GameEngine.REGISTRIES;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;

/** The party outside battle, for the second screen's Party page. Built on the game thread, drawn on the UI thread. */
public final class PartySnapshot {
    public record Member(int charId, String name, int level, int xp, int xpNext, int dragoonLevel, boolean hasDragoon,
                         int hp, int maxHp, int mp, int maxMp, int sp, int maxSp,
                         String addition, int additionLevel, int additionPresses, int additionUses, int additionUsesNext) { }

    public static final PartySnapshot EMPTY = new PartySnapshot(List.of(), 0, 0);

    public final List<Member> members;
    public final int gold;
    public final int stardust;

    private PartySnapshot(final List<Member> members, final int gold, final int stardust) {
        this.members = members;
        this.gold = gold;
        this.stardust = stardust;
    }

    static PartySnapshot sample() {
        if(gameState_800babc8 == null) {
            return EMPTY;
        }
        final List<Member> members = new ArrayList<>();
        for(int slot = 0; slot < gameState_800babc8.charIds_88.size(); slot++) {
            final int id = gameState_800babc8.charIds_88.getInt(slot);
            if(id < 0 || id >= gameState_800babc8.charData_32c.size()) {
                continue;
            }
            final CharacterData2c c = gameState_800babc8.charData_32c.get(id);
            String addition = null;
            int level = 0;
            int presses = 0;
            int uses = -1;
            int usesNext = 0;
            if(c.selectedAddition_19 != null) {
                try {
                    final Addition a = REGISTRIES.additions.getEntry(c.selectedAddition_19).get();
                    final CharacterAdditionInfo info = c.getAdditionInfo(c.selectedAddition_19);
                    addition = a.getName();
                    if(info != null) {
                        level = info.level;
                        presses = a.getHitCount(c, info);
                        uses = info.xp;
                        if(info.level < a.getMaxLevel(c, info)) {
                            usesNext = a.getXpToNextLevel(c, info);
                        }
                    }
                } catch(final RuntimeException e) {
                    Log.w("SecondScreen", "Addition info unavailable", e);
                }
            }
            int xpNext;
            try {
                xpNext = c.getXpToNextLevel();
            } catch(final RuntimeException e) {
                xpNext = 0;
            }
            members.add(new Member(id, I18n.translate(c.template), c.level_12, c.xp_00, xpNext, c.dlevel_13, c.hasDragoon(),
                c.stats.getStat(LodMod.HP_STAT.get()).getCurrent(), c.stats.getStat(LodMod.HP_STAT.get()).getMax(),
                c.stats.getStat(LodMod.MP_STAT.get()).getCurrent(), c.stats.getStat(LodMod.MP_STAT.get()).getMax(),
                c.stats.getStat(LodMod.SP_STAT.get()).getCurrent(), c.stats.getStat(LodMod.SP_STAT.get()).getMax(),
                addition, level, presses, uses, usesNext));
        }
        return new PartySnapshot(List.copyOf(members), gameState_800babc8.gold_94, gameState_800babc8.stardust_9c);
    }
}
