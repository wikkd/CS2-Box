package selftest;

/**
 * Fake 1.18.2/1.20.1 ItemStack: no getComponents(), carries a CompoundTag
 * whose string "csgobox:box_id" holds the box id.
 */
public class FakeLegacyItemStack {
    public int count = 1;
    public String id = "csgobox:csgo_box";
    public String boxId;

    public FakeLegacyItemStack(String boxId) {
        this.boxId = boxId;
    }

    public boolean isEmpty() { return count <= 0; }
    public int getCount() { return count; }
    public Object getItem() { return id; }
    public int getDamageValue() { return 0; }
    public int getMaxDamage() { return 0; }
    public Object getHoverName() { return "Legacy Box"; }
    public Object getTag() { return new FakeCompoundTag(boxId); }
}
