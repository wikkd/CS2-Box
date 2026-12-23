package selftest;

import java.util.UUID;

/** Fake LocalPlayer. connection is a plain public field (like LocalPlayer.connection). */
public class FakePlayer {
    public Object connection;
    public int experienceLevel = 7;
    public Object inventory = new FakeInventory26();

    public String getScoreboardName() { return "LiveTest"; }
    public UUID getUUID() { return UUID.fromString("00000000-0000-0000-0000-000000000123"); }
    public double getX() { return 12.5; }
    public double getY() { return 64.0; }
    public double getZ() { return -3.25; }
    public float getYRot() { return 90.0f; }
    public float getXRot() { return 0.0f; }
    public boolean isCreative() { return false; }
    public boolean isSpectator() { return false; }
    public Object getInventory() { return inventory; }
    public double getHealth() { return 20.0; }
    public double getMaxHealth() { return 20.0; }
    public Object getFoodData() { return new FakeFoodData(); }
    public boolean onGround() { return true; }
    public Object getMainHandItem() { return ItemStack.box("csgobox:lc_plain", 2); }
    public Object getOffhandItem() { return ItemStack.of("minecraft:apple", "Apple", 3); }
}
