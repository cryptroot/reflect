# Virtual machine

`rfl`, the Reflect VM: one static x86-64 ELF written in Reflect-S (BOOT-08) that loads `.rflc`
modules, verifies and links them, runs them in an interpreter and a JIT, and provides the run-time
services. Memory management: [memory.md](memory.md); code generation: [jit-aot.md](jit-aot.md);
instruction semantics: [bytecode.md](bytecode.md). Conventions: [architecture.md](architecture.md)
§0.

See also: [Intent Contracts and Transactions](proposals/intent-contracts-and-transactions.md) and
[Debugging and Performance Profiling](proposals/debugging-and-profiling.md), unscheduled
proposals that are not part of the language.

VM0 is the Java implementation of this machine in stage0; §14 states what it runs and how it
differs from `rfl`.

## 1. Process

- **VM-01** Linux x86-64 only: one static ELF that calls the kernel directly, run natively or
  through Docker (including on Windows). Pointers are 8 bytes and memory is little-endian, so the
  `sizeof` of a struct that holds a pointer is a constant (UNS-05).
- **VM-12** The module graph is resolved from the main module at start-up, from the `requires`
  directives (MOD-03); only the modules that the main module requires, directly or not, are read.
  A cycle of `requires` is an error. A module that `requires static` and that is absent is
  skipped; a use of one of its types is a `TypeLoadError` (VM-13). A module `m` is the file
  `m.rflc` in the one directory of the module path that holds it (MOD-03). VM0 resolves the graph
  this way (`Modules`); each module is read once.
  - [Proposed] `rfl run app.rflc` proceeds as follows:
    1. map the boot image (BOOT-13) and initialize the collector;
    2. map the module files given and those found on the module path;
    3. resolve the module graph from `requires` (MOD-03) and refuse unsafe modules not allowed by
       `--allow-unsafe` (UNS-02);
    4. create the boot layer, find the `main` class (descriptor or `--main`) and call `main`;
    5. at exit, run one full collection, drain finalizers (memory.md §6) and exit with the code.
  *Note:* `Runtime.exit` ends the run at the call (EXC-07, MOD-09); whether it also runs step 5 is
  open (MOD-13). VM0 runs neither the full collection nor the finalizers.

## 2. Loading, linking and layers

- **VM-13** Loading is lazy: a type is loaded when first named by executing code or by another
  type's layout. Loading a type checks its constraints: one type argument per type parameter, so a
  use never names a generic type without type arguments (BC-03), a base class that is neither
  `final` nor a record and interfaces that are interfaces, and `sealed` and `permits` (DAT-06);
  it computes its layout (§3), where the fields of an instantiation keep the values of its type
  arguments, and builds its dispatch tables (§5), checking each `Override` row and that each
  override's return type converts to that of the method it replaces (BC-12). A type's base,
  interfaces and `Override` rows that name a type parameter of an instantiation close through the
  instantiation's type arguments, so a class `m.Box<reflect.core.Int32>` that extends
  `m.Base<T>` gets the base `m.Base<reflect.core.Int32>`. The return-type check runs after the
  dispatch table stands, since it may load types, and loads a type only when the spellings of the
  two return types differ. An override check that names no type parameter compares the spellings of
  the two signatures and loads no type. The backing type of an enum is read from its `TypeDef`
  row, without loading the enum.

  A failure throws `TypeLoadError` at the use. It is not kept: the failed type, and the subtypes
  that its loading loaded, are dropped, so each later use loads the type again and fails again. A
  use of a type of an absent `requires static` module (MOD-03) is a `TypeLoadError` that names
  the type, its module and the module that requires it.
  - [Proposed] A module's tables are mapped read-only and read in place, since rows have fixed
    widths (BC-11); a type is also loaded when first named by reflection. A value type whose
    `mutating` method fills the slot of a `mutating` interface member is marked box-mutable
    (DAT-09); VM0 has no methods of value types before v0.4.
