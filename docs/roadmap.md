# Roadmap

Milestones from v0.0.1 to the self-maintaining v1.0.0 (proposal item 1: every version before
v1.0.0 is a draft). Conventions: [architecture.md](architecture.md) §0.

- **RM-01 [Decided, Q32]** The first binary release is v0.6, as soon as `rfl` runs `rflc`; Java
  leaves the repository with it (BOOT-07, BOOT-15).
- **RM-02 [Decided, Q33, Q34]** v1.0 contains only rules whose Featherweight Reflect layer is
  proven; v0.9 shrinks or cuts what is not (LEAN-05).
- **RM-03 [Proposed]** The milestones below; a milestone is done when its exit test passes in CI.
- **RM-04 [Decided]** A version is developed on its own branch while work on it continues, in
  small, frequent commits that can each be checked alone. [Decided, Q45, Q46, Q63] The branch is
  named `v0.N.x`; each finished stage is tagged `v0.N.P`; when the exit test passes, the branch
  is squashed into one commit on `main`, the integration branch, so `main` holds one commit per
  version.
- **RM-05 [Proposed]** Each version has a folder `docs/v0.N.x/`. Its `README.md` holds the
  version's description, engineering function and implementation plan; its `sketchpad.md` holds
  dated notes, questions and engineering issues, in the pattern of [sketchpad.md](sketchpad.md).
  v0.0.x: [v0.0.x/README.md](v0.0.x/README.md).

| Version | Content | Exit test |
|---|---|---|
| v0.0.x | these documents; the `.rflc` format and `reflect.bytecode` design; assembler and VM0 in stage0 | an `.rfla` program round-trips and runs on VM0 |
| v0.1 | stage0 compiles R0 (BOOT-02); core stdlib with Java natives; conformance runner | the R0 conformance suite passes on VM0 |
| v0.2 | transliterator (BOOT-12); `compiler/` in Reflect; `rflc` build 1 made by stage0 | build 1 passes the R0 suite |
| v0.3 | self-hosting on VM0; transliteration stops; stage0 frozen | fixpoint (build 2 equals build 3) in CI |
| v0.4 | static virtual members, virtual constructors, operators, structs and ref safety, events, indexers, tuples, extension methods, varargs, intersections, record patterns | the full conformance suite on VM0 |
| v0.5 | annotations with generated classes, run-time reflection, generators, `const` evaluation, analyzers | ex §5, §6 and §10.1 to §10.3 run as tests (TST-12) |
| v0.6 | x86-64 backend, optimizing compiler and AOT (JIT-08); `rfl` in Reflect-S with the interpreter and the mark-sweep collector; proxies and emit behind `unsafe;`; first binary release and Docker images; stage0 deleted | `rflc` on `rfl` matches `rflc` on VM0 byte for byte; v0.7 builds from the v0.6 release alone |
| v0.7 | verifier (BC-07); proxies and emit no longer need `unsafe;`; hot reload | verifier suite; FR-bytecode proven |
| v0.8 | baseline JIT (copy and patch), `@Precompile` | differential tests across tiers (TST-08) |
| v0.9 | mixed-mode application AOT (Q43); performance; remaining proofs; unproven features shrunk or cut | every stable feature has its proof (TST-06) |
| v1.0 | the self-maintaining release of proven rules | built only from v0.9's binaries |

## Proof track

| By | Layers proven |
|---|---|
| v0.4 | FR-core, FR-null |
| v0.5 | FR-static, FR-generic |
| v0.7 | FR-exc, FR-bytecode |
| v0.9 | FR-wild, FR-ref, or the smaller subsets that ship instead (Q34) |

## After v1.0

Threads with `Lockable` and the memory model (CON-02, CON-04), the optimizing JIT tier (JIT-15),
Immix and generational collection (memory.md §9), closed-world AOT (JIT-14), C library calls
with Reflect's own dynamic loader (UNS-04), iterators if they did not make v1.0 (STM-06),
`async`/`await` (CON-03), custom operators (OPR-08), `Borrow` types (Q05), layer unloading if it
did not make v1.0 (VM-15).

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
