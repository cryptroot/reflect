# Architecture

The entry point to the Reflect reference documents: the conventions of the documents, what the
components are, how they depend on each other, the principles and design goals, how the
repository and builds are organized, the compiler pipeline, the dependency rules, the build
description, the tool commands, the Docker images and a glossary. [README.md](README.md) indexes
all documents; examples are in [examples.md](examples.md) (cited as **ex §N**).

## 0. Conventions

Every rule has an ID `AREA-nn` and a status. IDs never change meaning and are never reused. An
untagged rule is normative; a tag after the ID marks a rule that is not yet normative.

| Status | Meaning |
|---|---|
| untagged | normative: the language, the format, the tool or the process behaves as the rule states |
| **[Proposed]** | a non-normative default recommendation; an objection suspends that default until the issue is resolved |
| **[Details proposed]** | a normative rule whose details (exact forms, names, signatures and lowering) are proposed defaults; an objection suspends the affected detail, except for details named in the tag as normative, as in **[Details proposed, except unboxing and the class of a box]** |
| **[Open]** | a question without a resolved normative rule |

A rule that mixes statuses states its normative clauses first and its proposed clauses in
sub-bullets tagged `[Proposed]`. Paragraphs that begin with *Rationale:* or *Note:* are
non-normative. Rules and sections are cited by ID (`BC-04`) or by document and section
(`vm.md §6`); examples are cited as **ex §N**.

| Prefix | Area | Document |
|---|---|---|
| `ARC`, `CMP`, `BLD` | principles, compiler pipeline, builds | this document |
| `BOOT` | bootstrapping, R0, Reflect-S | [bootstrapping.md](bootstrapping.md) |
| `LEX` | lexical structure, grammar | [grammar.md](grammar.md) |
| `MOD`, `TYP`, `NUL`, `NUM`, `STM`, `MEM`, `SVD`, `GEN`, `OPR`, `DAT`, `EXC`, `FUN`, `UNS`, `CON` | language rules | [type-system.md](type-system.md) |
| `BC` | module file, instructions, verifier | [bytecode.md](bytecode.md) |
| `VM` | virtual machine | [vm.md](vm.md) |
| `GC` | memory management | [memory.md](memory.md) |
| `JIT` | backend, JIT, AOT | [jit-aot.md](jit-aot.md) |
| `META`, `REFL` | annotations, generators, reflection | [reflection.md](reflection.md) |
| `LIB` | standard library | [stdlib.md](stdlib.md) |
| `TST` | testing | [testing.md](testing.md) |
| `LEAN` | formal model | [formal-model.md](formal-model.md) |
| `RM` | milestones | [roadmap.md](roadmap.md) |
| `HR` | features and optimizations to keep possible | [headroom.md](headroom.md) |
| `MA` | meta-analysis of the proposals: evaluation, order, language changes | [proposals/meta-analysis.md](proposals/meta-analysis.md) |
| `IC`, `TXN` | proposed Intent Contracts and Transactions | [proposals/intent-contracts-and-transactions.md](proposals/intent-contracts-and-transactions.md) |
| `ECS` | proposed first-class Entity-Component Systems | [proposals/entity-component-systems.md](proposals/entity-component-systems.md) |
| `THR` | proposed threads, atomics and lock-free semantics | [proposals/threading.md](proposals/threading.md) |
| `GPU` | proposed GPU access, Reflect-G and device interpretation | [proposals/gpu.md](proposals/gpu.md) |
| `RSC` | proposed ReflectScript, sandboxed scripting and optional browser hosting | [proposals/reflectscript.md](proposals/reflectscript.md) |
| `RND` | proposed platform-agnostic rendering, GUI and terminal UI | [proposals/rendering.md](proposals/rendering.md) |
| `WID`, `SIMD` | proposed 128-bit arithmetic and explicit SIMD | [proposals/wide-arithmetic-and-simd.md](proposals/wide-arithmetic-and-simd.md) |
| `SHP` | proposed reified structural shapes | [proposals/shapes.md](proposals/shapes.md) |
| `INI` | proposed ordered static initialisation | [proposals/static-initialisation.md](proposals/static-initialisation.md) |
| `DBG`, `PRF` | proposed debugging and performance profiling | [proposals/debugging-and-profiling.md](proposals/debugging-and-profiling.md) |

## 1. Components

The component map describes the target architecture. It identifies later components by their
roadmap stage; §3 states which target paths are not yet present in the current checkout.

