# v0.0.x: bytecode, assembler and VM0

The plan for the first version series of Reflect: what it delivers, what later versions use it
for, and how it is built, stage by stage. Roadmap: [roadmap.md](../roadmap.md), row v0.0.x.
Dated notes, questions and engineering issues: [sketchpad.md](sketchpad.md). Conventions:
[architecture.md](../architecture.md) §0.

## 1. Summary

v0.0.x turns the bytecode design into tested code in stage0, before any compiler exists. All
work runs in Docker, on Windows and Linux hosts alike (§5).

| Item | Content |
|---|---|
| Roadmap content | these documents; the `.rflc` format and `reflect.bytecode` design; assembler and VM0 in stage0 |
| Roadmap exit test | an `.rfla` program round-trips and runs on VM0 |
| Deliverables | the `reflect-build` Docker image and the jobs that run in it; exact encoding tables in [bytecode.md](../bytecode.md); a module reader, writer, assembler (`rfla`) and disassembler (`rfld`) in stage0; VM0 for the R0 instruction subset; the `.rfla` test suite and its runner |
| Branch | `v0.0.x` (§4) |
| Stages | v0.0.0 to v0.0.9 (§7). The numbers give the order. A stage can merge with another, split or drop. |

## 2. Engineering function

The module file is the contract between all later tools: `rflc0` writes it in v0.1, VM0 runs it
until v0.6, and `rfl` loads it after that. v0.0.x builds this contract first and tests it with
hand-written modules. As a result, the compiler of v0.1 is tested against a working VM, and a VM
fault cannot hide behind a compiler fault.

| Part | Later use |
|---|---|
| `reflect.stage0.bytecode`: model, reader, writer, assembler, disassembler | `rflc0` writes modules with it (v0.1); VM0 reads them; the transliterator prints `reflect.bytecode` from it (v0.2, Q47) |
| VM0 | runs the stdlib and the conformance suite (v0.1), and `rflc` until `rfl` replaces it (v0.6, [bootstrapping.md](../bootstrapping.md) §2) |
| the `.rfla` suite | stays as the instruction-level tests of VM0, and then of `rfl` in every tier (TST-08, TST-09) |
| the suite runner | becomes the conformance runner of v0.1 (TST-01) |
| the Docker image and its jobs | every later version; CI runs the same jobs (BLD-06) |

## 3. Scope

In scope:

- the Docker environment for Windows and Linux hosts, Lean included (§5);
- the exact encoding of modules: opcode numbers, signature codes, table layouts, sections,
  method bodies and the `.rfla` grammar, written into [bytecode.md](../bytecode.md);
- stage0's bytecode library, `rfla`, `rfld` and the round trip of BC-08;
- VM0 for the instructions that R0 needs (BOOT-02): primitives, static and instance calls,
  objects, interfaces, arrays, strings, boxing, exceptions and reified generics;
- hand-written stub modules for `reflect.core` and `reflect.io`, used until v0.1 compiles the
  stdlib (Q49).

Out of scope, with the version that brings it:

| Item | Version |
|---|---|
| `rflc0`; R0 and stdlib sources; `.rfl` conformance tests | v0.1 |
| finalization and weak references in VM0 | v0.1, with the stdlib that declares them |
| the transliterator | v0.2 |
| instructions for static virtual members, structs and `ref` | v0.4 |
| instructions for other features outside R0, such as unsigned types and checked arithmetic | with those features |
| reflection and generators on VM0 | v0.5 |
| `rfl`, its register form, unsafe instructions, the `reflect-runtime` image | v0.6 |
| the verifier | v0.7 |
| proofs | the proof track of [roadmap.md](../roadmap.md) |

## 4. Working rules

- **[Decided, RM-04]** v0.0.x is developed on its own branch, `v0.0.x`, while work on it
  continues.
- **[Decided, RM-04]** Commits are small and frequent, so that each one can be reviewed and
  checked alone.

1. **Branch.** `v0.0.x` starts from the integration branch (Q45). Every v0.0.x commit goes to
   it. When the exit test passes (§8), squash it into one commit on `main`, the integration
   branch, and stop committing to it. `main` then holds one commit per version (Q45, Q63); the
   branch and its stage tags keep the history of the stages.
2. **Stages.** A stage is a group of commits with one exit check. When the check passes, put an
   annotated tag `v0.0.N` on the last commit of the stage. A tag marks a stage, not a release
   (RM-01). A stage that merges with another or drops gets no tag, and its number is not used
   again (Q46).
3. **Commits.** One commit holds one change:
   1. From the commit that adds the job `all` (v0.0.0), `all` passes in Docker on every commit.
   2. Code, its test and the document section it implements change in the same commit.
   3. The subject is imperative, at most 72 characters, and starts with the stage, for example
      `v0.0.2: Write the section directory`. A change to this plan starts with `v0.0.x:`.
   4. The body names the rule IDs and the test that checks the change.

   ```text
   v0.0.2: Write the section directory

   BC-02. Checked by WriterTest.sectionDirectory.
   ```

4. **Documents.** This README states the current plan only. When the plan changes, the README
   changes with it. Dates, decision history, open questions and engineering issues go to
   [sketchpad.md](sketchpad.md).

## 5. Development environment: Docker

- **[Decided]** Every build, test and proof job runs in a Docker container, on Windows and Linux
  hosts alike. Lean runs in Docker too. A host needs only Docker and git.
- **[Decided]** The Docker environment comes first: stage v0.0.0 builds it, and every later
  commit is checked in it.

### 5.1 Hosts

| Host | Needs |
|---|---|
| Windows | Docker Desktop running Linux containers (WSL 2 backend); git; Windows PowerShell 5.1 or PowerShell 7 |
| Linux | Docker Engine; git; a POSIX shell |

A host needs no JDK and no Lean. An IDE can use a host JDK to edit stage0, but only results from
the container count.

### 5.2 The image

`reflect-build` (BLD-05), built from `docker/build/Dockerfile`:

1. The base is `debian:trixie-slim`.
2. OpenJDK 21 comes from the Debian packages (Q02). Stage0 compiles with `javac --release 21`.
3. The Lean toolchain is unpacked to `/opt/lean` (LEAN-04). The Dockerfile pins its version and
   the SHA-256 of its release archive (Q51).
4. The tag is `reflect-build:` followed by the first 12 hexadecimal digits of the SHA-256 of the
   Dockerfile. A change to the Dockerfile gives a new tag, and the wrappers build the new image
   on their next run.

Only the image build uses the network. Jobs run without network access, so no job can depend on
a download.

### 5.3 Wrappers and jobs

`docker/dev.ps1 <job>` on Windows and `docker/dev.sh <job>` on Linux do the same steps:

1. Stop with a message if the Docker engine does not answer.
2. Build the image if its tag does not exist.
3. Run `sh docker/ci.sh <job>` in a new container. The checkout is mounted at `/work`, and the
   container has no network (`--network none`).
4. Return the exit code of the job.

| Job | Runs | From |
|---|---|---|
| `stage0` | `stage0/build.sh`: `javac` and `jar` into `out/stage0/` (BOOT-10) | v0.0.0 |
| `unit` | the Java unit tests of stage0 | v0.0.0 |
| `bytecode` | the `.rfla` suite: rejected files (v0.0.3), round trips (v0.0.4), programs on VM0 (v0.0.5), and from v0.0.9 every R0 opcode (`--cover-r0`, Q128) | v0.0.3 |
| `lean` | `lake build` in `formal/`, after a check that `formal/lean-toolchain` names the version in the image | v0.0.0 |
| `all` | builds stage0, runs `unit`, then `lean`; `bytecode` joins before `lean` in v0.0.3; stops at the first failure | v0.0.0 |
| `shell` | an interactive shell in the container | v0.0.0 |

`docker/ci.sh` is the only CI entry point: a hosted CI service runs `docker/dev.sh all` (Q53).

### 5.4 Lean