- **VM-14 [Proposed]** Verification (bytecode.md §7) runs per method before its first execution,
  for modules outside the trusted release.
- **VM-15** Layers (ARC-12): every run-time type, method body, compiled code
  block, static storage and interned string belongs to a layer. A child layer (generators in
  `rflc`, emitted modules, proxies, hot-reload deltas, plugins) may be unloaded once nothing
  reachable refers to it; parents never refer to children. Unloading itself may ship after v1.0,
  but no structure may assume types live forever.
- **VM-16** A token resolves on the first execution of an instruction that names it. The result
  is cached per method and instantiation, so later executions never consult the tables. A
  resolution that fails is not cached, so the instruction resolves again at its next execution.
  Resolution also applies the checks that depend on the target; each failure is a `TypeLoadError`:
  - a store to a `final` field outside the initializers that BC-23 allows;
  - `ldsfld`, `stsfld` or `ldsflda` of a `const` field, and `ldconst` of a field that is not
    `const`;
  - `ldfld` of a static field, and `ldsfld` of an instance field;
  - `newobj` of a constructor of an abstract class or an interface, and `newobj` of a method that
    is not a constructor;
  - `callvirt` or `call.constrained` of a static method;
  - `box` or `unbox` of a type that is not a value type, and `castclass` of a value type;
  - a catch type that does not link, when an exception first reaches its region (VM-06).
  - [Proposed] The register form (§6) caches the result, so later executions never consult the
    tables.
- **VM-25 [Open]** BC-03 makes `CLASS` name a reference type and `VALUETYPE` a value type, which
  the writer and the reader check for a type of the module, but no rule checks it for a type of
  another module. VM0 reads the `TypeDef` row of a `VALUETYPE` type of another module for the
  storage of a field or a local, and stops for one that is no enum as for a struct, but it does
  not resolve a `CLASS` type there, so a field of an enum of another module that `CLASS` names
  starts at null. The CLR throws `TypeLoadException` for such a signature when it loads the type.
  To settle before v0.1, with BC-26: a `TypeLoadError` when VM0 meets a type of another module of
  the other kind.
- **VM-26 [Open]** When VM0 loads a class (VM-13), it loads the base before it keeps the class.
  So a class whose base names it as a type argument, such as `m.Foo extends m.Base<m.Foo>`,
  recurses as a cycle of base types does (BC-26), and the run ends with
  `reflect.core.StackOverflowError`, although the class is valid. An interface links after the
  class is kept, so `reflect.core.String implements reflect.core.Comparable<reflect.core.String>`
  of the stub loads. To settle before v0.1 with BC-26: a state of loading that type arguments see
  and bases do not would settle both.

## 3. Object layout

- **VM-02 [Proposed]**
  - Header, two words: the `Class<T>` pointer of the object's run-time type, then a word with GC
    bits (mark, plus bits reserved for age, forwarding and pinning), a lazily assigned 31-bit
    identity hash (never derived from the address, so objects can move), finalizable and
    finalized bits, and the destroying and destroyed bits (DAT-08). No lock bits (CON-04).
  - Fields: references first, then the rest by decreasing size, so the collector scans a
    reference count instead of a bitmap. A subclass appends its fields after its base class's.
  - A class that implements `Lockable` gets a hidden lock word appended to its fields; its
    subclasses inherit it (§12).
  - Structs keep declared order with natural alignment (UNS-05).
  - Arrays: header, `int` length (padded to 8 bytes), elements; the array's run-time type carries
    the element type and its nullability.
  - Strings: header, length, a Latin-1 or UTF-16 flag, inline data (NUM-05).
  - Boxes: header and value. A nullable wrapper boxes to `null` when it has no value. A box
    without identity never gets an identity hash, and `ceq.ref` compares its contents (DAT-09),
    so the VM may cache, share and remove such boxes. A box of a box-mutable type is an ordinary
    object.

## 4. Run-time types and dictionaries

