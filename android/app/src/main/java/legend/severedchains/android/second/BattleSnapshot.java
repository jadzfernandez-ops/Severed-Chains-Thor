package legend.severedchains.android.second;

import android.util.Log;
import legend.game.characters.CharacterAdditionInfo;
import legend.game.combat.Battle;
import legend.game.combat.bent.BattleEntity27c;
import legend.game.combat.bent.MonsterBattleEntity;
import legend.game.combat.bent.PlayerBattleEntity;
import legend.game.combat.types.BattleStateEf4;
import legend.game.scripting.ScriptState;
import legend.lodmod.LodMod;

import java.util.ArrayList;
import java.util.List;

import static legend.game.Scus94491BpeSegment_8006.battleState_8006e398;

/** Party and enemy state for the second screen's battle panel. Built on the game thread, drawn on the UI thread. */
public final class BattleSnapshot {
    public record Fighter(String name, int hp, int maxHp, int mp, int maxMp, int sp, int maxSp, boolean dragoon, int status,
                          boolean turn, String addition, int additionLevel, int additionPresses,
                          int additionUses, int additionUsesNext) { }

    public static final BattleSnapshot EMPTY = new BattleSnapshot(List.of(), List.of());

    public final List<Fighter> party;
    public final List<Fighter> enemies;

    private BattleSnapshot(final List<Fighter> party, final List<Fighter> enemies) {
        this.party = party;
        this.enemies = enemies;
    }

    /** Status bits of {@link BattleEntity27c#status_0e} the player can see, with their names */
    static final int[] STATUS_BITS = {0x80, 0x10, 0x1, 0x2, 0x4, 0x8, 0x20, 0x40};
    static final String[] STATUS_NAMES = {"Poison", "Stunned", "Petrified", "Bewitched", "Confused", "Fear", "Arm blocked", "Dispirited"};

    static BattleSnapshot sample(final Battle battle) {
        final BattleStateEf4 state = battleState_8006e398;
        if(state == null) {
            return EMPTY;
        }
        final BattleEntity27c turn = battle.currentTurnBent_800c66c8 != null ? battle.currentTurnBent_800c66c8.innerStruct_00 : null;

        final List<Fighter> party = new ArrayList<>();
        for(final ScriptState<PlayerBattleEntity> s : state.playerBents_e40) {
            if(s == null || s.innerStruct_00 == null) {
                continue;
            }
            final PlayerBattleEntity p = s.innerStruct_00;
            String addition = null;
            int level = 0;
            int presses = 0;
            int uses = -1;
            int usesNext = 0; // 0 = top level reached
            if(p.addition != null && p.selectedAddition_58 != null) {
                try {
                    addition = p.addition.getName();
                    final CharacterAdditionInfo info = p.character.getAdditionInfo(p.selectedAddition_58);
                    if(info != null) {
                        level = info.level;
                        presses = p.addition.getHitCount(p.character, info);
                        // Same numbers as the Additions screen: uses so far, and the total that gives the next level
                        uses = info.xp;
                        if(info.level < p.addition.getMaxLevel(p.character, info)) {
                            usesNext = p.addition.getXpToNextLevel(p.character, info);
                        }
                    }
                } catch(final RuntimeException e) {
                    Log.w("SecondScreen", "Addition info unavailable", e);
                }
            }
            party.add(new Fighter(p.getName(),
                p.stats.getStat(LodMod.HP_STAT.get()).getCurrent(), p.stats.getStat(LodMod.HP_STAT.get()).getMax(),
                p.stats.getStat(LodMod.MP_STAT.get()).getCurrent(), p.stats.getStat(LodMod.MP_STAT.get()).getMax(),
                p.stats.getStat(LodMod.SP_STAT.get()).getCurrent(), p.stats.getStat(LodMod.SP_STAT.get()).getMax(),
                p.isDragoon(), p.status_0e, p == turn, addition, level, presses, uses, usesNext));
        }

        final List<Fighter> enemies = new ArrayList<>();
        for(final ScriptState<MonsterBattleEntity> s : state.aliveMonsterBents_ebc) {
            if(s == null || s.innerStruct_00 == null) {
                continue;
            }
            final MonsterBattleEntity m = s.innerStruct_00;
            String name;
            try {
                name = m.getName();
            } catch(final RuntimeException e) {
                name = "Enemy";
            }
            enemies.add(new Fighter(name != null ? name : "Enemy",
                m.stats.getStat(LodMod.HP_STAT.get()).getCurrent(), m.stats.getStat(LodMod.HP_STAT.get()).getMax(),
                0, 0, 0, 0, false, m.status_0e, m == turn, null, 0, 0, -1, 0));
        }

        return new BattleSnapshot(List.copyOf(party), List.copyOf(enemies));
    }
}
