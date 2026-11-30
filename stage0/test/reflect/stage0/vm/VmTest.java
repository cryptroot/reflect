package reflect.stage0.vm;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import reflect.stage0.bytecode.Assembler;
import reflect.stage0.bytecode.Opcode;
import reflect.stage0.lib.Nullable;
import reflect.stage0.test.Test;

import static reflect.stage0.test.Assertions.assertEquals;
import static reflect.stage0.test.Assertions.assertThrows;
import static reflect.stage0.test.Assertions.assertTrue;

public final class VmTest {
    private static final String PRINTLN = "        call static void reflect.io.Console::println(reflect.core.Object?)\n";
    // A method m.App::fail() that throws a reflect.core.Error with the message boom.
    private static final String FAIL = "    .method static void fail() {\n        ldstr \"boom\"\n"
            + "        newobj void reflect.core.Error::new(reflect.core.String?)\n        throw\n    }\n";
    private static final String ABSTRACT_MEMBER_ERROR = "reflect.core.AbstractMemberError";
    private static final String ARITHMETIC_EXCEPTION = "reflect.core.ArithmeticException";
    private static final String CLASS_CAST_EXCEPTION = "reflect.core.ClassCastException";
    private static final String EXCEPTION_IN_INITIALIZER_ERROR = "reflect.core.ExceptionInInitializerError";
    private static final String INDEX_OUT_OF_BOUNDS_EXCEPTION = "reflect.core.IndexOutOfBoundsException";
    private static final String NEGATIVE_ARRAY_SIZE_EXCEPTION = "reflect.core.NegativeArraySizeException";
    private static final String NULL_POINTER_EXCEPTION = "reflect.core.NullPointerException";
    private static final String STACK_OVERFLOW_ERROR = "reflect.core.StackOverflowError";
    private static final String TYPE_LOAD_ERROR = "reflect.core.TypeLoadError";

    @Test
    public static void helloPrintsItsLine() throws Exception {
        assertEquals(new Run(0, null, "Hello, world!\n", ""), run(program("        ldstr \"Hello, world!\"\n" + PRINTLN
                + "        ret\n", "")));
    }

    @Test
    public static void callsPassTheirArgumentsAndResults() throws Exception {
        String main = "        ldstr \"x\"\n        ldstr \"y\"\n"
                + "        call m.App::second(reflect.core.String, reflect.core.String)\n" + PRINTLN
                + "        ldstr \"a\"\n        call static void reflect.io.Console::print(reflect.core.Object?)\n"
                + "        call static void reflect.io.Console::println()\n"
                + "        ldstr \"b\"\n        call m.App::show(reflect.core.String)\n        ret\n";
        String others = "    .method static reflect.core.String second(reflect.core.String first,"
                + " reflect.core.String second) {\n        ldarg second\n        ret\n    }\n"
                + "    .method static void show(reflect.core.String text) {\n        ldarg 0\n" + PRINTLN
                + "        ret\n    }\n";
        assertEquals(new Run(0, null, "y\na\nb\n", ""), run(program(main, others)));
    }

    @Test
    public static void intMainGivesTheExitCode() throws Exception {
        String main = ".module m 0.0.0\n.main m.App\n.requires reflect.core\n.requires reflect.io\n\n"
                + ".class public final m.App {\n    .method public static int main(reflect.core.String[] args) {\n"
                + "        ldstr \"x\"\n" + PRINTLN + "        ldc.i4 %d\n        ret\n    }\n}\n";
        assertEquals(new Run(3, null, "x\n", ""), run(main.formatted(3)));
        // The run gives the whole int (VM-28).
        assertEquals(new Run(-1, null, "x\n", ""), run(main.formatted(-1)));
    }

    @Test
    public static void runtimeExitEndsTheRunAtTheCall() throws Exception {
        String quit = "    .method static void quit() {\n        ldstr \"before\"\n" + PRINTLN + "        ldc.i4 4\n"
                + "        call static void reflect.core.Runtime::exit(int)\n        ldstr \"after\"\n" + PRINTLN
                + "        ret\n    }\n";
        assertEquals(new Run(4, null, "before\n", ""), run(program("        call static void m.App::quit()\n"
                + "        ldstr \"end\"\n" + PRINTLN + "        ret\n", quit)));
        // Its argument replaces the result of an int main.
        String main = ".module m 0.0.0\n.main m.App\n.requires reflect.core\n.requires reflect.io\n\n"
                + ".class public final m.App {\n    .method public static int main(reflect.core.String[] args) {\n"
                + "        call static void m.App::quit()\n        ldc.i4 3\n        ret\n    }\n" + quit + "}\n";
        assertEquals(new Run(4, null, "before\n", ""), run(main));
    }

