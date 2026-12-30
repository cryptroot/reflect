# Development guide

This guide describes how to build, test and contribute to the Reflect repository. It is a
procedure guide: the rules it applies are in [architecture.md](architecture.md) §9 (BLD-05 to
BLD-13) and [roadmap.md](roadmap.md) (RM-04 to RM-07), and the test layout is in
[testing.md](testing.md).

## 1. Environment

All jobs exposed by `docker/ci.sh` run in the Docker image `reflect-build` (BLD-06). For these
jobs, a host needs only Docker, git and a shell:

| Host | Needs |
|---|---|
| Windows | Docker Desktop with Linux containers (WSL 2 backend), git, Windows PowerShell 5.1 or PowerShell 7 |
| Linux | Docker Engine, git, a POSIX shell |

A host needs no JDK and no Lean. An IDE may use a host JDK to edit `stage0/`, but only results
from the container count: the unit tests that start a JVM on `out/stage0` fail on a Windows host
JDK because of CRLF line ends.

The target is Linux x86-64. Every `docker build` and `docker run` passes `--platform linux/amd64`.

### 1.1 The wrappers

`docker/dev.ps1` (Windows) and `docker/dev.sh` (Linux) take exactly one job, build the image if
its tag is missing, run the job in a container and return the job's exit code:

```powershell
docker\dev.ps1 all
```

```sh
sh docker/dev.sh all
```

A host with the default PowerShell execution policy runs the script as follows:

```powershell
powershell -ExecutionPolicy Bypass -File docker\dev.ps1 all
```

Run `dev.sh` as `sh docker/dev.sh <job>`: git on Windows stores no executable bits, so only
`dev.sh` has the mode 100755 and `ci.sh` and `build.sh` are always started with `sh` (BLD-10). The
checkout path may contain spaces.

The jobs are `stage0`, `unit`, `bytecode`, `lean`, `all` and `shell`; the match is
case-sensitive (§1.3). The wrapper runs

```text
docker run --rm --platform linux/amd64 --network none --env HOME=/tmp
    --mount type=bind,source=<root>,target=/work --workdir /work <tag> sh docker/ci.sh <job>
```

The job `shell` adds `--interactive --tty`. `dev.sh` adds `--user <uid>:<gid>` so that files
written into the checkout belong to the host user; `dev.ps1` passes no `--user`. `HOME=/tmp`
gives the container user a writable home.

The wrapper's own failures:

| Condition | Message (standard error) | Exit code |
|---|---|---|
| no job, an unknown job, or extra arguments | a usage line (`dev.sh`: `Unknown job: <job>` for an unknown job) | 2 |
| `docker` not found (`dev.ps1`; `dev.sh` has no such check and fails at the engine check) | `Docker is unavailable. Install and start Docker, then try again.` | 1 |
| Docker engine not running | `Docker engine is unavailable. Start Docker and try again.` | 1 |
| `REFLECT_EXTRA_CA` is not a file (checked only when the image is built) | `REFLECT_EXTRA_CA is not a file: <path>` | 2 |
| image build fails | the output of `docker build` | the exit code of `docker build` |

*Note:* `dev.ps1` builds its `docker` arguments as arrays without embedded double quotes, because
Windows PowerShell 5.1 drops them in native arguments.

### 1.2 The image

`docker/build/Dockerfile` is the build context of `reflect-build` (BLD-07). It starts from
`debian:trixie-slim` and installs `ca-certificates`, `curl`, `git`, `openjdk-21-jdk-headless` and
`zstd` without recommended packages. It downloads the Lean release `lean-4.35.0-linux.tar.zst`
from the `leanprover/lean4` releases, verifies its SHA-256 digest (the `digest` field of the
release; the Dockerfile names the source) with `sha256sum --check --strict`, and unpacks it to
`/opt/lean` without elan. The image requires amd64, runs `lean --version` as a check, defines the
environment variable `REFLECT_LEAN_VERSION`, adds `/opt/lean/bin` to `PATH`, sets `HOME=/tmp` and creates the user
`reflect` (uid 1000) with the working directory `/work`.

The image tag is `reflect-build:` followed by the first 12 hexadecimal digits of the SHA-256 of
`docker/build/Dockerfile`. After a change to the Dockerfile the wrapper builds a new image on its
next run; the wrapper does not remove the old image.

