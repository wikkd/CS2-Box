package net.minecraft.client.input;

/** Fake of the 26.x MouseButtonEvent(double x, double y, MouseButtonInfo buttonInfo) record. */
public final class MouseButtonEvent {
    private final double x;
    private final double y;
    private final MouseButtonInfo buttonInfo;

    public MouseButtonEvent(double x, double y, MouseButtonInfo buttonInfo) {
        this.x = x;
        this.y = y;
        this.buttonInfo = buttonInfo;
    }

    public double x() { return x; }
    public double y() { return y; }
    public int button() { return buttonInfo.button(); }
    public int modifiers() { return buttonInfo.modifiers(); }
    public MouseButtonInfo buttonInfo() { return buttonInfo; }
    public int input() { return buttonInfo.button(); }
}