- **VM-03 [Proposed]** A run-time type exists per class, per instantiation (nullability included)
  and per array type, and is reached through its `Class<T>` object (BC-15):

  | Part | Contents |
  |---|---|
  | identity | generic definition, type arguments, kind, module, layer, flags |
  | layout | instance size, reference count, field offsets, lock word offset |
  | vtable | instance virtual methods by slot |
  | interface table | pairs of interface and method-slot block |
  | static dispatch table | static virtual members and virtual constructors by slot (§5) |
  | statics | storage of the type's static fields, allocated at initialization |
  | initialization | state and failure cause (§7) |
  | dictionary | lazily filled slots for derived types, method entry points, field offsets |
  | metadata | links to the module tables for reflection (§10) |

  Consequence of GEN-02: `Box<String>.count` and `Box<String?>.count` are two fields.
- **VM-17 [Proposed]** Code sharing (GEN-09): every instantiation whose type arguments are all
  reference types runs the canonical body of the definition; instantiations with value-type
  arguments get their own body in the JIT and the AOT compiler, while the interpreter runs the
  shared bytecode with sizes and offsets read from the dictionary. Exact type arguments come from:
  - instance members: the `Class<T>` in the receiver's header;
  - static members: the receiver class `R` (SVD-09), which is an instantiation;
  - generic methods: a hidden method-instantiation argument, a small dictionary of its own. VM0
    keeps one run-time method for each type, method definition and list of closed type arguments
    of the method; a call that names a `MethodSpec` links to it, and the links of its
    instructions are its dictionary, filled once for each instantiation.

  A dictionary slot is filled on first use, so `List<T>` inside `ArrayList<String>` becomes
  `List<String>` once and is read from the slot afterwards.
- **VM-27 [Open]** GEN-04 allows wildcards in nested type arguments. VM0 closes a type argument
  such as `m.Box<?>` as an exact type. Closing `?` stops VM0, so `instanceof m.Box<m.Box<?>>` and
  `newobj void m.Box<m.Box<?>>::new()` end with "VM0 does not run ? yet". To settle before v0.1,
  where `rflc0` first writes modules.
  A value of a value type read through `?` is open as well: GEN-13 (type-system.md).

## 5. Dispatch

- **VM-04** `callvirt` loads the vtable slot of the receiver's run-time type. For an interface
  method it searches the receiver's interface table. The table gives the method in the slot of
  the nearest class's method, the receiver's class first, with an `Override` row for the
  interface method or for an interface method that overrides it (BC-12); else the one most
  specific default of the receiver's interfaces, which no other method of them overrides
  (MEM-03). Two such defaults are a `TypeLoadError` at the call, and a most specific method that
  is abstract an `AbstractMemberError`. A call that reaches an abstract method is an
  `AbstractMemberError`; `newobj` of a constructor of an abstract class or an interface is a
  `TypeLoadError` when it links (VM-16).

  A box is an instance of `reflect.core.Object`, of the interfaces that its value type implements
  and of its value type. VM0 runs a `callvirt` of a method of `reflect.core.Object` on a box as
  the method of `reflect.core.Object`, since a value type has no methods of its own on VM0 before
  structs (v0.4), so `toString()` of a box gives the qualified name of its value type, such as
  `reflect.core.Int32`. An interface call on a box stops VM0 until v0.4, where structs settle how
  a value type overrides a method of `Object` and what a call on its box runs.
  - [Proposed] The call site caches the result of the search of the interface table.
  - [Proposed] `call.svirt` loads the static dispatch table slot of the class handle; interface
    statics are found through the class's interface table like instance interface methods.
  - [Proposed] Abstract slots, instance or static, hold stubs that throw `AbstractMemberError`;
    an abstract class's constructor slots hold stubs that throw `InstantiationError` (SVD-05,
    SVD-06).
  - [Proposed] Call sites cache one target, then up to four (polymorphic), then fall back to the
    table lookup (Hölzle, Chambers, Ungar).
  - [Proposed] Generic virtual methods (GEN-07) dispatch through a per-type cache keyed by
    method and type arguments, filled by resolving the override and instantiating it.