1. Run `docker/dev.ps1 lean` on Windows, or `docker/dev.sh lean` on Linux.
2. The job passes when `lake build` succeeds. The open gate obligations of FR-core,
   `preservation` and `progress` ([formal-model.md](../formal-model.md) §3), show as `sorry`
   warnings.
3. The build cache `formal/.lake/` stays in the checkout; git ignores it.

A Lean language server, used to edit proofs, also needs the toolchain from the image (Q54).
VS Code's **Dev Containers: Reopen in Container** uses
[the Dev Container definition](../../.devcontainer/devcontainer.json), the same Dockerfile and
`leanprover.lean4`, with `/opt/lean/bin` on the extension's path. The editor container is also
offline; install the extension from the host if VS Code cannot download it locally.
On a proxy host, add `--secret` and `id=reflect_extra_ca,src=<local PEM path>` to the Dev
Container's `build.options` locally, without committing the path or certificate. The host
wrappers handle `REFLECT_EXTRA_CA` automatically.

### 5.5 Differences between hosts

| Difference | Rule |
|---|---|
| Git on Windows can check out text files with CRLF line ends (`core.autocrlf`). Shell scripts then fail in the container, and byte comparisons of text files fail. | `.gitattributes` sets LF for every text file and marks `.rflc` and `.jar` files as binary. |
| On Linux, a container writes files into the mounted checkout as root. | `dev.sh` runs the container as the host user (`--user uid:gid`). |
| Git on Windows does not set executable bits. | Jobs start scripts with `sh <script>`, never as `./<script>`. |
| Windows and Linux paths differ. | The wrappers mount the checkout with `--mount type=bind`; jobs use `/work` paths only. |
| A TLS-intercepting proxy breaks HTTPS downloads in the image build. | If `REFLECT_EXTRA_CA` names a PEM file, the wrappers pass it to the build as a secret. The build trusts it only while it downloads, and it never enters an image layer or the repository. |

## 6. Layout, commands and test files

### 6.1 Files added in v0.0.x

```text
.gitattributes                        line ends and binary types (§5.5)
.gitignore                            out/
.devcontainer/devcontainer.json      Lean editing with the build image (§5.4)
docker/build/Dockerfile               the reflect-build image (§5.2)
docker/dev.ps1, docker/dev.sh         host wrappers (§5.3)
docker/ci.sh                          the jobs, run inside the container
stage0/build.sh                       javac and jar (BOOT-10)
stage0/src/reflect/stage0/lib/        the facade for reflect.collections; Nullable (BOOT-03)
stage0/src/reflect/stage0/bytecode/   model, reader, writer, assembler, disassembler
stage0/src/reflect/stage0/vm/         VM0 (BOOT-04)
stage0/src/reflect/stage0/tools/      command lines: rfla, rfld, vm0, test
stage0/test/                          unit tests and their harness (Q48)
tests/bytecode/format/                modules that are assembled and round-tripped, not run
tests/bytecode/lib/                   stub modules reflect.core and reflect.io (Q49)
tests/bytecode/run/<area>/            programs with expectations, run on VM0
tests/bytecode/invalid/               files that rfla must reject
out/                                  build output
```

- `reflect.stage0.bytecode` is R0-shaped Java (BOOT-03), so the transliterator can print it as
  Reflect (Q47). It uses only `reflect.stage0.lib` and the `java.lang` types that the
  transliterator maps. It works on byte arrays; file access stays in `reflect.stage0.tools`.
- `reflect.stage0.lib` has R0-shaped members over `java.util` (Q72). The transliterator maps it to
  `reflect.collections` and does not print it. It has no iteration over maps, and every sort uses
  a total order, so no output depends on hash order or sort stability (BOOT-05). Its annotation
  `Nullable` marks a nullable type; an unmarked type is non-null (Q73).
- `reflect.stage0.vm` and `reflect.stage0.tools` are plain Java. They leave with stage0 at v0.6
  (BOOT-15).

### 6.2 Commands

Inside the container (job `shell`):

| Command | Purpose |
|---|---|
| `java -jar out/stage0/stage0.jar rfla in.rfla -o out.rflc` | assemble |
| `java -jar out/stage0/stage0.jar rfld in.rflc` | disassemble to standard output |
| `java -jar out/stage0/stage0.jar vm0 run [--module-path P] [--main C] app.rflc [args]` | run a module on VM0 (VM-12) |
| `java -jar out/stage0/stage0.jar test [--cover-r0] tests/bytecode` | run the `.rfla` suite |

`vm0 run` takes its options before the module file, and gives the words after it to `main`. The
module path lists directories, which the platform's path separator divides, `:` in the container
(Q88). VM0 writes the console of the program and its own messages as UTF-8 bytes. It exits with
(Q89):

- the result of `int main`, the argument of `Runtime.exit`, or 0;
- 1 after an uncaught exception, and after a fault: until v0.0.8 each exception that VM0 raises,
  and from then on an overflow of the JVM's stack, which the limit of frames keeps out of reach of
  calls (Q94, Q118). VM0 prints the type and the message, as `Throwable.toString` gives them, such
  as `reflect.core.TypeLoadError: VM0 has no native ...`, and from v0.0.8 the frames and the causes
  of an uncaught exception (§7.9, Q117);
- 2 when its arguments are wrong, or when VM0 cannot start or run the module: a module that cannot
  be read, a module graph that does not resolve, no `main` class or method, or code that VM0 cannot
  run, such as an instruction outside R0. VM0 prints the reason after `vm0: `.

`rfla` prints its diagnostic after the path of the file, as `in.rfla:3:5: RFA0101: ...`, and
writes no module then. It exits with:

- 0 when it writes the module;
- 1 after a diagnostic;
- 2 when its arguments are wrong, or a file cannot be read or written.

`rfld` prints the canonical text of BC-25 to standard output, as UTF-8 bytes. Two kinds of file
have no text: a file that the reader rejects, and before v0.0.9 a module with a `GENERIC`
`MemberRef` (§7.5). For such a file, `rfld` prints the reason after the path of the file, as
`in.rflc: offset 0x0: ...`, and prints no text. It exits with:

- 0 when it prints the text;
- 1 when the file has no text;
- 2 when its arguments are wrong, the file cannot be read, or the text cannot be written.

`test` checks each `.rfla` file under the directory, in path order: a file in `invalid/` must fail
with its `expect-error` (§6.3), and any other file must hold none, assemble into a module that the
reader accepts, and round-trip (§7.5). A file in `run/` then runs on a new VM0 in the JVM of
`test`, with the files directly in `lib/` as its module path, where `lib/m.rfla` holds the module of
`requires m` (Q88, Q90), and the words of its `args` as the arguments of `main` (Q111). From v0.0.9,
a directory under `run/` that holds a `test.rfla` is one test, whose other files join the module path
and do not run (§6.3, Q127). The low 8 bits of its exit code, as Linux gives them, must equal its
`expect-exit`, or else 1 with `expect-throws` and 0 without; the qualified name of the type of its
uncaught exception must equal its `expect-throws`, or there must be none without one; and its
standard output must equal its `expect-output` lines, byte for byte (TST-01). It prints `PASS` or
`FAIL` with the path of each file, then the counts. When `run/` holds a file, it then lists the R0
opcodes that no program executed, in the order of their numbers, as
`159 R0 opcodes, 2 that no program runs: ldnull ldtype`; the list fails nothing before v0.0.9 (§8).
From v0.0.9, with the option `--cover-r0`, which the jobs `bytecode` and `all` pass, a listed opcode
fails the run (Q128). It exits with:

- 0 when every file passes, and with `--cover-r0` the list names no opcode;
- 1 when a file fails, or with `--cover-r0` the list names an opcode;
- 2 when its arguments are wrong, a file cannot be read, or the directory holds no `.rfla` file.

### 6.3 Test files

`.rfla` tests state their expectations in leading `//` comments, with the directives of TST-01:

| Directive | Meaning |
|---|---|
| `// expect-output: text` | one line of standard output, in order |
| `// expect-exit: n` | the exit code |
| `// expect-throws: Type` | an uncaught exception of that type |
| `// args: a b c` | the arguments of `main`: the words of the value, which spaces separate (Q111) |
| `// expect-error: RFAnnnn @ line:col` | `rfla` rejects the file with this diagnostic |

- Assembler diagnostics have codes `RFA0001` and up, in the style of CMP-02, grouped by hundreds
  and listed in [bytecode.md](../bytecode.md) §8.2 (Q79). `rfla` stops at the first error, so a
  file in `invalid/` holds one `expect-error`.
- The value of a directive is the text after its colon and one space (TST-01). Only a file in
  `run/` holds `expect-output`, `expect-exit`, `expect-throws` or `args` (Q90, Q111). It holds at
  most one `expect-exit`, with a number from 0 to 255, at most one `expect-throws`, with the
  qualified name of a type, and at most one `args`, without which `main` gets no arguments.
- A directory under `run/` that holds a `test.rfla` is one multi-module test, as for `.rfl` tests
  (TST-01). Its `test.rfla` holds its expectations and its main module, and each other `.rfla` file
  of the directory holds the module that its name names, which the module path finds beside the
  files of `lib/` (Q88, Q127). Every file of the directory round-trips, and only `test.rfla` runs.
- `rfla` ignores comments, and `rfld` does not print them.
- Every test module also goes through the round trip (§7, v0.0.4).

```text
// expect-output: Hello, world!
.module hello 0.0.0
.main hello.App
.requires reflect.core
.requires reflect.io

.class public final hello.App {
    .method public static void main(reflect.core.String[] args) {
        ldstr    "Hello, world!"
        call     static void reflect.io.Console::println(reflect.core.Object?)
        ret
    }
}
```

The `.main` directive records the descriptor's `main` class (VM-12); v0.0.1 adds it.

## 7. Stages

Each stage states its goal, its design, its commits and its exit check. A numbered commit is one
commit, or a few if the change is too large for one review. A commit's check is the test it adds,
run by `all`.

| Stage | Goal | Exit check |
|---|---|---|
| v0.0.0 | Docker environment and skeleton | `all` passes on both hosts |
| v0.0.1 | exact encoding | the document test passes |
| v0.0.2 | model, writer and reader | write, read and write give identical bytes; defects are rejected |
| v0.0.3 | assembler | files in `format/` assemble; files in `invalid/` are rejected |
| v0.0.4 | disassembler and round trip | the round trip holds for every test file |
| v0.0.5 | VM0 loader and core interpreter | `run/core/` passes; the roadmap's exit test passes |
| v0.0.6 | VM0 objects and dispatch | `run/objects/` passes |
| v0.0.7 | VM0 arrays, strings and boxing | `run/arrays/`, `run/boxes/`, `run/enums/` and `run/strings/` pass |
| v0.0.8 | VM0 exceptions | `run/exceptions/` passes |
| v0.0.9 | VM0 reified types and generics | `run/generics/` and the integration test pass; §8 |

### 7.1 v0.0.0: Docker environment and skeleton

**Goal.** One command builds and checks the repository in Docker, on Windows and on Linux, Lean
included.

**Design.**

- The image, wrappers and jobs of §5.
- `stage0/build.sh` compiles `stage0/src` and `stage0/test` with `javac --release 21` and packs
  `out/stage0/stage0.jar` with `jar`. There is no build tool (BOOT-10).
- The test harness (Q48): a `@Test` annotation; a runner that finds test classes by name
  (`*Test`) and runs their annotated static methods; assertions that throw `AssertionError`; a
  summary line; a non-zero exit code when a test fails.
  Tests live in `stage0/test`, outside the production JAR. The `unit` job builds them first.
  The runner sorts classes and methods, requires public static parameterless `void` tests, and
  rejects an empty suite. Its self-tests invoke passing, failing and invalid fixtures in child
  JVMs to check actual summaries and exit codes.

**Commits.**

1. Add `.gitattributes` and renormalize the working tree. Check: on Windows, `git ls-files --eol`
   shows `w/lf` for every text file, and the index does not change.
2. Add the root `.gitignore` for `out/`.
3. Add the Dockerfile with OpenJDK 21. Check: `java -version` in the image prints version 21.
4. Add the `REFLECT_EXTRA_CA` build secret. Check: the image builds on a host behind a
   TLS-intercepting proxy, and its trust store does not contain the extra CA.
5. Add the Lean toolchain to the image. Check: `lean --version` in the image prints the pinned
   version.
6. Add `docker/ci.sh` with the job `lean`. Check: `lake build` passes with the two known `sorry`
   warnings.
7. Add `docker/dev.sh`. Check: `docker/dev.sh lean` passes on Linux.
8. Add `docker/dev.ps1`. Check: `docker/dev.ps1 lean` passes in Windows PowerShell 5.1.
9. Add `stage0/build.sh`, a `reflect.stage0.tools.Main` that prints the usage, and the job
   `stage0`. Check: `java -jar out/stage0/stage0.jar` prints the usage.
10. Add the harness, its self-tests and the job `unit`. Check: a passing fixture and a failing
    fixture give the expected summaries and exit codes.
11. Add the jobs `all` and `shell`. Check: `all` passes on Windows and on Linux.
12. If Q54 is accepted, add the Dev Container definition.

**Exit check.** In a fresh clone, `docker/dev.ps1 all` passes on Windows and `docker/dev.sh all`
passes on Linux; a second run reuses the image. Tag `v0.0.0`.

### 7.2 v0.0.1: Encoding

**Goal.** Every byte of a module is specified for the instructions and tables of v0.0.x. The
numbers exist once in code, and a test shows that [bytecode.md](../bytecode.md) states the same
numbers.

**Design.**

- bytecode.md gets exact tables: opcode numbers for the whole instruction set, inside the family
  ranges of BC-04 (Q67); signature codes (BC-03); table numbers and fixed column widths (BC-11) for the tables
  that v0.0.x uses; section contents, the ancillary bit and the content hash (BC-02, BC-20,
  BC-22); method bodies (BC-17); exception regions (BC-18); stack maps (BC-19); the DEBUG
  section, keyed by method token; and the `.rfla` grammar in EBNF (BC-08).
- A new rule in bytecode.md defines the canonical form: LEB128 values are minimal; padding,
  reserved fields and undefined flag bits are zero; sections are sorted by ID; each row has the
  size that its table and the formatMinor give; tables are sorted by their keys; heap entries are
  unique, referenced and in canonical order. A module that is not canonical is invalid. Each valid
  module then has exactly one encoding, so the round trip of BC-08 is exact by construction.
- The `Module` table gets a column for the descriptor's `main` class, which VM-12 reads, and
  `.rfla` gets the `.main` directive.
- `reflect.stage0.bytecode` declares the numbers as constants: `Opcode`, `SigCode`, `TableId`
  with the column counts, `Flags` for the flags and kinds of columns and exception regions,
  `Header`, `SectionId`, `VerificationType` and the limits of BC-21, `Limits`.
- The opcode table marks the instructions of the R0 subset, which VM0 implements in v0.0.x.
- A unit test reads the tables from bytecode.md and compares them with the constants.

**Commits.**

1. The opcode table, `Opcode` and the document test.
2. Signature codes and `SigCode`.
3. Table numbers, fixed column widths, the TABLES directory and `TableId`.
4. The header, the sections, the ancillary bit and `SectionId`, with the reader actions of BC-20;
   the layouts of method bodies, exception regions, stack maps and the DEBUG section.
5. The canonical form, and the limits of BC-21 with `Limits`; the `main` column and `.main`.
6. The `.rfla` grammar, `.section` included.

The check of each commit is the document test, run by `unit`.

**Exit check.** The tables cover every instruction, and every table that v0.0.x uses; `all`
passes. Tag `v0.0.1`.

### 7.3 v0.0.2: Model, writer and reader

**Goal.** Modules are built in memory, written deterministically, and read back with full
checks.

**Design.**

