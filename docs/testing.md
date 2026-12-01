# Testing

How Reflect is tested, from source conformance tests to bootstrap checks, differential runs,
fuzzing against the Lean model, and examples.md itself, including the bytecode suite (§7) and the
unit tests (§4) of stage0. Conventions: [architecture.md](architecture.md) §0.

## 1. Kinds of tests

| Kind | Checks | Runs on |
|---|---|---|
| conformance (§2) | language rules, diagnostics, output | VM0, then `rfl` in every tier and AOT |
| unit (§4) | compiler, VM and library internals | VM0 or `rfl` |
| bootstrap (§5) | fixpoint, identical output on VM0 and `rfl` | CI |
| differential (§6) | interpreter, JIT and AOT agree | `rfl` |
| bytecode (§7) | `rfla`/`rfld` round trips, R0 execution, and later verifier rejections | VM0 now; later `rfl` |
| collector stress (§8) | precise maps, barriers, interior pointers | `rfl` |
| fuzzing (§9) | random well-typed programs against the Lean oracle | CI, nightly |
| examples (§10) | every example in examples.md | CI |

## 2. Conformance tests

- **TST-01 [Details proposed, except `expect-output`, `expect-error`, `expect-exit`,
  `expect-throws` and `args`, and how a runner compares them]** A test is a
  source file whose leading comments state the expectations (ex §12.1):

  | Directive | Meaning |
  |---|---|
  | `// expect-output: text` | one line of standard output, in order |
  | `// expect-error: CODE @ line:col` | a compile error at that position |
  | `// expect-warning: CODE @ line:col` | a warning at that position |
  | `// expect-exit: n` | the process exit code |
  | `// expect-throws: Type` | an uncaught exception of that type |
  | `// args: a b c` | arguments for `main` |
  | `// requires-feature: name` | skipped when the compiler lacks the feature (§3) |
  | `// tiers: interpret, jit, aot` | restricts the tiers (default: all) |

  Line and column count from the first line of the file, comments included. Tests live in
  `tests/lang/<feature>/`; a directory containing `module-info.rfl` files is one multi-module test
  whose expectations sit in a `test.rfl` at its root.

  The value of a directive is the text after its colon and one space; that of `expect-error` has
  no outer spaces. Directives stand in the leading `//` lines of the file, up to the first line
  that is not a `//` line. Standard output must equal
  the `expect-output` lines, each followed by LF, byte for byte, so a test without `expect-output`
  prints nothing. The low 8 bits of the exit code, as Linux gives them, must equal `expect-exit`, a
  number from 0 to 255, or else 1 with `expect-throws` and 0 without it. The qualified name of the
  type of the uncaught exception must equal `expect-throws`, so a test without `expect-throws`
  throws none, and a subtype of the type that a test names does not match, though a `catch` of the
  type catches it. Standard error is not compared. A test holds at most one `args`,
  whose words, which spaces separate, are the arguments of `main`, so an argument is neither empty
  nor holds a space; without it, `main` gets none. A test holds at most one `expect-exit` and one
  `expect-throws`. The stage0 runner of TST-13 applies these rules to `.rfla` tests; the other
  directives wait for the compiler.

  ```reflect
  // file: tests/lang/nullability/cast-null.rfl
  // expect-throws: reflect.core.NullPointerException
  // requires-feature: nullability
  namespace tests.nullability;

  public final class Main {
      public static void main(String[] args) {
          Object? o = null;
          String s = (String) o;            // NUL-05: null cast to a non-null type
      }
  }
  ```

## 3. Features and proof status

- **TST-02 [Proposed]** `tests/features.rfl` lists every feature: its name (used by
  `requires-feature`), the rule IDs it covers, the first compiler that supports it, its
  Featherweight Reflect layer, and its status (`experimental` or `stable`). Each compiler declares
  the features it supports, so one suite follows the language from R0 onward.
- **TST-06** A feature becomes `stable` only when its layer's theorems are
  proven (formal-model.md); the v1.0 release check fails if a feature marked stable lacks a proof,
  and experimental features need `--experimental` from v1.0 on.

## 4. Unit tests

- **TST-03** Unit tests in Reflect use `@Test` from `reflect.testing` and are found by
  reflection (ex §12.1); `rfl test` runs them and the conformance suite. Assertions throw
  `AssertionError`; a test passes when it returns normally.
- **TST-14** The unit tests of stage0 (Java) use a small harness in
  `stage0/test/reflect/stage0/test`: the `@Test` annotation, `TestRunner` and `Assertions`.
  `TestRunner out/stage0/test-classes` finds the classes named `*Test` (skipping nested `$`
  classes; further arguments name the classes to run instead), sorts classes and methods, and
  runs each method that carries `@Test`; a `@Test` method that is not `public static void` without
  parameters fails. It prints `PASS <class>.<method>`, or `FAIL <class>.<method>` with the stack
  trace, per test, then `<n> tests, <m> failures`. The exit code is 0, or 1 when a test fails, or
  2 for an empty suite (`No @Test methods found.`) or a missing argument. Its own tests run
  passing, failing and invalid fixtures in child JVMs. The `unit` job runs it, and the tests stay
  outside `stage0.jar` (BOOT-10). `VmTest` checks the stack traces and the causes of uncaught
  exceptions, which `test` of TST-13 does not compare.

  *Rationale:* The harness needs nothing to download, and it leaves with stage0 at v0.6.

