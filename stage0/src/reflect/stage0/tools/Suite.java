package reflect.stage0.tools;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import reflect.stage0.bytecode.Assembler;
import reflect.stage0.bytecode.AssemblyException;
import reflect.stage0.bytecode.Diagnostic;
import reflect.stage0.bytecode.Disassembler;
import reflect.stage0.bytecode.ModuleDef;
import reflect.stage0.bytecode.ModuleFormatException;
import reflect.stage0.bytecode.ModuleReader;
import reflect.stage0.bytecode.Opcode;
import reflect.stage0.vm.ModuleData;
import reflect.stage0.vm.ModuleSource;
import reflect.stage0.vm.Vm;

/**
 * The command test (development.md §3.4, TST-13): checks the .rfla files under a directory, in path order. A file in
 * invalid/ must fail with the one expect-error of its leading comments (TST-01); any other file must hold
 * none, assemble into a module that the reader accepts, and round-trip (TST-13). A file in run/ then runs
 * on VM0, with the modules of lib/ as its module path and the words of its args line as the arguments of
 * main (TST-18), and must meet its expect-output, expect-exit and expect-throws (TST-18). A directory under run/ that
 * holds a test.rfla is one multi-module test (TST-13): its test.rfla runs, with the modules of the directory before
 * those of lib/, and each other .rfla file of the directory is one of those modules. After the counts, when run/
 * holds a file, test lists the R0 opcodes that no program executed.
 * With --cover-r0 (TST-19), a listed opcode fails the run.
 */
final class Suite {
    private static final String ARGS = "// args:";
    private static final String COVER_R0 = "--cover-r0";
    private static final String EXPECT_ERROR = "// expect-error:";
    private static final String EXPECT_EXIT = "// expect-exit:";
    private static final String EXPECT_OUTPUT = "// expect-output:";
    private static final String EXPECT_THROWS = "// expect-throws:";

    /**
     * Where a file sits under the directory, which decides what it must do: RUN is a program, MODULE a module of a
     * multi-module test, NESTED a file below such a test, and OTHER any other file.
     */
    enum Place {
        INVALID, RUN, MODULE, NESTED, OTHER
    }

    /** Turns .rfla text into a module: rfla's assembler, or in a test one that writes a defect. */
    interface Assembly {
        byte[] assemble(byte[] text) throws AssemblyException;
    }

    /** Turns a module into its canonical text: rfld's disassembler, or in a test one that prints a defect. */
    interface Disassembly {
        byte[] disassemble(byte[] module) throws ModuleFormatException;
    }

    private Suite() {
    }