- **VM-18 [Proposed]** Static dispatch tables are built like vtables: a subclass copies its base's
  table, then each `Override` row (BC-12) replaces a slot, and new `static virtual` members append
  slots. A virtual constructor's slot holds an entry that allocates an instance of the class whose
  table holds it and runs that class's constructor, so `new K(x)` and `k.create(x)` are one
  indirect call.

## 6. Interpreter

- **VM-05** On first execution, a method's stack bytecode is translated into a register form:
  every argument, local and stack slot becomes a typed virtual register (types come from the
  stack maps, Shi et al.), and instructions become three-address operations. The interpreter is a
  plain `switch` loop over that form, which the AOT backend compiles to a jump table. Since
  methods are JIT-compiled at their first call (JIT-03), the interpreter mostly runs cold code;
  between v0.6 and the v0.8 JIT it runs everything, `rflc` included. VM0 interprets the stack
  bytecode directly and has no register form (BOOT-04).
- **VM-19 [Proposed]** Quickening (Brunthaler): an operation rewrites itself once its operand is
  resolved (`ldfld <token>` becomes a load at an offset, `call <token>` a call to a method
  descriptor) and call sites hold their caches inline (PEP 659's specialization). The quickened
  register form is also the baseline JIT's input.
- **VM-20** The limit on calls counts frames, natives included: a call that would make more
  throws `StackOverflowError` at the call, so an overflow occurs at the same depth on every run,
  where the VM has room to make the exception. VM0 holds 200,000 frames and runs `main` on a
  thread with a stack of 256 MiB. VM0 makes its exceptions past the limit: the
  `StackOverflowError` of the limit runs the constructors of its class four frames past it, and
  while VM0 makes an exception only the stack of the JVM bounds the calls. A static initializer
  whose call the limit stops has failed, with that error as its cause (VM-07). Each frame of VM0
  holds its receiver class `R`, and every call passes the type of its method as `R`, so the
  caches of a method (its links, zero values and catch types) hold for each of its frames;
  `call.recv` and `call.svirt` pass another `R`, are outside R0, and would need caches of their
  own.

  An overflow of the stack of the JVM stays a fault: the limit keeps it out of reach of calls,
  but it can occur in the code of VM0 itself, such as the linking of a type (BC-26). VM0 catches
  it at the bottom of the thread, after the JVM has unwound the stack, so the report has room,
  prints `reflect.core.StackOverflowError: the calls fill the 256 MiB stack of VM0` and exits
  with 1.
  - [Proposed] On `rfl`, interpreted frames live on a VM stack of typed slots, each holding the
    method, the current position, the receiver class `R`, the method-instantiation dictionary if
    any, and the registers. The collector scans them with the register types (memory.md §4).
    Adapters connect interpreted and compiled frames in both directions. A guard page on the
    machine stack and a limit on the VM stack raise `StackOverflowError`.

  *Rationale:* A thread uses only the part of its stack that its calls reach. 256 MiB holds at
  least 860,000 calls of VM0, and 200,000 frames take about 60 MiB, which leaves room for frames
  four times as large, such as natives that call back. The fault has exit code 1, not the exit
  code 2 of code that VM0 cannot run, because on `rfl` the same program throws a
  `StackOverflowError` that it can catch (EXC-05).

## 7. Class initialization

- **VM-07** Lazy, at first active use (JVMS §5.5): access to a static field through any receiver,
  a static call, instance creation, or reflective use; `ldconst` reads a `const` field from its
  `Constant` row and is none. Each instantiation initializes separately; superclasses first; an
  interface only when its own statics are touched. States: not started, running (with the running
  thread, CON-02), done, failed. An
  initializer that ends with an exception or an error fails the class, with it as the cause: the
  first use gets an `ExceptionInInitializerError` whose message is the text of the cause, or the
  error unchanged, as JLS §12.4.2 gives, and every later use, after an error too, a new
  `ExceptionInInitializerError` with the same cause (MEM-06). A class whose superclass fails
  becomes failed with the cause of its superclass, and its first use gets what the superclass
  threw (JLS §12.4.2). A nested request from the running initializer proceeds and sees default
  values (Java). VM0, which has one thread, keeps whether the initialization has started, and the
  cause of a failure; it makes the `ExceptionInInitializerError` with the constructor
  `new(String?, Throwable?)`, the message being the text of the cause.

## 8. Exceptions

- **VM-06** Unwinding is table-driven and takes one pass, as on the JVM: the interpreter searches
  each frame's exception regions innermost first, and runs the handler of the first that takes
  the exception (BC-18), so a `finally` runs even when nothing catches the exception. A catch
  type is linked when an exception first reaches its region; when it does not link, a
  `TypeLoadError` replaces the exception and the search goes on at the next region. A `finally`
  region runs on every exit; no `leave` leaves a `finally` handler (BC-18, EXC-07).
  - [Proposed] Compiled code has unwind tables, and catch types relative to the type context
    (`VAR`, `MVAR`) are resolved through the frame's dictionary (BC-18).

  *Rationale:* The search takes one pass, as on the JVM, not the two passes of CIL, the first
  finding the `catch` and the second running the `finally` handlers before it; under two passes no
  `finally` runs without a `catch`, as in .NET.
- **VM-21** The VM raises the exceptions of type-system.md §12 as ordinary Reflect objects
  allocated on the heap. On VM0, `newobj` of a class that extends `Throwable` records at most
  1,024 frames from its own outward, as HotSpot's default `MaxJavaStackTraceDepth`; an exception
  that VM0 raises records them at the instruction that raises it, and a native that runs is a
  frame without an offset. An exception that leaves `main` ends the run with exit code 1 and
  prints on the error output its text, which is what `Throwable.toString` gives: the qualified
  name of its type, then `": "` and its message when the message is not null. One line per frame
  follows, `\tat m.App::main(m/App.rfl:12)` with
  the file and line of the DEBUG entry that holds the offset, `\tat m.App::main(offset 7)` without
  one, or `\tat reflect.core.String::charAt(native)`, then each cause after `Caused by: ` in the
  same form, as Java prints them (MOD-09). A cause that the chain holds already ends it, as
  `Caused by: [CIRCULAR REFERENCE: <text>]`. VM0 reads the `message` and `cause` fields itself, so
  no Reflect code runs after the exception leaves `main`. A frame or a message names a method
  instantiation with its closed type arguments after the method name, such as
  `demo.Util::pick<reflect.core.Int32>` (GEN-12).
  - [Proposed] On `rfl`, a stack trace is recorded at construction as pairs of method and code
    offset (EXC-06) and decoded through the DEBUG line tables only when printed; without DEBUG,
    or with a stale one (BC-20), it shows methods and offsets only. `OutOfMemoryError` and
    `StackOverflowError` are preallocated.

## 9. Natives and system calls

- **VM-08** VM0's natives are Java methods in a fixed table, keyed by the qualified signature of
  the method's definition, so every instantiation of a generic class, such as `Class<T>`, shares
  them. The table names the trusted modules, `reflect.core` and `reflect.io`. A native declared
  by a module outside them, and a native that the table lacks, is a `TypeLoadError` when the
  class loads. The table holds:
  - `reflect.core.Object.toString()`, `Class.get_name()` and `Class.toString()`;
  - `String.equals(Object?)`, `get_length()`, `charAt(int)` and `compareTo(String)`, and
    `Int32.compareTo(int)`;
  - `String.valueOf` of `Object?`, `int`, `long`, `float`, `double`, `char` and `boolean`, and
    `String.concat`;
  - `Runtime.exit(int)`;
  - `reflect.io.Console.write(int, String)`.
  - [Proposed] On `rfl`, natives are VM functions registered by qualified signature when the VM is
    built (UNS-03): console and file IO, memory mapping, time, exit, arguments, environment. They
    are Reflect-S code over Linux system calls (UNS-04); a native declared by a module outside the
    trusted stdlib list is a `TypeLoadError`.
- **VM-22 [Proposed]** System calls go through one Reflect-S wrapper per call number, which
  converts `-errno` results into `IOException` subclasses at the library boundary.

## 10. Reflection support

- **VM-09 [Proposed]** Reflection reads the mapped metadata tables in place (VM-13); member
  mirrors are created on first request and cached per run-time type. Access checks use the caller
  frame's module (REFL-09). Reflective calls use per-signature stubs (REFL-08).

## 11. Dynamic code and hot reload

- **VM-10 [Proposed]** Emit and proxies load in-memory modules into new child layers (§2). Hot
  reload applies a delta (reflection.md §8): it swaps the code pointer in each replaced method's
  descriptor (every call goes through the descriptor or a patchable stub), invalidates call-site
  caches and dependent compiled code, appends new methods to their types, and keeps added fields
  of existing objects in a weak side table (memory.md §7), where they start at zero, so an added
  non-null reference field is `null` in those objects (REFL-07). Frames already running the
  old body finish it.

## 12. Locks

- **VM-23** Lock state lives only in objects whose class implements `Lockable`
  (CON-04): the first such class in a hierarchy gets a hidden lock word after its own fields, and
  the run-time type records its offset, so `synchronized` on a value typed as an interface finds
  the word through one load. Until threads exist (after v1.0) the word is reserved and
  `synchronized` is rejected by the compiler.

## 13. Start-up and diagnostics

- **VM-11 [Proposed]** Start-up maps the boot image instead of loading the VM's own classes
  (BOOT-13). Later additions: a pre-linked snapshot of the stdlib for faster start-up (as Java's
  class-data sharing), and a debugger speaking the Debug Adapter Protocol on top of interpreter
  single-stepping and the `breakpoint` instruction.
- **VM-24 [Proposed]** Diagnostic options: `--interpret` (no JIT), `--trace-load`, `--trace-gc`,
  `--verify-all` (also verify trusted modules), and the collector's stress modes (memory.md §10).

## 14. VM0

VM0 is the Java implementation of this machine in stage0 (`reflect.stage0.vm`), run as `vm0 run`.
It runs the instructions of R0 (bytecode.md §5.1) from `.rflc` modules, and reads the modules, the
module path and the `reflect.core` and `reflect.io` classes that the program names. A feature of
this document that VM0 does not run is marked in the rule that states it.

- **VM-28** `vm0 run` ends with one of these exit codes:
  - the value that `main` returns, 0 when `main` returns `void`, or the argument of
    `Runtime.exit`, which ends the run at the call (MOD-09);
  - 1 after an exception that leaves `main` (VM-21), and after the fault of an overflow of the
    stack of the JVM (VM-20);
  - 2 when VM0 stops (VM-29).
- **VM-29** VM0 *stops*: it prints `vm0: ` and the reason on the error output and ends the run
  with exit code 2, when it cannot run the program. After a stop, no more code of the program
  runs. VM0 stops for:
  - a module file that cannot be read, a module graph that does not resolve (VM-12), and a module
    path in which a module is found in two directories;
  - a missing or invalid `main` (VM-30);
  - code that VM0 does not run: an instruction outside R0; structs; nullable value types; arrays
    of either; generic virtual methods and overrides of generic methods; intersection types and
    the other type specifications that VM0 does not close; a method type parameter used without
    type arguments; `?` as a type argument to close; `call.constrained` on a struct; and an
    interface call on a box (VM-33);
  - code that a verifier would reject (BC-07), which VM0 does not verify (VM-14) and detects only
    when it runs: a value of the wrong type on the stack, a stack deeper than `maxStack`,
    `maxStack` 0 in a method with a catch handler, a receiver of another class, a number where a
    reference stands, code that ends without `ret`, an `endfinally` outside a running `finally`
    handler, a `rethrow` outside a `catch` handler that caught an exception, a `leave` out of a
    running `finally` handler, a `ret` in a `try` or a handler, a `throw` of a value that is not a
    `Throwable`, and `ldelem.k` or `stelem.k` of another storage kind than the array's;
  - a class, field or constructor of `reflect.core` or `reflect.io` that VM0 needs and the module
    graph lacks (VM-31): `Throwable` and its fields, the exception classes and their
    constructors, and `Class<T>`;
  - an exception that VM0 fails to make;
  - a failure inside VM0, printed as `vm0: VM0 failed: ` and the Java exception.

  A missing `reflect.core.Object`, `String`, `Array` or primitive struct is not a stop but a
  `TypeLoadError` that the program can catch at the use that needs it.
- **VM-30** The main class is the class that the module's `.main` directive names, or the one that
  `--main` names, which overrides it. VM0 calls its `main`: the one method that is `public static`, takes one
  `reflect.core.String[]` parameter, the arguments, and returns `void` or `int`. A main class that
  is generic, that defines two such methods, or none, and a `--main` class that the module does not
  define, stop VM0. The call is an active use of the main class (VM-07).
- **VM-31** VM0 raises these exceptions: `NullPointerException`, `ArithmeticException`,
  `IndexOutOfBoundsException`, `NegativeArraySizeException`, `ClassCastException`,
  `TypeLoadError`, `AbstractMemberError`, `IOException` (`reflect.io`, a subclass of
  `reflect.core.Exception`), `ExceptionInInitializerError` (VM-07), `OutOfMemoryError` and
  `StackOverflowError` (VM-20). It makes each with the constructor `new(String?)` and a message,
  except `ExceptionInInitializerError`, which takes `new(String?, Throwable?)`. A null receiver of
  `ldfld`, `stfld`, `callvirt` and `call` is a `NullPointerException`, a failed `castclass` a
  `ClassCastException`, and a call that reaches an abstract method an `AbstractMemberError`. A fault of a
  native is raised in the frame of the native. An `OutOfMemoryError` of the JVM in an instruction,
  such as `newarr` of 2^31 − 1 `long`s, becomes the `OutOfMemoryError` of Reflect; one that VM0
  cannot make reaches the caller of `Vm.run`.

  VM0 needs `Throwable`, the exception classes, and their constructors in `reflect.core`, as it
  needs `reflect.core.Object` (VM-29). `Throwable` has the private final fields `message` of type
  `String?` and `cause` of type `Throwable?`, which only its constructors `new()`, `new(String?)`
  and `new(String?, Throwable?)` set, and the methods `getMessage`, `getCause` and `toString`,
  which gives the text of VM-21.
  `Exception`, `RuntimeException`, `Error` and `ExceptionInInitializerError` have the three
  constructors, and the other exception classes `new()` and `new(String?)`. The hierarchy is that
  of EXC-01 without `LinkageError`.
- **VM-32** `newarr` takes the element type and fills the array with the zero value of the type.
  An array type is one run-time type for each element type and nullability, in every module, and
  extends `reflect.core.Array`, an abstract class that VM0 needs when it makes the array type: a
  missing `Array` makes the use a `TypeLoadError`, and `main` takes a `reflect.core.String[]`.
  VM0 runs arrays of primitives, enums, classes, interfaces, arrays, instantiations and type
  parameters; an array of structs or of nullable value types stops VM0 (v0.4). A load by
  `ldelem.k` widens its element by its suffix. VM0 stores the elements in a Java array by storage
  kind: `byte[]` for `boolean`, `byte` and `ubyte`;
  `short[]` for `short`, `ushort` and `char`; `int[]`; `long[]`; `float[]`; `double[]`; and
  `Object[]` for references; an enum takes the kind of its backing type. The name of an array type
  is its element type's name and `[]` (GEN-12). An access outside the array is an
  `IndexOutOfBoundsException`, and a negative length a `NegativeArraySizeException`.
- **VM-33** A box holds the run-time type of its value type and the value; `box int` and
  `box [reflect.core]reflect.core.Int32` are the same. VM0 needs the twelve primitive structs of
  `reflect.core` (NUM-01), `Boolean` to `Float64`, and a missing one is a `TypeLoadError` at the
  use. `box` and `unbox` name a primitive, its struct, an enum or a type parameter; a type that is
  no value type is a `TypeLoadError` when they link, and any other struct stops VM0 until v0.4. A
  value of 8 or 16 bits is kept in the low bits and widened when it is read. `unbox` of `null` is
  a `NullPointerException`, and of a box whose type is not exactly the named one, so that an enum
  and its backing type are two types, a `ClassCastException`. `instanceof int` is true for a box
  of `int`, and `castclass` of a value type is a `TypeLoadError` when it links, since `unbox` is
  the cast to a value type. `ceq.ref` of two boxes is 1 when they have the same type and bits
  (DAT-09). The own methods of a value type, such as `Int32.compareTo`, run only through
  `call.constrained`. A call on a box is VM-04's.
- **VM-34** `Class<T>` is declared as `public final class Class<T>` with the native `get_name()`,
  the property `name` and `toString()`, which gives the name of the type in the spelling of GEN-12.
  There is one object for each closed type, made at the first `ldtype` or `getclass` that needs it;
  `T?` has an object of its own; a primitive type shares the object of its struct; `getclass` of
  a box gives the object of its value type. `ldtype` of a generic definition without type arguments
  waits for reflection (v0.5). A missing `reflect.core.Class` stops VM0.
- **VM-35** A run-time type exists for each definition and list of closed type arguments,
  nullability included (VM-03), and a run-time method for each run-time type, method definition and
  list of closed type arguments of the method (VM-17). The type context of an instruction is the run-time type of `this`
  in an instance method, `R` in static code, and a hidden argument in a generic method (VM-17).
  An override check compares closed types when either signature names a type parameter; else it
  compares the spellings of the signatures and loads no type. VM0 does not check the kinds or the
  bounds of type arguments and does not read the `GenericParam` and `GenericConstraint` rows: a
  type argument of the wrong kind or bounds is a compile-time error (GEN-10), and reflective
  `instantiate` checks them from v0.5.
- **VM-36** `castclass` of `null` to a non-null type throws `NullPointerException`, and to a
  nullable type passes (NUL-05); `instanceof` of `null` is 0. VM0
  tests against classes, interfaces, instantiations, arrays and nullable forms of them, type
  parameters, wildcard patterns, and, for a box, primitives, structs and enums. A test against any
  other struct or type specification stops VM0. A type test links its type but initializes no
  class. Member access through a wildcard type waits for v0.1 (GEN-13); a closed type with a
  wildcard outside a type test stops VM0 (VM-27).
- **VM-37** The zero values of a method's locals are found when the method first runs, not when its
  class loads, so a local of a struct type stops VM0 only in a method that runs. VM0 does not check
  `.exports`: a module may name a type of another module that the other module does not export.
- **VM-38** `reflect.io.Console.write` writes the bytes of a `String` in UTF-8, replacing an
  unpaired surrogate with U+FFFD, to descriptor 1 or 2; another descriptor is an `IOException`.
  In the container that runs stage0, the JVM's `stdout.encoding` and `stderr.encoding` are the
  ASCII charset `ANSI_X3.4-1968`, because `LANG` and `LC_ALL` are unset, and text printed through
  them would lose every character outside ASCII, so VM0 writes the console of a program and its
  own messages as UTF-8 bytes itself.
- **VM-39** A result of `f32` or `f64` arithmetic that is NaN, and a NaN that a conversion between
  `f32` and `f64` gives, is the canonical NaN of the format (NUM-04): `0x7FC00000` for `f32` and
  `0x7FF8000000000000` for `f64`. The JVM on x86-64 gives `0xFFF8000000000000` for `0.0 / 0.0` and
  `0xFFC00000` for `0f / 0f`, and it keeps the payload of a NaN operand, so VM0 replaces them.
