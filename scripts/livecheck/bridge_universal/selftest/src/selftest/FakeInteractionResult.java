package selftest;

public enum FakeInteractionResult {
    SUCCESS,
    CONSUME,
    PASS;

    public boolean consumesAction() { return this == SUCCESS || this == CONSUME; }
    public boolean shouldSwing() { return this == SUCCESS; }
}
