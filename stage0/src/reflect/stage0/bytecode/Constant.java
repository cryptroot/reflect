package reflect.stage0.bytecode;

/**
 * The value of a Constant row, which a const field holds (BC-11, bytecode.md §3.1): a number of the field's primitive
 * type, a reflect.core.String, or the value of an enum with the backing type that its blob states (bytecode.md §3.1).
 */
public sealed interface Constant permits Constant.Bits, Constant.Text, Constant.EnumValue {
    /**
     * A boolean as 0 or 1, an integer or a char as its value, which a signed type sign-extends to 64 bits, and a
     * float or a double as its IEEE 754 bits.
     */
    record Bits(long bits) implements Constant {
    }

    /** A string, as its UTF-16 code units. */
    record Text(String text) implements Constant {
    }

    /**
     * The value of an enum (bytecode.md §3.1): the signature code of a backing type, I8 to U64, and the value as Bits
     * holds an integer of that type.
     */
    record EnumValue(int backing, long bits) implements Constant {
    }
}