- First comes the facade `reflect.stage0.lib`: the list and map types that the package needs,
  with the member names of LIB-04 over `java.util` (Q47, Q72), and `Nullable` (Q73).
- The model holds the tables as lists of rows, the heaps, and method bodies as lists of
  instructions with symbolic operands (labels and references), not as bytes.
- The writer sorts the tables by their keys, assigns rows and tokens, deduplicates the heaps and
  lays out the code. LEB128 operands make the size of an instruction depend on offsets and
  tokens, so the layout repeats until no size changes; sizes only grow, so the loop ends. Then
  the writer aligns the sections and computes the content hash over the header's versions and
  flags and the critical sections (BC-22, BOOT-05). Every offset it writes is relative to the
  section it points into. Content over a limit of BC-21 gives a diagnostic, never a truncated
  module.
- The reader checks the magic, the format version and flags (BC-20), the directory, bounds,
  alignment, row sizes, the limits (BC-21) and token ranges, and that each branch target is the
  start of an instruction. Then it writes the model again, and it accepts the module only if the
  bytes are equal (the canonical form of §7.2). An unknown ancillary section and a stale DEBUG
  stay in the model as opaque bytes, which tools write back unchanged; the rewrite check leaves
  them out.
- SHA-256 and the UTF-8 and UTF-16LE codecs are written in R0-shaped Java. Unit tests compare
  them with `MessageDigest` and `String.getBytes`.
- A table arrives with the stage that first needs it. v0.0.2 covers `Module`, `ModuleRef`,
  `TypeDef`, `TypeRef`, `Field`, `Method`, `Param` and `MemberRef`.
- Signatures cover every type code of BC-03, with its structural rules (Q74). `INSTANTIATION`
  comes with `MethodSpec`.

**Commits.**

1. Facade lists and maps, and `Nullable`.
2. LEB128 and SLEB128, with tests at each byte-length boundary and for padded encodings.
3. SHA-256, tested against `MessageDigest` with the empty input, `abc`, and one MiB of seeded
   random bytes.
4. The UTF-8 and UTF-16LE codecs, tested with surrogate pairs and with unpaired surrogates, which
   BC-02 allows in LITERALS.
5. The header and the section directory, with tests for another format version, an unknown flag
   bit, an unknown critical section, and an unknown ancillary section that is written back byte
   for byte (BC-20).
6. The three heaps and their deduplication.
7. The tables listed above, in fixed-width rows.
8. Signature blobs, for every type code of BC-03 (Q74).
9. The CODE section: instruction encoding and the layout loop, tested with branches across
   LEB128 size boundaries.
10. Exception regions, and stack maps stored as given (Q50).
11. The DEBUG section, keyed by method token, starting with the content hash and listing each
    source file with its SHA-256. Tests: a stale DEBUG is treated as absent; removing DEBUG gives
    a module that the reader accepts with the same content hash; moving a line changes DEBUG
    only (BC-22).
12. The canonical check in the reader: it rejects a module that the writer does not give back,
    at the first byte that differs, and leaves the sections kept as bytes out of the rewrite.
    Tests: a branch layout that is not the smallest, which no other check finds, alone and with a
    stale DEBUG. The tests of the commits before reject each other defect at its offset: a padded
    LEB128 value, unsorted rows, a wrong row size, an unreferenced heap entry, a wrong content
    hash, a branch into the middle of an instruction, a value over a limit.

**Exit check.** For every module that the unit tests build, write, read and write again gives
identical bytes, and every defect is rejected with a message that names its offset. Tag
`v0.0.2`.

### 7.4 v0.0.3: Assembler

**Goal.** `rfla` turns `.rfla` text into a module.

**Design.**

- A lexer and a recursive-descent parser for the grammar of §7.2. Diagnostics carry a code
  (`RFA0001` and up), a line and a column (§6.3), which count code points from 1, a tab as one
  column. `rfla` stops at the first diagnostic (Q79). Content over a limit of BC-21 is a
  diagnostic.
- Tables added: `Export` and `InterfaceImpl`, for `.exports`, `.opens` and `implements` (Q75).
  The parser also reads the syntax of the tables that come later, `Constant`, `Override`,
  `TypeSpec`, `GenericParam` and `MethodSpec`, and `rfla` rejects it with one code until their
  stage.
- Names resolve to definitions in the module, or to `TypeRef` and `MemberRef` rows that are
  created at first use. A `TypeRef` belongs to the required module whose name is its namespace or
  the longest prefix of it at a dot, or else to the module in brackets before it (Q76). Labels
  become offsets in the writer.
- A reference to a member or a value type of another module states its signature: `static`, the
  return type or field type, `valuetype`, and `...` for a variadic method (Q69, Q78). `rfla` reads
  no other module; the short form serves only the members and types of the module it assembles.
- `.unsafe` sets the header flag `UNSAFE` (Q78).
- `.maxstack` is used when present. Otherwise `rfla` computes the depth from the Stack column of
  §5.1, call signatures included (Q77):
  - the first instruction has depth 0, a catch handler starts at 1 and a finally handler at 0;
  - `leave` empties the stack, and `br`, `leave`, `ret`, `throw`, `rethrow` and `endfinally` do not
    go on to the next instruction;
  - two paths into one instruction have the same depth, and no instruction pops more than the
    stack holds; otherwise `rfla` reports a diagnostic;
  - instructions that no path reaches do not count.
- `.stackmap` directives are stored as written (Q50).
- Names are spelled as GEN-12 states; primitive keywords and type-parameter names are accepted
  too (Q52).

**Commits.**

1. The `Export` table: model, writer and reader (Q75).
2. The `InterfaceImpl` table (Q75).
3. The Stack column of §5.1, and the stack effects in `Opcode` (Q77).
4. The lexer, and the codes of bytecode.md §8.2.
5. Module directives: `.module`, `.main`, `.requires`, `.exports`, `.opens`, `.unsafe`,
   `.section`.
6. Types, with the scope of a `TypeRef` (Q76); `.class` with its kind, modifiers, `extends` and
   `implements`; `.field`.
7. `.method` with its signature, and `.locals`.
8. Instructions: without operands, with immediates, with references, with labels, and `switch`;
   the stack depth.
9. `.try`, `.catch`, `.finally`, `.maxstack`, `.source`, `.line` and `.stackmap`.
10. The command `rfla`.
11. The command `test`, first part: it finds the test files, checks that each file in `invalid/`
    fails with its `expect-error`, and that each other file assembles into a module that the
    reader accepts. The job `bytecode` runs it, and `all` runs it before `lean`.

**Exit check.** Every file in `format/` assembles, and every file in `invalid/` fails with its
expected code and position. Tag `v0.0.3`.

### 7.5 v0.0.4: Disassembler and round trip

**Goal.** `rfld` prints canonical `.rfla`, and the round trip of BC-08 holds for every test
module.

**Design.**

- The output follows the order of the binary: one directive or instruction per line, four spaces
  of indentation, LF line ends, labels numbered in code order, and names spelled as GEN-12
  states. BC-25 states the canonical text in full (Q86).
- Every module that the reader accepts gets a text, so the format closes the gaps of
  [sketchpad.md](sketchpad.md) A.2 items 12 to 17:
  - a name is an `Ident` of [bytecode.md](../bytecode.md) §8.1, and a module name, a namespace
    and an `Export` target a `QName` (Q83);
  - `@` before a name makes it a name, never a word of the grammar, and `rfld` writes it before a
    type name or a module name of one segment that is such a word (Q82);
  - a primitive's struct in brackets names its `TypeDef` or `TypeRef` row, which a token may name;
    brackets that hold the module's own name name a type of the module, so a module does not
    require itself (Q81, MOD-03);
  - `BYREF` stands only at the top of a type that a signature lists (Q84);
  - no two fields of a type share a name and a type, and no two methods a name and a signature
    (Q85);
  - `.typeref` and `.memberref` declare the `TypeRef` and `MemberRef` rows that nothing else names
    (Q80).