```mermaid
flowchart LR
    SRC[".rfl sources + module-info.rfl"] --> RFLC["rflc (Reflect)"]
    WS["workspace.rfl"] --> RFLC
    RFLC --> MOD[".rflc modules"]
    MOD --> RFL["rfl: VM (Reflect-S, static ELF)"]
    MOD --> AOT["rflc aot"]
    AOT --> ELF["native executable (VM + boot image + modules)"]
    RFL -. "loads generators, runs const code" .-> RFLC
    BC["reflect.bytecode"] --- RFLC
    BC --- RFL
```

| Component | Written in | Role | Detail |
|---|---|---|---|
| stage0 | Java 21 | current bytecode library, VM0 and command tools; adds `rflc0` and the transliterator in later stages; deleted at v0.6 | [bootstrapping.md](bootstrapping.md) |
| `rflc` | Reflect | compiler, generator host, x86-64 backend, AOT linker, delta builder | §4, [jit-aot.md](jit-aot.md) |
| `rfl` | Reflect-S | launcher, loader, verifier, interpreter, JIT, collector, runtime services | [vm.md](vm.md), [memory.md](memory.md) |
| `reflect.bytecode` | Reflect | module reader and writer, assembler, disassembler, verifier, shared by all tools | [bytecode.md](bytecode.md) |
| stdlib | Reflect | `reflect.core` and the modules above it | [stdlib.md](stdlib.md) |
| `rfla`, `rfld`, test runner | Reflect | assembler, disassembler, conformance runner | [testing.md](testing.md) |
| `formal/` | Lean 4 | Featherweight Reflect and proofs; never needed to build Reflect | [formal-model.md](formal-model.md) |

`rflc` is itself a Reflect program: it runs on VM0 until v0.6 and on `rfl` afterwards, and it loads
generator modules into the VM it runs on (reflection.md §3).

## 2. Principles

The design goals of Reflect are numbered 1 to 9; other documents cite them as "design goal N
(architecture.md §2)". A *required* goal is fixed. A *preferred* goal is requested and changes
only with significant justification; where its method is open, the goal says so. Goals 7 to 9 are
less important in the first draft but still required for release.

1. **Self-hosting.** Reflect compiles itself soon, so that no outside tooling has to be maintained
   to keep it running. Required, and a priority. A minimal first standard library may be drafted
   with external tooling. Every version before v1.0.0 is a draft
   (v0.0.1 to v0.9.9, numbered by complexity), and every build from v1.0.0 maintains itself.
2. **Reflection and generics.** Reflection is first-class at run time and at compile time, and
   generics and templating are supported from the first day. Generics are reified, as in C#, not
   erased as in Java, and reflection needs no external build tooling, as C++ does. Extensive
   run-time and compile-time reflection is mandatory. Required.
3. **Java/C#-like syntax.** Required. Its keywords make the intent of the code clear, and
   structure centres on interfaces and abstract classes.
4. **Virtual machine with custom bytecode.** Programs run in a VM with a custom bytecode (IL),
   similar to Java's, for performance; the bytecode allows inlining during compilation, and an AOT
   compiler and a JIT compiler are preferred. JIT compilation is lazy and runs at the first use of
   a method, unless an annotation requests it earlier. Preferred; the VM design may be
   reconsidered for performance reasons.
5. **Static virtual dispatch.** A static member of an inherited class dispatches on the type: an
   access through an object (`kind.Value`) or through a type argument (`K.Value`) takes the static
   value of the class that was passed. Preferred.
6. **Memory safety.** Memory safety is guaranteed. Preferred; the method is open: a Rust-like
   model without a garbage collector is preferred if feasible, a garbage collector is the
   alternative, and a more advanced method such as borrow checking is pursued if it can be
   implemented. GC-01 states the method that Reflect uses and evaluates `Borrow` types after v1.0.
7. **Annotations, functional interfaces, lambdas and callbacks.** Taken from Java and C#. Required
   for release.
8. **Generated methods and property dispatch.** First-class. An annotated member supports
   listeners and reporting of state changes; the compiler generates the methods and makes clear
   which methods can be generated, including `toString`-like methods, which can be overridden.
   Required for release.
9. **Operator overloading and custom operators.** First-class: adding two values of a type is
   written `x + y`, and overloading extends to assignment operators (OPR-09 states how). Custom
   operators are a goal to consider (OPR-08). Required for release.

*Draft rule.* Required: every version before v1.0.0 is a draft, and every build from v1.0.0
maintains itself (design goal 1; roadmap.md).

