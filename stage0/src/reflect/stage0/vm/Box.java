package reflect.stage0.vm;

/**
 * A box (DAT-09, VM-33): the run-time type of its value type, the struct of a primitive (TYP-03) or an enum, and its
 * value as the stack holds it, of which a small type keeps the low 8 or 16 bits. A box has no identity: ceq.ref
 * compares two boxes by their run-time types and the bits of their values.
 */
final class Box {
    private final RuntimeType type;
    private final Object value;

    Box(RuntimeType type, Object value) {
        this.type = type;
        this.value = value;
    }

    RuntimeType type() {
        return type;
    }

    /** The value, which unbox copies out: an Integer, a Long, a Float or a Double. */
    Object value() {
        return value;
    }
}
