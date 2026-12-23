package selftest;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake 26.x Inventory: no public items/selected fields exposed - the bridge must
 * fall back to getNonEquipmentItems() / getSelectedSlot() / setSelectedSlot().
 * (The private field names are deliberately different so the field path cannot work.)
 */
public class FakeInventory26 {
    private final List<Object> slots = new ArrayList<>();
    private int chosen;

    public FakeInventory26() {
        for (int i = 0; i < 36; i++) {
            slots.add(i == 0 ? ItemStack.box("csgobox:lc_plain", 2)
                    : (i == 1 ? ItemStack.of("minecraft:apple", "Apple", 3) : ItemStack.of("minecraft:air", "", 0)));
        }
    }

    public List<Object> getNonEquipmentItems() { return slots; }
    public int getSelectedSlot() { return chosen; }
    public void setSelectedSlot(int slot) { chosen = slot; }
}
