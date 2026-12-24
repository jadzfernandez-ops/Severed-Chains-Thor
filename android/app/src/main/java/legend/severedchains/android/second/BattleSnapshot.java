package legend.severedchains.android.second;

import android.util.Log;
import legend.game.characters.CharacterAdditionInfo;
import legend.game.combat.Battle;
import legend.game.combat.bent.BattleEntity27c;
import legend.game.combat.bent.MonsterBattleEntity;
import legend.game.combat.bent.PlayerBattleEntity;
import legend.game.combat.types.BattleStateEf4;
import legend.game.scripting.ScriptState;
import legend.game.characters.Element;
import legend.game.combat.DropRate;
import legend.game.modding.coremod.CoreMod;
import legend.game.combat.effects.AdditionOverlaysEffect44;
import legend.game.combat.effects.AdditionOverlaysHit20;
import legend.game.combat.effects.EffectManagerData6c;
import legend.game.combat.types.CombatantStruct1a8;
import legend.game.i18n.I18n;
import legend.lodmod.LodMod;
import org.legendofdragoon.modloader.registries.RegistryId;

import java.util.ArrayList;
import java.util.List;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.REGISTRIES;
import static legend.core.GameEngine.SCRIPTS;
import static legend.game.Scus94491BpeSegment_8006.battleState_8006e398;
import static legend.game.combat.SEffe.additionHitCompletionState_8011a014;
import static legend.game.combat.SEffe.additionOverlayActive_80119f41;

/** Party and enemy state for the second screen's battle panel. Built on the game thread, drawn on the UI thread. */
public final class BattleSnapshot {
    public record Fighter(String name, int hp, int maxHp, int mp, int maxMp, int sp, int maxSp, boolean dragoon, int status,
                          boolean turn, String addition, int additionLevel, int additionPresses,
                          int additionUses, int additionUsesNext,
                          String element, int elementColour, String weakness, String drops, int charId) { }

    /**
     * The running Addition's button windows, in the overlay's own frame count (the same numbers the game checks a press
     * against): per press the first and last frame that count as on time, and how it went (0 waiting, 1 hit, below 0 missed).
     */
    public record AdditionTiming(int frame, int[] lower, int[] upper, byte[] result, boolean[] counter) { }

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
                p.isDragoon(), p.status_0e, p == turn, addition, level, presses, uses, usesNext, null, 0, null, null, p.charId_272));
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
            String element = null;
            int colour = 0;
            String weakness = null;
            String drops = null;
            try {
                final Element e = m.getElement();
                if(e != null && e != LodMod.NO_ELEMENT.get()) {
                    element = elementName(e);
                    colour = 0xff000000 | Math.round(e.colour.x * 255) << 16 | Math.round(e.colour.y * 255) << 8 | Math.round(e.colour.z * 255);
                    // The element whose attacks do 150 % against this one (Element.adjustAttackingElementalDamage)
                    for(final RegistryId id : REGISTRIES.elements) {
                        final Element other = REGISTRIES.elements.getEntry(id).get();
                        if(other.isStrongAgainst(e)) {
                            weakness = weakness == null ? elementName(other) : weakness + ", " + elementName(other);
                        }
                    }
                }
                DropRate rate = DropRate.ORIGINAL;
                try {
                    rate = CONFIG.getConfig(CoreMod.DROP_RATE_CONFIG.get());
                } catch(final RuntimeException ignored) { }
                if(m.combatant_144 != null && !m.combatant_144.drops.isEmpty()) {
                    final StringBuilder b = new StringBuilder();
                    for(final CombatantStruct1a8.ItemDrop drop : m.combatant_144.drops) {
                        if(drop.item() == null || drop.chance() <= 0) {
                            continue;
                        }
                        if(b.length() > 0) {
                            b.append(", ");
                        }
                        b.append(I18n.translate(drop.item().getNameTranslationKey())).append(' ').append(rate.apply(drop.chance())).append('%');
                    }
                    drops = b.length() > 0 ? b.toString() : null;
                }
            } catch(final RuntimeException ex) {
                Log.w("SecondScreen", "Enemy details unavailable", ex);
            }
            enemies.add(new Fighter(name != null ? name : "Enemy",
                m.stats.getStat(LodMod.HP_STAT.get()).getCurrent(), m.stats.getStat(LodMod.HP_STAT.get()).getMax(),
                0, 0, 0, 0, false, m.status_0e, m == turn, null, 0, 0, -1, 0, element, colour, weakness, drops, -1));
        }

        return new BattleSnapshot(List.copyOf(party), List.copyOf(enemies));
    }

    static String elementName(final Element e) {
        final String id = e.getRegistryId().entryId();
        return id.isEmpty() ? id : Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    /** The running Addition's press windows, or null when no Addition is running. Cheap: call every frame. */
    static AdditionTiming sampleTiming() {
        if(additionOverlayActive_80119f41 == 0 || additionHitCompletionState_8011a014 == null) {
            return null;
        }
        for(int i = 0; i < SCRIPTS.count(); i++) {
            final ScriptState<?> state = SCRIPTS.getState(i);
            if(state == null || !(state.innerStruct_00 instanceof final EffectManagerData6c<?> manager) ||
                !(manager.effect_44 instanceof final AdditionOverlaysEffect44 effect) || effect.hitOverlays_40 == null) {
                continue;
            }
            final int n = Math.min(effect.count_30, effect.hitOverlays_40.length);
            final int[] lower = new int[n];
            final int[] upper = new int[n];
            final byte[] result = new byte[n];
            final boolean[] counter = new boolean[n];
            for(int h = 0; h < n; h++) {
                final AdditionOverlaysHit20 hit = effect.hitOverlays_40[h];
                lower[h] = hit.frameSuccessLowerBound_10;
                upper[h] = hit.frameSuccessUpperBound_12;
                counter[h] = hit.isCounter_1c;
                result[h] = h < additionHitCompletionState_8011a014.length ? additionHitCompletionState_8011a014[h] : 0;
            }
            return new AdditionTiming(effect.currentFrame_34, lower, upper, result, counter);
        }
        return null;
    }
}
