package net.minecraft.client.input;

/** Fake of the 26.x MouseButtonInfo(int button, int modifiers) record. */
public final class MouseButtonInfo {
    private final int button;
    private final int modifiers;

    public MouseButtonInfo(int button, int modifiers) {
        this.button = button;
        this.modifiers = modifiers;
    }

    public int button() { return button; }
    public int modifiers() { return modifiers; }
    public int input() { return button; }
}