*Soundness.* The soundness of the design is a goal: Featherweight Reflect states and proves the
rules in Lean (formal-model.md), and v1.0 contains only rules whose layer is proven (ARC-09).

- **ARC-01** Self-hosting first: a feature lands after the compiler can do without it, unless the
  compiler itself needs it (R0, BOOT-02). Applies design goal 1.
- **ARC-02** Nothing outside Reflect to maintain: no C or C++, no libc, no external assembler or
  linker. Java exists only in stage0 until v0.6. This is stricter than design goal 1, which
  allows external tooling for a minimal first library.
  *Rationale:* Reflect accepts a slow start if that avoids an external toolchain to maintain and
  technical debt.
- **ARC-03** No hidden costs: conversions are explicit except widening and boxing,
  dispatch is non-virtual unless declared, identity is asked for (`Object.referenceEquals`).
- **ARC-04** Reified everything that means something at run time: type arguments,
  nullability, intersections. Tuple element names and aliases are erased.
- **ARC-05** One reflection API, two phases: the same code reads compiler symbols inside
  `rflc` and VM metadata in a program (ex §6.7).
- **ARC-06** Deterministic builds: same inputs, same bytes (BOOT-05).
- **ARC-07** No corners: precise GC maps, write barriers, handles, safepoints and
  unloadable layers exist before a collector, threads or unloading need them.
  *Rationale:* The hooks are in place from the first collector, so that a moving, generational
  collector fits later without changing compiled code.
- **ARC-08** Java first, C# where Java is weaker (properties, events, structs, ref safety,
  operators, unsigned types, reified generics, static abstract members), Delphi and Smalltalk for
  class-level dispatch, Swift for `mutating`. Applies design goal 3.
- **ARC-09** Proven before stable: v1.0 contains only rules whose Featherweight Reflect
  layer is proven; drafts may run ahead.

## 3. Repository layout

The current checkout contains `stage0/`, `tests/`, `formal/`, `editors/`, `docker/` and `docs/`.
`workspace.rfl`, `compiler/`, `vm/`, `stdlib/` and `tools/` are target paths added by the stages in
[roadmap.md](roadmap.md). The following tree shows the complete target layout.

```text
.gitattributes line ends (LF for text files) and binary file types (.rflc, .jar)
.gitignore     files that git ignores: out/, and the dependencies and packages of editors/vscode/
.devcontainer/ devcontainer.json: VS Code editing in reflect-build
workspace.rfl  members, module path, outputs (§7)
stage0/        Java 21: rflc0, VM0, transliterator (deleted at v0.6)
compiler/      rflc: syntax, binding, lowering, emit, x86-64 backend, AOT
vm/            rfl in Reflect-S: loader, verifier, interpreter, collector, JIT, syscalls, boot image
stdlib/        one directory per module (reflect.core, reflect.collections, ...)
tools/         rfla, rfld, test runner
tests/         conformance tests (testing.md)
  bytecode/    hand-written .rfla format, library, run and invalid tests
formal/        Lean 4 project (formal-model.md); its build cache formal/.lake/ is ignored
editors/
  vscode/      VS Code extension: highlighting of .rfl files, Markdown fences and previews
docker/        build and runtime images (§9)
  build/       Dockerfile of reflect-build, and its build context
  dev.sh       Linux host wrapper
  dev.ps1      Windows host wrapper
  ci.sh        container jobs, shared by local development and CI
docs/          these documents
  README.md    index of the documents
  development.md  contributor guide: environment, workflow, stage0 commands
out/           build output, ignored by git
```

## 4. Compiler pipeline

```mermaid
flowchart LR
    P[parse] --> D[declare] --> G[run generators] --> B["bind and check"] --> A[analyzers] --> L[lower] --> E["emit .rflc"]
    G -->|new members| D
```

1. **Parse** each file into an immutable syntax tree that keeps every token and its trivia, with
   error recovery, so a formatter and language server can reuse it.
2. **Declare** symbols for the module, namespaces, types and members; merge partial parts; resolve
   `module-info.rfl` against the module path; read referenced modules lazily.
3. **Complete lazily**: supertypes, signatures and constraints resolve on first use (javac's
   completers), so declaration order never matters; cycles are reported here.
4. **Generators** run in DAG order on the VM `rflc` runs on; their templates are spliced, parsed
   and declared like source (reflection.md §3).
5. **Bind and check** bodies: lookup, overload resolution, inference, lambdas, patterns, then the
   flow analyses (definite assignment, nullability, checked exceptions, ref safety, reachability,
   exhaustiveness). Constants fold and `const` methods run on demand (reflection.md §5).
