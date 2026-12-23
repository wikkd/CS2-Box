package selftest;

import java.util.ArrayList;
import java.util.List;

/** Fake 1.18.2-1.21.1 Inventory: public items/selected/armor/offhand fields. */
public class FakeInventoryOld {
    public final List<Object> items = new ArrayList<>();
    public final List<Object> armor = new ArrayList<>();
    public final List<Object> offhand = new ArrayList<>();
    public int selected = 2;

    public FakeInventoryOld() {
        for (int i = 0; i < 36; i++) {
            items.add(ItemStack.of("minecraft:air", "", 0));
        }
        items.set(2, ItemStack.box("csgobox:lc_plain", 5));
        items.set(9, ItemStack.of("minecraft:diamond", "Diamond", 7));
        for (int i = 0; i < 4; i++) {
            armor.add(ItemStack.of("minecraft:air", "", 0));
        }
        armor.set(3, ItemStack.of("minecraft:diamond_helmet", "Diamond Helmet", 1));
        offhand.add(ItemStack.of("minecraft:shield", "Shield", 1));
    }
}
