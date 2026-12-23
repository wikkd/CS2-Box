package selftest;

/** Fake ClientLevel: dimension().location() + game/day time. */
public class FakeLevel {
    public Object dimension() { return new FakeResourceKey(); }
    public long getGameTime() { return 1234L; }
    public long getDayTime() { return 5678L; }

    public static final class FakeResourceKey {
        public Object location() { return "minecraft:overworld"; }
    }
}