6. **Analyzers** read the bound trees (reflection.md §6).
7. **Lower** to a small core: accessors, lambda classes and displays, loops, switch dispatch,
   record and enum members, interpolation, try-with-resources, compound assignment.
8. **Emit** bytecode, stack maps, metadata and debug data, written deterministically.

- **CMP-01 [Proposed]** Compiler symbols implement `reflect.meta` directly, so generators and
  analyzers read compiler data without copies. It arrives with the first generator-enabled `rflc`.
- **CMP-02 [Proposed]** Diagnostics carry a code, a span and fix-its. Codes `RFL0001` to `RFL0999`
  belong to the compiler, `RFL1000` and up to analyzers; tests match code and position.
- **CMP-03 [Proposed]** Single-threaded until threads exist (CON-01), but parsing and declaring
  work per file so they can run in parallel later.
- **CMP-04** The key of an incremental build includes the whole-file hashes of the code that runs
  during the module's build: the compiler, its generators and its analyzers. Their DEBUG reaches
  stack traces and so can reach output, while contentHash leaves DEBUG out (BC-22).
  - [Proposed] Incremental builds skip a module whose inputs are unchanged: its sources, the
    content hashes of the modules it reads, its options and the files its generators read
    (recorded in the depfile).

## 5. Runtime structure

`rfl run app.rflc` maps the module files, resolves the module graph, applies the unsafe policy,
loads and links types lazily, and runs `main`. Methods start in the interpreter and are compiled
by the baseline JIT at their first call; `@Precompile` methods compile at load. Services
(collector, exceptions, class initialization, strings, natives over system calls, reflection,
finalizers, hot reload, dynamic layers) are Reflect-S code inside the same binary. Details:
[vm.md](vm.md), [memory.md](memory.md), [jit-aot.md](jit-aot.md).

## 6. Dependency rules

- **LIB-01 [Proposed]** Standard modules, bottom up; a module requires only modules above it in
  the table, and `requires` cycles are errors (MOD-03):

  | Module | Requires |
  |---|---|
  | `reflect.core` (namespaces `reflect.core` and `reflect.meta`) | nothing |
  | `reflect.functions` | core |
  | `reflect.collections` | core, functions |
  | `reflect.text` | core |
  | `reflect.io` | core, collections, text |
  | `reflect.bytecode` | core, collections |
  | `reflect.meta.dynamic` | core, collections, bytecode |
  | `reflect.meta.compile` | core, collections |
  | `reflect.observable`, `reflect.lint`, `reflect.json`, `reflect.testing` | modules above |

  Contents of each module: [stdlib.md](stdlib.md).
- **LIB-02** `Class<T>` returns mirrors such as `reflect.meta.Property`, so the
  mirror types live in module `reflect.core` under namespace `reflect.meta` (Java's `java.base`
  holding `java.lang.reflect`). No module named `reflect.meta` exists; `Proxy`, emit and hot
  reload live in `reflect.meta.dynamic`.
- **LIB-03** Only stdlib modules declare `native` methods (ex §2.11); the VM accepts
  natives from a fixed list of trusted stdlib modules.
- **ARC-10 [Proposed]** VM-known types, which the VM creates, lays out or dispatches specially,
  live in `reflect.core`: `Object`, `String`, the primitives, `Array`, `Span<T>` and
  `ReadOnlySpan<T>` (ref structs), `Class<T>`, the nullable wrapper, the tuples, `Destructible`,
  `Lockable` and `Lock`, `WeakReference<T>`, `Throwable` and the exceptions of type-system.md
  §12, `Runtime`, `GC`.
- **ARC-11 [Proposed]** Toolchain dependencies: `rflc` uses `reflect.core`, `reflect.collections`,
  `reflect.io`, `reflect.text`, `reflect.bytecode` and `reflect.meta.compile`; `rfl` uses
  `reflect.core` and `reflect.bytecode` only, so the runtime never depends on the compiler.
  Neither depends on `reflect.observable`, `reflect.json` or `reflect.lint` except as generator or
  analyzer modules loaded into `rflc`.
- **ARC-12** Layers (MOD-10): a child layer can be unloaded once unreachable.
  - [Proposed] The boot layer holds the modules resolved at start-up; generators inside `rflc`,
    emitted modules, proxies and hot-reload deltas each get a child layer.

## 7. Build description