    @Test
    public static void onlyTrustedModulesDeclareNatives() throws Exception {
        String hello = "        ldstr \"Hello\"\n" + PRINTLN + "        ret\n";
        // The main class loads before main runs, so its native stops the run before any output (LIB-03).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module m declares the native static void"
                + " m.App::f(), but only trusted modules declare natives (LIB-03)\n"),
                run(program(hello, "    .method static native void f() {\n    }\n")));
        // A trusted module may declare only the natives that VM0 has (VM-08).
        String io = Files.readString(Path.of("tests/bytecode/lib/reflect.io.rfla")).replace(
                "extends reflect.core.Object {\n", "extends reflect.core.Object {\n"
                + "    .method public static native void beep() {\n    }\n");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": VM0 has no native static void"
                + " reflect.io.Console::beep() (VM-08)\n"), run(program(hello, ""), null, Map.of("reflect.io", io)));
        // Each native belongs to one trusted module, so the write of reflect.io does not bind in reflect.core.
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                + "\n.class public final reflect.io.Console {\n"
                + "    .method public static native void write(int fd, reflect.core.String text) {\n    }\n}\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": VM0 has no native static void"
                + " reflect.io.Console::write(int, reflect.core.String) (VM-08)\n"), run(program("        ldc.i4 1\n"
                + "        ldstr \"x\"\n        call static void [reflect.core]reflect.io.Console::write(int,"
                + " reflect.core.String)\n        ret\n", ""), null, Map.of("reflect.core", core)));
    }

    @Test
    public static void aMemberThatDoesNotResolveIsATypeLoadError() throws Exception {
        String before = "        ldstr \"before\"\n" + PRINTLN;
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "before\n", TYPE_LOAD_ERROR + ": the module reflect.io defines no method"
                + " static void reflect.io.Console::missing()\n"), run(program(before
                + "        call static void reflect.io.Console::missing()\n        ret\n", "")));
        // A method of the name with another signature is another method (BC-08).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.io defines no method"
                + " static void reflect.io.Console::println(reflect.core.String)\n"), run(program("        ldstr \"x\"\n"
                + "        call static void reflect.io.Console::println(reflect.core.String)\n        ret\n", "")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.io defines no type"
                + " reflect.io.Missing\n"), run(program("        call static void reflect.io.Missing::f()\n        ret\n",
                "")));
        // A field of another module resolves by its name and its type (BC-08), when the instruction links.
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla")).replace(
                ".class public reflect.core.Object {\n", ".class public reflect.core.Object {\n    .field public int count\n");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no field long"
                + " reflect.core.Object::count\n"), run(program("        ldstr \"x\"\n"
                + "        ldfld long reflect.core.Object::count\n        pop\n        ret\n", ""), null,
                Map.of("reflect.core", core)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no field int"
                + " reflect.core.Object::total\n"), run(program("        ldstr \"x\"\n"
                + "        ldfld int reflect.core.Object::total\n        pop\n        ret\n", ""), null,
                Map.of("reflect.core", core)));
        String absent = ".module m 0.0.0\n.main m.App\n.requires reflect.core\n.requires static x\n\n"
                + ".class public final m.App {\n"
                + "    .method public static void main(reflect.core.String[] args) {\n"
                + "        call static void x.T::f()\n        ret\n    }\n}\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module x of x.T is absent, which m requires"
                + " static\n"), run(absent));
        // String.valueOf(Object?) calls Object::toString through the slot of the value's run-time type (MEM-07). The
        // text of a Throwable starts with the one of Object, which this reflect.core does not have.
        String plain = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                .replace("    .method public virtual native reflect.core.String toString() {\n    }\n", "")
                .replace("        .override reflect.core.String reflect.core.Object::toString()\n", "")
                .replace("        call     reflect.core.String reflect.core.Object::toString()\n",
                        "        pop\n        ldstr    \"\"\n");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no method"
                + " reflect.core.String reflect.core.Object::toString()\n"), run(program("        ldstr \"x\"\n" + PRINTLN
                + "        ret\n", ""), null, Map.of("reflect.core", plain)));
    }

    @Test
    public static void vm0StopsWhereItCannotRun() throws Exception {
        assertEquals(new Run(2, null, "", "vm0: the module m names no main class; name one with .main or --main\n"),
                run(".module m 0.0.0\n.class public m.App {\n}\n"));
        String classes = ".module m 0.0.0\n.main m.App\n.requires reflect.core\n.requires reflect.io\n\n"
                + ".class public m.App {\n    .method public static void main(reflect.core.String[] args) {\n"
                + "        ldstr \"App\"\n" + PRINTLN + "        ret\n    }\n}\n"
                + ".class public m.Hidden {\n    .method static void main(reflect.core.String[] args) {\n        ret\n"
                + "    }\n}\n.class public m.Odd {\n    .method public static void main(int args) {\n        ret\n    }\n}\n"
                + ".class public m.Wide {\n    .method public static long main(reflect.core.String[] args) {\n"
                + "        ldc.i8 0\n        ret\n    }\n}\n.class public m.Both {\n"
                + "    .method public static void main(reflect.core.String[] args) {\n        ret\n    }\n"
                + "    .method public static int main(reflect.core.String[] args) {\n        ldc.i4 0\n        ret\n"
                + "    }\n}\n";
        assertEquals(new Run(0, null, "App\n", ""), run(classes, "m.App", Map.of()));
        assertEquals(new Run(2, null, "", "vm0: the module m defines no type m.Nope\n"), run(classes, "m.Nope", Map.of()));
        String none = " has no public static main(reflect.core.String[]) that returns void or int\n";
        assertEquals(new Run(2, null, "", "vm0: m.Hidden" + none), run(classes, "m.Hidden", Map.of()));
        assertEquals(new Run(2, null, "", "vm0: m.Odd" + none), run(classes, "m.Odd", Map.of()));
        assertEquals(new Run(2, null, "", "vm0: m.Wide" + none), run(classes, "m.Wide", Map.of()));
        assertEquals(new Run(2, null, "", "vm0: m.Both has two main methods, which return void and int\n"),
                run(classes, "m.Both", Map.of()));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 2: VM0 runs the instructions of R0 only, and"
                + " div.u32 is not one\n"), run(program("        ldc.i4 1\n        ldc.i4 2\n        div.u32\n"
                + "        ret\n", "")));
        // A pointer from ldloca is a use when an instruction pops it, as pop does (BC-04, BC-16).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run pop with a reference to an"
                + " argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run stloc with a reference to an"
                + " argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldarga 0\n        stloc 0\n        ret\n", "")));
        // A call that takes a pointer stops VM0 before the called method runs.
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run call with a reference to an"
                + " argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        call static reflect.core.String"
                        + " reflect.core.String::valueOf(int)\n        pop\n        ret\n", "")));
        // A method that returns a pointer stops VM0 at its ret.
        assertEquals(new Run(2, null, "", "vm0: m.App::f: instruction 1: VM0 does not run ret with a reference to an"
                + " argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        call static int m.App::f()\n        pop\n        ret\n", "    .method static int f() {\n"
                        + "        .locals (int x)\n        ldloca 0\n        ret\n    }\n")));
        // The receiver of call.constrained is a pointer; an int on the stack is a code error.
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: call.constrained takes a"
                + " reference to an argument or a local as its receiver\n"), run(program("        ldc.i4 1\n"
                + "        call.constrained reflect.core.Int32 reflect.core.String"
                + " reflect.core.Object::toString()\n        ret\n", "")));
        // call.constrained on a struct waits for v0.4, as the box of a struct does (BC-16).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run call.constrained on structs"
                + " yet, such as m.S\n"), run(program("        ldarga 0\n        call.constrained m.S void m.S::f()\n"
                        + "        ret\n", "")
                + ".class public struct m.S {\n    .method public void f() {\n        ret\n    }\n}\n"));
        // Fixed-count instructions check each operand, not only the top one (BC-16).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 2: VM0 does not run add.i32 with a reference to"
                + " an argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        ldc.i4 1\n        add.i32\n        pop\n"
                        + "        ret\n", "")));
        // newobj and callvirt take a variable number of operands, so each one is checked (BC-16).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run newobj with a reference to"
                + " an argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        newobj void"
                        + " reflect.core.NullPointerException::new(reflect.core.String?)\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run callvirt with a reference to"
                + " an argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        callvirt reflect.core.String"
                        + " reflect.core.Object::toString()\n        ret\n", "")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: the code ends without ret\n"),
                run(program("        ldstr \"x\"\n", "")));
        String struct = ".class public struct m.S {\n}\n";
        assertEquals(new Run(2, null, "", "vm0: m.App::main: VM0 does not run locals of structs yet, such as m.S\n"),
                run(program("        .locals (valuetype m.S s)\n        ret\n", "") + struct));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: VM0 does not run locals of structs yet, such as"
                + " reflect.io.Box<reflect.core.Int32>\n"), run(program("        .locals (valuetype reflect.io.Box<int> b)\n"
                + "        ret\n", "")));
        // VM0 finds the zero values of the locals of a method when the method first runs.
        assertEquals(new Run(0, null, "x\n", ""), run(program("        ldstr \"x\"\n" + PRINTLN + "        ret\n",
                "    .method static void unused() {\n        .locals (valuetype m.S s)\n        ret\n    }\n") + struct));
        // The main class loads before main runs, and its layout needs the zero value of each field.
        assertEquals(new Run(2, null, "", "vm0: m.App::s: VM0 does not run fields of structs yet, such as m.S\n"),
                run(program("        ret\n", "    .field valuetype m.S s\n") + struct));
        assertEquals(new Run(2, null, "", "vm0: m.App::s: VM0 does not run fields of structs yet, such as m.S\n"),
                run(program("        ret\n", "    .field static valuetype m.S s\n") + struct));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 0: VM0 does not run value types yet, such as"
                + " m.S\n"), run(program("        newobj void m.S::new()\n        pop\n        ret\n", "")
                + ".class public struct m.S {\n    .method public void new() {\n        ret\n    }\n}\n"));
        // Code that a verifier would reject: two integers where a call takes strings, and a stack deeper than
        // maxStack.
        Run cast = run(program("        ldc.i4 1\n        ldc.i4 2\n        call static reflect.core.String"
                + " reflect.core.String::concat(reflect.core.String, reflect.core.String)\n        ret\n", ""));
        assertEquals(2, cast.exitCode());
        assertTrue(cast.err().startsWith("vm0: m.App::main: instruction 2: the code is invalid:"
                + " java.lang.ClassCastException: "));
        Run deep = run(program("        .maxstack 0\n        ldstr \"x\"\n        ret\n", ""));
        assertEquals(2, deep.exitCode());
        assertTrue(deep.err().startsWith("vm0: m.App::main: instruction 0: the code is invalid:"
                + " java.lang.ArrayIndexOutOfBoundsException: "));
    }

    @Test
    public static void consoleWritesUtf8ToOneOfTwoDescriptors() throws Exception {
        String write = "        call static void reflect.io.Console::write(int, reflect.core.String)\n        ret\n";
        assertEquals(new Run(0, null, "", "e"), run(program("        ldc.i4 2\n        ldstr \"e\"\n" + write, "")));
        assertEquals(new Run(1, "reflect.io.IOException", "", "reflect.io.IOException: VM0 writes to file descriptors 1"
                + " and 2 only, not 3\n"), run(program("        ldc.i4 3\n        ldstr \"x\"\n" + write, "")));
        // A character outside ASCII, which the container's charset would change (VM-38), and an unpaired
        // surrogate, which UTF-8 cannot hold, so U+FFFD replaces it.
        assertEquals(new Run(0, null, "" + (char) 0xC4 + (char) 0xFFFD + "\n", ""),
                run(program("        ldstr \"\\u00C4\\uD800\"\n" + PRINTLN + "        ret\n", "")));
    }

    @Test
    public static void anIntegerDivisionByZeroIsAnArithmeticException() throws Exception {
        // Nothing catches it, so each one ends the run, after the line before it (VM-28).
        for (String division : List.of("ldc.i4 div.i32", "ldc.i4 rem.i32", "ldc.i8 div.i64", "ldc.i8 rem.i64")) {
            String load = division.split(" ")[0];
            String mnemonic = division.split(" ")[1];
            assertEquals(new Run(1, ARITHMETIC_EXCEPTION, mnemonic + "\n", ARITHMETIC_EXCEPTION + ": division by zero\n"),
                    run(program("        ldstr \"" + mnemonic + "\"\n" + PRINTLN + "        " + load + " 7\n        " + load
                    + " 0\n        " + mnemonic + "\n        pop\n        ret\n", "")));
        }
    }

    @Test
    public static void aCallBeyondTheLimitOfFramesThrowsStackOverflowError() throws Exception {
        // An unbounded recursion throws StackOverflowError at the call that would make frame 200,001, and nothing catches
        // it here, so it ends the run, after the line before it (VM-20).
        String down = "    .method static void down() {\n        call static void m.App::down()\n        ret\n    }\n";
        assertEquals(new Run(1, STACK_OVERFLOW_ERROR, "before\n", STACK_OVERFLOW_ERROR + ": the calls fill the 200000"
                + " frames of the stack of VM0\n"), run(program("        ldstr \"before\"\n" + PRINTLN
                + "        call static void m.App::down()\n        ret\n", down)));
        // The call of a static initializer is a call too: here the deepest frame catches the error of its call, then uses
        // m.B for the first time, and the error of the initializer's call fails m.B and passes to that use unchanged
        // (VM-07), which the frame below catches; then its own use of m.B gets an ExceptionInInitializerError with that
        // cause (VM-07), which nothing catches.
        String deepest = "    .method static void down() {\n        .try T H .catch reflect.core.StackOverflowError H X\n"
                + "    T:  call static void m.App::down()\n        leave X\n    H:  pop\n        ldsfld int m.B::x\n"
                + "        pop\n        leave X\n    X:  ret\n    }\n";
        assertEquals(new Run(1, EXCEPTION_IN_INITIALIZER_ERROR, "", EXCEPTION_IN_INITIALIZER_ERROR + ": "
                + STACK_OVERFLOW_ERROR + ": the calls fill the 200000 frames of the stack of VM0\n"), run(program(
                "        call static void m.App::down()\n        ldstr \"end\"\n" + PRINTLN + "        ret\n", deepest)
                + initializer("        ldstr \"init\"\n" + PRINTLN)));
    }

    @Test
    public static void anOverflowOfTheStackOfTheJvmStaysAFault() throws Exception {
        // The limit of frames keeps the JVM's StackOverflowError out of reach of calls, but not of VM0's own code, which
        // recurses over a cycle of base types (BC-26): that error stays the fault of VM-20.
        String cycle = ".class public m.A extends m.B {\n}\n.class public m.B extends m.A {\n}\n";
        assertEquals(new Run(1, STACK_OVERFLOW_ERROR, "before\n", STACK_OVERFLOW_ERROR + ": the calls fill the 256 MiB"
                + " stack of VM0\n"), run(program("        ldstr \"before\"\n" + PRINTLN + "        ldnull\n"
                + "        instanceof m.A\n        pop\n        ret\n", "") + cycle));
    }

    @Test
    public static void aBaseThatNamesItsClassAsATypeArgumentOverflowsTheStack() throws Exception {
        // When VM0 loads a class (VM-13), it loads the base before it keeps the class. So a valid class whose base
        // names it as a type argument recurses, as the cycle of base types does (VM-26). This test
        // changes when VM-26 is settled.
        String types = ".class public m.Base<T> {\n}\n.class public m.Foo extends m.Base<m.Foo> {\n}\n";
        assertEquals(new Run(1, STACK_OVERFLOW_ERROR, "before\n", STACK_OVERFLOW_ERROR + ": the calls fill the 256 MiB"
                + " stack of VM0\n"), run(program("        ldstr \"before\"\n" + PRINTLN + "        ldnull\n"
                + "        instanceof m.Foo\n        pop\n        ret\n", "") + types));
    }

    @Test
    public static void theRunCountsTheOpcodesThatItStarts() throws Exception {
        // A loop of two rounds, then a call: an opcode counts each time that it starts, in main and in f.
        String loop = "        .locals (int n)\n        ldc.i4 2\n        stloc n\n    LOOP:\n        ldloc n\n        brfalse END\n"
                + "        ldloc n\n        ldc.i4 1\n        sub.i32\n        stloc n\n        br LOOP\n    END:\n"
                + "        call static void m.App::f()\n        ret\n";
        assertEquals(Map.of(Opcode.LDC_I4, 3L, Opcode.STLOC, 3L, Opcode.LDLOC, 5L, Opcode.BRFALSE, 3L, Opcode.SUB_I32,
                2L, Opcode.BR, 2L, Opcode.CALL, 1L, Opcode.NOP, 1L, Opcode.RET, 2L), counts(program(loop,
                "    .method static void f() {\n        nop\n        ret\n    }\n")));
        // An instruction that stops VM0 counts too, and a two-byte opcode by its own number.
        assertEquals(Map.of(Opcode.LDC_I4, 2L, Opcode.ADD_OVF_I32, 1L), counts(program("        ldc.i4 1\n"
                + "        ldc.i4 2\n        add.ovf.i32\n        pop\n        ret\n", "")));
    }

    @Test
    public static void anErrorOfTheRunReachesTheCaller() throws Exception {
        // main runs on a thread of its own (VM-20); an error that ends it, such as OutOfMemoryError, reaches the
        // caller of run unchanged.
        var error = new AssertionError("from the module source");
        byte[] module = assemble(program("        ret\n", ""));
        var out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(error, assertThrows(AssertionError.class, () -> Vm.run(new ModuleData("m.rflc", module),
                name -> {
                    throw error;
                }, null, List.of(), out, out)));
    }

    @Test
    public static void aNullReceiverIsANullPointerException() throws Exception {
        // A local of a class type starts at null (BC-17). ldfld and stfld check their object (BC-14), and call
        // of an instance method its receiver (BC-14).
        String point = ".class public m.P {\n    .field public int x\n    .method public void f() {\n        ret\n    }\n}\n";
        String load = "        .locals (m.P p)\n        ldloc p\n";
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": ldfld int m.P::x: the receiver is"
                + " null\n"), run(program(load + "        ldfld int m.P::x\n        pop\n        ret\n", "") + point));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": stfld int m.P::x: the receiver is"
                + " null\n"), run(program(load + "        ldc.i4 1\n        stfld int m.P::x\n        ret\n", "") + point));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": call void m.P::f(): the receiver"
                + " is null\n"), run(program(load + "        call void m.P::f()\n        ret\n", "") + point));
        // getclass reads the run-time type of its object (VM-34).
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": getclass: the object is null\n"),
                run(program(load + "        getclass\n        pop\n        ret\n", "") + point));
    }

    @Test
    public static void ldtypeAndGetclassNeedReflectCoreClass() throws Exception {
        // VM0 needs reflect.core.Class, whose objects are the class objects of the types, as it needs
        // reflect.core.Object (BC-15, VM-34).
        String lib = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"));
        int start = lib.indexOf(".class public final reflect.core.Class<T>");
        Map<String, String> core = Map.of("reflect.core", lib.substring(0, start) + lib.substring(lib.indexOf("\n}\n", start)
                + 3));
        assertEquals(new Run(2, null, "", "vm0: ldtype needs reflect.core.Class, which the module graph does not hold\n"),
                run(program("        ldtype m.App\n        pop\n        ret\n", ""), null, core));
        assertEquals(new Run(2, null, "", "vm0: getclass needs reflect.core.Class, which the module graph does not hold\n"),
                run(program("        ldstr \"x\"\n        getclass\n        pop\n        ret\n", ""), null, core));
    }

    @Test
    public static void newobjNamesAConstructorOfAClass() throws Exception {
        // What newobj names is checked when it links (VM-16); a violation is a TypeLoadError (VM-16).
        String types = ".class public abstract m.Shape {\n    .method public void new() {\n        ret\n    }\n}\n"
                + ".class public interface m.I {\n    .method public void new() {\n        ret\n    }\n}\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": newobj names static void m.App::f(), which is"
                + " not a constructor\n"), run(program("        newobj static void m.App::f()\n        pop\n        ret\n",
                "    .method static void f() {\n        ret\n    }\n")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": newobj names a constructor of the abstract class"
                + " m.Shape\n"), run(program("        newobj void m.Shape::new()\n        pop\n        ret\n", "") + types));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": newobj names a constructor of the interface"
                + " m.I\n"), run(program("        newobj void m.I::new()\n        pop\n        ret\n", "") + types));
    }

    @Test
    public static void ldfldAndStfldNameInstanceFields() throws Exception {
        // A static field there is a link error (VM-16), found before the object.
        String count = "    .field static int count\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldfld names the static field int m.App::count\n"),
                run(program("        ldstr \"x\"\n        ldfld int m.App::count\n        pop\n        ret\n", count)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": stfld names the static field int m.App::count\n"),
                run(program("        ldstr \"x\"\n        ldc.i4 1\n        stfld int m.App::count\n        ret\n", count)));
    }

    @Test
    public static void ldsfldAndStsfldNameStaticFields() throws Exception {
        // An instance field there is a link error (VM-16).
        String x = "    .field int x\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldsfld names the instance field int m.App::x\n"),
                run(program("        ldsfld int m.App::x\n        pop\n        ret\n", x)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": stsfld names the instance field int m.App::x\n"),
                run(program("        ldc.i4 1\n        stsfld int m.App::x\n        ret\n", x)));
    }

    @Test
    public static void ldconstNamesAConstFieldAndLdsfldAndStsfldTheOthers() throws Exception {
        // ldconst reads the Constant row of a const field, and ldsfld and stsfld the storage of a static field that
        // is not const; a violation is a link error (VM-07, VM-16).
        String fields = "    .field static const int K = 1\n    .field static int count\n    .field int x\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldconst names int m.App::count, which is not"
                + " const\n"), run(program("        ldconst int m.App::count\n        pop\n        ret\n", fields)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldconst names int m.App::x, which is not"
                + " const\n"), run(program("        ldconst int m.App::x\n        pop\n        ret\n", fields)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldsfld names the const field int m.App::K\n"),
                run(program("        ldsfld int m.App::K\n        pop\n        ret\n", fields)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": stsfld names the const field int m.App::K\n"),
                run(program("        ldc.i4 2\n        stsfld int m.App::K\n        ret\n", fields)));
    }

    @Test
    public static void theFirstUseOfAFailedClassGetsWhatEndedItsInitializer() throws Exception {
        // An exception, raised or thrown, or an error ends the initializer, and the class fails with it as the cause: the
        // first use gets an ExceptionInInitializerError with the text of the cause as its message, or the error unchanged
        // (VM-07). Runtime.exit ends the run (EXC-07).
        String use = "        ldstr \"before\"\n" + PRINTLN + "        ldsfld int m.B::x\n        pop\n        ret\n";
        String eiie = EXCEPTION_IN_INITIALIZER_ERROR;
        assertEquals(new Run(1, eiie, "before\n", eiie + ": " + ARITHMETIC_EXCEPTION + ": division by zero\n"),
                run(program(use, "") + initializer("        ldc.i4 1\n        ldc.i4 0\n        div.i32\n        pop\n")));
        String boom = "        ldstr \"boom\"\n        newobj void reflect.core.%s::new(reflect.core.String?)\n        throw\n";
        assertEquals(new Run(1, eiie, "before\n", eiie + ": reflect.core.RuntimeException: boom\n"),
                run(program(use, "") + initializer(boom.formatted("RuntimeException"))));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "before\n", TYPE_LOAD_ERROR + ": boom\n"),
                run(program(use, "") + initializer(boom.formatted("TypeLoadError"))));
        assertEquals(new Run(1, eiie, "before\n", eiie + ": reflect.io.IOException: VM0 writes to file descriptors 1 and"
                + " 2 only, not 3\n"), run(program(use, "") + initializer("        ldc.i4 3\n        ldstr \"x\"\n"
                + "        call static void reflect.io.Console::write(int, reflect.core.String)\n")));
        assertEquals(new Run(1, eiie, "before\n", eiie + ": " + NULL_POINTER_EXCEPTION + ": ldfld int m.B::y: the receiver"
                + " is null\n"), run(program(use, "") + initializer("        .locals (m.B b)\n        ldloc b\n"
                + "        ldfld int m.B::y\n        pop\n")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "before\n", TYPE_LOAD_ERROR + ": the module reflect.io defines no method"
                + " static void reflect.io.Console::missing()\n"), run(program(use, "")
                + initializer("        call static void reflect.io.Console::missing()\n")));
        assertEquals(new Run(1, STACK_OVERFLOW_ERROR, "before\n", STACK_OVERFLOW_ERROR + ": the calls fill the 200000"
                + " frames of the stack of VM0\n"), run(program(use, "") + initializer("        call static void m.B::down()\n")
                .replace("}\n}\n", "}\n    .method static void down() {\n        call static void m.B::down()\n"
                + "        ret\n    }\n}\n")));
        assertEquals(new Run(5, null, "before\n", ""), run(program(use, "") + initializer("        ldc.i4 5\n"
                + "        call static void reflect.core.Runtime::exit(int)\n")));
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "before\n", ABSTRACT_MEMBER_ERROR + ": a call reaches the abstract"
                + " method static void m.B::f()\n"), run(program(use, "") + initializer("        call static void m.B::f()\n")
                .replace("}\n}\n", "}\n    .method static abstract void f() {\n    }\n}\n")));
        // The error of a failed initializer passes through the initializer that started it, unchanged.
        String chain = initializer("        ldsfld int m.C::z\n        pop\n") + ".class public m.C {\n"
                + "    .field static int z\n    .method static void static() {\n        ldc.i4 1\n        ldc.i4 0\n"
                + "        div.i32\n        pop\n        ret\n    }\n}\n";
        assertEquals(new Run(1, eiie, "before\n", eiie + ": " + ARITHMETIC_EXCEPTION + ": division by zero\n"),
                run(program(use, "") + chain));
    }

    @Test
    public static void everyLaterUseOfAFailedClassGetsANewExceptionInInitializerError() throws Exception {
        // The initializer of a failed class does not run again, and every later use gets an ExceptionInInitializerError
        // with the same cause, after an error too (VM-07); here main catches the first use, and not the second.
        String twice = "        .try T H .catch reflect.core.Throwable H X\n    T:  ldsfld int m.%1$s\n        pop\n"
                + "        leave X\n    H:  " + PRINTLN.strip() + "\n        leave X\n    X:  ldsfld int m.%1$s\n        pop\n"
                + "        ret\n";
        String boom = "        ldstr \"init\"\n" + PRINTLN + "        ldstr \"boom\"\n"
                + "        newobj void reflect.core.%s::new(reflect.core.String?)\n        throw\n";
        String exception = EXCEPTION_IN_INITIALIZER_ERROR + ": reflect.core.RuntimeException: boom\n";
        assertEquals(new Run(1, EXCEPTION_IN_INITIALIZER_ERROR, "init\n" + exception, exception), run(program(
                twice.formatted("B::x"), "") + initializer(boom.formatted("RuntimeException"))));
        String error = EXCEPTION_IN_INITIALIZER_ERROR + ": " + TYPE_LOAD_ERROR + ": boom\n";
        assertEquals(new Run(1, EXCEPTION_IN_INITIALIZER_ERROR, "init\n" + TYPE_LOAD_ERROR + ": boom\n", error),
                run(program(twice.formatted("B::x"), "") + initializer(boom.formatted("TypeLoadError"))));
        // A class whose base class fails has failed with the cause of its base, not with what its first use got.
        String sub = ".class public m.S extends m.B {\n    .field static int s\n    .method static void static() {\n"
                + "        ldstr \"init S\"\n" + PRINTLN + "        ret\n    }\n}\n";
        assertEquals(new Run(1, EXCEPTION_IN_INITIALIZER_ERROR, "init\n" + exception, exception), run(program(
                twice.formatted("S::s"), "") + initializer(boom.formatted("RuntimeException")) + sub));
    }

    // A class m.B with the static field x, the instance field y, and a static initializer with this code.
    private static String initializer(String code) {
        return ".class public m.B {\n    .field static int x\n    .field int y\n    .method static void static() {\n"
                + code + "        ret\n    }\n}\n";
    }

    @Test
    public static void aReceiverOfAnotherClassIsInvalidCode() throws Exception {
        // A verifier rejects these (BC-07), and VM0, which has none, stops when it meets them (VM-29).
        String classes = ".class public m.A {\n    .field public int x\n    .method public void f() {\n        ret\n    }\n}\n"
                + ".class public m.B {\n    .method public void new() {\n        ldarg 0\n"
                + "        call void reflect.core.Object::new()\n        ret\n    }\n}\n";
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: the receiver of ldfld int"
                + " m.A::x is not a m.A\n"), run(program("        newobj void m.B::new()\n        ldfld int m.A::x\n"
                + "        pop\n        ret\n", "") + classes));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: the receiver of call void"
                + " m.A::f() is not a m.A\n"), run(program("        ldstr \"x\"\n        call void m.A::f()\n        ret\n", "")
                + classes));
    }

    @Test
    public static void aNumberWhereAReferenceStandsIsInvalidCode() throws Exception {
        // A verifier rejects these (BC-07), and VM0 stops when it meets them (VM-29).
        String invalid = "vm0: m.App::main: instruction %d: the code is invalid: a number stands where a reference does\n";
        assertEquals(new Run(2, null, "", invalid.formatted(1)), run(program("        ldc.i4 0\n        brnull L\n"
                + "    L:\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1)), run(program("        ldc.i4 0\n        brnonnull L\n"
                + "    L:\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(2)), run(program("        ldnull\n        ldc.i8 0\n"
                + "        ceq.ref\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(2)), run(program("        ldc.r4 0\n        ldnull\n"
                + "        ceq.ref\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1)), run(program("        ldc.i4 0\n        instanceof m.App\n"
                + "        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1)), run(program("        ldc.i4 0\n        castclass m.App\n"
                + "        pop\n        ret\n", "")));
    }

    @Test
    public static void aFailedCastNamesBothTypes() throws Exception {
        // castclass throws NullPointerException for null and a non-null type, and ClassCastException for a
        // reference of another type (NUL-05, BC-14).
        String classes = type("m.A", "") + type("m.B", "");
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": null cannot be cast to m.A\n"),
                run(program("        ldnull\n        castclass m.A\n        pop\n        ret\n", "") + classes));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": m.B cannot be cast to m.A?\n"),
                run(program("        newobj void m.B::new()\n        castclass m.A?\n        pop\n        ret\n", "")
                + classes));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.String cannot be cast to"
                + " m.A\n"), run(program("        ldstr \"x\"\n        castclass m.A\n        pop\n        ret\n", "")
                + classes));
    }

    @Test
    public static void aTypeTestLinksItsTypeButInitializesNoClass() throws Exception {
        // A type test is no active use (VM-07), so the initializer of m.B does not run; the type that it names links
        // at its first execution (VM-16).
        String b = ".class public m.B {\n    .method static void static() {\n        ldstr \"init\"\n" + PRINTLN
                + "        ret\n    }\n}\n";
        assertEquals(new Run(0, null, "0\n", ""), run(program("        ldnull\n        castclass m.B?\n"
                + "        instanceof m.B\n        call static reflect.core.String reflect.core.String::valueOf(int)\n"
                + PRINTLN + "        ret\n", "") + b));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no type"
                + " reflect.core.Missing\n"), run(program("        ldnull\n        instanceof reflect.core.Missing\n"
                + "        pop\n        ret\n", "")));
    }

    @Test
    public static void typeTestsOfOtherTypesWaitForTheirStages() throws Exception {
        // VM0 tests classes, interfaces, instantiations, type parameters and array types, and their nullable forms; the
        // structs arrive in v0.4 (bytecode.md §3.1, VM-32, BC-04). A type parameter names the struct of its type
        // argument in the test.
        assertEquals(new Run(2, null, "", "vm0: m.Box<m.S>::test: instruction 1: VM0 does not run type tests of structs yet,"
                + " such as m.S\n"), run(program("        call static void m.Box<m.S>::test()\n        ret\n", "")
                + ".class public m.Box<T> {\n    .method public static void test() {\n"
                + "        ldnull\n        instanceof !0\n        pop\n        ret\n    }\n}\n"
                + ".class public struct m.S {\n}\n"));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run type tests of structs yet,"
                + " such as m.P\n"), run(program("        ldnull\n        instanceof m.P\n        pop\n        ret\n", "")
                + ".class public struct m.P {\n}\n"));
    }

    @Test
    public static void aTypeTestWithWildcardsWaitsForItsStages() throws Exception {
        // A type test with wildcards is a pattern (GEN-04, VM-36). VM0 runs its test of a class, but newobj and member
        // access through a type with wildcards wait for v0.1 (GEN-13), and a test of a struct waits for v0.4.
        // A wildcard inside a type argument, such as m.Box<m.Box<?>>, waits for v0.1 too (VM-27).
        String box = type("m.Box<T>", "");
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run ? yet\n"),
                run(program("        newobj void m.Box<?>::new()\n        pop\n        ret\n", "") + box));
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run ? yet\n"), run(program("        ldnull\n"
                + "        instanceof m.Box<m.Box<?>>\n        pop\n        ret\n", "") + box));
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run ? yet\n"), run(program(
                "        newobj void m.Box<m.Box<?>>::new()\n        pop\n        ret\n", "") + box));
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run ? yet\n"), run(program("        ldnull\n"
                + "        ldfld reflect.core.Object? m.Box<?>::item\n        pop\n        ret\n", "")
                + type("m.Box<T>", "    .field public reflect.core.Object? item\n")));
        String struct = ".class public struct m.S<T> {\n}\n";
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: VM0 does not run type tests of structs yet,"
                + " such as m.S<?>\n"), run(program("        ldnull\n        instanceof m.S<?>\n        pop\n"
                + "        ret\n", "") + struct));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": castclass names m.S<?>, which is a value"
                + " type, to which unbox casts (TYP-03, VM-33)\n"), run(program("        ldnull\n"
                + "        castclass m.S<?>\n        pop\n        ret\n", "") + struct));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION
                + ": null cannot be cast to m.Box<?>\n"), run(program("        ldnull\n        castclass m.Box<?>\n"
                + "        pop\n        ret\n", "") + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.String cannot be cast"
                + " to m.Box<?>?\n"), run(program("        ldstr \"x\"\n        castclass m.Box<?>?\n        pop\n"
                + "        ret\n", "") + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": m.Box<reflect.core.Int32> cannot be"
                + " cast to m.Box<? extends reflect.core.String>\n"), run(program("        newobj void m.Box<int>::new()\n"
                + "        castclass m.Box<? extends reflect.core.String>\n        pop\n        ret\n", "") + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": m.Box<reflect.core.String> cannot"
                + " be cast to m.Box<? super reflect.core.Object>\n"), run(program("        newobj void"
                + " m.Box<reflect.core.String>::new()\n        castclass m.Box<? super reflect.core.Object>\n"
                + "        pop\n        ret\n", "") + box));
        // The generic type of a pattern loads as a type does, so its native stops the test (LIB-03).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module m declares the native void"
                + " m.N::f(), but only trusted modules declare natives (LIB-03)\n"), run(program("        ldnull\n"
                + "        instanceof m.N<?>\n        pop\n        ret\n", "")
                + type("m.N<T>", "    .method public native void f() {\n    }\n")));
        // VM0 checks the arity of a type of another module (BC-03, VM-13), so this test replaces reflect.io with a copy
        // that holds a class with one type parameter.
        String io = Files.readString(Path.of("tests/bytecode/lib/reflect.io.rfla")) + type("reflect.io.Pair<T>", "");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": reflect.io.Pair<?, ?> gives reflect.io.Pair 2"
                + " type arguments, but it has 1 type parameters (BC-03)\n"), run(program("        ldnull\n"
                + "        instanceof reflect.io.Pair<?, ?>\n        pop\n        ret\n", ""), null, Map.of("reflect.io", io)));
    }

    @Test
    public static void castclassOfAValueTypeIsALinkError() throws Exception {
        // unbox is the cast to a value type (TYP-03), so castclass of one is a link error (VM-33).
        String castclass = TYPE_LOAD_ERROR + ": castclass names %s, which is a value type, to which unbox casts (TYP-03,"
                + " VM-33)\n";
        String types = ".class public enum m.E : int {\n}\n.class public struct m.S {\n}\n";
        for (String type : List.of("int", "[reflect.core]reflect.core.Int32", "valuetype m.E", "m.S")) {
            String name = type.equals("int") || type.startsWith("[") ? "reflect.core.Int32" : type.replace("valuetype ", "");
            assertEquals(new Run(1, TYPE_LOAD_ERROR, "", castclass.formatted(name)), run(program("        ldnull\n"
                    + "        castclass " + type + "\n        pop\n        ret\n", "") + types));
        }
        // A type parameter is a link error too, when its type argument is a value type (BC-04).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", castclass.formatted("reflect.core.Int32")), run(program(
                "        call static void m.Box<int>::test()\n        ret\n", "") + ".class public m.Box<T> {\n"
                + "    .method public static void test() {\n        ldnull\n        castclass !0\n        pop\n        ret\n"
                + "    }\n}\n"));
        // A failed cast of a box names its value type, and an interface call on a box stops VM0 until v0.4 (VM-33).
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": m.E cannot be cast to"
                + " reflect.core.String\n"), run(program("        ldc.i4 7\n        box valuetype m.E\n"
                + "        castclass reflect.core.String\n        pop\n        ret\n", "") + types));
        String named = ".class public interface m.I {\n    .method public virtual void f() {\n        ret\n    }\n}\n"
                + ".class public enum m.F : int implements m.I {\n}\n";
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run interface calls on boxes yet, such as void m.I::f() on a"
                + " m.F\n"), run(program("        ldc.i4 7\n        box valuetype m.F\n        callvirt void m.I::f()\n"
                + "        ret\n", "") + named));
    }

    @Test
    public static void parameterCastsAndElementsCheckTheirTypeArguments() throws Exception {
        // A type parameter checks like its type argument: null is a NullPointerException for a type that is not nullable,
        // and a value of another type is a ClassCastException (NUL-05, VM-33, BC-04).
        String box = ".class public m.Box<T> {\n    .method public static void unbox(reflect.core.Object? value) {\n"
                + "        ldarg value\n        unbox !0\n        pop\n        ret\n    }\n"
                + "    .method public static void cast(reflect.core.Object? value) {\n"
                + "        ldarg value\n        castclass !0\n        pop\n        ret\n    }\n}\n";
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": null cannot be cast to"
                + " reflect.core.Int32\n"), run(program("        ldnull\n"
                + "        call static void m.Box<int>::unbox(reflect.core.Object?)\n        ret\n", "") + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.String cannot be cast to"
                + " reflect.core.Int32\n"), run(program("        ldstr \"7\"\n"
                + "        call static void m.Box<int>::unbox(reflect.core.Object?)\n        ret\n", "") + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.Int32 cannot be cast to"
                + " reflect.core.String\n"), run(program("        ldc.i4 7\n        box int\n"
                + "        call static void m.Box<reflect.core.String>::unbox(reflect.core.Object?)\n        ret\n", "")
                + box));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": null cannot be cast to"
                + " reflect.core.String\n"), run(program("        ldnull\n"
                + "        call static void m.Box<reflect.core.String>::cast(reflect.core.Object?)\n        ret\n", "")
                + box));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.Int32 cannot be cast to"
                + " reflect.core.String\n"), run(program("        ldc.i4 7\n        box int\n"
                + "        call static void m.Box<reflect.core.String>::cast(reflect.core.Object?)\n        ret\n", "")
                + box));
        // null passes to a nullable type argument (NUL-05, BC-04).
        assertEquals(new Run(0, null, "", ""), run(program("        ldnull\n"
                + "        call static void m.Box<reflect.core.String?>::cast(reflect.core.Object?)\n        ret\n", "")
                + box));
        // An element of a type parameter has the storage of its type argument. An index outside the array is an
        // IndexOutOfBoundsException, and a null array is a NullPointerException (BC-14, VM-32, BC-04).
        String elements = ".class public m.Box<T> {\n    .method public static void load() {\n        ldc.i4 2\n"
                + "        newarr !0\n        ldc.i4 2\n        ldelem !0\n        pop\n        ret\n    }\n"
                + "    .method public static void store() {\n        ldnull\n        ldc.i4 0\n        ldc.i4 7\n"
                + "        stelem !0\n        ret\n    }\n}\n";
        assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", INDEX_OUT_OF_BOUNDS_EXCEPTION
                + ": ldelem: index 2 out of bounds for length 2\n"), run(program(
                "        call static void m.Box<int>::load()\n        ret\n", "") + elements));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": stelem: the array is null\n"),
                run(program("        call static void m.Box<int>::store()\n        ret\n", "") + elements));
        // The nullable form of a value type argument waits for the nullable wrapper, at box, unbox, a type test, a cast
        // and an element (BC-04). The stop comes from closed, so its message has no instruction prefix.
        String nullable = "vm0: VM0 does not run the nullable form of a value type yet, such as reflect.core.Int32?\n";
        for (String use : List.of("box !0?", "unbox !0?", "instanceof !0?", "castclass !0?")) {
            assertEquals(new Run(2, null, "", nullable), run(program("        call static void m.Box<int>::test()\n"
                    + "        ret\n", "") + ".class public m.Box<T> {\n    .method public static void test() {\n"
                    + "        ldnull\n        " + use + "\n        pop\n        ret\n    }\n}\n"));
        }
        assertEquals(new Run(2, null, "", nullable), run(program("        call static void m.Box<int>::test()\n"
                + "        ret\n", "") + ".class public m.Box<T> {\n    .method public static void test() {\n"
                + "        ldnull\n        ldc.i4 0\n        ldelem !0?\n        pop\n        ret\n    }\n}\n"));
        assertEquals(new Run(2, null, "", nullable), run(program("        call static void m.Box<int>::test()\n"
                + "        ret\n", "") + ".class public m.Box<T> {\n    .method public static void test() {\n"
                + "        ldnull\n        ldc.i4 0\n        ldc.i4 7\n        stelem !0?\n        ret\n    }\n}\n"));
    }

    @Test
    public static void anArrayInstructionChecksItsArray() throws Exception {
        // Every dereference checks null (BC-14).
        String none = "        .locals (int[]? a)\n        ldloc a\n";
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": ldlen: the array is null\n"),
                run(program(none + "        ldlen\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": ldelem.i32: the array is null\n"),
                run(program(none + "        ldc.i4 0\n        ldelem.i32\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": stelem.f64: the array is null\n"),
                run(program(none + "        ldc.i4 0\n        ldc.r8 1\n        stelem.f64\n        ret\n", "")));
        // An element instruction names the storage kind of the elements (VM-32); another kind, and a value that is no
        // array, are code that a verifier would reject (VM-29).
        String invalid = "vm0: m.App::main: instruction %d: the code is invalid: %s\n";
        assertEquals(new Run(2, null, "", invalid.formatted(3, "ldelem.i32 does not take a reflect.core.Int64[]")),
                run(program("        ldc.i4 1\n        newarr long\n        ldc.i4 0\n        ldelem.i32\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(4, "stelem.i16 does not take a reflect.core.Boolean[]")),
                run(program("        ldc.i4 1\n        newarr boolean\n        ldc.i4 0\n        ldc.i4 1\n        stelem.i16\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(3, "ldelem.u16 does not take a reflect.core.UInt8[]")),
                run(program("        ldc.i4 1\n        newarr ubyte\n        ldc.i4 0\n        ldelem.u16\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(4, "stelem.f32 does not take a reflect.core.Float64[]")),
                run(program("        ldc.i4 1\n        newarr double\n        ldc.i4 0\n        ldc.r4 1\n        stelem.f32\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1, "ldlen takes an array, not a reflect.core.String")),
                run(program("        ldstr \"x\"\n        ldlen\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1, "ldlen takes an array, not a number")),
                run(program("        ldc.i4 1\n        ldlen\n        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(3, "ldelem.ref does not take a reflect.core.Int32[]")),
                run(program("        ldc.i4 1\n        newarr int\n        ldc.i4 0\n        ldelem.ref\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(4, "stelem.i32 does not take a reflect.core.String?[]")),
                run(program("        ldc.i4 1\n        newarr reflect.core.String?\n        ldc.i4 0\n        ldc.i4 1\n"
                + "        stelem.i32\n        ret\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(4, "a number stands where a reference does")),
                run(program("        ldc.i4 1\n        newarr reflect.core.Object?\n        ldc.i4 0\n        ldc.i4 7\n"
                + "        stelem.ref\n        ret\n", "")));
        // Until v0.4, VM0 does not run arrays of structs.
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run arrays of structs yet, such as m.P\n"),
                run(program("        ldc.i4 1\n        newarr m.P\n        pop\n        ret\n", "")
                + ".class public struct m.P {\n}\n"));
    }

    @Test
    public static void anIndexOutsideTheArrayIsAnIndexOutOfBoundsException() throws Exception {
        // ldelem and stelem check the index against the length (BC-14, VM-32).
        String fault = INDEX_OUT_OF_BOUNDS_EXCEPTION + ": %s: index %d out of bounds for length %d\n";
        assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", fault.formatted("ldelem.i32", 2, 2)),
                run(program("        ldc.i4 2\n        newarr int\n        ldc.i4 2\n        ldelem.i32\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", fault.formatted("stelem.ref", -1, 2)),
                run(program("        ldc.i4 2\n        newarr reflect.core.String\n        ldc.i4 -1\n        ldstr \"x\"\n"
                + "        stelem.ref\n        ret\n", "")));
        assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", fault.formatted("ldelem.u8", 0, 0)),
                run(program("        ldc.i4 0\n        newarr boolean\n        ldc.i4 0\n        ldelem.u8\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", fault.formatted("stelem.i64", Integer.MIN_VALUE, 1)),
                run(program("        ldc.i4 1\n        newarr long\n        ldc.i4 -2147483648\n        ldc.i8 7\n"
                + "        stelem.i64\n        ret\n", "")));
        // The JVM checks the array before the index, and a verifier the kind of its elements.
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": ldelem.i16: the array is null\n"),
                run(program("        .locals (short[]? a)\n        ldloc a\n        ldc.i4 5\n        ldelem.i16\n"
                + "        pop\n        ret\n", "")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 4: the code is invalid: stelem.f32 does not take"
                + " a reflect.core.Float64[]\n"), run(program("        ldc.i4 1\n        newarr double\n        ldc.i4 5\n"
                + "        ldc.r4 1\n        stelem.f32\n        ret\n", "")));
    }

    @Test
    public static void aNegativeLengthIsANegativeArraySizeException() throws Exception {
        // newarr links its element type, then checks its length (BC-14, VM-32).
        assertEquals(new Run(1, NEGATIVE_ARRAY_SIZE_EXCEPTION, "", NEGATIVE_ARRAY_SIZE_EXCEPTION + ": newarr: the length -1"
                + " is negative\n"), run(program("        ldc.i4 -1\n        newarr int\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, NEGATIVE_ARRAY_SIZE_EXCEPTION, "", NEGATIVE_ARRAY_SIZE_EXCEPTION + ": newarr: the length"
                + " -2147483648 is negative\n"), run(program("        ldc.i4 -2147483648\n"
                + "        newarr reflect.core.String?[]\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.io defines no type"
                + " reflect.io.Missing\n"), run(program("        ldc.i4 -1\n        newarr reflect.io.Missing\n        pop\n"
                + "        ret\n", "")));
    }

    @Test
    public static void anEnumOfAnotherModuleKeepsTheValuesOfItsBackingType() throws Exception {
        // A field or a local of an enum keeps the values of its backing type (DAT-05, VM-33), which VM0 reads from the
        // module that defines the enum, when the class of the field loads or the method of the local first runs.
        String io = Files.readString(Path.of("tests/bytecode/lib/reflect.io.rfla"))
                + "\n.class public enum reflect.io.Mode : short {\n}\n\n.class public enum reflect.io.Size : ulong {\n}\n";
        String main = "        .locals (valuetype reflect.io.Mode mode, valuetype reflect.io.Size size)\n"
                + "        ldloc mode\n        call static reflect.core.String reflect.core.String::valueOf(int)\n" + PRINTLN
                + "        ldloc size\n        call static reflect.core.String reflect.core.String::valueOf(long)\n"
                + PRINTLN + "        ldc.i4 32768\n        stsfld valuetype reflect.io.Mode m.App::mode\n"
                + "        ldsfld valuetype reflect.io.Mode m.App::mode\n"
                + "        call static reflect.core.String reflect.core.String::valueOf(int)\n" + PRINTLN + "        ret\n";
        assertEquals(new Run(0, null, "0\n0\n-32768\n", ""), run(program(main,
                "    .field static valuetype reflect.io.Mode mode\n"), null, Map.of("reflect.io", io)));
        String missing = TYPE_LOAD_ERROR + ": the module reflect.io defines no type reflect.io.Missing\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", missing), run(program(
                "        .locals (valuetype reflect.io.Missing m)\n        ret\n", "")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", missing), run(program("        ret\n",
                "    .field static valuetype reflect.io.Missing m\n")));
        // The arrays of an enum take the storage kind of its backing type (VM-32), and an element instruction of
        // another kind is code that a verifier would reject (VM-29).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 3: the code is invalid: ldelem.i32 does not take"
                + " a m.E[]\n"), run(program("        ldc.i4 1\n        newarr valuetype m.E\n        ldc.i4 0\n"
                + "        ldelem.i32\n        pop\n        ret\n", "") + ".class public enum m.E : byte {\n}\n"));
    }

    @Test
    public static void ldconstChecksTheBackingTypeOfAnEnumOfAnotherModule() throws Exception {
        // A reader knows the backing type of the enums of its module only, so VM0 checks that of an enum of another
        // module when ldconst links (bytecode.md §3.1), and pushes the backing integer.
        String io = Files.readString(Path.of("tests/bytecode/lib/reflect.io.rfla"))
                + "\n.class public enum reflect.io.Mode : short {\n"
                + "    .field public static const valuetype reflect.io.Mode RAW = short -2\n}\n";
        String text = "        call static reflect.core.String reflect.core.String::valueOf(int)\n" + PRINTLN;
        String fields = "    .field static const valuetype reflect.io.Mode SAME = reflect.core.Int16 7\n"
                + "    .field static const valuetype reflect.io.Mode WIDE = int 7\n";
        assertEquals(new Run(0, null, "-2\n7\n", ""), run(program("        ldconst valuetype reflect.io.Mode"
                + " reflect.io.Mode::RAW\n" + text + "        ldconst valuetype reflect.io.Mode m.App::SAME\n" + text
                + "        ret\n", fields), null, Map.of("reflect.io", io)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": ldconst names valuetype reflect.io.Mode"
                + " m.App::WIDE, whose Constant states the backing type reflect.core.Int32, but that of reflect.io.Mode is"
                + " reflect.core.Int16 (bytecode.md §3.1)\n"),
                run(program("        ldconst valuetype reflect.io.Mode m.App::WIDE\n"
                + "        pop\n        ret\n", fields), null, Map.of("reflect.io", io)));
    }

    @Test
    public static void boxAndUnboxNameAValueType() throws Exception {
        // box and unbox name a primitive, its struct or an enum (VM-33); another type is a link error, and other
        // structs wait for v0.4.
        String notValue = TYPE_LOAD_ERROR + ": %s names %s, which is not a value type (VM-33)\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", notValue.formatted("box", "reflect.core.String")), run(program(
                "        ldstr \"x\"\n        box reflect.core.String\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", notValue.formatted("unbox", "reflect.core.Int32[]")), run(program(
                "        ldnull\n        unbox int[]\n        pop\n        ret\n", "")));
        String structs = "vm0: m.App::main: instruction 1: VM0 does not run boxes of structs yet, such as ";
        assertEquals(new Run(2, null, "", structs + "m.S\n"), run(program("        ldnull\n        unbox m.S\n        pop\n"
                + "        ret\n", "") + ".class public struct m.S {\n}\n"));
        assertEquals(new Run(2, null, "", structs + "reflect.io.Box<reflect.core.Int32>\n"), run(program("        ldnull\n"
                + "        unbox valuetype reflect.io.Box<int>\n        pop\n        ret\n", "")));
        // The struct of a primitive is the run-time type of its boxes, which VM0 needs as it needs reflect.core.Object.
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla")).replace(
                ".class public struct reflect.core.Int32 ", ".class public struct reflect.core.Int32x ");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": box int needs reflect.core.Int32, which the module"
                + " graph does not hold\n"), run(program("        ldc.i4 1\n        box int\n        pop\n        ret\n", ""),
                null, Map.of("reflect.core", core)));
    }

    @Test
    public static void unboxTakesABoxOfExactlyItsType() throws Exception {
        // unbox throws NullPointerException for null and ClassCastException for any reference but a box of exactly
        // its type (VM-33).
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": null cannot be cast to"
                + " reflect.core.Int32\n"), run(program("        ldnull\n        unbox int\n        pop\n        ret\n", "")));
        String cast = CLASS_CAST_EXCEPTION + ": %s cannot be cast to %s\n";
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", cast.formatted("reflect.core.String", "reflect.core.Int32")),
                run(program("        ldstr \"7\"\n        unbox int\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", cast.formatted("reflect.core.Int64", "reflect.core.Int32")),
                run(program("        ldc.i8 7\n        box long\n        unbox int\n        pop\n        ret\n", "")));
        String level = ".class public enum m.E : int {\n}\n";
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", cast.formatted("m.E", "reflect.core.Int32")), run(program(
                "        ldc.i4 7\n        box valuetype m.E\n        unbox int\n        pop\n        ret\n", "") + level));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", cast.formatted("reflect.core.Int32", "m.E")), run(program(
                "        ldc.i4 7\n        box int\n        unbox valuetype m.E\n        pop\n        ret\n", "") + level));
        // A number is code that a verifier would reject (VM-29).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: a number stands where a"
                + " reference does\n"), run(program("        ldc.i4 7\n        unbox int\n        pop\n        ret\n", "")));
    }

    @Test
    public static void charAtChecksItsIndex() throws Exception {
        // An index outside the string is an IndexOutOfBoundsException (NUM-05).
        String fault = INDEX_OUT_OF_BOUNDS_EXCEPTION + ": charAt: index %d out of bounds for length %d\n";
        for (String text : List.of("abc -1 3", "abc 3 3", "_ 0 0")) {
            String[] parts = text.split(" ");
            String string = parts[0].equals("_") ? "" : parts[0];
            assertEquals(new Run(1, INDEX_OUT_OF_BOUNDS_EXCEPTION, "", fault.formatted(Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]))), run(program("        ldstr \"" + string + "\"\n        ldc.i4 " + parts[1]
                    + "\n        callvirt char reflect.core.String::charAt(int)\n        pop\n        ret\n", "")));
        }
    }

    @Test
    public static void anArrayTypeIsOneRunTimeTypeInEveryModule() throws Exception {
        // VM0 makes one run-time type per array type (VM-32), so the array that reflect.io makes is the
        // reflect.core.String[] of m, and arrays are invariant, so it is no reflect.core.Object[] (NUL-07).
        String io = Files.readString(Path.of("tests/bytecode/lib/reflect.io.rfla")).replace(
                "extends reflect.core.Object {\n", "extends reflect.core.Object {\n"
                + "    .method public static reflect.core.String[] make() {\n        ldc.i4 1\n"
                + "        newarr reflect.core.String\n        ret\n    }\n");
        String text = "        call static reflect.core.String reflect.core.String::valueOf(int)\n" + PRINTLN;
        assertEquals(new Run(0, null, "1\n0\n", ""), run(program("        call static reflect.core.String[]"
                + " reflect.io.Console::make()\n        dup\n        instanceof reflect.core.String[]\n" + text
                + "        instanceof reflect.core.Object[]\n" + text + "        ret\n", ""), null, Map.of("reflect.io", io)));
    }

    @Test
    public static void aFailedCastOfAnArrayNamesBothTypes() throws Exception {
        // A cast of an array type passes only that exact type, nullability included (NUL-07), and null only to its
        // nullable form (NUL-05).
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.String[] cannot be cast"
                + " to reflect.core.String?[]\n"), run(program("        ldc.i4 0\n        newarr reflect.core.String\n"
                + "        castclass reflect.core.String?[]\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, CLASS_CAST_EXCEPTION, "", CLASS_CAST_EXCEPTION + ": reflect.core.Int32[][] cannot be cast"
                + " to reflect.core.Int32[]?[]?\n"), run(program("        ldc.i4 0\n        newarr int[]\n"
                + "        castclass int[]?[]?\n        pop\n        ret\n", "")));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": null cannot be cast to"
                + " reflect.core.Int32[]\n"), run(program("        ldnull\n        castclass int[]\n        pop\n        ret\n",
                "")));
    }

    @Test
    public static void anArrayTypeNeedsReflectCoreArray() throws Exception {
        // Every array type extends reflect.core.Array (NUL-07, VM-32), which VM0 needs before main runs, for the
        // reflect.core.String[] of its arguments (VM-30).
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla")).replace(
                ".class public abstract reflect.core.Array", ".class public abstract reflect.core.Arrays");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": reflect.core.String[] needs reflect.core.Array,"
                + " which the module graph does not hold\n"), run(program("        ldstr \"before\"\n" + PRINTLN
                + "        ret\n", ""), null, Map.of("reflect.core", core)));
    }

    @Test
    public static void mainReceivesItsArgumentsAsAStringArray() throws Exception {
        // vm0 run gives main the words after the module, and test those of the args line, as a reflect.core.String[]
        // (VM-30); an argument may hold a space when vm0 run gets it as one word.
        String text = "        call static reflect.core.String reflect.core.String::valueOf(int)\n" + PRINTLN;
        String main = "        ldarg 0\n" + PRINTLN + "        ldarg 0\n        ldlen\n" + text
                + "        ldarg 0\n        ldc.i4 1\n        ldelem.ref\n" + PRINTLN
                + "        ldarg 0\n        instanceof reflect.core.String[]\n" + text + "        ret\n";
        assertEquals(new Run(0, null, "reflect.core.String[]\n2\nb c\n1\n", ""), run(program(main, ""),
                List.of("a", "b c")));
        assertEquals(new Run(0, null, "0\n", ""), run(program("        ldarg 0\n        ldlen\n" + text + "        ret\n",
                ""), List.of()));
    }

    @Test
    public static void callConstrainedNamesAnInstanceMethodAndRunsOnNullReceiver() throws Exception {
        // call.constrained names an instance method, and the link checks it as callvirt does (VM-16, BC-16).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": call.constrained names static void m.App::f(),"
                + " which is static\n"), run(program("        ldarga 0\n        call.constrained reflect.core.Int32"
                        + " static void m.App::f()\n        ret\n", "    .method static void f() {\n        ret\n    }\n")));
        // A null reference is a null receiver, as callvirt makes it (BC-14, BC-16).
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": call.constrained"
                + " reflect.core.String reflect.core.Object::toString(): the receiver is null\n"),
                run(program("        .locals (reflect.core.String? s)\n        ldloca 0\n"
                        + "        call.constrained reflect.core.String reflect.core.String reflect.core.Object::toString()\n"
                        + "        pop\n        ret\n", "")));
    }

    @Test
    public static void callConstrainedTakesOnlyItsReceiverAsAPointer() throws Exception {
        // An argument after the receiver is a value, so a pointer there stops VM0 (BC-16).
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 2: VM0 does not run call.constrained with a"
                + " reference to an argument or a local; only the receiver of call.constrained takes one\n"),
                run(program("        .locals (int x)\n        ldloca 0\n        ldloca 0\n        call.constrained"
                        + " reflect.core.Int32 int reflect.core.Comparable<int>::compareTo(!0)\n        ret\n", "")));
        // call.constrained of a generic virtual method waits for its stage, as callvirt does (GEN-07, BOOT-02).
        String shape = ".class public m.Shape {\n    .method public virtual void pick<U>(U item) {\n        ret\n"
                + "    }\n}\n";
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 2: VM0 does not run generic virtual methods yet,"
                + " such as m.Shape::pick<reflect.core.Int32>\n"),
                run(program("        ldarga 0\n        ldc.i4 1\n        call.constrained m.Shape void m.Shape::pick<int>(!!0)\n"
                        + "        ret\n", "")
                        + shape));
    }

    @Test
    public static void callvirtNamesAnInstanceMethodOfAClass() throws Exception {
        // What callvirt names is checked when it links (VM-16), and its receiver when it runs (BC-14).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": callvirt names static void m.App::f(), which is"
                + " static\n"), run(program("        callvirt static void m.App::f()\n        ret\n",
                "    .method static void f() {\n        ret\n    }\n")));
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": callvirt reflect.core.String"
                + " reflect.core.Object::toString(): the receiver is null\n"), run(program("        .locals (m.App app)\n"
                + "        ldloc app\n        callvirt reflect.core.String reflect.core.Object::toString()\n        pop\n"
                + "        ret\n", "")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: the receiver of callvirt"
                + " void m.App::g() is not a m.App\n"), run(program("        ldstr \"x\"\n        callvirt void m.App::g()\n"
                + "        ret\n", "    .method public virtual void g() {\n        ret\n    }\n")));
        assertEquals(new Run(2, null, "", "vm0: m.App::main: instruction 1: the code is invalid: the receiver of callvirt"
                + " void m.I::f() is not a m.I\n"), run(program("        ldstr \"x\"\n        callvirt void m.I::f()\n"
                + "        ret\n", "") + ".class public interface m.I {\n    .method public abstract void f() {\n    }\n}\n"));
    }

    @Test
    public static void anInterfaceMethodWithoutOneImplementationIsAnError() throws Exception {
        // I::f has a default, which A and B override with defaults of their own; J makes it abstract again (BC-12).
        String types = ".class public interface m.I {\n    .method public virtual void f() {\n        ret\n    }\n}\n"
                + ".class public interface m.A implements m.I {\n    .method public virtual void f() {\n"
                + "        .override void m.I::f()\n        ret\n    }\n}\n"
                + ".class public interface m.B implements m.I {\n    .method public virtual void f() {\n"
                + "        .override void m.I::f()\n        ret\n    }\n}\n"
                + ".class public interface m.J implements m.I {\n    .method public abstract void f() {\n"
                + "        .override void m.I::f()\n    }\n}\n"
                + ".class public interface m.K {\n    .method public abstract void g() {\n    }\n}\n";
        String call = "        callvirt void m.I::f()\n        ret\n";
        // Two most specific defaults conflict, a TypeLoadError at the call (VM-16), unless a class member wins
        // (MEM-03).
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the defaults void m.A::f() and void m.B::f() of"
                + " void m.I::f() conflict in m.C\n"), run(program("        newobj void m.C::new()\n" + call, "") + types
                + type("m.C implements m.A, m.B", "")));
        assertEquals(new Run(0, null, "C\n", ""), run(program("        newobj void m.C::new()\n" + call, "") + types
                + type("m.C implements m.A, m.B", "    .method public virtual void f() {\n        .override void m.I::f()\n"
                + "        ldstr \"C\"\n" + PRINTLN + "        ret\n    }\n")));
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "", ABSTRACT_MEMBER_ERROR + ": m.C does not implement void"
                + " m.J::f()\n"), run(program("        newobj void m.C::new()\n" + call, "") + types
                + type("m.C implements m.J", "")));
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "", ABSTRACT_MEMBER_ERROR + ": m.C does not implement void"
                + " m.K::g()\n"), run(program("        newobj void m.C::new()\n        callvirt void m.K::g()\n        ret\n",
                "") + types + type("m.C implements m.K", "")));
    }

    // A public class with a constructor and these other members.
    private static String type(String head, String members) {
        return ".class public " + head + " {\n    .method public void new() {\n        ldarg 0\n"
                + "        call void reflect.core.Object::new()\n        ret\n    }\n" + members + "}\n";
    }

    @Test
    public static void anInterfaceCallTakesTheSlotOfTheClassMethodThatImplementsIt() throws Exception {
        // K::m implements I::m and fills the slot of B::m. S::m names B::m, not K::m, and fills the same slot, so
        // a call of I::m on an S runs S::m, as a call of K::m does (BC-12).
        String print = "        ldstr \"%s\"\n" + PRINTLN + "        ret\n    }\n";
        String types = ".class public interface m.I {\n    .method public abstract void m() {\n    }\n}\n"
                + type("m.B", "    .method public virtual void m() {\n" + print.formatted("B"))
                + type("m.K extends m.B implements m.I", "    .method public virtual void m() {\n"
                + "        .override void m.B::m()\n        .override void m.I::m()\n" + print.formatted("K"))
                + type("m.S extends m.K", "    .method public virtual void m() {\n        .override void m.B::m()\n"
                + print.formatted("S"));
        assertEquals(new Run(0, null, "S\nS\n", ""), run(program("        newobj void m.S::new()\n"
                + "        callvirt void m.I::m()\n        newobj void m.S::new()\n        callvirt void m.K::m()\n"
                + "        ret\n", "") + types));
    }

    @Test
    public static void aCallThatReachesAnAbstractMethodIsAnAbstractMemberError() throws Exception {
        // A slot that stays abstract holds a stub that throws (VM-04), and call of an abstract method throws too
        // (VM-31).
        String shapes = ".class public abstract m.Shape {\n    .method public void new() {\n        ldarg 0\n"
                + "        call void reflect.core.Object::new()\n        ret\n    }\n"
                + "    .method public virtual abstract int area() {\n    }\n"
                + "    .method public virtual abstract reflect.core.String toString() {\n"
                + "        .override reflect.core.String reflect.core.Object::toString()\n    }\n}\n"
                + ".class public m.Blob extends m.Shape {\n    .method public void new() {\n        ldarg 0\n"
                + "        call void m.Shape::new()\n        ret\n    }\n}\n";
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "", ABSTRACT_MEMBER_ERROR + ": m.Blob does not implement int"
                + " m.Shape::area()\n"), run(program("        newobj void m.Blob::new()\n        callvirt int m.Shape::area()\n"
                + "        pop\n        ret\n", "") + shapes));
        // String.valueOf, which println calls, takes toString() from the slot of the object's run-time type (MEM-07).
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "", ABSTRACT_MEMBER_ERROR + ": m.Blob does not implement"
                + " reflect.core.String m.Shape::toString()\n"), run(program("        newobj void m.Blob::new()\n" + PRINTLN
                + "        ret\n", "") + shapes));
        assertEquals(new Run(1, ABSTRACT_MEMBER_ERROR, "", ABSTRACT_MEMBER_ERROR + ": a call reaches the abstract method"
                + " int m.Shape::area()\n"), run(program("        newobj void m.Blob::new()\n        call int m.Shape::area()\n"
                + "        pop\n        ret\n", "") + shapes));
    }

    @Test
    public static void loadingChecksTheSubtypesOfASealedType() throws Exception {
        // A direct supertype that is sealed belongs to the module of the type, which is final, sealed or unsealed;
        // unsealed stands only on a type with a sealed direct supertype (DAT-06). A violation is a
        // TypeLoadError when the type loads, here when the instanceof that names it links (VM-13).
        String load = "        ldnull\n        instanceof m.B\n        pop\n        ret\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B has the sealed supertype m.A, so it is final,"
                + " sealed or unsealed (DAT-06)\n"), run(program(load, "") + ".class public sealed m.A {\n}\n"
                + ".class public m.B extends m.A {\n}\n"));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B has the sealed supertype m.I, so it is final,"
                + " sealed or unsealed (DAT-06)\n"), run(program(load, "") + ".class public sealed interface m.I {\n}\n"
                + ".class public interface m.B implements m.I {\n}\n"));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B is unsealed, but no direct supertype of it is"
                + " sealed (DAT-06)\n"), run(program(load, "") + ".class public unsealed m.B {\n}\n"));
        // The sealed type of reflect.core permits only the types of reflect.core.
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                + "\n.class public sealed reflect.core.Sealed {\n}\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B has the sealed supertype reflect.core.Sealed"
                + " of the module reflect.core, which permits only its own types (DAT-06)\n"), run(program(load, "")
                + ".class public final m.B extends reflect.core.Sealed {\n}\n", null, Map.of("reflect.core", core)));
    }

    @Test
    public static void loadingChecksTheSupertypesThatAnotherModuleDefines() throws Exception {
        // The base of a class is a class that is not final and not a record, and an InterfaceImpl row names an
        // interface; the reader checks those that the module defines, and the load those of another module (VM-13).
        String load = "        ldnull\n        instanceof m.B\n        pop\n        ret\n";
        String lib = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"));
        Map<String, String> core = Map.of("reflect.core", lib + "\n.class public record reflect.core.Pair {\n}\n"
                + ".class public interface reflect.core.Face {\n}\n");
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B extends reflect.core.String, which is final"
                + " (VM-13)\n"), run(program(load, "") + ".class public m.B extends reflect.core.String {\n}\n"));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B extends reflect.core.Pair, which is a record"
                + " (VM-13)\n"), run(program(load, "") + ".class public m.B extends reflect.core.Pair {\n}\n", null, core));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B extends reflect.core.Face, which is not a"
                + " class (VM-13)\n"), run(program(load, "") + ".class public m.B extends reflect.core.Face {\n}\n", null, core));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.B implements reflect.core.Object, which is not"
                + " an interface (VM-13)\n"), run(program(load, "") + ".class public m.B implements reflect.core.Object {\n}\n"));
        // A class with base 0 extends reflect.core.Object, which the load checks too, before main runs. The exception
        // classes extend it too, so VM0 cannot make the TypeLoadError, and stops (VM-31).
        String finalObject = lib.replace(".class public reflect.core.Object {", ".class public final reflect.core.Object {")
                .replace(" extends reflect.core.Object ", " ");
        assertEquals(new Run(2, null, "", "vm0: " + TYPE_LOAD_ERROR + ": m.App extends reflect.core.Object, which is final"
                + " (VM-13), and VM0 cannot make the exception: " + TYPE_LOAD_ERROR + ": reflect.core.Throwable extends"
                + " reflect.core.Object, which is final (VM-13)\n"), run(program("        ret\n", ""), null,
                Map.of("reflect.core", finalObject)));
    }

    @Test
    public static void loadingChecksTheOverrideRows() throws Exception {
        // A row names an existing method of a supertype that has a slot, is not final and takes the parameter
        // types of the override; a class method fills one slot of its base classes; and the override's return
        // type converts, without a bridge, to that of the method that the slot held, or of the interface method
        // (BC-12, MEM-02). A violation is a TypeLoadError when the type loads.
        String load = "        ldnull\n        instanceof m.B\n        pop\n        ret\n";
        String a = type("m.A", "    .method public virtual void f() {\n        ret\n    }\n"
                + "    .method public virtual void e() {\n        ret\n    }\n"
                + "    .method public virtual final void g() {\n        ret\n    }\n"
                + "    .method public void h() {\n        ret\n    }\n"
                + "    .method public virtual void p(int x) {\n        ret\n    }\n"
                + "    .method public virtual m.A make() {\n        ldnull\n        ret\n    }\n"
                + "    .method public virtual reflect.core.Object any() {\n        ldnull\n        ret\n    }\n");
        String body = "        ret\n    }\n";
        String none = "        ldnull\n" + body;
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no method void"
                + " reflect.core.Object::gone()\n"), run(program(load, "") + a + overriding("void f()",
                "void reflect.core.Object::gone()", body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.B::f() overrides void m.C::f(), but m.C is"
                + " no supertype of m.B (BC-12)\n"), run(program(load, "") + a + type("m.C", "    .method public virtual"
                + " void f() {\n" + body) + overriding("void f()", "void m.C::f()", body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.B::h() overrides void m.A::h(), which is"
                + " not a virtual or abstract instance method (BC-12)\n"), run(program(load, "") + a
                + overriding("void h()", "void m.A::h()", body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.B::g() overrides void m.A::g(), which is"
                + " final (MEM-02)\n"), run(program(load, "") + a + overriding("void g()", "void m.A::g()", body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.B::p(long) overrides void m.A::p(int),"
                + " whose parameter types differ (MEM-02)\n"), run(program(load, "") + a + overriding("void p(long x)",
                "void m.A::p(int)", body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.B::f() fills a second slot, that of void"
                + " m.A::e() (BC-12)\n"), run(program(load, "") + a + overriding("void f()", "void m.A::f()\n"
                + "        .override void m.A::e()", body)));
        // An override never widens its return type, its nullability included, and a value that needs a box needs
        // a bridge too.
        String widens = "%s: the return type of %s does not convert to that of %s (BC-12)\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.Object m.B::make()",
                "m.A m.A::make()")), run(program(load, "") + a + overriding("reflect.core.Object make()",
                "m.A m.A::make()", none)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "m.A? m.B::make()",
                "m.A m.A::make()")), run(program(load, "") + a + overriding("m.A? make()", "m.A m.A::make()", none)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.Object? m.B::any()",
                "reflect.core.Object m.A::any()")), run(program(load, "") + a + overriding("reflect.core.Object? any()",
                "reflect.core.Object m.A::any()", none)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "int m.B::any()",
                "reflect.core.Object m.A::any()")), run(program(load, "") + a + overriding("int any()",
                "reflect.core.Object m.A::any()", "        ldc.i4 0\n" + body)));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "valuetype m.S m.B::any()",
                "reflect.core.Object m.A::any()")), run(program(load, "") + a + ".class public struct m.S {\n}\n"
                + overriding("m.S any()", "reflect.core.Object m.A::any()", none)));
        // An instantiation is a reference type too; the run never loads reflect.core.Box, which stands for one.
        assertEquals(new Run(0, null, "", ""), run(program(load, "") + a + overriding("reflect.core.Box<int> any()",
                "reflect.core.Object m.A::any()", none)));
        // The method that the slot holds is the nearest one in the base classes, so m.C, which names A::any, cannot
        // widen what m.B narrowed.
        String c = type("m.C extends m.B", "    .method public virtual reflect.core.Object any() {\n"
                + "        .override reflect.core.Object m.A::any()\n" + none);
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.Object m.C::any()",
                "reflect.core.String m.B::any()")), run(program(load.replace("m.B", "m.C"), "") + a
                + overriding("reflect.core.String any()", "reflect.core.Object m.A::any()", none) + c));
        String face = ".class public interface m.I {\n    .method public abstract m.I self() {\n    }\n}\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.Object m.B::self()",
                "m.I m.I::self()")), run(program(load, "") + face + type("m.B implements m.I", "    .method public virtual"
                + " reflect.core.Object self() {\n        .override m.I m.I::self()\n" + none)));
    }

    @Test
    public static void anInstantiationNamesItsTypeArgumentsInItsSupertypesAndOverrides() throws Exception {
        // VAR n of the base type, an interface and an Override row of an instantiation is its type argument n (BC-03), so
        // the checks of the load meet the instantiations, and an override of a method of an instantiation keeps its
        // parameter types and narrows its return type as the type arguments give them (BC-12, MEM-02, VM-13).
        String box = ".class public abstract m.Box<T> {\n    .method public virtual abstract !0 get() {\n    }\n"
                + "    .method public virtual abstract void set(!0 item) {\n    }\n}\n.class public final m.Fin<T> {\n}\n"
                + ".class public interface m.I {\n}\n.class public enum m.E : int {\n}\n";
        String load = "        ldnull\n        instanceof m.Sub%s\n        pop\n        ret\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.Sub extends m.Fin<reflect.core.Int32>, which is"
                + " final (VM-13)\n"), run(program(load.formatted("<int>"), "") + box
                + ".class public m.Sub<X> extends m.Fin<X> {\n}\n"));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": m.Sub<reflect.core.Int32> implements"
                + " m.Fin<reflect.core.Int32>, which is not an interface (VM-13)\n"), run(program(load.formatted("<int>"), "")
                + box + ".class public m.Sub<X> implements m.Fin<X> {\n}\n"));
        assertEquals(new Run(0, null, "", ""), run(program(load.formatted("<reflect.core.String>"), "") + box
                + ".class public abstract m.Sub<X> extends m.Box<X> {\n    .method public virtual abstract !0 get() {\n"
                + "        .override !0 m.Box<!0>::get()\n    }\n}\n"));
        String sub = ".class public abstract m.Sub extends m.Box<%s> {\n    .method public virtual abstract %s {\n"
                + "        .override %s\n    }\n}\n";
        String plain = load.formatted("");
        assertEquals(new Run(0, null, "", ""), run(program(plain, "") + box + sub.formatted("int", "int get()",
                "m.Box<int>::get()")));
        assertEquals(new Run(0, null, "", ""), run(program(plain, "") + box + sub.formatted("int", "void set(int item)",
                "m.Box<int>::set(!0)")));
        assertEquals(new Run(0, null, "", ""), run(program(plain, "") + box + sub.formatted("reflect.core.Object?",
                "reflect.core.String get()", "m.Box<reflect.core.Object?>::get()")));
        // An interface has no base class, but converts to reflect.core.Object; an enum needs a box, and so a bridge.
        assertEquals(new Run(0, null, "", ""), run(program(plain, "") + box + sub.formatted("reflect.core.Object",
                "m.I get()", "m.Box<reflect.core.Object>::get()")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the return type of valuetype m.E m.Sub::get() does"
                + " not convert to that of !0 m.Box<reflect.core.Object>::get() (BC-12)\n"), run(program(plain, "") + box
                + sub.formatted("reflect.core.Object", "m.E get()", "m.Box<reflect.core.Object>::get()")));
        String widens = "%s: the return type of %s does not convert to that of %s (BC-12)\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "long m.Sub::get()",
                "!0 m.Box<reflect.core.Int32>::get()")), run(program(plain, "") + box + sub.formatted("int", "long get()",
                "m.Box<int>::get()")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.Object m.Sub::get()",
                "!0 m.Box<reflect.core.String>::get()")), run(program(plain, "") + box + sub.formatted("reflect.core.String",
                "reflect.core.Object get()", "m.Box<reflect.core.String>::get()")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", widens.formatted(TYPE_LOAD_ERROR, "reflect.core.String? m.Sub::get()",
                "!0 m.Box<reflect.core.String>::get()")), run(program(plain, "") + box + sub.formatted("reflect.core.String",
                "reflect.core.String? get()", "m.Box<reflect.core.String>::get()")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.Sub::set(long) overrides void"
                + " m.Box<reflect.core.Int32>::set(!0), whose parameter types differ (MEM-02)\n"), run(program(plain, "") + box
                + sub.formatted("int", "void set(long item)", "m.Box<int>::set(!0)")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": void m.Sub::set() overrides void"
                + " m.Box<reflect.core.Int32>::set(!0), whose parameter types differ (MEM-02)\n"), run(program(plain, "") + box
                + sub.formatted("int", "void set()", "m.Box<int>::set(!0)")));
    }

    @Test
    public static void anInstantiationOfAnotherModuleTakesOneArgumentPerTypeParameter() throws Exception {
        // The reader checks the instantiations of the types of the module, and VM0 those of another module, whose row of
        // a generic type names no instantiation (BC-03, VM-13).
        String lib = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                + "\n.class public reflect.core.Gen<T> {\n    .field public static int count\n}\n";
        Map<String, String> core = Map.of("reflect.core", lib);
        String read = "        ldsfld int %s::count\n        pop\n        ret\n";
        assertEquals(new Run(0, null, "", ""), run(program(read.formatted("reflect.core.Gen<int>"), ""), null, core));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": reflect.core.Gen has type parameters, so only an"
                + " instantiation names it (VM-13)\n"), run(program(read.formatted("reflect.core.Gen"), ""), null, core));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": reflect.core.Gen<reflect.core.Int32,"
                + " reflect.core.Int32> gives reflect.core.Gen 2 type arguments, but it has 1 type parameters (BC-03)\n"),
                run(program(read.formatted("reflect.core.Gen<int, int>"), ""), null, core));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": reflect.core.Object<reflect.core.Int32>"
                + " instantiates reflect.core.Object, which has no type parameters (BC-03)\n"),
                run(program("        ldnull\n        castclass reflect.core.Object<int>\n        pop\n        ret\n", "")));
    }

    @Test
    public static void typeParamsInStaticCodeReadTheirContext() throws Exception {
        // Static code reads VAR from R, the type that the call names (VM-20), and MVAR from the method arguments
        // (VM-17). The static field and the local of m.Box<int> have the type of its argument int.
        String box = ".class public m.Box<T> {\n    .field public static int count\n"
                + "    .method public static void read() {\n        ldsfld int m.Box<!0>::count\n        pop\n        ret\n"
                + "    }\n    .method public static void local() {\n        .locals (!0 item)\n        ret\n    }\n"
                + "    .method public static void main(reflect.core.String[] args) {\n        ret\n    }\n}\n";
        assertEquals(new Run(0, null, "", ""), run(program("        call static void m.Box<int>::read()\n        ret\n", "")
                + box));
        assertEquals(new Run(0, null, "", ""), run(program("        call static void m.Box<int>::local()\n        ret\n", "")
                + box));
        // The static code of a generic method reads VAR from R, and MVAR from its method argument.
        String generic = ".class public m.Box<T> {\n    .method public static void pick<U>(U item) {\n"
                + "        .locals (!0 value)\n        ret\n    }\n}\n";
        assertEquals(new Run(0, null, "", ""), run(program("        ldstr \"item\"\n"
                + "        call static void m.Box<int>::pick<reflect.core.String>(!!0)\n        ret\n", "") + generic));
    }

    @Test
    public static void typeParamsInStaticCodeStopAtTheirStages() throws Exception {
        // A main class has no type parameters, since VM-12 runs main without type arguments (VM-30).
        String box = ".class public m.Box<T> {\n"
                + "    .method public static void main(reflect.core.String[] args) {\n        ret\n    }\n}\n";
        // T? of a value type is the nullable wrapper, which waits for structs.
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run the nullable form of a value type yet, such as"
                + " reflect.core.Int32?\n"), run(program("        ldsfld int m.Maybe<int>::count\n        pop\n        ret\n", "")
                + ".class public m.Maybe<T> {\n    .field public static int count\n    .field public !0? item\n}\n"));
        assertEquals(new Run(2, null, "", "vm0: the main class m.Box has type parameters, but VM-12 runs main without type"
                + " arguments (VM-30)\n"), run(program("        ret\n", "") + box, "m.Box", Map.of()));
    }

    @Test
    public static void aGenericVirtualMethodWaitsForItsStage() throws Exception {
        // A call of an instantiation of a generic virtual method stops when it links, since its dispatch
        // waits for GEN-07. The receiver is null, which the link does not read.
        String shape = ".class public m.Shape {\n    .method public virtual void pick<U>(U item) {\n"
                + "        ret\n    }\n}\n";
        assertEquals(new Run(2, null, "",
                "vm0: m.App::main: instruction 2: VM0 does not run generic virtual methods yet,"
                + " such as m.Shape::pick<reflect.core.Int32>\n"), run(program("        ldnull\n        ldc.i4 1\n"
                + "        callvirt void m.Shape::pick<int>(!!0)\n        ret\n", "") + shape));
    }

    @Test
    public static void aGenericOverrideStopsAtItsLoad() throws Exception {
        // A type that overrides a generic virtual method stops when it loads, before the MVAR of the method is read
        // (BOOT-02). The load comes before any call.
        String base = type("m.A", "    .method public virtual void pick<U>(U item) {\n        ret\n    }\n");
        String derived = overriding("void pick<U>(U item)", "void m.A::pick<1>(!!0)", "        ret\n    }\n");
        assertEquals(new Run(2, null, "", "vm0: VM0 does not run generic virtual methods yet, such as m.B::pick\n"),
                run(program("        newobj void m.B::new()\n        pop\n        ret\n", "") + base + derived));
    }

    // The class m.B, which extends m.A, with a public virtual method of this head that overrides the method
    // that the MethodRef names, and this body.
    private static String overriding(String head, String overridden, String body) {
        return type("m.B extends m.A", "    .method public virtual " + head + " {\n        .override " + overridden + "\n"
                + body);
    }

    @Test
    public static void finalFieldsTakeStoresOnlyFromTheirInitializers() throws Exception {
        // Only a constructor of the declaring type stores to a final instance field, on its own this, and only
        // its static initializer to a static final; a class constructor runs on a new object, or on its own this
        // from a constructor of the class or of a subclass. VM0 checks the method when the instruction links and
        // the object when it runs; a violation is a TypeLoadError (BC-23).
        String a = type("m.A", "    .field public final int x\n    .field public static final int s\n"
                + "    .method public void set() {\n        ldarg 0\n        ldc.i4 1\n        stfld int m.A::x\n"
                + "        ret\n    }\n    .method public void new(m.A other) {\n        ldarg 0\n"
                + "        call void reflect.core.Object::new()\n        ldarg other\n        ldc.i4 1\n"
                + "        stfld int m.A::x\n        ret\n    }\n    .method public void again(m.A other) {\n"
                + "        ldarg other\n        call void m.A::new()\n        ret\n    }\n"
                + "    .method public void new(int n) {\n        ldarg 0\n        newobj void m.A::new()\n"
                + "        call void m.A::new()\n        ret\n    }\n"
                + "    .method public void new(long n) {\n        ldarg 0\n        call void reflect.core.Object::new()\n"
                + "        ldc.i4 1\n        stsfld int m.A::s\n        ret\n    }\n");
        String b = type("m.B extends m.A", "    .method public void new(int n) {\n        ldarg 0\n"
                + "        call void m.A::new()\n        ldarg 0\n        ldc.i4 1\n        stfld int m.A::x\n        ret\n"
                + "    }\n");
        String outside = TYPE_LOAD_ERROR + ": %s stores to a final field outside the %s of m.A (BC-23)\n";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", outside.formatted("stfld int m.A::x", "constructors")),
                run(program("        newobj void m.A::new()\n        callvirt void m.A::set()\n        ret\n", "") + a));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", outside.formatted("stfld int m.A::x", "constructors")),
                run(program("        ldc.i4 0\n        newobj void m.B::new(int)\n        pop\n        ret\n", "") + a + b));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", outside.formatted("stsfld int m.A::s", "static initializer")),
                run(program("        ldc.i4 1\n        stsfld int m.A::s\n        ret\n", "") + a));
        // A constructor is no static initializer.
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", outside.formatted("stsfld int m.A::s", "static initializer")),
                run(program("        ldc.i8 0\n        newobj void m.A::new(long)\n        pop\n        ret\n", "") + a));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": stfld int m.A::x stores to a final field of an"
                + " object other than the constructor's this (BC-23)\n"), run(program("        newobj void m.A::new()\n"
                + "        newobj void m.A::new(m.A)\n        pop\n        ret\n", "") + a));
        // A constructor never runs again on a finished object.
        String runs = TYPE_LOAD_ERROR + ": %s void m.A::new() runs a constructor ";
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", runs.formatted("call") + "outside the constructors of m.A and its"
                + " subclasses (BC-23)\n"), run(program("        newobj void m.A::new()\n        call void m.A::new()\n"
                + "        ret\n", "") + a));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", runs.formatted("callvirt") + "outside the constructors of m.A and its"
                + " subclasses (BC-23)\n"), run(program("        newobj void m.A::new()\n        callvirt void m.A::new()\n"
                + "        ret\n", "") + a));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", runs.formatted("call") + "outside the constructors of m.A and its"
                + " subclasses (BC-23)\n"), run(program("        newobj void m.A::new()\n        dup\n"
                + "        callvirt void m.A::again(m.A)\n        ret\n", "") + a));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", runs.formatted("call") + "on an object other than the constructor's"
                + " this (BC-23)\n"), run(program("        ldc.i4 0\n        newobj void m.A::new(int)\n        pop\n"
                + "        ret\n", "") + a));
        // A constructor of an unrelated class is no constructor of the class or of a base.
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": call void m.A::new() runs a constructor outside"
                + " the constructors of m.A and its subclasses (BC-23)\n"), run(program("        newobj void m.C::new()\n"
                + "        pop\n        ret\n", "") + a + ".class public m.C {\n    .method public void new() {\n"
                + "        ldarg 0\n        call void m.A::new()\n        ret\n    }\n}\n"));
    }

    @Test
    public static void aClassWithoutABaseNeedsReflectCoreObject() throws Exception {
        // A class with base 0 extends reflect.core.Object (VM-13), which loads before it; here no module holds it, nor
        // the TypeLoadError that VM0 would raise, so VM0 stops (VM-31).
        String main = ".module m 0.0.0\n.main m.App\n.requires static reflect.core\n\n.class public final m.App {\n"
                + "    .method public static void main(reflect.core.String[] args) {\n        ret\n    }\n}\n";
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        Vm.Result result = Vm.run(new ModuleData("m.rflc", assemble(main)), name -> null, null, List.of(),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        assertEquals(new Run(2, null, "", "vm0: " + TYPE_LOAD_ERROR + ": m.App needs reflect.core.Object, which the module"
                + " graph does not hold, and VM0 cannot make the exception: the module graph does not hold "
                + TYPE_LOAD_ERROR + "\n"), new Run(result.exitCode(), result.uncaught(), out.toString(StandardCharsets.UTF_8),
                err.toString(StandardCharsets.UTF_8)));
    }

    @Test
    public static void anExceptionThatNothingCatchesEndsTheRun() throws Exception {
        // The exception leaves each frame, and the run ends with exit code 1. VM0 prints the text of the exception, the
        // qualified name of its run-time type, then ": " and its message when there is one, and gives the exact type as
        // the uncaught one (VM-28, development.md §3.3, TST-01).
        String fail = "    .method static void fail(reflect.core.Throwable exception) {\n        ldarg 0\n        throw\n"
                + "    }\n";
        String call = "        call static void m.App::fail(reflect.core.Throwable)\n";
        String failure = ".class public m.Failure extends reflect.core.RuntimeException {\n"
                + "    .method public void new(reflect.core.String? message) {\n        ldarg 0\n        ldarg message\n"
                + "        call void reflect.core.RuntimeException::new(reflect.core.String?)\n        ret\n    }\n}\n";
        assertEquals(new Run(1, "m.Failure", "before\n", "m.Failure: boom\n"), run(program("        ldstr \"before\"\n"
                + PRINTLN + "        ldstr \"boom\"\n        newobj void m.Failure::new(reflect.core.String?)\n" + call
                + "        ldstr \"after\"\n" + PRINTLN + "        ret\n", fail) + failure));
        assertEquals(new Run(1, "reflect.core.Error", "", "reflect.core.Error\n"), run(program(
                "        newobj void reflect.core.Error::new()\n" + call + "        ret\n", fail)));
        // VM0 reads the message from the field of reflect.core.Throwable, which it needs as it needs the class.
        String core = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                .replace("    .field private final reflect.core.String? message\n",
                        "    .field private final reflect.core.String? text\n")
                .replace("reflect.core.Throwable::message", "reflect.core.Throwable::text");
        assertEquals(new Run(2, null, "", "vm0: the module reflect.core defines no field reflect.core.String?"
                + " reflect.core.Throwable::message, which VM0 reads\n"), run(program(
                "        newobj void reflect.core.Error::new()\n" + call + "        ret\n", fail), null,
                Map.of("reflect.core", core)));
    }

    @Test
    public static void anUncaughtExceptionPrintsTheFramesOfItsTrace() throws Exception {
        // newobj of a Throwable records the frames from its own outward, each with the code offset of its current
        // instruction (EXC-06, VM-21): fail makes the exception at offset 2, after ldstr, and main calls fail at offset
        // 1. Without DEBUG, or with a stale one (BC-20), the frames show their offsets (VM-21).
        String main = "        nop\n        call static void m.App::fail()\n        ret\n";
        String boom = "reflect.core.Error: boom\n\tat m.App::fail(offset 2)\n\tat m.App::main(offset 1)\n";
        assertEquals(boom, trace(program(main, FAIL)));
        assertEquals(boom, trace(program(main, FAIL) + ".section 0x80000001 hex \"00\"\n"));
        // VM0 records the frames of an exception that it raises at the instruction that raises it, and a native that runs
        // is a frame without an offset, here at the top and between two others.
        assertEquals(ARITHMETIC_EXCEPTION + ": division by zero\n\tat m.App::main(offset 4)\n", trace(program(
                "        ldc.i4 1\n        ldc.i4 0\n        div.i32\n        pop\n        ret\n", "")));
        assertEquals(INDEX_OUT_OF_BOUNDS_EXCEPTION + ": charAt: index 3 out of bounds for length 3\n"
                + "\tat reflect.core.String::charAt(native)\n\tat m.App::main(offset 4)\n", trace(program(
                "        ldstr \"abc\"\n        ldc.i4 3\n        callvirt char reflect.core.String::charAt(int)\n"
                + "        pop\n        ret\n", "")));
        String bad = ".class public m.Bad {\n    .method public void new() {\n        ldarg 0\n"
                + "        call void reflect.core.Object::new()\n        ret\n    }\n"
                + "    .method public virtual reflect.core.String toString() {\n"
                + "        .override reflect.core.String reflect.core.Object::toString()\n        ldstr \"bad\"\n"
                + "        newobj void reflect.core.Error::new(reflect.core.String?)\n        throw\n    }\n}\n";
        assertEquals("reflect.core.Error: bad\n\tat m.Bad::toString(offset 2)\n\tat reflect.core.String::valueOf(native)\n"
                + "\tat m.App::main(offset 5)\n", trace(program("        newobj void m.Bad::new()\n"
                + "        call static reflect.core.String reflect.core.String::valueOf(reflect.core.Object?)\n"
                + "        pop\n        ret\n", "") + bad));
        // An exception that VM0 raises outside every frame has none, as when the main class does not load.
        assertEquals(TYPE_LOAD_ERROR + ": the module m declares the native static void m.App::f(), but only trusted"
                + " modules declare natives (LIB-03)\n", trace(program("        ret\n",
                "    .method static native void f() {\n    }\n")));
    }

    @Test
    public static void aTraceNamesTheInstantiationOfAGenericMethod() throws Exception {
        // A frame of a generic method names its instantiation, with the closed type arguments of its MVAR (VM-21).
        String boom = "    .method public static void boom<U>() {\n        ldstr \"boom\"\n"
                + "        newobj void reflect.core.Error::new(reflect.core.String?)\n        throw\n    }\n";
        assertEquals("reflect.core.Error: boom\n\tat m.App::boom<reflect.core.Int32>(offset 2)\n"
                + "\tat m.App::main(offset 1)\n",
                trace(program("        nop\n        call static void m.App::boom<int>()\n"
                + "        ret\n", boom)));
    }

    @Test
    public static void aTraceShowsTheLinesOfDebugAndTheCauses() throws Exception {
        // A frame shows the file and the line of the DEBUG entry that holds its offset, from the offset of the entry to
        // that of the next, or else its offset (VM-21); each cause follows after "Caused by: ", in the same form.
        // This is the example of VM-21.
        String source = ".source \"m/App.rfl\" hex \"" + "ab".repeat(32) + "\"\n";
        String broken = ".class public m.Broken {\n    .field static int x\n    .method static void static() {\n"
                + "        ldc.i4 1\n        ldc.i4 0\n        nop\n        nop\n        nop\n        div.i32\n        pop\n"
                + "        ret\n    }\n}\n";
        assertEquals(EXCEPTION_IN_INITIALIZER_ERROR + ": " + ARITHMETIC_EXCEPTION + ": division by zero\n"
                + "\tat m.App::main(m/App.rfl:12)\nCaused by: " + ARITHMETIC_EXCEPTION + ": division by zero\n"
                + "\tat m.Broken::static(offset 7)\n\tat m.App::main(m/App.rfl:12)\n", trace(program(
                "        .line \"m/App.rfl\" 11\n        nop\n        .line 12\n        nop\n        ldsfld int m.Broken::x\n"
                + "        pop\n        ret\n", "") + broken + source));
        // Before the first entry of its body, a frame shows its offset.
        String fail = "    .method static void fail() {\n        .line \"m/App.rfl\" 7\n        ldstr \"boom\"\n"
                + "        newobj void reflect.core.Error::new(reflect.core.String?)\n        throw\n    }\n";
        assertEquals("reflect.core.Error: boom\n\tat m.App::fail(m/App.rfl:7)\n\tat m.App::main(offset 1)\n",
                trace(program("        nop\n        call static void m.App::fail()\n        .line \"m/App.rfl\" 3\n"
                + "        ret\n", fail) + source));
        // A cause that the report holds already ends it, as Java marks a circular reference: m.Loop is its own cause.
        String loop = ".class public m.Loop extends reflect.core.Error {\n    .method public void new() {\n        ldarg 0\n"
                + "        ldstr \"loop\"\n        ldarg 0\n"
                + "        call void reflect.core.Error::new(reflect.core.String?, reflect.core.Throwable?)\n        ret\n"
                + "    }\n}\n";
        assertEquals("m.Loop: loop\n\tat m.App::main(offset 0)\nCaused by: [CIRCULAR REFERENCE: m.Loop: loop]\n",
                trace(program("        newobj void m.Loop::new()\n        throw\n", "") + loop));
    }

    @Test
    public static void aTraceRecordsAtMost1024Frames() throws Exception {
        // The innermost 1,024 frames (VM-21): here those of down, of the 199,999 that the limit of frames lets it make,
        // each at its call.
        String down = "    .method static void down() {\n        call static void m.App::down()\n        ret\n    }\n";
        assertEquals(STACK_OVERFLOW_ERROR + ": the calls fill the 200000 frames of the stack of VM0\n"
                + "\tat m.App::down(offset 0)\n".repeat(1024), trace(program("        call static void m.App::down()\n"
                + "        ret\n", down)));
    }

    @Test
    public static void throwTakesAThrowable() throws Exception {
        // throw of null throws NullPointerException (BC-14, VM-06).
        assertEquals(new Run(1, NULL_POINTER_EXCEPTION, "", NULL_POINTER_EXCEPTION + ": throw: the exception is null\n"),
                run(program("        ldnull\n        throw\n", "")));
        // Another value is code that a verifier would reject (BC-07), and VM0 stops (VM-06).
        String invalid = "vm0: m.App::main: instruction %d: the code is invalid: ";
        String takes = invalid + "throw takes a reflect.core.Throwable, not a %s\n";
        assertEquals(new Run(2, null, "", takes.formatted(1, "reflect.core.String")), run(program("        ldstr \"x\"\n"
                + "        throw\n", "")));
        assertEquals(new Run(2, null, "", takes.formatted(1, "reflect.core.Object")), run(program(
                "        newobj void reflect.core.Object::new()\n        throw\n", "")));
        assertEquals(new Run(2, null, "", takes.formatted(2, "reflect.core.Int32")), run(program("        ldc.i4 1\n"
                + "        box int\n        throw\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(1) + "a number stands where a reference does\n"), run(program(
                "        ldc.i4 1\n        throw\n", "")));
        // VM0 needs reflect.core.Throwable as it needs reflect.core.Object (VM-31).
        String core = ".module reflect.core 0.0.0\n.exports reflect.core\n.class public reflect.core.Object {\n"
                + "    .method public void new() {\n        ret\n    }\n}\n.class public final reflect.core.String {\n}\n"
                + ".class public abstract reflect.core.Array {\n}\n";
        assertEquals(new Run(2, null, "", "vm0: throw needs reflect.core.Throwable, which the module graph does not"
                + " hold\n"), run(program("        newobj void reflect.core.Object::new()\n        throw\n", ""), null,
                Map.of("reflect.core", core)));
    }

    @Test
    public static void aCatchHandlerStartsWithTheExceptionAlone() throws Exception {
        // The handler of a catch region starts with the exception alone on the stack (VM-06), and leave empties the
        // stack (VM-06). rfla computes maxStack from the depths that these rules give, so a value left over would not
        // fit.
        String main = "        .try T H .catch reflect.core.Error H X\n    T:  ldc.i4 1\n        ldc.i4 2\n"
                + "        call static void m.App::fail()\n        pop\n        pop\n        leave X\n    H:  " + PRINTLN.strip()
                + "\n        ldc.i4 3\n        leave X\n    X:  ldstr \"x\"\n        ldstr \"y\"\n"
                + "        call static reflect.core.String reflect.core.String::concat(reflect.core.String,"
                + " reflect.core.String)\n" + PRINTLN + "        ret\n";
        assertEquals(new Run(0, null, "reflect.core.Error: boom\nxy\n", ""), run(program(main, FAIL)));
    }

    @Test
    public static void controlEntersAndLeavesRegionsByTheirRules() throws Exception {
        // A verifier rejects these (BC-07), and VM0 stops when it meets them (VM-06): ret in a try or a handler, and
        // rethrow outside a catch handler that caught an exception, such as one that a branch reaches.
        String invalid = "vm0: m.App::main: instruction %d: the code is invalid: %s\n";
        String ret = "ret stands in a try or a handler";
        assertEquals(new Run(2, null, "", invalid.formatted(0, ret)), run(program(
                "        .try T H .catch reflect.core.Error H X\n    T:  ret\n    H:  pop\n        leave X\n    X:  ret\n",
                "")));
        assertEquals(new Run(2, null, "", invalid.formatted(3, ret)), run(program(
                "        .try T H .catch reflect.core.Error H X\n    T:  call static void m.App::fail()\n"
                + "        leave X\n    H:  pop\n        ret\n    X:  ret\n", FAIL)));
        String rethrow = "rethrow stands outside a catch handler that caught an exception";
        assertEquals(new Run(2, null, "", invalid.formatted(0, rethrow)), run(program("        rethrow\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(3, rethrow)), run(program(
                "        .try T H .catch reflect.core.Error H X\n        ldnull\n        br H\n    T:  leave X\n"
                + "    H:  rethrow\n    X:  ret\n", "")));
        // leave ends the handler that it leaves, so a branch back into it finds no exception.
        assertEquals(new Run(2, null, "", invalid.formatted(4, rethrow)), run(program(
                "        .try T H .catch reflect.core.Error H E\n    T:  call static void m.App::fail()\n        leave E\n"
                + "    H:  pop\n        leave E\n    R:  rethrow\n    E:  br R\n", FAIL)));
        // rethrow in a finally handler, though a catch handler holds it, endfinally outside a finally handler that runs,
        // and a leave out of one.
        assertEquals(new Run(2, null, "", invalid.formatted(4, rethrow)), run(program(
                "        .try T H .catch reflect.core.Error H X\n        .try A B .finally B C\n"
                + "    T:  call static void m.App::fail()\n        leave X\n    H:  pop\n    A:  leave C\n    B:  rethrow\n"
                + "    C:  leave X\n    X:  ret\n", FAIL)));
        String endfinally = "endfinally stands outside a running finally handler";
        assertEquals(new Run(2, null, "", invalid.formatted(0, endfinally)), run(program("        endfinally\n", "")));
        assertEquals(new Run(2, null, "", invalid.formatted(3, endfinally)), run(program(
                "        .try T H .catch reflect.core.Error H X\n    T:  call static void m.App::fail()\n        leave X\n"
                + "    H:  pop\n        endfinally\n    X:  ret\n", FAIL)));
        assertEquals(new Run(2, null, "", invalid.formatted(1, "leave leaves a running finally handler")),
                run(program("        .try T F .finally F X\n    T:  leave X\n    F:  leave X\n    X:  ret\n", "")));
        // A catch handler needs room for its exception.
        assertEquals(new Run(2, null, "", invalid.formatted(0, "maxStack 0 leaves no room for the exception of a catch"
                + " handler")), run(program("        .maxstack 0\n        .try T H .catch reflect.core.Error H X\n"
                + "    T:  call static void m.App::fail()\n        leave X\n    H:  pop\n        leave X\n    X:  ret\n",
                FAIL)));
    }

    @Test
    public static void aCatchTypeLinksWhenAnExceptionFirstReachesItsRegion() throws Exception {
        // Without an exception, the region links nothing (VM-16). A catch type that does not resolve is a TypeLoadError,
        // which replaces the exception, and the search goes on at the next region (VM-06), here an outer one that
        // catches it.
        String region = "        .try T H .catch reflect.core.Missing H X\n    T:  %s\n        leave X\n    H:  pop\n"
                + "        leave X\n    X:  ldstr \"end\"\n" + PRINTLN + "        ret\n";
        assertEquals(new Run(0, null, "end\n", ""), run(program(region.formatted("nop"), "")));
        assertEquals(new Run(1, TYPE_LOAD_ERROR, "", TYPE_LOAD_ERROR + ": the module reflect.core defines no type"
                + " reflect.core.Missing\n"), run(program(region.formatted("call static void m.App::fail()"), FAIL)));
        assertEquals(new Run(0, null, TYPE_LOAD_ERROR + ": the module reflect.core defines no type reflect.core.Missing\n",
                ""), run(program("        .try T H .catch reflect.core.Missing H O\n"
                + "        .try T O .catch reflect.core.TypeLoadError O X\n    T:  call static void m.App::fail()\n"
                + "        leave X\n    H:  pop\n        leave X\n    O:  " + PRINTLN.strip() + "\n        leave X\n"
                + "    X:  ret\n", FAIL)));
    }

    @Test
    public static void vm0NeedsTheClassesAndConstructorsOfItsExceptions() throws Exception {
        // VM0 makes each exception that it raises with new(String?) of its class, which it needs as it needs
        // reflect.core.Object; without them, or when making the exception fails, it stops (VM-31).
        String lib = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"));
        String npe = ".class public reflect.core.NullPointerException extends reflect.core.RuntimeException {\n";
        String constructor = "    .method public void new(reflect.core.String? message) {\n";
        String main = program("        ldnull\n        throw\n", "");
        String cannot = "vm0: " + NULL_POINTER_EXCEPTION + ": throw: the exception is null, and VM0 cannot make the"
                + " exception: ";
        assertEquals(new Run(2, null, "", cannot + "the module graph does not hold " + NULL_POINTER_EXCEPTION + "\n"),
                run(main, null, Map.of("reflect.core", lib.replace(npe, npe.replace("Exception extends",
                "Exceptions extends")))));
        assertEquals(new Run(2, null, "", cannot + NULL_POINTER_EXCEPTION + " has no constructor"
                + " new(reflect.core.String?)\n"), run(main, null, Map.of("reflect.core", replaceAfter(lib, npe, constructor,
                constructor.replace("String?", "Object?")))));
        // A fault in the constructor passes to the making, even one that would need the same exception.
        assertEquals(new Run(2, null, "", cannot + NULL_POINTER_EXCEPTION + ": callvirt reflect.core.String"
                + " reflect.core.Object::toString(): the receiver is null\n"), run(main, null, Map.of("reflect.core",
                replaceAfter(lib, npe, constructor, constructor + "        ldnull\n"
                + "        callvirt reflect.core.String reflect.core.Object::toString()\n        pop\n"))));
        assertEquals(new Run(2, null, "", cannot + "reflect.core.Error\n"), run(main, null, Map.of("reflect.core",
                replaceAfter(lib, npe, constructor, constructor + "        newobj void reflect.core.Error::new()\n"
                + "        throw\n"))));
        // An ExceptionInInitializerError takes its cause with new(String?, Throwable?) (VM-07).
        String eiie = ".class public reflect.core.ExceptionInInitializerError extends reflect.core.Error {\n";
        String withCause = "    .method public void new(reflect.core.String? message, reflect.core.Throwable? cause) {\n";
        assertEquals(new Run(2, null, "", "vm0: " + EXCEPTION_IN_INITIALIZER_ERROR + ": " + ARITHMETIC_EXCEPTION
                + ": division by zero, and VM0 cannot make the exception: " + EXCEPTION_IN_INITIALIZER_ERROR + " has no"
                + " constructor new(reflect.core.String?, reflect.core.Throwable?)\n"), run(program(
                "        ldsfld int m.B::x\n        pop\n        ret\n", "") + initializer("        ldc.i4 1\n"
                + "        ldc.i4 0\n        div.i32\n        pop\n"), null, Map.of("reflect.core", replaceAfter(lib, eiie,
                withCause, withCause.replace("Throwable? cause", "Object? cause")))));
    }

    @Test
    public static void anOutOfMemoryErrorThatVm0CannotMakeReachesTheCaller() throws Exception {
        // Here the constructor of reflect.core.OutOfMemoryError runs out of memory too, so the error of the JVM passes
        // every frame, and reaches the caller of run (VM-20).
        String lib = Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"));
        String constructor = "    .method public void new(reflect.core.String? message) {\n";
        String core = replaceAfter(lib, ".class public reflect.core.OutOfMemoryError ", constructor, constructor
                + "        ldc.i4 2147483647\n        newarr long\n        pop\n");
        assertThrows(OutOfMemoryError.class, () -> run(program("        ldc.i4 2147483647\n        newarr long\n"
                + "        pop\n        ret\n", ""), null, Map.of("reflect.core", core)));
    }

    @Test
    public static void aTypeWhoseLoadFailsIsNotKept() throws Exception {
        // The load of m.A fails at the row of b, after the row of a has loaded m.B to check its return type, so neither
        // is kept, and each later use loads them again and fails again (JVMS §5.4.3, VM-31).
        String types = type("m.Base", "    .method public virtual m.Base a() {\n        ldnull\n        ret\n    }\n"
                + "    .method public virtual int b() {\n        ldc.i4 0\n        ret\n    }\n")
                + ".class public m.A extends m.Base {\n    .method public virtual m.B a() {\n"
                + "        .override m.Base m.Base::a()\n        ldnull\n        ret\n    }\n"
                + "    .method public virtual long b() {\n        .override int m.Base::b()\n        ldc.i8 0\n        ret\n"
                + "    }\n}\n.class public m.B extends m.A {\n}\n";
        String use = "        .try T%1$s H%1$s .catch reflect.core.TypeLoadError H%1$s X%1$s\n    T%1$s: ldnull\n"
                + "        instanceof m.%2$s\n        pop\n        leave X%1$s\n    H%1$s: " + PRINTLN.strip() + "\n"
                + "        leave X%1$s\n    X%1$s: nop\n";
        String failure = TYPE_LOAD_ERROR + ": the return type of long m.A::b() does not convert to that of int"
                + " m.Base::b() (BC-12)\n";
        assertEquals(new Run(0, null, failure + failure + failure, ""), run(program(use.formatted(1, "A")
                + use.formatted(2, "B") + use.formatted(3, "A") + "        ret\n", "") + types));
    }

    // The text with the first occurrence of the target after the marker replaced.
    private static String replaceAfter(String text, String marker, String target, String replacement) {
        int at = text.indexOf(target, text.indexOf(marker));
        return text.substring(0, at) + replacement + text.substring(at + target.length());
    }

    @Test
    public static void aFinallyHandlerStartsWithAnEmptyStack() throws Exception {
        // A finally handler starts with an empty stack, whether an exception or a leave runs it, and endfinally empties
        // the stack (VM-06). rfla computes maxStack from these depths, so a value left over would not fit.
        String concat = "        call static reflect.core.String reflect.core.String::concat(reflect.core.String,"
                + " reflect.core.String)\n";
        String main = "        .try T F .finally F H\n        .try T H .catch reflect.core.Error H X\n    T:  ldc.i4 1\n"
                + "        ldc.i4 2\n        call static void m.App::fail()\n        pop\n        pop\n        leave X\n"
                + "    F:  ldstr \"a\"\n        ldstr \"b\"\n" + concat + PRINTLN + "        endfinally\n    H:  "
                + PRINTLN.strip() + "\n        leave X\n    X:  nop\n        .try U G .finally G Y\n    U:  ldc.i4 3\n"
                + "        leave Y\n    G:  ldc.i4 7\n        endfinally\n    Y:  ldstr \"x\"\n        ldstr \"y\"\n" + concat
                + PRINTLN + "        ret\n";
        assertEquals(new Run(0, null, "ab\nreflect.core.Error: boom\nxy\n", ""), run(program(main, FAIL)));
    }

    @Test
    public static void endfinallyResumesTheSearchAtTheNextRegion() throws Exception {
        // The search goes on at the region after the finally, for the instruction where the exception occurred (VM-06),
        // so a region whose try holds only the finally handler does not catch the exception.
        assertEquals(new Run(1, "reflect.core.Error", "", "reflect.core.Error: boom\n"), run(program(
                "        .try T F .finally F E\n        .try F E .catch reflect.core.Error E H\n"
                + "    T:  call static void m.App::fail()\n        leave H\n    F:  endfinally\n    E:  pop\n"
                + "        ldstr \"wrong\"\n" + PRINTLN + "        leave H\n    H:  ret\n", FAIL)));
        // The next exception searches from the first region again.
        String twice = "        .locals (int n)\n        .try T F .finally F H\n        .try T H .catch reflect.core.Error H X\n"
                + "    T:  call static void m.App::fail()\n        leave X\n    F:  ldstr \"finally\"\n" + PRINTLN
                + "        endfinally\n    H:  " + PRINTLN.strip() + "\n        leave X\n    X:  ldloc n\n        ldc.i4 1\n"
                + "        add.i32\n        dup\n        stloc n\n        ldc.i4 2\n        blt.i32 T\n        ret\n";
        assertEquals(new Run(0, null, "finally\nreflect.core.Error: boom\nfinally\nreflect.core.Error: boom\n", ""),
                run(program(twice, FAIL)));
    }

    // A module m whose main class m.App has this main and these other members.
    private static String program(String main, String others) {
        return ".module m 0.0.0\n.main m.App\n.requires reflect.core\n.requires reflect.io\n\n"
                + ".class public final m.App {\n    .method public static void main(reflect.core.String[] args) {\n"
                + main + "    }\n" + others + "}\n";
    }

    private static Run run(String main) throws Exception {
        return run(main, null, Map.of());
    }

    // Runs the module on VM0 with these arguments of main.
    private static Run run(String main, List<String> args) throws Exception {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        Vm.Result result = execute(main, null, Map.of(), args, out, err);
        return new Run(result.exitCode(), result.uncaught(), out.toString(StandardCharsets.UTF_8),
                withoutTraces(err.toString(StandardCharsets.UTF_8)));
    }

    // Runs the module on VM0 with the stub modules of lib/, or the texts that replace them.
    private static Run run(String main, @Nullable String mainClass, Map<String, String> replaced) throws Exception {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        Vm.Result result = execute(main, mainClass, replaced, List.of(), out, err);
        return new Run(result.exitCode(), result.uncaught(), out.toString(StandardCharsets.UTF_8),
                withoutTraces(err.toString(StandardCharsets.UTF_8)));
    }

    // Standard error without the frames and the causes of an uncaught exception, which the tests of stack traces check
    // whole (VM-21), so the other tests state only the text of the exception.
    private static String withoutTraces(String err) {
        return err.replaceAll("(?m)^(\tat |Caused by: ).*\n", "");
    }

    // The standard error of a run of the module on VM0: here the report of an uncaught exception, whole (VM-21).
    private static String trace(String main) throws Exception {
        var err = new ByteArrayOutputStream();
        execute(main, null, Map.of(), List.of(), new ByteArrayOutputStream(), err);
        return err.toString(StandardCharsets.UTF_8);
    }

    // The opcodes that a run of the module executes, by number, and how often.
    private static Map<Integer, Long> counts(String main) throws Exception {
        return execute(main, null, Map.of(), List.of(), new ByteArrayOutputStream(), new ByteArrayOutputStream())
                .counts();
    }

    private static Vm.Result execute(String main, @Nullable String mainClass, Map<String, String> replaced,
            List<String> args, ByteArrayOutputStream out, ByteArrayOutputStream err) throws Exception {
        var modules = new HashMap<String, ModuleData>();
        for (String name : List.of("reflect.core", "reflect.io")) {
            String file = "tests/bytecode/lib/" + name + ".rfla";
            String text = replaced.containsKey(name) ? replaced.get(name) : Files.readString(Path.of(file));
            modules.put(name, new ModuleData(file, assemble(text)));
        }
        return Vm.run(new ModuleData("m.rflc", assemble(main)), modules::get, mainClass, args,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private static byte[] assemble(String text) throws Exception {
        return Assembler.assemble(text.getBytes(StandardCharsets.UTF_8));
    }

    private record Run(int exitCode, @Nullable String uncaught, String out, String err) {
    }
}
