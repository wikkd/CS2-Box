package selftest;

/** Fake 26.2 Gui held in Minecraft.gui: screen() getter + setScreen(). */
public class FakeGui {
    private Object screen;

    public Object screen() { return screen; }
    public void setScreen(Object screen) { this.screen = screen; }
    public void setInternal(Object screen) { this.screen = screen; }
}
