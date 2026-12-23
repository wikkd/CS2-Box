package selftest;

/**
 * Fake 26.2-shaped Minecraft: no "screen" field and no setScreen(); the
 * current screen lives behind mc.gui.screen() and is replaced with
 * setScreenAndShow(Screen). Used to verify the 26.2 code paths directly.
 */
public class FakeMc26 {
    public final FakeGui gui = new FakeGui();
    public Object shownViaSetScreenAndShow;

    public void setScreenAndShow(Object screen) {
        shownViaSetScreenAndShow = screen;
        gui.setScreen(screen);
    }
}
