package net.minecraft.client.input;

/** Fake of the 26.x KeyEvent(int key, int scancode, int modifiers) record. */
public final class KeyEvent {
    private final int key;
    private final int scancode;
    private final int modifiers;

    public KeyEvent(int key, int scancode, int modifiers) {
        this.key = key;
        this.scancode = scancode;
        this.modifiers = modifiers;
    }

    public int key() { return key; }
    public int scancode() { return scancode; }
    public int modifiers() { return modifiers; }
    public int input() { return key; }
}