- The one exception is a `GENERIC` `MemberRef`, which has no text until `MethodSpec` arrives
  (A.2 item 11), so `rfld` reports it until v0.0.9.
- The round trip of one test file:
  1. Assemble the file to bytes A.
  2. Disassemble A to text T.
  3. Assemble T to bytes B.
  4. Disassemble B to text T2.
  5. The test passes when A equals B and T equals T2 (TST-09).
- The job `bytecode` runs the round trip on every file in `format/`, `lib/` and `run/`.

**Commits.**

1. Names that are identifiers (Q83).
2. `@` before a name (Q82).
3. Brackets for the module itself and for a primitive's struct, and a module that requires
   itself (Q81).
4. `BYREF` only at the top of a signature (Q84).
5. One member per name and signature (Q85).
6. `.typeref` and `.memberref` (Q80).
7. Module directives, `.section` for an unknown ancillary section included, and type names.
8. Members and signatures.
9. Code, labels, exception regions, stack maps and line numbers.
10. The command `rfld`.
11. The round trip in the command `test`.

**Exit check.** The round trip holds for every test file, on both hosts. Tag `v0.0.4`.

### 7.6 v0.0.5: VM0 loader and core interpreter

**Goal.** VM0 loads modules and runs static code over primitives and strings, with natives.

**Design.**

- Loader (VM-12, VM-13): the module path is a list of directories of `.rflc` files. The module of
  `requires m` is the file `m.rflc`, which exactly one directory holds, and the module in it is
  named `m` (MOD-03, Q88). A `requires static` module that no directory holds is skipped (MOD-01).
  VM0 resolves the graph from the main module at start-up and rejects a cycle; types and methods
  load at first use.
- Natives (UNS-03, LIB-03): Java methods in a fixed table, keyed by qualified signature. A native
  declared outside the trusted modules is a load error.
- Interpreter (BOOT-04): one Java call per Reflect call, and a `switch` over the opcodes. Locals
  and the operand stack hold Java values. Each local starts at the zero value of its type, and
  the count of a 64-bit shift is an `i32` (BC-17, BC-04, Q91).
- Floating point (NUM-04, MA-01, Q92): an arithmetic instruction or a conversion between `f32` and
  `f64` that gives a NaN gives the canonical NaN, `0x7FC00000` or `0x7FF8000000000000`; `neg`
  changes only the sign bit; loads, stores and calls keep every bit. Java's arithmetic gives other
  NaNs ([sketchpad.md](sketchpad.md) D.6), so VM0 replaces them.
- Entry: the `main` class comes from `.main` or `--main`. `main` is a `public static` method with
  one `reflect.core.String[]` parameter, and returns `void` or `int` (ex §2.4); the `main` class has
  one such method. The run exits with the result of `int main`; `Runtime.exit(int)` ends it at the
  call, with its argument as the exit code (§6.2). Until arrays arrive (v0.0.7), `main` receives its
  arguments as a Java `String[]`, which no instruction reads before then. `main` runs on a thread
  with a stack of 256 MiB, so deep recursion in Reflect does not overflow the JVM stack first: in
  the build image, the JVM's default stack of 1 MiB holds about 2,000 calls of VM0, and 256 MiB at
  least 860,000 (Q93, [sketchpad.md](sketchpad.md) D.6). Until v0.0.8, an overflow of that stack is
  the fault `reflect.core.StackOverflowError` (Q94).
- Stub modules (Q49): `reflect.core` with `Object`, `String` and `Runtime`, and `reflect.io` with
  `Console`, written in `.rfla` with the native names of ex §2.11 (`Console.write(int, String)`).
  `String.valueOf` turns `int`, `long`, `float` and `double` into Java's text (NUM-05, Q87).
- Instructions: `nop`, `ldc.*`, `ldstr`, `dup` and `pop`; arguments and locals; arithmetic,
  bitwise operations, shifts and comparisons over `i32`, `i64`, `f32` and `f64`; conversions
  among the primitive types of R0 (`byte`, `short`, `char`, `int`, `long`, `float`, `double`);
  branches; `switch`; static `call`; `ret`.
- VM0 exits with 2 when it cannot start or cannot run the module: a module graph that does not
  resolve, no `main` class or method, or an instruction outside R0 or before the stage that brings
  it. It prints the reason after `vm0: ` (Q89).
- Until v0.0.8, a fault that later throws an exception, such as an integer division by zero,
  stops VM0 with the exception's type name and exit code 1. VM0 prints the type and a message as
  `Throwable.toString` gives them (Q89). Tests written with `expect-throws` then stay valid when
  v0.0.8 makes the exceptions real.
- `test` assembles the files of `lib/`, and runs each file of `run/` on a new VM0 in the JVM of
  `test`, with those modules as the module path. The output, the exit code and the uncaught
  exception meet the directives of §6.3 (Q90).
- VM0 counts each instruction that it starts, by opcode, and `test` reports the R0 opcodes that no
  program executed (§8). The report fails no test until v0.0.9.

**Commits.**

1. The stub modules: `reflect.core` with `Object` and `String`, and `reflect.io` with `Console`.
   Later commits add the natives that their tests need, and commit 12 adds `Runtime`.
2. The module path and `requires` resolution (Q88), with tests for a missing module, a duplicate
   module, a module of another name and a cycle.
3. Frames, the interpreter loop, `ldstr`, `ldc.i4`, `ldarg`, static calls of methods and natives,
   and `ret`; natives only in the trusted modules.
4. The command `vm0 run`, with its exit codes (Q89).
5. `expect-output` in `test`, which runs the files of `run/` (Q90). Check: `run/core/hello.rfla`.
6. Locals at zero (Q91), `starg`, `ldloc`, `stloc`, `nop`, `dup`, `pop` and `i32` arithmetic, with
   `String.valueOf(int)` (Q87).
7. `i64`, `f32` and `f64` arithmetic, with the `i32` count of a 64-bit shift (Q91), and
   `String.valueOf` of `long`, `float` and `double` (Q87).
8. Comparisons and conversions, with the IEEE and saturation cases of BC-04.
9. The canonical NaN (MA-01, Q92).
10. Branches and `switch`. Check: programs for factorials, Fibonacci numbers and Collatz
    sequences.
11. Static calls with arguments and results; recursion, on a thread with a stack of 256 MiB
    (Q93), whose overflow is the fault `reflect.core.StackOverflowError` (Q94).
12. Exit codes: `int main`, `Runtime.exit` and `expect-exit`.
13. Faults reported by exception name, and `expect-throws`.
14. The opcode count and its report.

**Exit check.** The programs in `run/core/` pass. From here on, the roadmap's exit test passes
with `run/core/hello.rfla`. Tag `v0.0.5`.

### 7.7 v0.0.6: VM0 objects and dispatch

**Goal.** VM0 runs classes, interfaces, fields, constructors, virtual and interface calls, type
tests, constants and class initialization.

**Design.**

- Tables added: `Override`, `TypeSpec` and `Constant`, with their rules in the writer and the
  reader, and their text in `rfla` and `rfld` (Q97 to Q99). `InterfaceImpl` comes from v0.0.3
  (Q75).
- A run-time type per class (VM-03): field slots, a vtable built from the `Override` rows
  (BC-12), an interface table, static storage and the initialization state.
- An object is a Java object that holds its run-time type and an array of slots, and a string is
  a Java `String` (BOOT-04).
- Base types (Q96): a class or a class record with base 0 extends `reflect.core.Object`, and an
  interface, an annotation type and a value type have no base class. `InterfaceImpl` rows list the
  interfaces that an interface extends, or that a class or a struct implements.
- Fields start at zero. A field of type `boolean`, `byte`, `short` or `char` keeps the low 8 or 16
  bits of the `i32` that a store gives, and a load widens them by the field's type (Q104).
