package selftest;

import net.minecraft.client.gui.screens.Screen;

/** Fake 1.18.2/1.20.1/1.21.1-style screen: double/int input methods, 3-arg mouseScrolled. */
public class OldScreen extends Screen {
    public static OldScreen last;

    public double movedX, movedY;
    public double clickedX, clickedY;
    public int clickedButton;
    public double releasedX, releasedY;
    public int releasedButton;
    public double scrollX, scrollY, scrollDY;
    public int scrollCalls;
    public int keyCode = -1, scanCode = -1, modifiers = -1;
    public boolean keyPressedCalled, keyReleasedCalled;

    public OldScreen() { last = this; }

    @Override public Object getTitle() { return "Old Screen"; }

    public void mouseMoved(double x, double y) { movedX = x; movedY = y; }

    public boolean mouseClicked(double x, double y, int button) {
        clickedX = x; clickedY = y; clickedButton = button;
        return true;
    }

    public boolean mouseReleased(double x, double y, int button) {
        releasedX = x; releasedY = y; releasedButton = button;
        return true;
    }

    public boolean mouseScrolled(double x, double y, double dy) {
        scrollCalls++; scrollX = x; scrollY = y; scrollDY = dy;
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        keyPressedCalled = true; this.keyCode = keyCode; this.scanCode = scanCode; this.modifiers = modifiers;
        return true;
    }

    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        keyReleasedCalled = true; this.keyCode = keyCode; this.scanCode = scanCode; this.modifiers = modifiers;
        return true;
    }
}
