# Roadmap

Milestones from v0.0.1 to the self-maintaining v1.0.0 (design goal 1 in
[architecture.md](architecture.md) §2: every version before v1.0.0, from v0.0.1 to v0.9.9, is a
draft). Conventions: [architecture.md](architecture.md) §0.

- **RM-01** The first binary release is v0.6, as soon as `rfl` runs `rflc`; Java
  leaves the repository with it (BOOT-07, BOOT-15).
- **RM-02** v1.0 contains only rules whose Featherweight Reflect layer is
  proven; v0.9 shrinks or cuts what is not (LEAN-05).
- **RM-03 [Proposed]** The milestones below; a milestone is done when its exit test passes in CI.
- **RM-04** A version is developed on its own branch, named `v0.N.x`, while work on it continues,
  in small, frequent commits that can each be reviewed and checked alone. The branch starts from
  `main`, the integration branch: `v0.N.x` starts from the commit on `main` that squashes the
  previous version. When the exit test passes (RM-07), the branch is squashed into one commit on
  `main`, and nothing more is committed to the branch. `main` holds one commit per version; the
  branch and its stage tags keep the history of the stages.
  *Rationale:* One squashed commit per version keeps `main` lean; a merge commit per version was
  rejected.
- **RM-05** A version branch keeps working material in `docs/v0.N.x/` during development.
  `README.md` holds the current version description, engineering purpose and implementation plan.
  `sketchpad.md` holds dated engineering records in ISO 8601 format, including decision history,
  open questions and engineering issues. Question identifiers form one sequence across versions,
  so one identifier never names two questions. Before the branch is squashed into `main`, every
  accepted rule, process decision and test obligation is stated in its owning reference document.
  Remove the version folder before the squash. Keep undecided work in a proposal.
- **RM-06** A stage is a group of commits with one exit check. The numbers of the stages give
  their order. When the check passes, an annotated tag `v0.N.P` marks the last commit of the
  stage. A stage tag marks a stage, not a release (RM-01). A stage can merge with another, split
  or drop; a stage that merges with another or drops gets no tag, and its number is not used
  again. A short-lived stage branch exists only while two stages run in parallel.
- **RM-07** The exit test of a version needs the job `all` (BLD-09) to pass on one commit of its
  branch on a Windows host (`docker/dev.ps1 all`) and on a Linux host (`docker/dev.sh all`), and
  the squash of RM-04 waits for both. A stage tag (RM-06) follows the same check, except that it
  may follow the check on a Windows host alone while no Linux host with Docker is available; the
  Linux run then stays due, and the squash waits for it.
- **RM-08** The version v0.0.x builds the module format and VM0 and tests them with hand-written
  modules that execute every instruction marked R0 in bytecode.md §5.1, before any compiler
  exists. The compiler of v0.1 is then tested against a working VM, and a VM fault cannot hide
  behind a compiler fault.

| Version | Content | Exit test |
|---|---|---|
| v0.0.x | these documents; the `.rflc` format and `reflect.bytecode` design; assembler and VM0 in stage0 | an `.rfla` program round-trips and runs on VM0 |
| v0.1 | stage0 compiles R0 (BOOT-02); core stdlib with Java natives; conformance runner | the R0 conformance suite passes on VM0 |
| v0.2 | transliterator (BOOT-12); `compiler/` in Reflect; `rflc` build 1 made by stage0 | build 1 passes the R0 suite |
| v0.3 | self-hosting on VM0; transliteration stops; stage0 frozen | fixpoint (build 2 equals build 3) in CI |
| v0.4 | static virtual members, virtual constructors, operators, structs and ref safety, events, indexers, tuples, extension methods, varargs, intersections, record patterns | the full conformance suite on VM0 |
| v0.5 | annotations with generated classes, run-time reflection, generators, `const` evaluation, analyzers | ex §5, §6 and §10.1 to §10.3 run as tests (TST-12) |
| v0.6 | x86-64 backend, optimizing compiler and AOT (JIT-08); `rfl` in Reflect-S with the interpreter and the mark-sweep collector; proxies and emit behind `unsafe;`; first binary release and Docker images; stage0 deleted | `rflc` on `rfl` matches `rflc` on VM0 byte for byte; v0.7 builds from the v0.6 release alone |
| v0.7 | verifier (BC-07); proxies and emit need no `unsafe;`; hot reload | verifier suite; FR-bytecode proven |
| v0.8 | baseline JIT (copy and patch), `@Precompile` | differential tests across tiers (TST-08) |
| v0.9 | mixed-mode application AOT (JIT-04); performance; remaining proofs; unproven features shrunk or cut | every stable feature has its proof (TST-06) |
| v1.0 | the self-maintaining release of proven rules | built only from v0.9's binaries |

