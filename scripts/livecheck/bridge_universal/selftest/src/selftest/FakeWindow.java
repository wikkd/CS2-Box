package selftest;

/** Fake com.mojang.blaze3d.platform.Window surface. */
public class FakeWindow {
    public static final FakeWindow INSTANCE = new FakeWindow();

    public double getGuiScale() { return 2.0; }
    public int getGuiScaledWidth() { return 427; }
    public int getGuiScaledHeight() { return 240; }
    public int getWidth() { return 1708; }
    public int getHeight() { return 960; }
    public int getScreenWidth() { return 854; }
    public int getScreenHeight() { return 480; }
    public int getX() { return 100; }
    public int getY() { return 50; }
}
