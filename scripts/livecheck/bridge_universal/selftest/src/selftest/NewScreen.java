package selftest;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/** Fake 26.x-style screen: event-record input methods. */
public class NewScreen extends Screen {
    public static NewScreen last;

    public double movedX, movedY;
    public double clickedX, clickedY;
    public int clickedButton, clickedModifiers;
    public boolean doubleClick;
    public double releasedX, releasedY;
    public int releasedButton, releasedModifiers;
    public double scrollX, scrollY, scrollDX, scrollDY;
    public int keyCode = -1, scanCode = -1, modifiers = -1;
    public boolean keyPressedCalled, keyReleasedCalled;
    public int scrollCalls;

    public NewScreen() { last = this; }

    @Override public Object getTitle() { return "New Screen"; }

    public void mouseMoved(double x, double y) { movedX = x; movedY = y; }

    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        clickedX = e.x(); clickedY = e.y(); clickedButton = e.button();
        clickedModifiers = e.modifiers(); this.doubleClick = doubleClick;
        return true;
    }

    public boolean mouseReleased(MouseButtonEvent e) {
        releasedX = e.x(); releasedY = e.y(); releasedButton = e.button(); releasedModifiers = e.modifiers();
        return true;
    }

    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scrollCalls++; scrollX = x; scrollY = y; scrollDX = dx; scrollDY = dy;
        return true;
    }

    public boolean keyPressed(KeyEvent e) {
        keyPressedCalled = true; keyCode = e.key(); scanCode = e.scancode(); modifiers = e.modifiers();
        return true;
    }

    public boolean keyReleased(KeyEvent e) {
        keyReleasedCalled = true; keyCode = e.key(); scanCode = e.scancode(); modifiers = e.modifiers();
        return true;
    }
}
