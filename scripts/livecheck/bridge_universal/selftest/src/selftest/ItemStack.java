package selftest;

import java.util.ArrayList;
import java.util.List;

/** Fake ItemStack (class simple name "ItemStack" so the bridge's stack checks see it). */
public class ItemStack {
    public int count;
    public int damage;
    public int maxDamage;
    public String id;
    public String name;
    public String boxId;
    public final List<Object> components = new ArrayList<>();

    public ItemStack(String id, String name, int count, String boxId) {
        this.id = id;
        this.name = name;
        this.count = count;
        this.boxId = boxId;
        if (boxId != null) {
            components.add(new FakeTypedComponent("csgobox:box_id", boxId));
        }
    }

    public static ItemStack box(String boxId, int count) {
        return new ItemStack("csgobox:csgo_box", "CS2 Box", count, boxId);
    }

    public static ItemStack of(String id, String name, int count) {
        return new ItemStack(id, name, count, null);
    }

    public boolean isEmpty() { return count <= 0; }
    public int getCount() { return count; }
    public Object getItem() { return new FakeItem(id); }
    public int getDamageValue() { return damage; }
    public int getMaxDamage() { return maxDamage; }
    public Object getHoverName() { return name; }
    public List<Object> getComponents() { return components; }

    private static final class FakeItem {
        private final String id;
        FakeItem(String id) { this.id = id; }
        @Override public String toString() { return id; }
    }
}