## 5. Bootstrap tests

- **TST-07 [Proposed]** CI builds the compiler with the seed, then with itself, and compares bytes
  (BOOT-05, BOOT-06). Before v0.6 it also compares the output of `rflc` running on VM0 and on
  `rfl` for the whole stdlib and compiler.

## 6. Differential tests

- **TST-08 [Proposed]** The conformance suite runs with `--interpret`, with the JIT, and AOT;
  output, exit codes and exceptions must match exactly (JIT-07). A failure in only one tier points
  at that tier.

## 7. Bytecode tests

- **TST-09 [Proposed]** Every module the suite produces goes through `rfld` then `rfla` and must
  come back byte-identical (BC-08). Hand-written invalid `.rfla` files, each tagged with the rule it
  breaks (`// expect-verify-error: BC-07 uninitialized`), must be rejected by the verifier.
- **TST-13** Hand-written
  `.rfla` tests live in `tests/bytecode/`: `format/` holds modules that are assembled and
  round-tripped, not run, `lib/` the stub modules of `reflect.core` and `reflect.io` (TST-16),
  `run/<area>/` programs with the directives of TST-01, run on VM0 with the modules of `lib/` as
  their module path, and `invalid/` files that `rfla` must reject. The command `stage0 test
  [--cover-r0] <directory>` (`Suite`) checks the `.rfla` files under the directory in path order,
  and prints `PASS <file>` or `FAIL <file>: <reason>` for each, then `<n> files, <m> failures`. Its
  exit code is 0 when every file passes, 1 when a file fails or `--cover-r0` finds an unrun opcode
  (TST-19), and 2 when the directory holds no `.rfla` file, the arguments are wrong or the
  directory cannot be read (development.md §3.4). A file directly in `lib/` holds the
  module that its name names, so `lib/m.rfla` holds the module of `requires m`.

  `rfla` stops at the first error, so a file in
  `invalid/` holds one `// expect-error: RFAnnnn @ line:col`, with a code of bytecode.md §8.2;
  line and column count code points from 1 (a tab is one column). A file outside `invalid/`
  holds no `expect-error`, assembles, is accepted by the reader, and round-trips (BC-08, TST-09):
  `rfld` turns its module A into the text T, `rfla` turns T into the
  module B, and `rfld` turns B into the text T2; A must equal B, and T must equal T2. A failure
  names the first differing byte offset of B or the first differing line of T2. Only a file
  in `run/` holds an `expect-output`, an `expect-exit`, an `expect-throws` or an `args`; the runner
  reads the directives from the leading `//` lines of a file (TST-01), and a file in `run/` runs
  as TST-18 says.

  A directory below `run/<area>/` that holds a `test.rfla` is one multi-module test:
  only its `test.rfla` runs, with the modules of the directory before those of `lib/` as its module
  path. Each other file directly in the directory holds the module that its name names (the module
  name equals the file name without `.rfla`, MOD-03), and no module may also stand in `lib/`,
  since the two directories of the module path offer no name twice. A file deeper in the directory
  only round-trips. No file of the directory but `test.rfla` holds a directive. Every file has its
  own `PASS` or `FAIL` line.
  - [Proposed] The suite stays as the instruction-level tests of VM0 and later of `rfl` in every
    tier (TST-08, TST-09), and the runner grows into the conformance runner of v0.1, which runs
    `.rfl` tests (TST-01).
- **TST-15** `DocumentTest`, with `MarkdownTable`, in `stage0/test/reflect/stage0/bytecode`
  compares the tables of bytecode.md with the constants of `reflect.stage0.bytecode`, in both
  directions: the opcode table with its Stack column and R0 marks, the family ranges of BC-04, the
  signature codes, the table IDs and layouts, the flags and kinds, the verification types, the
  limits, the header layout, the section IDs, the operand syntax, and the diagnostic codes of §8.2
  against `Diagnostic`. It checks that the grammar rules of §8.1 are defined and reachable, that
  `rfld` puts `@` before the quoted words of the grammar, and four sentences of BC-02 in prose.
  `rfla` computes `.maxstack` from the Stack column. The `unit` job runs the test, and a changed
  number, row or constant fails it with the file and line.

  *Rationale:* The numbers of the format stand in code and in the document, and the
  test keeps both equal. The effects of the instructions are a rule of the format because `rflc0`
  and the verifier need the same ones.