Jobs run with `--network none`; only the image build uses the network.

*Proxy hosts.* Behind a TLS-intercepting proxy the Lean download fails certificate checks. Export
the proxy's certificate as a PEM file (it may be a self-issued chain rather than a public root;
on Windows it is in `Cert:\LocalMachine\Root`) and name it before the first run (BLD-08):

```powershell
$env:REFLECT_EXTRA_CA = 'C:\certs\proxy.pem'
docker\dev.ps1 stage0
```

```sh
REFLECT_EXTRA_CA=/path/to/proxy.pem sh docker/dev.sh stage0
```

The wrapper passes the file as the BuildKit secret `reflect_extra_ca`. The Dockerfile appends it
to a temporary copy of the CA bundle that only the Lean download uses and deletes the copy in the
same step, so the certificate is in no image layer and in no file of the repository.

### 1.3 The jobs

`docker/ci.sh` runs in `/work` with `set -eu` and takes exactly one job (BLD-09). With a wrong
number of arguments it prints a usage line and exits 2; an unknown job prints `Unknown job: <job>`
and exits 2.

| Job | Runs |
|---|---|
| `stage0` | `sh stage0/build.sh` |
| `unit` | the `stage0` job, then the unit tests |
| `bytecode` | the `stage0` job, then `java -jar out/stage0/stage0.jar test --cover-r0 tests/bytecode` |
| `lean` | `lake build` in `formal/`, after the toolchain check |
| `all` | the `stage0` job, `unit`, `test --cover-r0`, then `lean`; stops at the first failure |
| `shell` | `exec sh`, an interactive shell in the container |

`stage0/build.sh` removes `out/stage0/classes` and `out/stage0/test-classes`, compiles with
`javac --release 21` (the source lists are sorted with `LC_ALL=C sort`) and writes `out/stage0/stage0.jar`. The jar holds only the classes of `stage0/src`;
its main class is `reflect.stage0.tools.Main`. The test classes go to `out/stage0/test-classes`.

The job `unit` runs

```sh
java -cp out/stage0/classes:out/stage0/test-classes \
    reflect.stage0.test.TestRunner out/stage0/test-classes
```

The unit tests use the small harness in `stage0/test/reflect/stage0/test` (an annotation, a runner
and assertions), not JUnit: nothing needs downloading and the harness leaves with stage0
(BOOT-10). `DocumentTest` is one of them; it keeps the tables of bytecode.md and the constants in
`reflect.stage0.bytecode` in step. The messages of the tests are ASCII only, because the container
prints `§` as `?`.

The job `lean` compares `formal/lean-toolchain` with `leanprover/lean4:v$REFLECT_LEAN_VERSION`; on a
mismatch it prints a message and exits 1 before building. The cache `formal/.lake/` is ignored by
git (`formal/.gitignore`).

### 1.4 Lean and the Dev Container

The Lean proofs build with `docker\dev.ps1 lean` or `sh docker/dev.sh lean` (LEAN-04). For editing
`formal/` in VS Code, `.devcontainer/devcontainer.json` builds the same image from
`../docker/build/Dockerfile` with `--platform=linux/amd64`, mounts the workspace at `/work`, runs
as the user `reflect` with `--network=none`, and installs the extension `leanprover.lean4` with
`lean4.envPathExtensions` set to `["/opt/lean/bin"]`. Use **Dev Containers: Reopen in Container**.
If VS Code cannot download the extension inside the container, install it from the host.

On a proxy host (§1.2), add `--secret` and `id=reflect_extra_ca,src=<local PEM>` to the Dev
Container's `build.options` in a local, uncommitted change.

### 1.5 The editor extension

`editors/vscode/` holds the VS Code extension that highlights Reflect source files and Reflect
fences in Markdown source and previews. Its tests run on the host, with Node.js:

```sh
cd editors/vscode
npm test
```

`npm test` runs `node --test test/*.test.cjs`. The tests tokenize every Reflect code fence in the
Markdown files under `docs/` with the grammar of grammar.md, so a Reflect fence that the grammar
does not accept fails them.

## 2. Process

### 2.1 Branches

