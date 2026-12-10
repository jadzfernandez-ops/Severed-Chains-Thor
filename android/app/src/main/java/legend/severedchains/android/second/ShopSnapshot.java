package legend.severedchains.android.second;

import java.util.ArrayList;
import java.util.List;

import legend.game.characters.CharacterData2c;
import legend.game.i18n.I18n;
import legend.game.inventory.Equipment;
import legend.game.inventory.InventoryEntry;
import legend.game.inventory.screens.ShopScreen;
import legend.game.types.EquipmentSlot;

import static legend.game.SItem.menuStack;
import static legend.game.Scus94491BpeSegment_800b.characterIndices_800bdbb8;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;

/**
 * What the shop's highlighted piece of equipment would change for every character: read on the GL thread from the shop
 * menu and the party's equipment, drawn by {@link ShopView}.
 */
record ShopSnapshot(String item, String slot, int price, int owned, int gold, boolean equipment, List<Row> rows) {
    /** Order of {@link Row#diff}: attack, defence, magic attack, magic defence, speed, then hit and avoid rates */
    static final String[] STATS = {"AT", "DF", "MAT", "MDF", "SPD", "A-HIT", "M-HIT", "A-AV", "M-AV"};

    /** {@code current}: the piece the character wears in that slot now, or null; {@code diff} null when they can't wear it */
    record Row(String name, String current, boolean wearing, int[] diff) { }

    /** The shop's highlighted entry while the player looks through its wares, otherwise null */
    static ShopSnapshot sample() {
        // The shop stays below a quantity or confirm box while one is open
        final ShopScreen shop = menuStack.findScreen(ShopScreen.class);
        if(shop == null) {
            return null;
        }
        final ShopScreen.ShopEntry<?> entry = shop.getHighlightedEntry();
        if(entry == null || entry.item == null) {
            return null;
        }
        final InventoryEntry<?> item = entry.item;
        final String name = I18n.translate(item.getNameTranslationKey());
        final int gold = gameState_800babc8.gold_94;
        if(!(item instanceof final Equipment equipment)) {
            int owned = 0;
            final legend.game.inventory.Item wanted = item instanceof final legend.game.inventory.ItemStack stack ? stack.getItem() : null;
            if(wanted != null) {
                for(final legend.game.inventory.ItemStack own : gameState_800babc8.items_2e9) {
                    if(own.getItem() != null && own.getItem().getRegistryId().equals(wanted.getRegistryId())) owned += own.getSize();
                }
            }
            return new ShopSnapshot(name, null, entry.price, owned, gold, false, List.of());
        }

        int owned = 0;
        for(final Equipment own : gameState_800babc8.equipment_1e8) {
            if(sameEntry(own, equipment)) owned++;
        }
        final List<Row> rows = new ArrayList<>();
        for(int i = 0; i < characterIndices_800bdbb8.size(); i++) {
            final int id = characterIndices_800bdbb8.getInt(i);
            if(id < 0 || id >= gameState_800babc8.charData_32c.size()) {
                continue;
            }
            final CharacterData2c character = gameState_800babc8.charData_32c.get(id);
            final Equipment worn = character.getEquipment(equipment.slot);
            final String wornName = worn != null ? I18n.translate(worn.getNameTranslationKey()) : null;
            final String charName = I18n.translate(character.template);
            boolean canEquip;
            try {
                canEquip = character.canEquip(equipment.slot, equipment);
            } catch(final RuntimeException e) {
                canEquip = false;
            }
            if(!canEquip) {
                rows.add(new Row(charName, wornName, false, null));
                continue;
            }
            if(worn != null && sameEntry(worn, equipment)) {
                rows.add(new Row(charName, wornName, true, new int[STATS.length]));
                continue;
            }
            final int[] now = stats(worn);
            final int[] next = stats(equipment);
            final int[] diff = new int[STATS.length];
            for(int s = 0; s < diff.length; s++) {
                diff[s] = next[s] - now[s];
            }
            rows.add(new Row(charName, wornName, false, diff));
        }
        return new ShopSnapshot(name, slotName(equipment.slot), entry.price, owned, gold, true, rows);
    }

    private static int[] stats(final Equipment e) {
        if(e == null) {
            return new int[STATS.length];
        }
        return new int[] {e.attack_10, e.defence_12, e.magicAttack_11, e.magicDefence_13, e.speed_0f, e.attackHit_14, e.magicHit_15, e.attackAvoid_16, e.magicAvoid_17};
    }

    private static boolean sameEntry(final Object a, final Object b) {
        if(a == b) {
            return true;
        }
        if(a instanceof final legend.game.inventory.Item ia && b instanceof final legend.game.inventory.Item ib) {
            return ia.getRegistryId().equals(ib.getRegistryId());
        }
        if(a instanceof final Equipment ea && b instanceof final Equipment eb) {
            return ea.getRegistryId().equals(eb.getRegistryId());
        }
        return false;
    }

    private static String slotName(final EquipmentSlot slot) {
        return switch(slot) {
            case WEAPON -> "Weapon";
            case HELMET -> "Helmet";
            case ARMOUR -> "Armour";
            case BOOTS -> "Boots";
            case ACCESSORY -> "Accessory";
        };
    }
}
