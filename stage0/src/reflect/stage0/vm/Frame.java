package reflect.stage0.vm;

import reflect.stage0.lib.Nullable;

/**
 * A frame on the stack of VM0 (VM-20, Q118): the method or the native that a call runs, the index of the instruction
 * that runs in its code, and the frame of its caller. A stack trace records the frames from the top (VM-21, Q117).
 */
final class Frame {
    private final RuntimeMethod method;
    private final @Nullable Frame caller;
    private int pc;

    Frame(RuntimeMethod method, @Nullable Frame caller) {
        this.method = method;
        this.caller = caller;
    }

    @Nullable Frame caller() {
        return caller;
    }

    /** Marks the instruction with this index as the one that runs. */
    void at(int pc) {
        this.pc = pc;
    }

    /** The frame as a stack trace records it (Q117). */
    Site site() {
        return new Site(method, method.code() == null ? -1 : method.offset(pc));
    }

    /** A frame of a stack trace (EXC-06, Q117): the method, and the code offset of its current instruction, or -1 for a native. */
    record Site(RuntimeMethod method, int offset) {
    }
}