- Dispatch (Q97): each `VIRTUAL` or `ABSTRACT` instance method starts a slot, unless an `Override`
  row of its class names a method of a base class; then it fills that method's slot. A row names
  the method that source overrides, an override included. `callvirt` becomes a direct call when
  the target is not virtual (BC-06). A class method takes the slot of the receiver's vtable; an
  interface method goes to the nearest class with a row for it, or for an interface method that
  overrides it, else to the one most specific default. `call` of an instance method checks its
  receiver for null (Q100).
- Class initialization follows VM-07: at first active use (a static field, a static call or
  `newobj`), once, superclasses first. A nested request from the running initializer sees default
  values. Until v0.0.8, a fault that is an exception ends a static initializer as
  `ExceptionInInitializerError`, and an error ends it unchanged (Q102). With one thread the states
  running and done behave alike, and the fault ends the run, so VM0 records only that the
  initialization has started; the state failed comes with the later uses that meet it in v0.0.8
  (§7.9).
- `castclass` to a non-null type throws `NullPointerException` for `null`, and `instanceof` is
  false for `null` (NUL-05). VM0 runs type tests against classes and interfaces and their nullable
  forms; the other `TypeSpec` types wait for their stages (Q99).
- `ldconst` pushes the value of a `const` field, whose `Constant` row holds a `boolean`, an
  integer, a `char`, a float, a double or a string, and starts no class initialization (Q98).
- `Object.toString()` gives the qualified name of the run-time type, `String.toString()` gives the
  string, and `String.valueOf(Object?)` gives `"null"` for null and otherwise the `toString()` of
  the object (Q103).
- Loading checks `final`, `sealed` and `permits` (Q95), the base types (Q96), that every `Override`
  row names an existing method of a supertype that the row may override, and that the override's
  return type converts to that of the method that it replaces in the slot (BC-12, VM-13). An
  override that returns a subtype fills the base slot itself (MEM-02).
- Final fields follow BC-23. When a `stfld` or `stsfld` links, VM0 checks that its method may
  store to the field; when a `stfld` of a final runs, it checks that the target is the
  constructor's `this`. A class constructor runs only on a new object. A violation is a
  `TypeLoadError`.
- `ceq.ref` compares identity, and two boxes by class and contents (DAT-09). Boxes arrive in
  v0.0.7, which tests that path.
- Errors (Q101): `NullPointerException`, `ClassCastException` and `AbstractMemberError`, and
  `TypeLoadError` for what an instruction finds when it links (VM-16) and for the load checks. VM0
  exits with 2 for what it finds in the values on the stack. All are faults until v0.0.8.
- The receiver class `R` of static calls joins the frames in v0.0.9, with its first reader (Q105).

**Commits.**

1. Type loading and layout, with the base types of Q96; `newobj`, constructors, `ldfld`, `stfld`
   and stores to small fields (Q104); non-virtual instance calls, with their null check (Q100).
2. Static fields and class initialization, with tests of order, re-entry and failure (Q102).
3. The `Override` table, and `.override` in `rfla` and `rfld` (Q97).
4. `callvirt` and vtables, with an override that returns a subtype of its base's return type
   (MEM-02), and abstract slots; `Object.toString()` and `String.valueOf(Object?)` (Q103).
5. Interfaces, default methods and interface tables (Q97).
6. The `TypeSpec` table, and `.typespec` (Q99).
7. `ldnull`, `brnull`, `brnonnull`, `ceq.ref`, `instanceof` and `castclass`, with the null
   rules.
8. The `Constant` table, and `ldconst` (Q98).
9. The load-time checks: `final`, `sealed` and `permits` (Q95), the base types (Q96) and the
   `Override` rows (BC-12), with one test per violation, among them an override that widens its
   return type.
10. The final-field and constructor rules of BC-23, with one test per violation: a store from
    another method, a store to another object, a store to a `const`, and a constructor called on
    a finished object.

**Exit check.** The programs in `run/objects/` pass. Tag `v0.0.6`.

### 7.8 v0.0.7: VM0 arrays, strings and boxing

**Goal.** VM0 runs arrays with reified element types, the string operations that R0 needs, and
boxing.

**Design.**

- An array is a Java array of the storage kind of its elements (BC-04): `byte[]` for `boolean`,
  `byte` and `ubyte`, `short[]` for `short`, `ushort` and `char`, `int[]`, `long[]`, `float[]`
  and `double[]` for the other primitives, and `Object[]` for references; an enum takes the kind
  of its backing type. With it goes its run-time array type, which holds the element type and its
  nullability (VM-02, NUL-01). Array types are `TypeSpec` rows with `ARRAY` signatures (BC-03).
  VM0 makes one run-time type per array type, by its element type and that type's nullability, so
  `m.Dog[]` that two modules name is one type, and each extends `reflect.core.Array` (NUL-07),
  which the stub declares and VM0 needs as it needs `reflect.core.Object` (Q96, Q106).
- `newarr` names the element type, as CIL's `newarr` and the JVM's `anewarray` do, and gives each
  element its zero value. A negative length throws `NegativeArraySizeException`, which EXC-05
  gains, as the JVM throws it; until v0.0.8 it is a fault (Q106). An `ldelem.k` or `stelem.k` of
  another storage kind is code that a verifier would reject, which stops VM0 (Q101), and a load
  widens its element by its suffix. Arrays of structs, of nullable value types, of instantiations
  and of type parameters wait for their stages.
- Arrays are invariant (NUL-07): a reference `stelem` checks only the index
  (`IndexOutOfBoundsException`), and `castclass` and `instanceof` of an array type compare the
  exact array type, nullability included.
- An enum value is its backing integer on the stack (DAT-05), and in fields, locals and array
  elements, which keep the low 8 or 16 bits of a small backing type, as fields do (Q104, Q107).
- `box` and `unbox` name a primitive, its struct or an enum; another type is a `TypeLoadError`
  when they link, and other structs wait for v0.4 (Q107). A box holds the run-time type of its
  value type and the value. A primitive's type is its struct (TYP-03), which the stub declares
  from `Boolean` to `Float64` and VM0 needs as it needs `reflect.core.Object`, so `box int` and
  `box [reflect.core]reflect.core.Int32` give one type. A box of a small type keeps the low 8 or
  16 bits of the `i32`, and `unbox` widens them by its type (Q104). Boxes have no identity
  (DAT-09): `ceq.ref` on two boxes compares their classes and bit patterns, and `unbox` copies the
  value out. `unbox` throws `NullPointerException` for null and `ClassCastException` for any
  reference but a box of exactly its type, so an enum and its backing type are two types (TYP-03).
- A box is an instance of `reflect.core.Object`, of the interfaces that its value type implements
  (DAT-01), and of its value type: `instanceof int` is true for a box of `int`. `castclass` of a
  value type is a `TypeLoadError` when it links, since `unbox` is the cast to a value type
  (TYP-03). A call on a box runs the method of `reflect.core.Object`, since a value type has none
  of its own before v0.4, so `toString()` gives the qualified name of the value type, such as
  `reflect.core.Int32` (Q103); an interface call on a box stops VM0 until v0.4 (Q108).
- The `Constant` of an enum starts with the signature code of its backing type, `I8` to `U64`,
  then holds the value in that type's encoding, as CIL's `Constant` table states the underlying
  type of an enum constant ([sketchpad.md](sketchpad.md) A.2 item 23, Q98, Q109). A reader decodes
  it alone and checks that the value fits the code, and for an enum of the module that the code is
  its backing type. VM0 checks the code against an enum of another module when `ldconst` links
  (`TypeLoadError`), and `ldconst` pushes the backing integer. The text states the backing type
  before the value, `= int 1`, for every enum, the module's own too, and `rfld` spells it by its
  struct, `= reflect.core.Int32 1` (Q52).
- String operations are natives of the stub `reflect.core` (Q110): `int get_length()` for the
  property `length` (NUM-05, MEM-13); `char charAt(int)`, which throws `IndexOutOfBoundsException`
  outside the string; `equals(Object?)`, which compares code units and overrides a new
  `Object.equals(Object?)` written as `ceq.ref` (OPR-04, DAT-09); `int compareTo(String)` with
  Java's result, the difference of the first two code units that differ, or else of the lengths;
  and `valueOf(char)` and `valueOf(boolean)`, which gives `true` or `false`. `==` on strings
  waits for the lowering of operators in v0.1. The set grows with the tests that need it; v0.1
  fixes it with the stdlib sources.