A version is developed on the branch `v0.N.x`, started from the commit on `main` that squashes
the previous version (RM-04). `main`, the integration branch, is created from `research`; it holds
one commit per version. After the squash nothing more
is committed to the branch; the branch and its stage tags keep the history.

A short-lived stage branch exists only while two stages run in parallel (RM-06).

During development, a version branch keeps a plan in `docs/v0.N.x/README.md` and dated engineering
records in `docs/v0.N.x/sketchpad.md` (RM-05). Dates use ISO 8601. Question identifiers form one
sequence across version branches, so one identifier never names two questions. Before the squash,
state every accepted rule, process decision and test obligation in its owning reference document,
then remove `docs/v0.N.x/`. Keep undecided work in a proposal.

### 2.2 Commits

- Make small, frequent commits that can each be reviewed and checked alone. One commit holds one
  change.
- Change the code, its test and the section of the document that states the rule in the same
  commit.
- Every commit passes the job `all` (BLD-11).
- The subject is in the imperative mood, at most 72 characters, and starts with the stage,
  `v0.N.P:`. A change to the plan of a version starts with `v0.N.x:`.
- The body names the rule IDs that the commit implements and the test that checks them.

```text
v0.0.2: Write the section directory

BC-02. Checked by WriterTest.sectionDirectory.
```

- *Recommended:* when a commit adds tests, check by mutation that they can fail (below).

*Mutation check.* To show that a new test can fail, apply one change at a time to the code under
test, on a fresh copy of the repository outside the working tree, and mark each change as a
mutation in the copy. Run the unit tests and the suite on the copy. A test that no mutation
fails checks nothing. The commit message lists the mutations that made the tests of the commit
fail.

### 2.3 Stages and tags

A stage is a group of commits with one exit check (RM-06). When the check passes, tag the last
commit of the stage with an annotated tag `v0.N.P`:

```sh
git tag -a v0.0.3 -m "v0.0.3: Section tables"
```

A tag marks a stage, not a release. A stage that merges with another or drops gets no tag, and its
number is not used again.

### 2.4 The exit test of a version

A version is finished when its exit test passes (RM-03, RM-07):

1. `all` passes on one commit of the branch on a Windows host and on a Linux host. `all` includes
   the unit tests with `DocumentTest`, the `.rfla` suite and the Lean job.
2. The suite passes in full (§3.4): every file in `format/`, `lib/` and `run/` round-trips, every
   `run/` program meets its expectations on VM0, and every `invalid/` file fails with its
   expected diagnostic.
3. The R0 opcode report of `--cover-r0` lists no opcode: every instruction marked R0 in
   bytecode.md §5.1 is executed by a program of `run/`.

*Recommended:* run the exit check in a fresh clone of the stage's last commit, in a path that
contains spaces.

The stage tag follows the same check. It may follow the check on a Windows host alone while no
Linux host with Docker is available; the Linux run then stays due and the squash waits for it
(RM-07).

*Note:* The check on both hosts is the rule; the exception for tags exists because a Linux host is
not always at hand while stages are tagged. No hosted CI service is configured in the repository;
BLD-12 states the rule for the time when one is.

Then squash the branch into one commit on `main` and start the next version branch from that
commit (RM-04).

### 2.5 Planned: the `docs` job

A job `docs` is planned (BLD-13): it checks that relative links in `docs/` resolve and that each
cited rule ID has exactly one definition. It is not in `docker/ci.sh`.

## 3. The stage0 tools

stage0 is the Java 21 bootstrap (BOOT-01). Its jar offers four commands. Run them in the container
(job `shell`):

```sh
java -jar out/stage0/stage0.jar <command> [arguments]
```

With no arguments, `--help` or `-h`, the jar prints the usage to standard output and exits 0.
Any other unknown command or arguments print `Unknown command or arguments: ...` and the usage to
standard error and exit 2.

*Output encoding.* The container has no `LANG` or `LC_ALL`, so the standard output charset is
ASCII (`stdout.encoding` is `ANSI_X3.4-1968`) while `file.encoding` is UTF-8. `rfld` and VM0
therefore write the UTF-8 bytes of their text themselves; otherwise a non-ASCII character would
print as `?`. VM0 writes the console of the program (file descriptor 1 or 2; another descriptor
throws `reflect.io.IOException`) and its own messages as UTF-8, and writes U+FFFD for an unpaired
surrogate (VM-38).

