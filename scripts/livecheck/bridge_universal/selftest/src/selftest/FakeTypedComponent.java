package selftest;

/** Fake DataComponentMap element: type() / value(). */
public class FakeTypedComponent {
    private final Object type;
    private final Object value;

    public FakeTypedComponent(Object type, Object value) {
        this.type = type;
        this.value = value;
    }

    public Object type() { return type; }
    public Object value() { return value; }
}