- **TST-16** `tests/bytecode/lib/reflect.core.rfla` and `reflect.io.rfla` are hand-written stubs
  of the stdlib modules, used until v0.1 compiles the stdlib; v0.1 replaces them with the stdlib
  sources and keeps the native table of VM0 (BOOT-04). `reflect.core` declares:
  - `Object` (native `toString`; `equals` through `ceq.ref`), `Comparable<T>`, `String` (it
    implements `Comparable<String>`; natives `equals`, `get_length`, `charAt`, `compareTo`,
    `valueOf` overloads and `concat`), `Runtime` (native `exit(int)`), the abstract `Array` and
    `Class<T>`;
  - `Throwable`, `Exception`, `RuntimeException`, `Error`, `NullPointerException`,
    `ArithmeticException`, `IndexOutOfBoundsException`, `NegativeArraySizeException`,
    `ClassCastException`, `ExceptionInInitializerError`, `TypeLoadError`, `AbstractMemberError`,
    `StackOverflowError` and `OutOfMemoryError`;
  - the primitive structs `Boolean` to `Float64`, where `Int32` implements `Comparable<int>`
    through a native `compareTo(int)` that gives the result of Java's `Integer.compare` (-1, 0 or
    1), unlike `String.compareTo`. `call.constrained` on `Comparable<T>` (BC-16) runs on it first.

  `reflect.io` requires `reflect.core` and declares `Console` (the private native
  `write(int fd, String)`, `print(Object?)`, `println(Object?)` and `println()`) and
  `IOException`. The natives take the names of ex §2.11. The stub declares no `operator ==` for
  `String`: `==` on strings waits for the operator lowering of v0.1. The set of `String` natives
  grows with the tests that need it, and the stdlib sources of v0.1 fix it. What VM0 needs of the
  stubs besides these declarations is in VM-30 to VM-34 and VM-38 (the exceptions that VM0 raises,
  `Class<T>`, the primitive structs and the descriptors 1 and 2 of `Console.write`).

  *Rationale:* Types built into VM0 would bypass the loader, which the stubs test.
- **TST-17 [Open]** TST-09 puts verifier rejections in hand-written `.rfla` files, but names no
  directory. `invalid/` holds the files that `rfla` rejects, with one `expect-error` each; a file
  that assembles and that the verifier must reject, tagged
  `// expect-verify-error: BC-07 uninitialized`, has no home. The verifier arrives in v0.7
  (BC-07).
- **TST-18** A program under `run/` runs on a new VM0 inside the JVM of `test`, not through
  `vm0 run` in a child JVM, with the words of its `args` line as the arguments of `main` (an
  array of `reflect.core.String`) and the modules of `lib/` as the module path; the run yields the
  standard output, the exit code and the type of the uncaught exception that TST-01 compares.

  *Rationale:* The opcode counts of the run (BOOT-04) need no file.
- **TST-19** When `run/` holds a program, `test` lists, after the counts of TST-13, the R0
  opcodes that no program started, in opcode order, as
  `<r> R0 opcodes, <k> that no program runs: <mnemonics>`, and without the colon and the list when
  `k` is 0. The R0 opcodes are those marked in bytecode.md §5.1. Without `--cover-r0` the report
  fails nothing; with it, a listed opcode fails the run with exit code 1. The jobs `bytecode` and
  `all` of the build image pass `--cover-r0`.

  *Rationale:* A part of the suite alone does not run every R0 opcode, so the check covers the
  whole of `tests/bytecode`.

## 8. Collector stress

- **TST-10 [Proposed]** Nightly runs of the suite in the collector's stress modes (GC-08): collect at
  every allocation, at every safepoint, verify the heap after each collection, poison freed memory.

## 9. Fuzzing and the Lean oracle

- **TST-11 [Proposed]** A generator produces random well-typed programs of the Featherweight
  Reflect fragments, prints them as Reflect source, and compares `rflc` plus `rfl` with the Lean
  evaluator compiled from the model (LEAN-03). A mismatch is either an implementation bug or a gap
  between the model and the language, and both are filed.

## 10. examples.md as a test

- **TST-12 [Proposed]** A script extracts the code blocks of examples.md:
  - blocks starting with `// file:` form modules by path and are compiled together;
  - `// prints:` comments become expected output for the enclosing `main`, in order;
  - in `// rejected` blocks, each line with `// error:` must produce an error on that line;
  - `// future`, `// lowered`, `text`, `java` blocks and fragments without `// file:` are skipped.

  examples.md then cannot drift from the compiler unnoticed.

## 11. Continuous integration

- **TST-05** The current repository check is `docker/ci.sh all` in `reflect-build` (BLD-09). It
  builds stage0, runs the Java unit tests, runs the `.rfla` suite with `--cover-r0`, and builds the
  Lean project. It stops at the first failure. The editor extension tests run separately on the
  host as `npm test` ([development.md](development.md) §1.5). Later checks join the same entry
  point when their components exist: bootstrap and fixpoint checks (TST-07), tier comparisons
  (TST-08), verifier rejection files (TST-09), stress modes (TST-10), fuzzing (TST-11) and examples
  (TST-12). BLD-12 governs a hosted runner.