### 3.1 `rfla`

```text
stage0 rfla <in.rfla> -o <out.rflc>
```

Assembles a text module (bytecode.md §8) into an `.rflc` module.

| Outcome | Exit code | Standard error |
|---|---|---|
| module written | 0 | empty |
| a diagnostic | 1 | `<path>:<line>:<col>: RFAnnnn: <message>`; no module is written |
| wrong arguments, or a file that cannot be read or written | 2 | the usage line, or `rfla: cannot read <file>: ...` / `rfla: cannot write <file>: ...` |

### 3.2 `rfld`

```text
stage0 rfld <in.rflc>
```

Prints the canonical text of a module (BC-25) to standard output as UTF-8.

| Outcome | Exit code | Standard error |
|---|---|---|
| text written | 0 | empty |
| the file is rejected | 1 | `<path>: offset 0x<HEX>: <message>`, the offset in uppercase hexadecimal |
| wrong arguments, an unreadable file, or a text that cannot be written | 2 | the usage line, `rfld: cannot read <file>: ...`, or `rfld: cannot write the text` |

### 3.3 `vm0`

```text
stage0 vm0 run [--module-path <dirs>] [--main <class>] <app.rflc> [args]
```

Runs the module `app.rflc` on VM0 (VM-20). The options come before the module file; each occurs at
most once and takes a value. The words after the file go to `main` as a `reflect.core.String[]`.
`--module-path` is a list of directories separated by `File.pathSeparator` (`:` in the container);
empty entries are skipped and a directory named twice counts once. `--main` names the class whose
`main` method starts the program.

| Outcome | Exit code |
|---|---|
| the program ends | the result of `int main`, the argument of `Runtime.exit`, or 0 |
| an uncaught exception, or a fault | 1 |
| VM0 cannot start or run the module | 2 |
| wrong arguments | 2, with `Usage: stage0 vm0 run [--module-path <dirs>] [--main <class>] <app.rflc> [args]` |

The exit codes are VM-28.
The report of an uncaught exception is the type and message as `Throwable.toString` gives them
(the qualified type name, then `": "` and the message if there is one), followed by the frames and
the `Caused by:` causes. A cause that the report already contains prints
`Caused by: [CIRCULAR REFERENCE: ...]`.

A fault is the JVM's `StackOverflowError`; VM0 reports it as
`reflect.core.StackOverflowError: the calls fill the 256 MiB stack of VM0` and exits 1. A call
that would make more than 200,000 frames throws the Reflect `StackOverflowError` at the call
(VM-20, BOOT-04).

Exit code 2 covers (VM-29) an unreadable file (`vm0: cannot read <file>: ...`), an unresolved module graph,
a missing `main` class or method, code that VM0 cannot run (an instruction outside R0, or code
that a verifier would reject, such as a receiver of another class on the stack), a class that VM0
needs and `reflect.core` or `reflect.io` lacks, and an internal failure
(`vm0: VM0 failed: ...`). The reason follows `vm0: ` on standard error. A native method outside
the trusted modules is a `TypeLoadError` (VM-08).

### 3.4 `test`

```text
stage0 test [--cover-r0] <directory>
```

Runs the `.rfla` suite in `<directory>` (TST-01, TST-13). `--cover-r0`, if present, comes first;
exactly one directory follows, and its name does not start with `--`. Otherwise the command prints
`Usage: stage0 test [--cover-r0] <directory>` and exits 2.

On standard output it prints one line per file, `PASS <path>` or `FAIL <path>: <reason>`, and the
total `<n> files, <f> failures`. A multi-module test directory gives each file its own line. When
`run/` holds a program, it then prints the R0 opcode report in opcode order, counting from the R0
marks of bytecode.md §5.1:

```text
159 R0 opcodes, 2 that no program runs: ldnull ldtype
159 R0 opcodes, 0 that no program runs
```

| Outcome | Exit code |
|---|---|
| every file passes and, with `--cover-r0`, the report lists no opcode | 0 |
| a file fails, or with `--cover-r0` the report lists an opcode | 1 |
| wrong arguments, `test: cannot read <dir>: ...`, or `test: no .rfla files in <dir>` | 2 |

Without `--cover-r0` the report fails nothing.