## Proof track

| By | Layers proven |
|---|---|
| v0.4 | FR-core, FR-null |
| v0.5 | FR-static, FR-generic |
| v0.7 | FR-exc, FR-bytecode |
| v0.9 | FR-wild, FR-ref, or the smaller subsets that ship instead |

## After v1.0

Threads with `Lockable` and the memory model (CON-02, CON-04), the optimizing JIT tier (JIT-15),
Immix and generational collection (memory.md §9), closed-world AOT (JIT-14), C library calls
with Reflect's own dynamic loader (UNS-04), iterators if they did not make v1.0 (STM-06),
`async`/`await` (CON-03), custom operators (OPR-08), the evaluation of `Borrow` types (GC-01),
layer unloading if it did not make v1.0 (VM-15).

## Unscheduled proposals

[The proposals meta-analysis](proposals/meta-analysis.md) evaluates the proposals below, orders
their implementation and lists the decisions they need before v1.0 (MA-01 to MA-10). It assigns
no milestones.

[Intent Contracts and Transactions](proposals/intent-contracts-and-transactions.md) proposes method
preconditions, postconditions and entry-state captures with run-time fallback, plus dynamically
scoped managed-memory undo logs. Neither feature has an assigned milestone; both need their
open semantics, conformance tests and proof layers before becoming stable. They do not expand
R0 or change the self-hosting milestones above.

[First-class Entity-Component Systems](proposals/entity-component-systems.md) proposes `component` structs,
`system` classes, world-owned component tables and checked update kernels that can use the
optimizing AOT backend. It is also unscheduled and does not expand R0 or change these milestones.
Its initial sequential design preserves CON-01; SIMD and parallel scheduling require separate
backend and concurrency work. Stabilization needs ECS-specific semantics, tests and proofs.

[Threads, Atomics and Lock-free Semantics](proposals/threading.md) expands the post-v1.0 concurrency
direction and headroom entries without scheduling implementation. It proposes OS threads,
opt-in monitors, publication rules and sequentially consistent atomic cells first; weaker
orders, certified lock-free implementations and static race checking have separate gates.
It does not add threads or async to R0, v1.0 or the current proof track.

[GPU Access, Reflect-G and a GPU-resident Interpreter](proposals/gpu.md) proposes independent access and
execution tracks: capability-based device/resource/command APIs, including a path to rendering,
and a checked Reflect-G subset used to implement a bytecode interpreter running on the GPU.
Backend/driver policy, device lowering, memory ownership and profile-specific validation/proofs
are explicit gates. This is also unscheduled and does not expand R0, v1.0 or bootstrap requirements.

[Platform-agnostic Rendering, GUI and Terminal UI](proposals/rendering.md) proposes a shared abstract RHI
with raster and cell profiles, platform-owned window/terminal integration, and independent GUI
and curses-style UI frontends. Native-terminal rendering needs no GPU; a terminal UI can also
render through the raster profile in a graphical window. It reuses the GPU access ownership
contracts rather than introducing another driver stack. Native dependency/runtime policy, text
services and provider conformance are explicit gates; it is unscheduled and changes no baseline
or bootstrap requirements.

[128-bit Arithmetic and SIMD](proposals/wide-arithmetic-and-simd.md) proposes `Int128`, `UInt128`
and `Float128` as VM-known primitive structs, and explicit fixed-width `Vector128<T>` and
`Mask128<T>` operations. Each feature has a complete interpreter path, and hardware acceleration
changes performance, never results. It needs a versioned format and verifier extension and an
explicit extension of JIT-09; binary128 is a separate, later step. It is unscheduled and is not an
addition to R0 or a requirement for the self-hosting fixpoint.

[Reified Structural Shapes](proposals/shapes.md) proposes a VM-known `shape` kind that accepts
matching classes or boxed structs without nominal interface implementation. Views expose only
their structural requirements; concrete recovery requires an explicit checked helper. It preserves
existing box-mutability rules, leaves intersection composition speculative and needs shape-specific
metadata, verifier rules and proofs. It is unscheduled and changes no baseline or bootstrap
requirements.

[Debugging and Performance Profiling](proposals/debugging-and-profiling.md) proposes shared
source/native identities, capability-based DAP debugging and an independent release profiler
for interpreter, JIT and AOT execution. It covers GC/allocation and struct-copy costs, frame
latency, optimizer feedback/AOT PGO, honest AOT-only comparisons and VS Code integration.
Its prerequisite-ordered implementation slices assign no milestones and do not expand R0
or the bootstrap requirements.