    /**
     * The exit code: 0 when every file passes, 1 when one fails or, with --cover-r0, the report lists an R0 opcode,
     * 2 for wrong arguments, unreadable or no files.
     */
    static int run(String[] args, PrintStream out, PrintStream err) {
        boolean coverR0 = args.length > 0 && args[0].equals(COVER_R0);
        String[] rest = coverR0 ? Arrays.copyOfRange(args, 1, args.length) : args;
        if (rest.length != 1 || rest[0].startsWith("--")) {
            err.println("Usage: stage0 test [--cover-r0] <directory>");
            return 2;
        }
        Path root = Path.of(rest[0]);
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> files = paths.filter(path -> path.toString().endsWith(".rfla")).sorted().toList();
            if (files.isEmpty()) {
                err.println("test: no .rfla files in " + root);
                return 2;
            }
            ModuleSource lib = modules(root.resolve("lib"), files);
            Set<Path> tests = tests(root, files);
            var sources = new HashMap<Path, ModuleSource>();
            for (Path test : tests) {
                sources.put(test, path(modules(test, files), lib));
            }
            var executed = new HashSet<Integer>();
            int failures = 0;
            int programs = 0;
            for (Path file : files) {
                Place place = place(root, file, tests);
                String failure = check(place, file.toString(), Files.readAllBytes(file), Assembler::assemble,
                        Disassembler::disassemble, lib, sources.getOrDefault(file.getParent(), lib), executed);
                if (failure == null) {
                    out.println("PASS " + file);
                } else {
                    failures++;
                    out.println("FAIL " + file + ": " + failure);
                }
                programs += place == Place.RUN ? 1 : 0;
            }
            out.println(files.size() + " files, " + failures + " failures");
            // Without a program in run/, the report is not printed, so it lists no opcode to fail on.
            boolean uncovered = false;
            if (programs > 0) {
                out.println(report(executed));
                uncovered = !unrun(executed).isEmpty();
            }
            return failures == 0 && !(coverR0 && uncovered) ? 0 : 1;
        } catch (IOException | UncheckedIOException e) {
            err.println("test: cannot read " + root + ": " + e);
            return 2;
        }
    }

    // The R0 opcodes that no program executed, in the order of their numbers (TST-19). With --cover-r0 a listed
    // opcode fails the run (TST-19); without it, the report fails nothing.
    private static List<String> unrun(Set<Integer> executed) {
        var missing = new ArrayList<String>();
        for (int code = 0; code <= ((Opcode.PREFIX << 8) | 0xFF); code++) {
            if (Opcode.isDefined(code) && Opcode.isR0(code) && !executed.contains(code)) {
                missing.add(Opcode.mnemonic(code));
            }
        }
        return missing;
    }

    // The line of the report: the count of R0 opcodes, then the ones that no program executed (TST-19).
    private static String report(Set<Integer> executed) {
        int r0 = 0;
        for (int code = 0; code <= ((Opcode.PREFIX << 8) | 0xFF); code++) {
            if (Opcode.isDefined(code) && Opcode.isR0(code)) {
                r0++;
            }
        }
        List<String> missing = unrun(executed);
        return r0 + " R0 opcodes, " + missing.size() + " that no program runs" + (missing.isEmpty() ? ""
                : ": " + String.join(" ", missing));
    }

    // The directories under run/ that hold a test.rfla (TST-13). The directory of run/ itself is not one, as a
    // test.rfla there is a program.
    private static Set<Path> tests(Path root, List<Path> files) {
        var tests = new HashSet<Path>();
        for (Path file : files) {
            Path relative = root.relativize(file);
            if (relative.startsWith("run") && relative.getNameCount() >= 3
                    && file.getFileName().toString().equals("test.rfla")) {
                tests.add(file.getParent());
            }
        }
        return tests;
    }

    // The modules that the files directly in a directory hold (TST-13): lib/ for the programs of run/, and a test
    // directory for its test, but not its test.rfla. The module of requires m is the file m.rfla. A file that does not
    // assemble fails in its own check.
    private static ModuleSource modules(Path directory, List<Path> files) throws IOException {
        var modules = new HashMap<String, ModuleData>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (file.getParent().equals(directory) && !name.equals("test.rfla")) {
                try {
                    modules.put(moduleName(file.toString()),
                            new ModuleData(file.toString(), Assembler.assemble(Files.readAllBytes(file))));
                } catch (AssemblyException e) {
                    // Reported with the file.
                }
            }
        }
        return modules::get;
    }

    // The module path of a test (TST-13): its own modules, then the modules of lib/.
    private static ModuleSource path(ModuleSource own, ModuleSource lib) {
        return name -> {
            ModuleData found = own.find(name);
            return found != null ? found : lib.find(name);
        };
    }

    // The place of a file. A file that is directly in a test directory is test.rfla, which runs, or one of its
    // modules; a file deeper in one only round-trips.
    private static Place place(Path root, Path file, Set<Path> tests) {
        Path relative = root.relativize(file);
        if (relative.startsWith("invalid")) {
            return Place.INVALID;
        }
        if (!relative.startsWith("run")) {
            return Place.OTHER;
        }
        if (tests.contains(file.getParent())) {
            return file.getFileName().toString().equals("test.rfla") ? Place.RUN : Place.MODULE;
        }
        for (Path test : tests) {
            if (file.startsWith(test)) {
                return Place.NESTED;
            }
        }
        return Place.RUN;
    }

    // The name of the module that a file holds, which is the file name without .rfla (TST-13).
    private static String moduleName(String file) {
        String name = Path.of(file).getFileName().toString();
        return name.substring(0, name.length() - ".rfla".length());
    }

    // What a directive of a file that runs no program says: test.rfla alone holds the directives of a multi-module
    // test (TST-13), and only a file in run/ holds them otherwise (TST-18).
    private static String holder(Place place) {
        return place == Place.MODULE || place == Place.NESTED ? "only test.rfla holds" : "only a file in run/ holds";
    }

    // The failure of one file, or null when it passes. The file names the module in messages of VM0, and a
    // program adds the opcodes that it executes to executed. lib holds the modules of lib/, and path the module path
    // of the program, which for a file of a multi-module test is its own modules before those of lib/ (TST-13).
    static String check(Place place, String file, byte[] text, Assembly assembly, Disassembly disassembly,
            ModuleSource lib, ModuleSource path, Set<Integer> executed) {
        Directives directives = directives(text);
        List<String> errors = directives.errors();
        if (errors.size() != (place == Place.INVALID ? 1 : 0)) {
            return place == Place.INVALID ? "a file in invalid/ holds one expect-error, not " + errors.size()
                    : "only a file in invalid/ holds an expect-error";
        }
        List<String> outputs = directives.outputs();
        if (place != Place.RUN && !outputs.isEmpty()) {
            return holder(place) + " an expect-output";
        }
        List<String> exits = directives.exits();
        if (place != Place.RUN && !exits.isEmpty()) {
            return holder(place) + " an expect-exit";
        }
        if (exits.size() > 1) {
            return "a file in run/ holds at most one expect-exit, not " + exits.size();
        }
        List<String> exceptions = directives.exceptions();
        if (place != Place.RUN && !exceptions.isEmpty()) {
            return holder(place) + " an expect-throws";
        }
        if (exceptions.size() > 1) {
            return "a file in run/ holds at most one expect-throws, not " + exceptions.size();
        }
        List<String> args = directives.args();
        if (place != Place.RUN && !args.isEmpty()) {
            return holder(place) + " an args line";
        }
        if (args.size() > 1) {
            return "a file in run/ holds at most one args line, not " + args.size();
        }
        String uncaught = exceptions.isEmpty() ? null : exceptions.get(0);
        // Without expect-exit, a program exits with 0, or with 1 after an uncaught exception (VM-28).
        int exitCode = !exits.isEmpty() ? exitCode(exits.get(0)) : uncaught == null ? 0 : 1;
        if (exitCode < 0) {
            return "expect-exit takes a number from 0 to 255, not \"" + exits.get(0) + "\"";
        }
        byte[] module;
        try {
            module = assembly.assemble(text);
        } catch (AssemblyException e) {
            if (place != Place.INVALID) {
                return e.getMessage();
            }
            String found = Diagnostic.name(e.code()) + " @ " + e.line() + ":" + e.column();
            return found.equals(errors.get(0)) ? null : "expected " + errors.get(0) + ", found " + e.getMessage();
        }
        if (place == Place.INVALID) {
            return "expected " + errors.get(0) + ", but the file assembles";
        }
        ModuleDef definition;
        try {
            definition = ModuleReader.read(module);
        } catch (ModuleFormatException e) {
            return "the reader rejects the module: " + e.getMessage();
        }
        if (place == Place.MODULE) {
            // A module of a test holds the name of its file (MOD-03), and no directory of the module path may offer it
            // twice (TST-13): the directory and lib/ are the two directories of the module path.
            String name = moduleName(file);
            if (!definition.name().equals(name)) {
                return "the file holds the module " + definition.name() + ", not " + name + " (MOD-03)";
            }
            ModuleData other = lib.find(name);
            if (other != null) {
                return "two directories of the module path hold " + name + ".rfla: " + other.file() + " and " + file
                        + " (MOD-03)";
            }
        }
        String failure = roundTrip(module, assembly, disassembly);
        return failure != null || place != Place.RUN ? failure : execute(file, module, args.isEmpty() ? List.of()
                : words(args.get(0)), outputs, exitCode, uncaught, path, executed);
    }

    // The arguments of main that an args line gives: the words of its value, which spaces separate, so an argument is
    // neither empty nor holds a space (TST-18).
    private static List<String> words(String value) {
        var words = new ArrayList<String>();
        for (String word : value.split(" ")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    // The round trip of BC-08 (TST-13): module A gives text T, T assembles to module B, and B gives
    // text T2. It holds when A equals B and T equals T2; the failure, or null when it holds.
    private static String roundTrip(byte[] a, Assembly assembly, Disassembly disassembly) {
        try {
            byte[] t = disassembly.disassemble(a);
            byte[] b = assembly.assemble(t);
            int offset = Arrays.mismatch(a, b);
            if (offset >= 0) {
                return String.format(Locale.ROOT, "the canonical text assembles to other bytes, from offset 0x%X", offset);
            }
            int at = Arrays.mismatch(t, disassembly.disassemble(b));
            return at < 0 ? null : "the canonical text changes in the round trip, from line " + line(t, at);
        } catch (ModuleFormatException e) {
            return "the module has no canonical text: " + e.getMessage();
        } catch (AssemblyException e) {
            return "the canonical text does not assemble: " + e.getMessage();
        }
    }

    // A program of run/ on a new VM0 in this JVM (TST-18), with these arguments of main (TST-18): the low 8 bits of its
    // exit code, as Linux gives them, equal the expected code, the type of its uncaught exception equals the expected
    // one, or it has none, and its standard output equals the expect-output lines, each followed by LF, byte for
    // byte. Standard error is not compared, but a failure shows its first line.
    private static String execute(String file, byte[] module, List<String> args, List<String> outputs,
            int expectedExit, String expectedUncaught, ModuleSource path, Set<Integer> executed) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        Vm.Result result = Vm.run(new ModuleData(file, module), path, null, args,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        executed.addAll(result.counts().keySet());
        String error = err.toString(StandardCharsets.UTF_8);
        int exitCode = result.exitCode() & 0xFF;
        if (exitCode != expectedExit) {
            return "the exit code is " + exitCode + ", expected " + expectedExit + (error.isEmpty() ? "" : ": "
                    + error.split("\n", 2)[0]);
        }
        if (!Objects.equals(result.uncaught(), expectedUncaught)) {
            return (result.uncaught() == null ? "no exception is uncaught" : "the uncaught exception is "
                    + result.uncaught()) + ", expected " + (expectedUncaught == null ? "none" : expectedUncaught);
        }
        var expected = new StringBuilder();
        for (String output : outputs) {
            expected.append(output).append('\n');
        }
        if (Arrays.equals(expected.toString().getBytes(StandardCharsets.UTF_8), out.toByteArray())) {
            return null;
        }
        return difference(outputs, out.toString(StandardCharsets.UTF_8));
    }

    // The first line where the output and the expect-output lines differ.
    private static String difference(List<String> outputs, String output) {
        String[] pieces = output.split("\n", -1);
        // Each piece but the last ends with LF; the last is the text after the last LF.
        int lines = pieces.length - 1;
        String rest = pieces[lines];
        int i = 0;
        while (i < lines && i < outputs.size() && pieces[i].equals(outputs.get(i))) {
            i++;
        }
        String expected = i < outputs.size() ? "\"" + outputs.get(i) + "\"" : "no more output";
        if (i < lines) {
            return "output line " + (i + 1) + " is \"" + pieces[i] + "\", expected " + expected;
        }
        if (!rest.isEmpty()) {
            return "output line " + (i + 1) + " is \"" + rest + "\" without a line end, expected " + expected;
        }
        return "output line " + (i + 1) + " is missing, expected " + expected;
    }

    // The line of the byte at the index, counted from 1.
    private static int line(byte[] text, int index) {
        int line = 1;
        for (int i = 0; i < index; i++) {
            if (text[i] == '\n') {
                line++;
            }
        }
        return line;
    }

    // The values of the directives of TST-01 among the leading // lines of the file. The value of
    // expect-output, expect-exit, expect-throws and args is the text after its colon and one space; that of
    // expect-error has no outer spaces.
    private static Directives directives(byte[] text) {
        var directives = new Directives(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>());
        for (String line : new String(text, StandardCharsets.UTF_8).split("\n")) {
            if (!line.startsWith("//")) {
                break;
            }
            if (line.startsWith(EXPECT_ERROR)) {
                directives.errors().add(line.substring(EXPECT_ERROR.length()).strip());
            } else if (line.startsWith(EXPECT_OUTPUT)) {
                directives.outputs().add(value(line, EXPECT_OUTPUT));
            } else if (line.startsWith(EXPECT_EXIT)) {
                directives.exits().add(value(line, EXPECT_EXIT));
            } else if (line.startsWith(EXPECT_THROWS)) {
                directives.exceptions().add(value(line, EXPECT_THROWS));
            } else if (line.startsWith(ARGS)) {
                directives.args().add(value(line, ARGS));
            }
        }
        return directives;
    }

    private static String value(String line, String directive) {
        String value = line.substring(directive.length());
        return value.startsWith(" ") ? value.substring(1) : value;
    }

    // The exit code that an expect-exit gives: a number from 0 to 255, the codes that Linux gives, or -1.
    private static int exitCode(String value) {
        return value.matches("[0-9]{1,3}") && Integer.parseInt(value) <= 255 ? Integer.parseInt(value) : -1;
    }

    private record Directives(List<String> errors, List<String> outputs, List<String> exits, List<String> exceptions,
            List<String> args) {
    }
}
