package reflect.stage0.vm;

import reflect.stage0.bytecode.SigCode;
import reflect.stage0.lib.Nullable;

/** The values that locals, fields and boxes hold (BC-17, Q91, Q107). */
final class Values {
    /** The storage of a struct, which VM0 does not run before v0.4. */
    static final int STRUCT = -1;

    private Values() {
    }

    /**
     * The zero value of a storage that Vm.storage gives: 0, 0L, 0.0f or 0.0 for a primitive or the backing type of an
     * enum (Q107), and null for a reference.
     */
    static @Nullable Object zero(int storage) {
        return switch (storage) {
            case 0 -> null;
            case SigCode.I64, SigCode.U64 -> 0L;
            case SigCode.F32 -> 0.0f;
            case SigCode.F64 -> 0.0;
            default -> 0;
        };
    }

    /**
     * The value that a field or a box of a storage keeps of a value of the stack (BC-04, Q104, Q107): one of a boolean,
     * a byte, a ubyte, a short, a ushort or a char, or of an enum with such a backing type, keeps the low 8 or 16 bits of
     * the i32, which a load gives back sign-extended for byte and short and zero-extended for the others.
     */
    static Object narrow(int storage, Object value) {
        return switch (storage) {
            case SigCode.I8 -> (int) (byte) (int) (Integer) value;
            case SigCode.BOOLEAN, SigCode.U8 -> (Integer) value & 0xFF;
            case SigCode.I16 -> (int) (short) (int) (Integer) value;
            case SigCode.U16, SigCode.CHAR -> (Integer) value & 0xFFFF;
            default -> value;
        };
    }

    /** The bits of a value of the stack, of a float or a double every bit, its NaN payload included (NUM-04, Q92). */
    static long bits(Object value) {
        return switch (value) {
            case Float f -> Float.floatToRawIntBits(f);
            case Double d -> Double.doubleToRawLongBits(d);
            case Long l -> l;
            default -> (Integer) value;
        };
    }
}