- `main` receives its arguments as a `reflect.core.String[]`. A file of `run/` gives them in one
  `// args:` line, whose words, separated by spaces, are the arguments (TST-01, Q111).

**Commits.**

1. `newarr`, `ldlen`, and `ldelem` and `stelem` for primitive kinds, with run-time array types
   that extend `reflect.core.Array` (Q106).
2. Reference arrays, and exact casts and type tests of array types (NUL-07).
3. Index checks, and `NegativeArraySizeException` for a negative length (Q106).
4. Enum values in fields, locals and array elements (DAT-05, Q107).
5. The `Constant` of an enum in the writer and the reader (Q109).
6. The `Constant` of an enum in `rfla` and `rfld` (Q109).
7. `ldconst` of an enum on VM0 (Q109).
8. `box` and `unbox`, and `ceq.ref` on boxes, with tests for two boxes of one value, an enum
   and an `int` with the same backing value, `0.0` and `-0.0`, and NaN: two NaN results of
   arithmetic give equal boxes, and a NaN with a payload gives another (DAT-09, MA-01, Q107).
9. Type tests and calls on boxes (Q108).
10. String natives: length, characters, comparison, and conversion of `char` and `boolean` to
    strings (Q110). `concat` and the conversion of numbers arrive in v0.0.5 (Q87).
11. `main` arguments and the `args` directive (Q111).

**Exit check.** The programs in `run/arrays/`, `run/boxes/`, `run/enums/` and `run/strings/`
pass. Tag `v0.0.7`.

### 7.9 v0.0.8: VM0 exceptions

**Goal.** Exceptions are Reflect objects that programs throw and catch, and that VM0 raises.

**Design.**

- The stub `reflect.core` declares the exception classes (Q112). `Throwable` has the fields
  `message` (`String?`) and `cause` (`Throwable?`), which only its constructors `new()`,
  `new(String?)` and `new(String?, Throwable?)` set, and `getMessage()`, `getCause()` and
  `toString()`, which gives the qualified name of the run-time type, then `": "` and the message
  when there is one. `Exception`, `RuntimeException`, `Error` and `ExceptionInInitializerError` have
  the same constructors, and the others `new()` and `new(String?)`. `NullPointerException`,
  `ArithmeticException`, `IndexOutOfBoundsException`, `NegativeArraySizeException` and
  `ClassCastException` extend `RuntimeException`; `ExceptionInInitializerError`, `TypeLoadError`,
  `AbstractMemberError`, `StackOverflowError` and `OutOfMemoryError` extend `Error` (EXC-01). The
  stub `reflect.io` declares `IOException`, which `Console.write` throws, under
  `reflect.core.Exception`.
- A Java exception carries the Reflect `Throwable` through the Java frames of the interpreter
  (BOOT-04). `throw` throws the object on the stack, or `NullPointerException` for null.
- The search is one pass (BC-18, VM-06, Q115): VM0 takes the first region of the frame, in the
  order of BC-18, whose `try` holds the instruction where the exception occurs and that is a
  `finally`, or a `catch` of a supertype of the exception's run-time type. A `catch` handler starts
  with the exception on the stack, a `finally` handler with an empty stack, and its `endfinally`
  resumes the search at the next region. Without such a region, the exception leaves the frame, and
  the caller searches from its call, so a `finally` runs even when nothing catches the exception
  (EXC-07). An exception in a handler replaces the exception or the `leave` that the handler runs
  for. A catch type links when an exception first reaches its region (VM-16); a failure is a
  `TypeLoadError` that replaces the exception, and the search goes on at the next region.
- Control at the bounds of regions follows CIL (Q116). It leaves a `try` or a `catch` handler only
  by `leave`, `throw`, `rethrow` or an exception, and a `finally` handler only by `endfinally`,
  `throw` or an exception; a handler starts only through its region, and `ret` stands outside every
  `try` and handler. `leave` empties the stack, runs innermost first the `finally` handler of each
  region whose `try` holds the `leave` but not its target, then goes to the target. `endfinally`
  empties the stack and resumes the `leave` or the exception that started its handler. `rethrow`
  throws again the exception of the innermost `catch` handler that holds it. The verifier checks
  these rules (BC-07); VM0 stops with exit code 2 when it meets an `endfinally` outside a running
  `finally` handler, a `rethrow` outside a `catch` handler that caught an exception, a `leave` out
  of a running `finally` handler, a `ret` in a `try` or a handler, or a `throw` of a value that is
  not a `Throwable` (Q89).
- `Runtime.exit` ends the run at the call: no `finally` runs, and no `catch` sees it (Q114).
- VM0 raises the exceptions of EXC-05 that the R0 subset can produce where it stopped with a
  fault: `NullPointerException`, `ArithmeticException`, `IndexOutOfBoundsException`,
  `NegativeArraySizeException`, `ClassCastException`, `TypeLoadError` and `AbstractMemberError`,
  and `reflect.io.IOException`. It makes each with `new(String?)` and its message (Q112), and needs
  these classes and constructors as it needs `reflect.core.Object`: without one, it cannot run the
  module and stops with exit code 2. A type whose load fails is not kept, so each later use loads it
  again and fails again, as each later resolution fails on the JVM (JVMS §5.4.3), and an
  instruction whose link fails links again at its next execution.
- A JVM `OutOfMemoryError` in an instruction becomes the Reflect `OutOfMemoryError`; one that VM0
  cannot make reaches the caller of `Vm.run` (Q118).
- VM0 counts its frames, natives included, and a call that would make more than 200,000 throws
  `StackOverflowError` at the call, as the limit on the VM stack of VM-20, so an overflow occurs at
  the same depth on every run, where VM0 has room to make the exception (Q118). The JVM's
  `StackOverflowError`, which the limit keeps out of reach, stays the fault of Q94.
- A class whose initializer ends with an exception or an error becomes failed, with it as its cause
  (VM-07, MEM-06, Q119). The first use gets an `ExceptionInInitializerError`, which VM0 makes with
  `new(String?, Throwable?)` and the text of the cause as its message, or the error unchanged
  (Q102); every later use gets a new `ExceptionInInitializerError` with the same cause, after an
  error too. A class whose base class fails becomes failed with the cause of its base, and its first
  use gets what the base threw (JLS §12.4.2).
- A stack trace is recorded at construction (EXC-06, VM-21, Q117): `newobj` of a class that extends
  `reflect.core.Throwable` records the frames from its own outward, at most 1,024, each as the
  method and the code offset of its current instruction, which the reader keeps; a native that runs
  is a frame without an offset. VM0 records the frames of the exceptions that it raises at the
  instruction that raises them. An uncaught exception prints to standard error its text, the
  qualified name of its run-time type, then `": "` and its `message` field when that is not null;
  then one line per frame, `\tat m.App::main(m/App.rfl:12)` with the file and line of the DEBUG
  entry that holds the offset, `\tat m.App::main(offset 7)` without one, or
  `\tat reflect.core.String::charAt(native)`; then each cause after `Caused by: `, in the same form
  (MOD-09). VM0 reads the fields, so no Reflect code runs after the exception leaves `main`, and it
  exits with code 1.
- `expect-throws` names the exact type of the uncaught exception; a subtype does not match (TST-01,
  Q113).

**Commits.**

1. The exception classes of the stub `reflect.core`, and `IOException` of the stub `reflect.io`
   (Q112).
2. `throw`, the uncaught path, and `expect-throws` with real exceptions (Q113).
3. `catch` regions and `leave`; nested regions and `rethrow` (Q115, Q116).
4. `finally` regions and `endfinally`: exits by `leave` and by an exception, an exception thrown
   inside `finally`, and `Runtime.exit` inside a `try` (Q114, Q115, Q116).