- **BLD-01** A module's version is a directive in its descriptor; it is written
  into the module file (ex §11.1 `.module demo 0.1.0`). Versions are `major.minor.patch`; a
  module without one is `0.0.0` and cannot be published.

  ```reflect
  // file: demo/module-info.rfl
  module demo {
      version "0.1.0";
      requires reflect.collections;
      main demo.App;
  }
  ```

- **BLD-02** A declarative `workspace.rfl` at the repository root lists the member
  modules and build options. `rflc` parses it with its own parser; it contains no code.

  ```reflect
  // file: workspace.rfl
  workspace reflect {
      modulePath "deps";                    // prebuilt modules, such as the previous release
      output "out";
      member "stdlib/reflect.core";
      member "stdlib/reflect.collections";
      member "compiler" { aot "rflc"; }
      member "vm" { aot "rfl"; allowUnsafe; }
      member "tests/lang" { severity RFL1001 = error; }
      option "observable.trace" = "false";  // generator option, like -G
  }
  ```

  ```text
  Workspace = "workspace" Ident "{" Directive* "}" ;
  Directive = "member" String ( ";" | "{" MemberOption* "}" )
            | "modulePath" String ";" | "output" String ";" | MemberOption ;
  MemberOption = "aot" String ";" | "allowUnsafe" ";"
               | "option" String "=" String ";"
               | "severity" Ident "=" ( "error" | "warning" | "none" ) ";" ;
  ```

- **BLD-03 [Proposed]** `rflc build` reads the workspace, orders members by `requires` (a cycle is
  an error), skips unchanged members (CMP-04), writes `.rflc` files to the output directory, then
  links `aot` members into executables (jit-aot.md). Without a workspace, `rflc build` takes
  sources, `--module-path` and `--out` on the command line (ex §12.2).
- **BLD-04 [Proposed]** `allowUnsafe` permits building and running a member that declares
  `unsafe;` (UNS-02); test and run commands inherit the permission.

## 8. Tool commands

| Command | Purpose |
|---|---|
| `rflc build [--module-path P] [--out O] [module...]` | compile modules or the workspace |
| `rflc build --deterministic --emit-generated DIR --depfile F` | confined generators, printed generated code, dependency file (ex §12.2) |
| `rflc build -G name=value -W RFL1001=error` | generator option, diagnostic severity |
| `rflc aot --out EXE module...` | ahead-of-time executable, mixed mode (JIT-04) |
| `rflc delta --base OLD.rflc module` | hot-reload delta (reflection.md §8) |
| `rfl run [--main C] [--allow-unsafe M] [--interpret] app.rflc` | run a module (ex §2.4) |
| `rfl test [paths]` | conformance and unit tests (testing.md) |
| `rfla file.rfla -o file.rflc`, `rfld file.rflc` | assemble, disassemble; round trip is exact |

## 9. Docker images

- **BLD-05** Linux x86-64 is the only target. Images: `reflect-build` (the previous
  release, or the JDK and stage0 before v0.6, plus Lean for proof jobs) and `reflect-runtime`
  (`rfl` and the stdlib). Windows users run both through Docker. `reflect-build` holds the JDK,
  the toolchain of stage0 and the full Lean release in one image; if its size or build time
  becomes a problem, Lean moves to an image of its own.
- **BLD-06** Every build, test and proof job exposed by `docker/ci.sh` runs in `reflect-build`,
  on Windows and Linux hosts alike; a host needs only Docker and git (plus its standard shell):
  Docker Desktop with Linux containers (WSL 2 backend), git and Windows PowerShell 5.1 or
  PowerShell 7 on Windows; Docker Engine, git and a POSIX shell on Linux. A host needs no JDK and
  no Lean; an IDE may use a host JDK to edit stage0, but only results from the container count.
  The VS Code extension tests are a separate host Node.js workflow (development.md §1.5). Only the image
  build uses the network: jobs have no network access, so no job depends on a download. The host
  wrappers build the Dockerfile-hashed image on demand and run `docker/ci.sh`, the only CI entry
  point, shared by local development and CI. Jobs grow with the implementation: stage0 or seed
  build, self-build, fixpoint, conformance tiers and Lean proofs (testing.md).
- **BLD-07** `reflect-build` is built from `docker/build/Dockerfile` on `debian:trixie-slim`,
  with the OpenJDK 21 package of Debian and Lean unpacked to `/opt/lean` (LEAN-04). Its tag is
  `reflect-build:` followed by the first 12 hexadecimal digits of the SHA-256 of the Dockerfile, so
  a change to the Dockerfile selects a new image, which the wrappers build on their next run.
  *Rationale:* The Debian base offers the OpenJDK 21 package and `zstd`, which unpacks the Lean
  archive, and its package mirror is reachable behind a TLS-intercepting proxy.
