package reflect.stage0.vm;

import reflect.stage0.bytecode.SigCode;
import reflect.stage0.lib.Nullable;

/** The zero values that locals and fields hold before their first store (BC-17, Q91). */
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
}