5. The exceptions that VM0 raises, one test each, with `OutOfMemoryError`, and a type whose load
   fails at each use (Q112, Q118).
6. The limit of frames and `StackOverflowError`, tested with unbounded recursion (Q118).
7. Initializer failure and `ExceptionInInitializerError`, with the state failed of VM-07 (Q119).
8. Stack traces with line numbers, and with offsets only when DEBUG is absent (VM-21, Q117).

**Exit check.** The programs in `run/exceptions/` pass, and the `expect-throws` tests of earlier
stages still pass. Tag `v0.0.8`.

### 7.10 v0.0.9: VM0 reified types and generics

**Goal.** Every instantiation is a run-time type of its own with its own `Class<T>` object, and
generic code reads its exact type arguments.

**Design.**

- Tables added: `GenericParam` and `GenericConstraint`, for the type parameters of types and
  methods with their kinds and bounds, and `MethodSpec`, with the `INSTANTIATION` signature. VM0
  runs code whose signatures use `GENERICINST`, `VAR` and `MVAR` (BC-03), which the codec reads from
  v0.0.2 (Q74). A `TypeSpec`, `MemberRef` or `MethodSpec` row serves every method that names it, so
  the reader checks its `VAR` and `MVAR` at each use. VM0 does not check kinds and bounds, which are
  compile-time errors (GEN-10), as it has no verifier (BOOT-04); reflective `instantiate` checks them
  from v0.5 (Q122).
- Code names a member of an instantiation through a `MemberRef` whose parent is a `TypeSpec` of it,
  `Box<!0>` in the code of `Box` itself and `Box<int>` elsewhere, with the signature that the member
  declares (Q120), which the writer and the reader find in the type when the module defines it
  (Q133). The row of a generic type, or of its member, names no instantiation, so the writer and the
  reader reject it in code, as a base, an interface or a bound, in an `Override` row and as the `main`
  class (Q132). An instruction names a generic method only through a `MethodSpec`; `max<1>(...)` names
  one without instantiating it, and `.methodspec` declares a `MethodSpec` row that no instruction
  names (Q121).
- `rfla` reads type parameters by name, those of the method before those of the type, and both
  before a type (Q52), and no two type parameters of one owner share a name (Q130); in the signature
  of a reference, which names the type parameters of the member's own type and method, a name of one
  in scope is an error, so the text writes `!n` and `!!n` there (Q131). `rfld` prints the names where
  they are declared, and `!n` and `!!n` where they are used (BC-25).
- One run-time type per instantiation, nullability included, created at first use (BOOT-04,
  GEN-02, GEN-08), with its own statics and initialization. `Box<String>.count` and
  `Box<String?>.count` are two fields (VM-03).
- Every run-time type owns its `Class<T>` object (BC-15), which VM0 makes at the first `ldtype` or
  `getclass` of the type, so two loads give one object. The stub declares `reflect.core.Class<T>`,
  whose `name` and `toString()` give the spelling of GEN-12, and VM0 needs it as it needs
  `reflect.core.Object`. `T?` has a class object of its own, `int` shares the one of its struct, a
  box gives the one of its value type, and `ldtype` of a generic definition waits for reflection
  (v0.5) (Q123).
- The type context (GEN-09, VM-17): instance code reads the run-time type of `this`, static code
  reads `R`, and a generic method receives a hidden method-instantiation argument. VM0 runs the
  shared bytecode for every instantiation, and links each instruction once per instantiation, so the
  links of the methods of an instantiation are its dictionary. Frames record `R` from here, with
  this first reader (BC-05, VM-20, Q105).
- `instanceof`, `castclass`, `newarr`, `ldelem`, `stelem` and field access accept type
  parameters; `(T) o` checks for null when `T` is instantiated with a non-null type (NUL-05). `box`
  of a type parameter boxes a value type and leaves a reference unchanged, and `unbox` of one unboxes
  a value type and casts a reference, as CIL's `unbox.any` does, so `(T) o` is `unbox !!0`;
  `castclass` of a type parameter that a value type instantiates is a `TypeLoadError` (Q124).
- A type test with wildcards checks each type argument (GEN-04) by TYP-02: `?` admits every
  argument, `? extends U` a subtype of `U` and `? super L` a supertype of `L`, nullability included,
  and a value type is a subtype only of itself. Member access through a wildcard type waits for v0.1
  ([sketchpad.md](sketchpad.md) A.2 item 38, Q125).
- `call.constrained` calls a member of a type parameter's bound without boxing (BC-16), for
  example `compareTo` when `T` is `int`. It takes a reference to the value, made by `ldarga` or
  `ldloca` (Q68), which no other instruction of R0 takes. It calls a reference type as `callvirt`
  does, and a value type through the type's own method, or else through a box, as `callvirt` does.
  The stub declares `Comparable<T>`, which `String` and `Int32` implement, `Int32` with a native, the
  first method of a value type that VM0 runs (Q126).
- VM0 stops for the generic code that R0 leaves out (BOOT-02), such as generic virtual methods and
  intersections.
- `test` runs a directory under `run/` that holds a `test.rfla` as one multi-module test (§6.3,
  Q127), and with the option `--cover-r0`, which the jobs `bytecode` and `all` pass, fails when an
  R0 opcode stays unrun (§8, Q128).
- An integration test closes the stage, in `run/integration/`. It has two modules: a library with a
  generic list and its iterator, and an application with a sealed hierarchy, virtual dispatch,
  string building and exceptions.

**Commits.**

1. The `GenericParam` and `GenericConstraint` tables in the writer and the reader.
2. The type parameters in scope at each use of a `TypeSpec` or `MemberRef` row.
3. Type parameters in `rfla` and `rfld` (Q52).
4. References to the members of instantiations in the writer, the reader, `rfla` and `rfld`
   (Q120, Q131 to Q133).
5. Instantiated run-time types and their statics. Check: `Box<String>.count` and
   `Box<String?>.count` are two fields.
6. `Class<T>` objects, `ldtype` and `getclass` (Q123).
7. `VAR` in instance code.
8. The `MethodSpec` table in the writer and the reader (Q121).
9. `MethodSpec`, the count of a generic method and `.methodspec` in `rfla` and `rfld` (Q121).
10. `MVAR`, `MethodSpec` and the method-instantiation argument.
11. `R` in each frame, as the type context of static code (Q105).
12. Type tests, casts and arrays over type parameters, with the null rules, and `box` and `unbox`
    of type parameters (Q124).
13. Type tests with wildcards (Q125).
14. `ldarga`, `ldloca` and `call.constrained`, with `Comparable<T>` in the stub (Q126).
15. Multi-module tests in `test` (Q127).
16. The integration test.
17. The option `--cover-r0` of `test`, which the jobs pass (Q128).

**Exit check.** The programs in `run/generics/` and the integration test pass, and the exit test
of v0.0.x (§8) passes. Tag `v0.0.9` after the check on Windows; the Linux run of §8, and with it the
squash into `main`, wait for a Linux host (Q129).

## 8. Exit test

v0.0.x is done when one commit on its branch meets all of these conditions:

1. `docker/dev.ps1 all` passes on a Windows host, and `docker/dev.sh all` passes on a Linux
   host.
2. `all` runs:
   1. the stage0 build;
   2. the unit tests, with the document test of §7.2;
   3. the `.rfla` suite: every file in `format/`, `lib/` and `run/` round-trips; every program in
      `run/` meets its expectations on VM0; every file in `invalid/` fails with its expected
      diagnostic;
   4. the Lean job.
3. The opcode report of `test` shows that the suite executes every instruction that the opcode
   table marks as R0 (§7.2).

The roadmap's exit test is the case `run/core/hello.rfla` of item 2.3.

When the exit test passes:

1. The tag of the last remaining stage marks the commit (`v0.0.9` if that stage remains).
2. `v0.0.x` is squashed into one commit on `main` (§4).
3. `v0.1.x` starts from that commit.