- **BLD-08** The image build trusts the certificate of a TLS-intercepting proxy only while it
  downloads Lean: the host wrappers pass the PEM file that the environment variable
  `REFLECT_EXTRA_CA` names to the build as the BuildKit secret `reflect_extra_ca`. The
  certificate enters neither an image layer nor the repository.
- **BLD-09** `docker/ci.sh` takes exactly one job. `stage0` builds stage0. `unit` builds stage0
  and runs its Java unit tests. `bytecode` builds stage0 and runs the `.rfla` suite with
  `--cover-r0`. `lean` runs `lake build` in `formal/`; it fails before building if
  `formal/lean-toolchain` names another Lean version than the image holds. `all` runs the stage0
  build, `unit`, the suite and `lean` in this order and stops at the first failure. `shell` opens
  an interactive shell. An unknown job is an error (exit code 2). The host wrappers take the same
  jobs.
- **BLD-10** Hosts differ in three ways that the repository absorbs. `.gitattributes` sets LF line
  ends for every text file and marks `.rflc` and `.jar` files as binary, because CRLF checkouts
  (Git for Windows with `core.autocrlf`) break shell scripts and byte comparisons of text files in
  the container. Jobs start scripts with `sh <script>`, never as `./<script>`, because git on
  Windows sets no executable bits, and use `/work` paths only. On Linux the wrapper runs the
  container as the host user (`--user uid:gid`), so files written into the checkout keep the
  host user's ownership.
- **BLD-11** Every commit of a version branch passes the job `all` in `reflect-build`.
- **BLD-12** Once the repository has a hosted remote, a hosted Linux runner runs
  `sh docker/dev.sh all` on every push to a version branch. Until then, `all` runs on a Windows
  host and on a Linux host before each stage tag (RM-07).
- **BLD-13** A job `docs` is planned: it checks that relative links resolve and that each cited
  rule ID has exactly one definition.

Procedures for these rules: [development.md](development.md).

## 10. Glossary

| Term | Meaning |
|---|---|
| stage0 | the Java 21 bootstrap, currently VM0 and the bytecode command tools; `rflc0` and the transliterator are added in later stages (BOOT-01) |
| `rflc0`, VM0 | the planned stage0 compiler for R0 and the current bytecode interpreter |
| R0 | the subset stage0 accepts and `rflc` is first written in (BOOT-02) |
| Reflect-S | ordinary Reflect as the VM's modules use it: `unsafe`, intrinsics and checked uninterruptible regions, compiled to machine code by `rflc` with no C step (BOOT-08) |
| `rflc`, `rfl`, `rfla`, `rfld` | compiler, VM launcher, assembler, disassembler |
| `.rfl`, `.rflc`, `.rfla`, `.g.rfl`, `.d` | source, compiled module, assembly text, generated source, dependency file |
| `workspace.rfl` | the declarative build description (BLD-02) |
| receiver class, `R` | the class a static access dispatches on (SVD-02) |
| type context, dictionary | where shared generic code finds exact type arguments, and its per-instantiation cache (GEN-09, VM-17) |
| static dispatch table | per run-time type table of static virtual members and virtual constructors (VM-18) |
| display | heap object holding captured locals that are assigned (FUN-03) |
| phase | `COMPILE_TIME` (compiler symbols) or `RUN_TIME` (VM metadata) (REFL-01) |
| generator, analyzer | compile-time code that adds members, or reports diagnostics (META-04, META-08) |
| partial | a class or member completed by a generator (META-04) |
| template, splice | `quote` syntax and its `${...}` holes (META-05) |
| layer | modules resolved together; dynamic code, generators and hot reload get unloadable child layers (ARC-12, VM-15) |
| `Lockable` | the marker interface that makes a class's instances lockable (CON-04) |
| boot image | the VM's pre-built heap and code inside its ELF (BOOT-13) |
| seed, fixpoint | the compiler that builds the next one; a compiler that reproduces itself byte for byte (BOOT-05, BOOT-06) |
| quickening | the interpreter rewriting an instruction once its operands are resolved (VM-19) |
| copy-and-patch | a baseline JIT that pastes precompiled machine-code stencils and patches holes (JIT-12) |
| Featherweight Reflect | the family of Lean core calculi (LEAN-01) |
