package reflect.stage0.vm;

/**
 * An exception that VM0 raises, by the name of its Reflect type and its message (VM-31): the frame of the instruction
 * that raises it makes the exception, with the constructor new(String?) of that type, or the run does when no frame
 * holds it, such as when the main class does not load.
 */
final class Fault extends RuntimeException {
    static final String ABSTRACT_MEMBER_ERROR = "reflect.core.AbstractMemberError";
    static final String ARITHMETIC_EXCEPTION = "reflect.core.ArithmeticException";
    static final String CLASS_CAST_EXCEPTION = "reflect.core.ClassCastException";
    static final String EXCEPTION_IN_INITIALIZER_ERROR = "reflect.core.ExceptionInInitializerError";
    static final String INDEX_OUT_OF_BOUNDS_EXCEPTION = "reflect.core.IndexOutOfBoundsException";
    static final String NEGATIVE_ARRAY_SIZE_EXCEPTION = "reflect.core.NegativeArraySizeException";
    static final String NULL_POINTER_EXCEPTION = "reflect.core.NullPointerException";
    static final String OUT_OF_MEMORY_ERROR = "reflect.core.OutOfMemoryError";
    static final String STACK_OVERFLOW_ERROR = "reflect.core.StackOverflowError";
    static final String TYPE_LOAD_ERROR = "reflect.core.TypeLoadError";

    private final String type;

    Fault(String type, String message) {
        super(message);
        this.type = type;
    }

    /** The qualified name of the exception's type (GEN-12). */
    String type() {
        return type;
    }
}
