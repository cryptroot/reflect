package reflect.stage0.vm;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import reflect.stage0.lib.Nullable;

/**
 * The natives of VM0 (UNS-03, LIB-03, VM-08): Java methods in a fixed table, keyed by the text of
 * their signatures (Spelling). Each entry names the module that may declare it, so the trusted
 * modules are those that the table names.
 */
final class Natives {
    /** A native: the arguments, this first unless it is static, give the result, or null for void. */
    @FunctionalInterface
    interface Native {
        @Nullable Object call(Vm vm, Object[] arguments);
    }

    private record Entry(String module, Native code) {
    }

    // The text of a number is Java's (NUM-05, Q87), and the default text of an object the qualified name of its
    // run-time type (MEM-07, Q103). The members of String compare and index UTF-16 code units (NUM-05, Q110). A
    // class object gives the name of its type, the type argument of its class (Q123).
    private static final Map<String, Entry> TABLE = Map.ofEntries(
            Map.entry("reflect.core.String reflect.core.Object::toString()",
                    new Entry("reflect.core", (vm, arguments) -> vm.typeOf(arguments[0]).name())),
            Map.entry("reflect.core.String reflect.core.Class::get_name()", new Entry("reflect.core", Natives::className)),
            Map.entry("reflect.core.String reflect.core.Class::toString()", new Entry("reflect.core", Natives::className)),
            Map.entry("boolean reflect.core.String::equals(reflect.core.Object?)",
                    new Entry("reflect.core", (vm, arguments) -> arguments[0].equals(arguments[1]) ? 1 : 0)),
            Map.entry("int reflect.core.String::get_length()",
                    new Entry("reflect.core", (vm, arguments) -> ((String) arguments[0]).length())),
            Map.entry("char reflect.core.String::charAt(int)", new Entry("reflect.core", Natives::charAt)),
            Map.entry("int reflect.core.String::compareTo(reflect.core.String)",
                    new Entry("reflect.core", (vm, arguments) -> ((String) arguments[0]).compareTo((String) arguments[1]))),
            Map.entry("int reflect.core.Int32::compareTo(int)", new Entry("reflect.core",
                    (vm, arguments) -> Integer.compare((Integer) arguments[0], (Integer) arguments[1]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(reflect.core.Object?)",
                    new Entry("reflect.core", Natives::valueOf)),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(int)",
                    new Entry("reflect.core", (vm, arguments) -> Integer.toString((Integer) arguments[0]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(long)",
                    new Entry("reflect.core", (vm, arguments) -> Long.toString((Long) arguments[0]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(float)",
                    new Entry("reflect.core", (vm, arguments) -> Float.toString((Float) arguments[0]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(double)",
                    new Entry("reflect.core", (vm, arguments) -> Double.toString((Double) arguments[0]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(char)",
                    new Entry("reflect.core", (vm, arguments) -> String.valueOf((char) (int) (Integer) arguments[0]))),
            Map.entry("static reflect.core.String reflect.core.String::valueOf(boolean)",
                    new Entry("reflect.core", (vm, arguments) -> (Integer) arguments[0] != 0 ? "true" : "false")),
            Map.entry("static reflect.core.String reflect.core.String::concat(reflect.core.String, reflect.core.String)",
                    new Entry("reflect.core", (vm, arguments) -> ((String) arguments[0]).concat((String) arguments[1]))),
            Map.entry("static void reflect.core.Runtime::exit(int)",
                    new Entry("reflect.core", (vm, arguments) -> {
                        throw new Exit((Integer) arguments[0]);
                    })),
            Map.entry("static void reflect.io.Console::write(int, reflect.core.String)",
                    new Entry("reflect.io", Natives::write)));

    private Natives() {
    }

    /** Whether a module may declare natives: only the trusted modules that the table names (LIB-03). */
    static boolean trusted(String module) {
        for (Entry entry : TABLE.values()) {
            if (entry.module().equals(module)) {
                return true;
            }
        }
        return false;
    }

    /** The native of a module with this signature, or null when VM0 has none. */
    static @Nullable Native find(String module, String signature) {
        Entry entry = TABLE.get(signature);
        return entry == null || !entry.module().equals(module) ? null : entry.code();
    }

    // String.valueOf(Object?): "null", or the toString() of the object (Q103).
    private static @Nullable Object valueOf(Vm vm, Object[] arguments) {
        Object value = arguments[0];
        return value == null ? "null" : vm.text(value);
    }

    // Class.get_name() and Class.toString(): the type of the class object as GEN-12 spells it (Q123).
    private static @Nullable Object className(Vm vm, Object[] arguments) {
        return ((Instance) arguments[0]).type().arguments().get(0).name();
    }

    // String.charAt(int): the code unit at the index as a char, and outside the string an IndexOutOfBoundsException
    // (Q110).
    private static @Nullable Object charAt(Vm vm, Object[] arguments) {
        String text = (String) arguments[0];
        int index = (Integer) arguments[1];
        if (index < 0 || index >= text.length()) {
            throw new Fault(Fault.INDEX_OUT_OF_BOUNDS_EXCEPTION, "charAt: index " + index + " out of bounds for length "
                    + text.length());
        }
        return (int) text.charAt(index);
    }

    // Console.write(int, String) writes the UTF-8 bytes of the text to standard output (1) or standard
    // error (2), as rfld does, since the charset of the container's terminal is ASCII (sketchpad D.5).
    private static @Nullable Object write(Vm vm, Object[] arguments) {
        int fd = (Integer) arguments[0];
        if (fd != 1 && fd != 2) {
            throw new Fault("reflect.io.IOException", "VM0 writes to file descriptors 1 and 2 only, not " + fd);
        }
        vm.write(fd, utf8((String) arguments[1]));
        return null;
    }

    // UTF-8 has no form for an unpaired surrogate, which a string may hold (NUM-05); U+FFFD replaces it,
    // as the Unicode standard recommends for a conversion.
    private static byte[] utf8(String text) {
        CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE).replaceWith(new byte[] {(byte) 0xEF, (byte) 0xBF,
                    (byte) 0xBD});
        try {
            ByteBuffer bytes = encoder.encode(CharBuffer.wrap(text));
            byte[] result = new byte[bytes.remaining()];
            bytes.get(result);
            return result;
        } catch (CharacterCodingException e) {
            throw new IllegalStateException("the encoder replaces every defect", e);
        }
    }
}
