# Bootstrapping

How Reflect comes to build itself with nothing else to maintain (design goal 1 of
[architecture.md](architecture.md) §2, ARC-01, ARC-02): stage0 and VM0 in Java, R0,
transliteration, the fixpoint, Reflect-S and the boot image, releases, and the retirement of Java.
Conventions: [architecture.md](architecture.md) §0.

## 1. Constraints

- **BOOT-01** Stage0 is the Java 21+ bootstrap boundary. The current implementation contains the
  bytecode model, reader, writer, assembler and disassembler; VM0; and the `rfla`, `rfld`, `vm0`
  and `test` commands. The R0 compiler `rflc0` is added at v0.1, and the transliterator at v0.2.
  No C or C++ appears at any stage; the real VM is Reflect-S code that `rflc` compiles ahead of
  time to machine code (§7). Speed does not matter in stage0; avoiding throwaway debt does.

  *Rationale:* Reflect needs no external toolchain to maintain, and stage0 may be very slow from
  the start if that avoids technical debt.
- **BOOT-07** A release publishes `rfl`, `rflc.rflc`, the stdlib modules and
  Docker images. Each version builds from the previous release (Rust's model). The first release,
  v0.6, has the native VM and ends the need for Java; stage0 is then tagged and deleted.

  *Rationale:* A seed committed to the repository, as OCaml (`boot/`) and Zig (`zig1.wasm`) keep
  one, is not used; a fresh checkout downloads the previous release.

## 2. The chain

```mermaid
flowchart TD
    J["stage0 (Java 21): rflc0 + VM0"]
    R["compiler/ sources (Reflect)"]
    V["vm/ sources (Reflect-S)"]
    J -->|"rflc0 compiles"| C1["rflc.rflc build 1"]
    R --> C1
    C1 -->|"runs on VM0, compiles compiler/"| C2["rflc.rflc build 2"]
    C2 -->|"runs on VM0, compiles compiler/"| C3["rflc.rflc build 3, bytes equal build 2: fixpoint"]
    C2 -->|"AOT backend compiles vm/"| N["rfl: static x86-64 ELF"]
    V --> N
    N -->|"runs build 2 on compiler/"| C4["rflc.rflc build 4, bytes equal build 2"]
    C4 --> REL["v0.6 release: rfl, rflc.rflc, stdlib, Docker images"]
    REL -->|"v0.7 builds from it alone"| NEXT["next release"]
```

| Step | Compiler | Runs on | Produces |
|---|---|---|---|
| 1 | `rflc0` (Java) | JVM | stdlib and `rflc` build 1 |
| 2 | build 1 | VM0 | build 2 (differs from build 1: different compilers) |
| 3 | build 2 | VM0 | build 3, byte-identical to build 2 |
| 4 | build 2 with the AOT backend | VM0 | `rfl` |
| 5 | build 2 | `rfl` | build 4, byte-identical to build 2 |
| 6 | release | | v0.6; stage0 deleted |
| later | previous release | `rfl` | next release |

## 3. Stage0

- **BOOT-10** Stage0 is built with plain `javac` and `jar` from a script in the build image; no
  Maven or Gradle, since it is deleted at v0.6. `sh stage0/build.sh` removes `out/stage0/classes`
  and `out/stage0/test-classes`, compiles `stage0/src` with `javac --release 21` (the source paths
  in `LC_ALL=C` sorted order), and packs `out/stage0/stage0.jar` with `reflect.stage0.tools.Main`
  as its entry point. The jar holds no test classes: `stage0/test` is compiled against the classes
  into `out/stage0/test-classes` (TST-14). The jobs `stage0`, `unit`, `bytecode` and `all` of the
  build image run the script first.
  Packages:
  - `reflect.stage0.bytecode`: the module format (bytecode.md): model, reader, writer, assembler
    and disassembler, with the constants of the format (`Opcode`, `SigCode`, `TableId`, `Flags`,
    `Header`, `SectionId`, `VerificationType`, `Limits`, `Diagnostic`). It works on byte arrays and
    does no file access. It is R0-shaped Java (BOOT-03) that uses only `reflect.stage0.lib` and the
    mapped `java.lang` types, so the transliterator prints it as `reflect.bytecode`; `Sha256`,
    `Utf8` and `Utf16` are written by hand, since the package uses nothing else, and unit tests
    compare them with `MessageDigest` and `String.getBytes`.
  - `reflect.stage0.lib`: the facade `ArrayList`, `HashMap`, `List`, `Map`, `Comparator` and the
    `Nullable` annotation (§5). Its members are R0-shaped, with the names of LIB-04, over
    `java.util`. The transliterator maps the package to `reflect.collections` and does not print
    it. It offers no map iteration, and every sort is a total order (BOOT-05). `Nullable` is a
    `TYPE_USE` annotation with JSpecify's meaning: an unmarked type is non-null.
  - `reflect.stage0.vm`: VM0 (BOOT-04).
  - `reflect.stage0.tools`: the command lines `rfla`, `rfld`, `vm0` and `test` behind `Main`
    (`Rfla`, `Rfld`, `Vm0`, `Suite`; TST-13).

  `vm` and `tools` are plain Java, not transliterated, and leave with stage0 at v0.6 (BOOT-15).
  `stage0/test` holds the unit tests and their harness (TST-14).

  *Rationale:* The build image holds no JSpecify and its jobs have no network, so `Nullable` is
  declared in `lib`. A hand-written array list and hash map were rejected: they need an unchecked
  `T[]` cast.
  - [Proposed] `reflect.stage0.compiler` (`rflc0`, v0.1) and `reflect.stage0.translit` (v0.2) are
    the packages still to come.
- **BOOT-11** The module format has one writer, written in stage0 in `reflect.stage0.bytecode`.
  The transliterator prints it as `reflect.bytecode`, the module that `rflc` and `rfl` use
  (ARC-11); there is no Java port and no second writer.
  - [Proposed] `rflc0` has the pipeline of `rflc` (architecture.md §4) without generators,
    analyzers or `const` methods, restricted to R0. It emits modules through that writer, whose
    output is checked against `rfld` output in tests. From v0.1 it writes stack maps (BC-19).
- **BOOT-04** VM0 (`reflect.stage0.vm`):
  - loads the same `.rflc` files as `rfl` and interprets the stack bytecode directly with a
    `switch`, with no register form, quickening or JIT; a Reflect call is one Java call (`invoke`
    and `execute`, two Java frames);
  - runs the R0 instructions of bytecode.md §5.1 only: an instruction outside R0 stops VM0. The
    instructions for static virtual members, structs and `ref` (`call.svirt`, `call.recv`,
    `ldrecv`, `ldflda`, `initobj`, `ldelema`) arrive with v0.4, those of other features with the
    features;
  - holds `i32` and the smaller integer types as `Integer`, `i64` as `Long`, `f32` as `Float` and
    `f64` as `Double`, and a reference as an object, array, box, `String` or null; every NaN that
    arithmetic or a conversion between `f32` and `f64` gives is replaced by the canonical NaN of
    NUM-04 (VM-39), since the JVM on x86-64 keeps payloads and gives others (`0.0/0.0` is
    `FFF8000000000000`);
  - represents a Reflect object as an `Instance` that holds its run-time type and a slot array,
    an array as the Java array of its storage kind (BC-04: `byte[]` for `boolean`, `byte` and
    `ubyte`, `short[]` for `short`, `ushort` and `char`, `int[]`, `long[]`, `float[]` and
    `double[]` for the others, `Object[]` for references; an enum takes the kind of its backing
    type), and `String` as `java.lang.String` (both UTF-16);
  - borrows the JVM's collector;
  - creates one run-time type per definition and closed type-argument list, nullability included,
    so reified generics behave as on `rfl`, and one run-time method per run-time type, method
    definition and closed method type-argument list. In an instantiation the `VAR` of its fields,
    base, interfaces and `Override` rows closes through its type arguments. The override check
    compares closed types only where a signature names a type parameter, and otherwise compares
    spellings and loads no type;
  - stops with exit code 2 at a generic virtual method or a generic override (VM-29; "VM0 does not run
    generic virtual methods yet"; BOOT-02);
  - checks neither the kinds nor the bounds of an instantiation (GEN-10 is a compile-time check,
    and reflective `instantiate` adds the check in v0.5), and does not read the `GenericParam` and
    `GenericConstraint` rows, which it writes, reads and round-trips like the others. It does not
    check `.exports` (MOD-08);
  - implements natives as Java methods in a table that names, for each, the trusted module that may
    declare it (LIB-03). The natives are `Console.write`, `Runtime.exit`, `Object.toString`, `Class.get_name`,
    `Class.toString`, the `String` natives and `Int32.compareTo`, which the stub modules of TST-16 declare; from v0.1 the stdlib sources
    replace the stubs and the native table stays;
  - throws a Java exception (`Thrown`) that wraps the Reflect `Throwable`, and maps a JVM
    `OutOfMemoryError` in an instruction to the Reflect one, which it makes as it makes its other
    exceptions, or else lets it reach the caller of `Vm.run`;
  - counts its frames, natives included, and throws the Reflect `StackOverflowError` at a call that
    would make more than 200,000, as the limit of VM-20, at the same depth on every run (BOOT-17);
  - counts each instruction it starts, by opcode, and returns the counts in `Vm.Result.counts`
    (TST-19);
  - has no verifier, JIT or pointers.

  *Rationale:* A check of the kinds and bounds in the style of the CLR needs the subtyping of
  partly loaded types, for example for `E extends Enum<E>`, so VM0 leaves it to the compiler.
  - [Proposed] VM0 implements finalization with `java.lang.ref.Cleaner` references drained only at
    the defined points (memory.md §6), and weak references, both in v0.1 with the stdlib; it adds
    natives for files and time, and static virtual dispatch with v0.4. It runs generators for as
    long as `rflc` runs on it.
  - [Proposed] Target: build 2 compiles the compiler in minutes.
- **BOOT-17** The stack of VM0. `main` runs on a platform thread named `vm0 main` with a stack of
  256 MiB (`Vm.STACK_SIZE`). A call takes about 180 to 310 bytes, so 200,000 frames take about
  60 MiB and leave room for frames four times as large. The `StackOverflowError` of the limit
  runs its constructors four frames past the limit, so VM0 makes its exceptions past it, and only
  the JVM stack bounds calls while it makes one. A static initializer whose call the limit stops
  has failed, with that error as its cause (VM-07, MEM-06).

  The JVM's own `StackOverflowError`, which the limit keeps out of reach of calls, stays a fault
  for the recursion of VM0 itself, for example a cycle of base types. VM0 catches it at the bottom
  of the thread, prints `reflect.core.StackOverflowError: the calls fill the 256 MiB stack of VM0`
  to standard error and exits with code 1; `test` sees `reflect.core.StackOverflowError` as the
  uncaught type.

  *Rationale:* The default JVM stack of 1 MiB holds about 2,000 calls of VM0. A stack of 256 MiB
  holds at least 860,000 with `-Xint` (1,416,000 with the JIT), and an unbounded recursion fills it
  in 1.3 to 2.2 s. A stack of 1 GiB takes 5.4 to 8.0 s per runaway recursion and 1 GiB of memory,
  and one of 64 MiB leaves less room as the interpreter grows. A fixed limit gives the same depth
  on every run. A stop with exit code 2 was rejected, since a program on `rfl` gets a catchable
  `StackOverflowError`.

## 4. R0

- **BOOT-02 [Proposed]** R0 is the subset that stage0 accepts and that `rflc` is first written
  in. Everything outside R0 becomes usable in `compiler/` through feature staging (§6).

  | In R0 | Not in R0 |
  |---|---|
  | modules, file-scoped namespaces, imports | namespace blocks, generic aliases |
  | classes, interfaces with default methods, `virtual`/`override`, nested types | static virtual members, virtual constructors |
  | generics with bounds and wildcards, reified by VM0 | intersections, generic virtual methods, generic exceptions, `catch (E e)` |
  | primitives except unsigned, `String`, interpolation, arrays, nullability | unsigned types, structs, ref safety, `Span<T>`, tuples |
  | properties (auto and computed), simple enums, class records | events, operators, indexers, `@Flags`, per-constant enum bodies |
  | sealed types, `switch` with type patterns | record patterns, guards |
  | lambdas, method references, checked exceptions, try-with-resources | extension methods, varargs, iterators |
  | `const` over literals | `const` methods, generators, analyzers, `unsafe` |

## 5. R0-shaped Java and the transliterator

- **BOOT-03 [Details proposed]** R0-shaped Java (ex §12.3) is Java written so that a
  mechanical transliterator prints the equivalent Reflect:

  | Stage0 Java | R0 |
  |---|---|
  | `package a.b;` | `namespace a.b;` |
  | `reflect.stage0.lib` collections (`size()`, `get(i)`) | `reflect.collections` (`size` property, `get(i)`) |
  | `@Virtual` on a method | `virtual` |
  | `@Override` | `override` |
  | `static final class Nested` | `final class Nested` |
  | `Integer`, `List<Integer>` | `int`, `List<int>` |
  | `a.equals(b)` on strings | `a == b` |
  | `yield v;` in a switch expression | `return v;` |
  | `non-sealed` | `unsealed` |
  | `@Nullable T` (`reflect.stage0.lib.Nullable`, a `TYPE_USE` annotation with JSpecify's meaning), checked by `rflc0`; an unmarked type is non-null | `T?` |
  | `@Property` getter and setter pair | a property |
  | simple `enum` | value-type `enum` |
  | records, sealed interfaces, lambdas, method references, `var`, checked exceptions | the same |

  Stage0 Java must avoid: inner and anonymous classes, raw types, streams, Java reflection, `==`
  on boxed values or strings, `switch` with fallthrough, enums with bodies, static initialization
  that depends on order across classes, and any method that Java dispatches virtually without
  `@Virtual` or `@Override` (the transliterator rejects overriding without them).
- **BOOT-12 [Proposed]** The transliterator reads stage0 with the JDK's `com.sun.source.tree` API
  (no extra dependency), rejects anything outside R0-shaped Java with a source position, and
  prints `compiler/`, and `reflect.bytecode` from `reflect.stage0.bytecode` (BOOT-11). It maps
  `reflect.stage0.lib` to `reflect.collections` and does not print it (BOOT-10). It is rerun until
  the switch-over at v0.3 (roadmap.md), after which compiler work happens only in Reflect and
  stage0 receives bug fixes only.

## 6. Determinism, fixpoint and feature staging

- **BOOT-05 [Proposed]** `rflc` output depends only on its inputs: sorted metadata tables, no hash
  or directory order, no timestamps or absolute paths, deterministic compile-time code
  (reflection.md §9), culture-invariant formatting. CI checks the fixpoint (build 2 equals
  build 3) and that `rflc` produces identical bytes on VM0 and on `rfl`.
- **BOOT-06 [Proposed]** Feature staging, a simpler form of Rust's `cfg(bootstrap)`: `compiler/`
  may use a feature once the seed compiler supports it. The seed is the latest chain build before
  v0.6 and the previous release afterwards. CI builds the compiler with the seed, then with
  itself; both must succeed.

## 7. The native VM and Reflect-S

- **BOOT-08 [Details proposed]** Reflect-S is not a separate language, compiler or backend. It is
  ordinary Reflect as the VM's own modules use it, compiled by `rflc` like any module and turned
  into machine code by `rflc`'s x86-64 backend (jit-aot.md): no C step, no libc. Three things set
  it apart:
  1. The VM's modules declare `unsafe;` and use pointers and system calls (type-system.md §14).
  2. A VM-only analyzer checks regions marked `@Uninterruptible` (Jikes RVM's term): code reachable
     from the collector, allocator, stack walker and interpreter fast paths allocates no managed
     objects, throws nothing and contains no safepoints. The loader, verifier, reflection and JIT
     use the whole language and the collector they implement.
  3. A few compiler intrinsics express what pointers cannot (Jikes RVM's "magic"), in class
     `reflect.vm.Magic`: the current frame pointer and return address for stack walks, the
     address of an object and the object at an address (for the collector), and the stack
     pointer switch used when calling into compiled code.

  Code using those pointers and intrinsics runs only as machine code inside `rfl`, since VM0 has no
  pointer support; shared libraries such as `reflect.bytecode` stay plain Reflect. The name recalls
  Squeak's subset translated to C; Reflect-S follows Jalapeño (Jikes RVM) and Maxine instead.
- **BOOT-13 [Proposed]** The boot image: `rflc aot` compiles the `vm` member and the stdlib modules
  it uses, pre-runs their static initializers where they are deterministic, and writes the code
  plus the resulting heap objects (run-time types, strings, tables) into the ELF's data, so `rfl`
  starts without loading itself. Static initializers that read the environment run at start-up
  instead.
- **BOOT-14 [Proposed]** The first `rfl` (v0.6) has the interpreter and the mark-sweep collector,
  without the JIT (v0.8). It runs `rflc` interpreted, which must already beat VM0 on the JVM.

## 8. Releases, trust and retirement of Java

- Release artifacts: `rfl` (static ELF), `rflc.rflc`, the stdlib `.rflc` files, `reflect-build` and
  `reflect-runtime` images (architecture.md §9). A checkout builds with
  `rfl run rflc.rflc build` using the previous release found through `modulePath` in
  `workspace.rfl`.
- **BOOT-15 [Proposed]** At v0.6 stage0 is tagged `stage0-final` and deleted; nothing in the
  repository refers to Java afterwards.
- **BOOT-16 [Proposed]** Trusting-trust audit (Thompson, Wheeler): `stage0-final` can rebuild one
  historical `rflc`, and replaying the release chain from it must reproduce release bytes. It is
  an occasional audit, not a CI job.
