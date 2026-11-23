package reflect.stage0.vm;

import reflect.stage0.lib.Nullable;

/**
 * A frame on the stack of VM0 (VM-20, Q105, Q118): the method or the native that a call runs, its receiver class R,
 * the index of the instruction that runs in its code, and the frame of its caller. The context of the frame gives the
 * type arguments that VAR and MVAR name in the code (VM-17): the arguments of R, and the method arguments of the method
 * instantiation. A stack trace records the frames from the top (VM-21, Q117).
 *
 * The caches of a RuntimeMethod, its links, zeros and catch types, assume that every frame of the method has the same
 * context. VM0 keeps this true, because each call passes the type of the method as R. A call that passes another R
 * needs its own caches before it runs.
 */
final class Frame {
    private final RuntimeMethod method;
    private final RuntimeType receiver;
    private final Context context;
    private final @Nullable Frame caller;
    private int pc;

    Frame(RuntimeMethod method, RuntimeType receiver, @Nullable Frame caller) {
        this.method = method;
        this.receiver = receiver;
        this.context = new Context(receiver.arguments(), method.typeArguments());
        this.caller = caller;
    }

    /** The receiver class R: the type that the call names for a static method, or the type of an instance method. */
    RuntimeType receiver() {
        return receiver;
    }

    /** The type arguments that VAR n and MVAR n name in the code of the frame (VM-17). */
    Context context() {
        return context;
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
