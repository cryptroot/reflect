package reflect.stage0.vm;

/**
 * A Reflect exception on its way (BOOT-04, README §7.9): the Java exception that carries a reflect.core.Throwable through
 * the Java frames of the interpreter, from the instruction that throws it to the region that catches it, or out of main.
 */
final class Thrown extends RuntimeException {
    private final Instance exception;

    Thrown(Instance exception) {
        // A jump, not an error: no message and no stack trace.
        super(null, null, false, false);
        this.exception = exception;
    }

    /** The Throwable of Reflect. */
    Instance exception() {
        return exception;
    }
}
