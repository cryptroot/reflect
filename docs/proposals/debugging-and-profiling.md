# Proposal: Debugging and Performance Profiling

Make observability a language, compiler and runtime contract, with **release-build performance
profiling first** and a debugger built on the same identities and source maps. A developer
should be able to explain a slow frame, distinguish allocation from collection and value-copy
costs, identify a JIT optimization opportunity, and measure an AOT executable without quietly
changing how it executes.

This is an implementation proposal, not an implemented feature or an assigned milestone.
All rules below are **[Proposed]** unless marked **[Open]**. Conventions:
[architecture.md](../architecture.md) section 0. It does not expand R0, change the bootstrap
fixpoint or amend the baseline module format, execution tiers, GC or struct semantics.

## 1. Goals, baseline and boundaries

- **PRF-01 [Proposed]** Ship a useful sampling profiler without requiring a debugger, a language
  server, the optimizing JIT, GPU support or a new IDE. Support interpreter, baseline JIT,
  optimizing JIT and AOT as each becomes available. Every report states which execution modes
  actually ran, which measurements are exact or estimated, and what was not collected.

| Existing foundation | Consequence for this proposal |
|---|---|
| [DEBUG](../bytecode.md#61-debug-layout) already records module contentHash, source paths/hashes, bytecode line entries and local names | Reuse it; it does not yet describe lexical scopes, native PCs, inlining or optimized local locations |
| BC-04 reserves bytecode `FF` for a debugger; serialized modules must not contain it | A breakpoint is a runtime overlay, never a new executable module encoding |
| VM-11 proposes DAP over interpreter stepping and breakpoints | Formalize that path, then add compiled-code capabilities rather than claiming they already exist |
| [The backend](../jit-aot.md) is shared by JIT and AOT; JIT-12/JIT-13 provide frame metadata and frame-pointer chains | Produce one native mapping/unwind model for both; GC safepoint maps alone cannot unwind an arbitrary sampled PC |
| JIT-04 application AOT is mixed-mode; closed-world AOT is later | An AOT-produced executable is not proof of AOT-only execution |
| [The first collector](../memory.md) is stop-the-world mark-sweep with lazy sweeping | Measure pauses, allocation-path sweep work and finalizers separately; do not invent generations |
| DAT-01/DAT-02 define value copying and reject mutating calls on readonly locations | Measure real copies and boxing; do not import a C#-style defensive-copy cost that Reflect forbids |
| VM0 has opcode execution counts; the [VS Code extension](../../editors/vscode/README.md) provides highlighting and Markdown previews | Neither is currently a native profiler or a debugger |

Primary questions:

- Where did CPU time go, including VM, compilation, GC, native boundaries and inlined methods?
- Why did a frame miss its budget: application work, collection, copying, compilation or waiting?
- Which sites allocate, which values become boxes, and which objects survive or retain others?
- Does replacing class objects with inline structs improve the complete workload, or merely
  exchange allocation for copying, larger stacks, reference scanning or memory traffic?
- Which methods, loops and dispatch sites merit optimization, and did a change actually help?

Initial non-goals: reverse debugging, deterministic replay, arbitrary debugger function
evaluation, mandatory per-method tracing, production heap dumps by default, automatic
parallelism, and GPU execution timing without an actual timestamp-capable provider.

## 2. Shared architecture, separate control and data planes

- **PRF-02 [Proposed]** Implement a small diagnostics service in the runtime and separate
  Reflect-written tools. The runtime keeps its ARC-11 dependency boundary; JSON, DAP, report
  generation and viewer code do not become VM dependencies.

| Component | Responsibility |
|---|---|
| Compiler and shared backend | Source/bytecode/native maps, inline trees, variable locations, unwind information, optimization remarks, optional counters |
| Runtime diagnostics service | Authorized control requests, stop/resume coordination, code lifecycle, bounded event buffers and interpreter-frame publication |
| Allocator and collector providers | Allocation totals/samples, collection phases, memory counters and opt-in heap snapshots |
| `rflprof` | Launch/attach recording, OS sampling, artifact writing, reports, comparisons, exports and PGO preparation |
| `rfldbg` | Standalone DAP adapter translating debugger requests into runtime control operations |
| VS Code extension | Launch configuration, standard debug UI and profile views; no independent execution or symbolization rules |

The **control plane** negotiates capabilities and changes capture/debug state. The **data
plane** transports binary records or writes an artifact; it must not stream high-rate samples
through DAP JSON or wait for a webview to consume them. Both use the same code identities.
An offline profile remains useful with no IDE, source checkout or running process.

The first native recording backend uses Linux `perf_event_open` through Reflect-S syscall
wrappers or an optional external `perf` recording workflow. Neither introduces a maintained
C/C++ agent or a runtime dependency on libc. Record permission/PMU failures explicitly.
An optional external tool is not necessary to run a Reflect executable.

Runtime recording uses preallocated non-managed storage and bounded work at existing safe
opportunities. It does not require user-visible Reflect threads before the
[threading proposal](threading.md) lands. Later, each mutator gets its own buffer and counters.

## 3. Build and capture modes

- **PRF-03 [Proposed]** Separate symbol detail, optimization policy and instrumentation. A
  request for symbols must not turn a release executable into a debug executable.

| Build/capture | Intended use | Contract |
|---|---|---|
| Optimized, no source symbols | Deployment; coarse profiling | Method/code identities and unwind support remain; missing source is explicit |
| Optimized with `--debug-info lines` or `full` | Default profiling; best-effort optimized debugging | Same optimized executable code as the corresponding symbol-free build |
| `--debuggable` | Predictable stepping and local inspection | Interpreter initially; separately supported debug code generation for native builds; optimization differences are recorded |
| `cpu` recording | Low-overhead hotspot discovery | Asynchronous CPU samples, code lifecycle and basic memory/GC counters |
| `runtime` recording | Allocation/GC/frame investigation | CPU samples plus sampled allocations, GC phases and retained user markers |
| `detail` recording | Focused copy/boxing/call investigations | Explicitly instrumented code or expensive providers; no low-overhead claim |
| `optimizer` recording | JIT feedback or AOT profile training | Optimizer-specific counters, not a substitute for an unbiased CPU profile |

These flag and mode spellings are proposed, not current commands. The artifact records their
effective settings, including marker policy. `--debug-info full` permits more precise locations;
it does not promise that an optimized-away local exists. Baseline unwind/frame-pointer policy
is unchanged by adding symbols; separately requested instrumentation may change code.

Propose `--profile-markers keep|strip`, default `keep`. Retained markers have a disabled
fast path; stripping removes marker emission and its region bookkeeping. Neither option removes
ordinary argument evaluation with application-visible effects. Stripped builds cannot later
recover those regions. Sampling and GC observation do not require user markers.

## 4. Language and library surface

- **PRF-04 [Proposed]** Use existing annotations, methods and structs, not new `debug` or
  `profile` keywords. Put the small VM/compiler-known surface in namespace
  `reflect.diagnostics` inside module `reflect.core`, following the existing `reflect.meta`
  namespace precedent. Tool libraries and viewers remain outside the core.

| Surface | Meaning |
|---|---|
| `Debug.isAttached` | Whether an authorized debugger is currently attached |
| `Debug.breakpoint()` | Request a source-level stop at this call; when unattached, deliberately return without launching an IDE or terminating |
| `@Profiled("render.frame")` | CLASS-retained method/constructor annotation requesting a named entry-to-exit region |
| `Profile.begin("render.build")` | Begin a synchronous region and return a reference-free `ProfileToken` value |
| `Profile.begin("render.frame", frameId)` | The same, with an application-supplied `long` correlation ID |
| `Profile.end(token)` | End that region on its originating thread |
| `Profile.mark("render.submitted", frameId)` | Instant event with a `long` correlation ID |
| `Profile.counter("render.draws", drawCount)` | Numeric counter; initial overload takes `long` and declares `count` units in its provider schema |

Region/counter names must be nonempty constant strings; the compiler diagnoses other arguments.
The compiler interns names into provider IDs, so the hot path does not format strings, allocate
a scope object, box a payload or inspect an `Object`. Correlation IDs and values follow ordinary
argument evaluation. Payload-bearing overloads must remain explicitly typed, not `Object` varargs.

Illustrative method fragment using the proposed APIs and ordinary `try`/`finally`:

```reflect
@Profiled("render.frame")
public void renderFrame() {
    ProfileToken build = Profile.begin("render.build");
    try {
        buildCommands();
        Profile.counter("render.draws", drawCount);
    } finally {
        Profile.end(build);
    }
    submitCommands();
}
```

- **PRF-05 [Proposed]** `ProfileToken` is an opaque ordinary value, not a linear type or a
  hidden object owner. Copying it does not start another region. Active regions must close in
  LIFO order on the same thread; duplicate, stale-in-session or cross-thread ends report a
  structured diagnostics error and invalidate the affected region, never fabricate a duration.
  Report errors to the recorder and stderr; `end` must not replace an application exception
  during unwinding.

An all-zero token is a defined inactive token and `end` on it is a no-op. A region whose begin
was disabled stays inactive if capture starts before its end. Capture stop/disconnect closes
the capture interval, not the application scope: outstanding regions become explicitly
incomplete, and later ends from that ended session are harmless. Buffer exhaustion produces
loss accounting, not an application allocation or an application exception.

The compiler lowers `@Profiled` with matching normal/exceptional exits. It is not `@NoInline`;
inline copies retain their logical region IDs. Retained region boundaries constrain scheduling
of attributed work, so even lightweight markers can perturb performance. `strip` removes that
constraint. User-managed regions use `finally`; neither form promises an end event after a
fatal process failure. Reject these probes in `const` and `@Uninterruptible` code.

Do not introduce a `@NoAllocation` guarantee based on a profile. Zero observed allocation is
workload evidence, not a proof about all inputs or future optimizer decisions.

## 5. Identities, source maps and format compatibility

- **PRF-06 [Proposed]** Never identify code by display name or current address alone.

| Identity | Required contents |
|---|---|
| Module | contentHash; display name/version are descriptive, not sufficient identity |
| Logical method | Module identity, Method token, body generation and exact generic instantiation; include layer instance identity within a process |
| Native code instance | Process instance, monotonically assigned code ID, logical method, tier, native generation, address range and validity interval |
| Native build | Deterministic identity of the linked native image, compiler/backend revision, target/ABI/CPU features and effective code-generation options |
| Source mapping artifact | Digest of the mapping artifact and source-file SHA-256 values, separately from module identity |

BC-22 deliberately allows line-only edits to share contentHash. Therefore contentHash alone
cannot choose between source-map variants. Store the exact DEBUG/mapping digest used for a
capture, and verify source-file hashes before presenting source attribution or binding a
source breakpoint. An image build ID and a module contentHash serve different purposes.

Shared generic machine code still reports the logical instantiation from its dictionary when
recoverable. If sampling cannot recover it safely, report the shared definition with unknown
type arguments; do not guess. Display code size once for shared code, not once per instantiation.

- **DBG-01 [Proposed]** Keep format 0.1 DEBUG byte-for-byte unchanged. Introduce a separately
  versioned optional ancillary extension, provisionally `DEBUG_EXT`, for:

  - executable sequence points, source spans/columns, hidden/generated ranges and lexical scopes;
  - parameter/local identities and lifetimes, including reused slots and shadowed names;
  - generated-source origin chains and mappings to user-visible code.

The extension binds both contentHash and the exact base DEBUG digest. It supplies no semantic
information needed to execute or verify a program; stripping it cannot change critical bytes.
Assign its section ID and canonical encoding before implementing it. Existing readers skip and
preserve it under BC-20; do not append unversioned fields to DEBUG or misclassify stale data as
matching. Existing format-minor acceptance rules continue to apply.

- **DBG-02 [Proposed]** The backend emits native PC ranges mapped to bytecode offsets, complete
  inline call chains, unwind rules valid throughout prologues/epilogues, and variable locations
  over PC ranges. Locations can be registers, stack slots, constants, pieces of a struct or
  explicitly unavailable. GC maps remain precise root maps at safepoints, not general debugger
  location expressions or asynchronous unwind tables.

For AOT, emit ELF symbols, a deterministic build ID and DWARF line/inline/location information;
support keeping source symbols in a separate matching artifact. The ELF writer emits this itself.
For JIT, publish equivalent runtime maps before making the code executable; when jitdump
recording is requested, publish the corresponding code/debug/unwind records in the required
order as well. A basic perf map is a useful coarse fallback, not equivalent to timestamped
jitdump metadata.

Record load, move, retirement, unloading and replacement in Reflect's own lifecycle stream.
Preserve metadata for pending samples before reclaiming/reusing code memory. jitdump
`JIT_CODE_CLOSE` means the runtime ended, not that an individual method unloaded; do not export
invented per-method close records. Capture limitations of a particular external tool remain visible.

## 6. Debugger behavior

- **DBG-03 [Proposed]** Expose negotiated capability levels rather than one misleading
  "debugging supported" bit.

| Capability | Initial interpreter support | Compiled-code support |
|---|---|---|
| Launch, authorized attach, pause, continue, stop-on-entry | Required | Required once the native runtime diagnostics service exists |
| Source breakpoints, next/step-in/step-out, stack/scopes/locals | Required with available DEBUG precision | Sequence-point stops and available locations; optimized frames may be partial |
| Function and exception breakpoints | Follow basic stepping | Version-aware compiled locations and runtime throw notifications |
| Conditional/hit-count breakpoints and logpoints | After a bounded, side-effect-free expression evaluator | Only for readable values; never implicit function evaluation |
| Data watchpoints, arbitrary evaluation, variable assignment | Not initially supported | Separate capabilities and implementation gates |
| Reverse execution or replay | Not proposed initially | Not implied by a trace file |

An unsupported request returns a DAP error or an unverified breakpoint with a reason; it never
appears to succeed. Without symbols, method/offset and disassembly views remain possible.
Do not report line-accurate or scope-accurate stepping from line-only metadata.

- **DBG-04 [Proposed]** A source breakpoint binds to executable sequence points in the matching
  source artifact. With current DEBUG, offer explicitly line-granular stops at mapped instruction
  boundaries. Return the actual resolved location if the requested line is not executable, or
  leave the breakpoint unverified; do not silently move it to an unrelated method.

One logical breakpoint may cover multiple ranges, inline copies or generic instantiations.
Keep pending breakpoints for not-yet-loaded methods and rebind them when compilation or reload
creates new versions. Frames running an old body keep its mapping until they finish. Stepping
has explicit logical-frame and instruction granularities; optimized statement order can differ
from source order.

- **DBG-05 [Proposed]** Preserve the original operation when installing a breakpoint overlay
  in decoded/interpreter/register code. Bytecode `FF` is a runtime trap marker, not a raw x86
  instruction or a byte to write into a serialized module. Compiled breakpoints use backend
  trap sites or a debug code version. Native patching stops affected execution and respects
  JIT-06's W^X rule. Resume/step executes the saved operation exactly once, with its operands
  and exception behavior unchanged.

Attaching does not silently reinterpret an AOT program or require tier-2 deoptimization before
that facility exists. Interpreter-focused debugging can route future selected calls through
the interpreter when the user requests it; already-active compiled frames remain partial
unless a supported reconstruction path exists. Record that execution-policy change.

- **DBG-06 [Proposed]** Read locals, fields, arrays, inline structs and `ref` targets without
  invoking getters, `toString`, constructors, boxing or arbitrary methods. Respect readonly
  locations and immutable boxes; display unavailable values as unavailable. Debug handles
  expire on resume and must not keep application objects alive afterward.

Debugger access to otherwise private storage is an explicitly authorized inspection privilege,
not a change to reflection/module access rules. Initial evaluation is limited to bounded
reads and primitive operations over stopped state. Reject operations whose result would
require user code, unsupported locations or allocation; a condition error stops with a clear
condition diagnostic rather than behaving as false.

- **DBG-07 [Proposed]** Stop at GC-safe states and distinguish stop requested from stopped.
  `@Uninterruptible` execution can delay the stop; report a pending/timeout status rather than
  inspecting inconsistent roots. A native OS sample does not need to stop the program this way.
  A compiled breakpoint site must have a valid suspension/root map. Optimized builds can bind
  only supported safe sites; report coarser resolved locations or unverified breakpoints where
  necessary. Debuggable native code may add safe sites, but symbol emission alone must not add
  polls or change optimized code.
  When threads arrive, default to all-stop inspection; a partially stopped snapshot must be
  explicitly identified. Pausing never runs application finalizers or hidden user evaluations.

## 7. Sampling, clocks and attribution

- **PRF-07 [Proposed]** Use asynchronous on-CPU sampling for release CPU profiles. Start with
  a requested 99 Hz per running thread, recording the effective rate, event and sample weights.
  Randomize sampling intervals where the backend permits, and test for periodic aliasing.
  Sampling only allocation/call/back-edge safepoints is not an unbiased CPU profiler: it
  misses long non-allocating loops and overrepresents safepoint-heavy code.

The kernel or a minimal interrupt-safe capture path records IP/registers and bounded stack
data. It must not allocate managed objects, acquire a mutator lock, resolve symbols, read an
arbitrary managed object graph or invoke the collector. Unwind/symbolize from immutable,
lifetime-protected metadata outside the interrupt path. Broken/unavailable stacks retain an
unknown/truncated frame and their weight, not a fabricated complete stack.

The interpreter publishes a consistent logical frame chain and current bytecode position.
Do not charge all interpreted application work to the interpreter dispatch function. If only
safepoint snapshots are initially possible, advertise that biased mode separately, never
label it equivalent to asynchronous samples. VM0/host-JVM recordings are bootstrap diagnostics,
not evidence of native Reflect JIT, AOT or collector performance.

- **PRF-08 [Proposed]** Keep different measurements different:

| Measurement | Definition |
|---|---|
| CPU self/inclusive cost | Weighted on-CPU samples, excluding/including logical descendants |
| Wall duration | Monotonic elapsed time of a region; may include waits, descheduling, GC and debugger stops |
| Off-CPU/wait time | Requires scheduler data or explicit runtime/provider wait events; wall minus sampled CPU is not an exact wait measurement |
| Physical stack | Actual compiled/runtime/interpreter/native frames |
| Logical stack | Physical frames expanded through inline maps and interpreter metadata |
| Runtime overhead | Samples/events classified as GC, JIT compilation, loader, diagnostics and other VM work |

Use inclusive costs for navigation, never sum inclusive rows to get total CPU time. Inlining
must not count a sample twice. Keep kernel/native/unknown work visible and state any filtering.
Optional hardware counters such as cycles, instructions and cache misses report availability,
multiplexing/scaling and attribution precision; they are not exact per-struct measurements.

## 8. Recording contract and overhead control

- **PRF-09 [Proposed]** Define a versioned `.rflp` recording, separate from `.rflc` and from
  optimizer input. The first implementation must publish its byte-level schema and reader tests.
  Minimum logical records:

| Record group | Required data |
|---|---|
| Capture header | Schema version, capture/process identity, runtime/compiler/build identities, modes, capabilities, clock origin/frequency, units and environment |
| Dictionaries | Module/method/type/instantiation identities, provider/name/unit definitions and exact symbol-artifact digests |
| Code lifecycle | Code ID, tier, ranges, mapping generation, load/move/retire/unload/reload timestamps |
| CPU samples | Timestamp, thread ID, physical/logical stack references or captured unwind data, event/period/weight and truncation status |
| Runtime events | Timestamp, thread, per-thread sequence, provider/event ID, typed payload and correlation ID where applicable |
| GC/allocation | Collection/phase IDs, reasons, memory totals, allocation size/type/site, sample probability and exact/estimated status |
| Loss/status | Dropped records/bytes/samples, sequence gaps, capture failure or unsupported provider, complete/incomplete termination |

Use a single monotonic CPU clock domain in integer nanoseconds after conversion, with its
origin and conversion recorded. Thread sequence numbers break same-timestamp ties; they are
not evidence of a language happens-before relation. A future device clock needs a distinct
domain and explicit calibration, not an arbitrary timestamp offset.

Frame/chunk records with lengths and versioned kinds so a reader can skip optional extensions,
reject required incompatible content and recover a valid prefix after a crash. Bound lengths
and dictionary growth; malformed inputs are errors. Serialize 64-bit counters/IDs losslessly,
including in JSON summaries consumed by JavaScript. No implicit rounding above `2^53`.

- **PRF-10 [Proposed]** Preallocate buffers and cap stack depth, sample frequency and provider
  volume. Producers do no per-event formatting, file IO or managed allocation. Slow consumers
  cannot block a rendering thread. Record overflow counters outside the full event ring and
  emit gaps when draining resumes; unclosed scopes across a gap are incomplete.

Identity and lifecycle records need a reliable publication path before executable code is
sampled. If bounded storage cannot preserve those records, fail/stop that capture explicitly
instead of continuing with misattributed addresses. The application may keep running, but
the recorder returns an error and identifies the last valid interval. Disk-full, permission,
disconnect and corruption failures must reach CLI/IDE users; a missing footer is not success.

Recording must not pin unloadable layers or root application objects. Copy diagnostic metadata
to the recorder before its runtime owner disappears; retain only bounded metadata needed for
in-flight readers. Enabling/disabling capture records configuration transitions. Report
diagnostics CPU/memory and effective settings alongside workload costs.

## 9. Allocation and GC profiling

- **PRF-11 [Proposed]** Extend the meaning of proposed `GC.stats`/`--trace-gc` through one event
  provider rather than maintaining unrelated text and profiler accounting.

| Metric/events | Required distinctions |
|---|---|
| Allocation | Successful object count, requested payload bytes and actual heap bytes including headers/alignment; failed requests separate |
| Heap state | Reachable/live estimate with its collection/snapshot time, occupied unswept space, committed/reserved heap and process RSS |
| Collection cause | Explicit collect, allocation pressure, stress mode or other named cause |
| Stop request/rendezvous | Time requesting/waiting for safe states, separate from collector execution |
| Collection phases | Root scan, mark, weak/ephemeron processing, finalization discovery and sweep work |
| Application pause | Actual mutator suspension intervals, counts, total, maximum and percentiles with sample counts |
| Allocation-path work | Lazy sweep, page acquisition/zeroing and future allocation assists outside the main pause |
| Finalizers | Queue size, execution time, failures and explicit/idle/shutdown drain trigger, separate from the GC pause |
| Later collectors | Promotion/survival, evacuation, pinning, remembered sets and concurrent work only when supported |

The first collector has no nursery, promotions or concurrent marking; report these as
unsupported, not zero. GC-11's lazy sweep can make an allocation slow after a short reported
collection pause. Attribute that work to GC as well as identifying the allocation slow path;
do not sum overlapping classifications into a larger elapsed total.

Record collections at startup and shutdown, and mark measurement windows. Finalization roots
and resurrection affect apparent live bytes. A "live" value from the last mark is not a current
retained-size measurement. Future concurrent collector CPU and overlapping phase intervals must
not be added together as stop-the-world pause time.

- **PRF-12 [Proposed]** Keep exact aggregate allocation counters and use sampled allocation
  stacks by default. A byte-oriented probabilistic sampler records each allocation's inclusion
  probability and full physical size, so object-count and byte estimators use the right weights.
  State the algorithm, effective sampling interval and uncertainty. Large allocations must not
  silently distort the estimator. Per-site estimated totals need not equal exact totals.

Classify arrays, strings, boxes, runtime metadata and diagnostics allocations, with allocation
method/bytecode site, type/instantiation and tier where available. Attribute inlined allocation
sites through the inline chain. Separate source-level boxing opportunities from actual
allocations: a cached, reused or eliminated identity-free box is not a newly allocated object.
Exact per-site/allocation tracing is a bounded, explicit detail mode.

- **PRF-13 [Proposed]** Heap snapshots and lifetime/retention analysis are separate opt-in
  capabilities. A complete snapshot includes roots, object IDs/types/sizes and edges under a
  consistent safe-state protocol. Only a complete graph supports dominators/retained sizes;
  allocation samples or GC live totals alone do not.

Stable object IDs are profiler-side identities, not raw addresses or language identity hashes,
and must not root the objects. Moving collectors update their association through collector
hooks. Respect boxes without language identity; diagnostics must not make their address or
continued existence program-observable. Snapshot costs, stop duration and completeness are
reported. A requested pre-snapshot collection is explicit, never a hidden "cleanup" of the
workload. Sampled survival views stay labeled estimates; native/GPU resource bytes need their
own providers and are not implied by managed heap totals.

## 10. Value-type and data-layout cost attribution

- **PRF-14 [Proposed]** Make structs measurable without asserting that values always live on
  the stack or that they are always faster than classes.

| Question | Evidence |
|---|---|
| Did this representation allocate? | Actual allocation/boxing samples and exact totals; optimizer remarks for removed allocations |
| What is the layout? | Instantiated size, alignment, padding, reference fields, array stride and containing-object placement |
| Where did values move? | Optimized lowering sites for argument/return/assignment/array/`cpobj` materialization, with source and type |
| Did optimization remove the cost? | Inlining, scalar replacement, copy/box elimination and specialization remarks with reasons |
| What did the CPU pay? | Samples/disassembly plus available loads/stores/cache/bandwidth counters, with their limitations |
| What did the collector pay? | Reference scanning, reference-store barriers and roots for reference-containing structs |
| Did by-reference access help? | Matched by-value versus `in`/`ref` workloads, including aliasing effects, spills and stack size |

DAT-02 forbids mutating calls on readonly locations instead of introducing hidden defensive
copies. If a cost view shows a copy there, it needs a real lowering/ABI explanation, not a
generic warning copied from another language. `ref struct` restrictions remain unchanged.

- **PRF-15 [Proposed]** Distinguish **semantic value copies**, **materialized machine
  copies** and **measured memory traffic**. A bytecode operation or `sizeof(S)` alone cannot
  determine the last two after optimization. Provide static optimization/layout remarks in
  ordinary symbolized builds and optional dynamic copy counters in `detail` builds.

Insert materialized-copy counters after normal optimization, naming the lowering and byte
count being counted. Optimized-away copies contribute zero to those counters. This still
measures an instrumented variant: report its changed code size and overhead. Do not label
estimated bytes from execution counts as actual hardware traffic, or treat spills, zeroing,
barrier traffic and user copies as the same operation.

Use a matched rendering workload with (1) class-based packets, (2) inline struct arrays passed
by value and (3) the same structs passed by `in`/`ref` where semantics permit. Preserve input,
output and ownership behavior. Compare allocation rate, GC time, CPU/frame tails, code/stack
size, scan/barrier work and available cache metrics. A struct containing references can reduce
object count while still retaining objects and requiring collector work.

## 11. Rendering and latency analysis

- **PRF-16 [Proposed]** Provide frame-oriented correlation without coupling diagnostics to a
  renderer. The [rendering](rendering.md) and [GPU](gpu.md) providers may emit the same typed
  events, but CPU-only and native-terminal applications need neither proposal.

Correlate a frame ID with input/update, layout/culling, command build, submission, waits,
completion and presentation when those stages exist. Display allocations/boxes, GC and
compilation intervals over that timeline. Distinguish application frame-build time, queue
residence, present-to-present cadence and end-to-end input latency; one is not a substitute
for the others. Record off-screen, recording/null and real presentation backends separately.

Report p50/p95/p99, maximum, sample/frame count and missed-budget count over a declared window.
Example budgets are approximately 16.67 ms at 60 Hz and 8.33 ms at 120 Hz, not language promises.
Keep stutters and startup frames visible; do not discard GC frames to improve a percentile.
Mark debugger pauses and external capture gaps rather than treating them as normal frame work.

- **PRF-17 [Proposed]** CPU markers are necessary for short regions a 99 Hz sampler may never
  resolve. GPU duration requires actual device timestamps; CPU submit duration is not GPU
  execution time. Record device/queue identity, query availability and clock calibration with
  uncertainty. Without calibration, show separate CPU/GPU tracks linked by submission IDs,
  not falsely aligned intervals. Instrumentation must not force a device-idle wait per frame.

## 12. JIT feedback and AOT profile-guided optimization

- **PRF-18 [Proposed]** Separate human-facing CPU profiles from optimizer feedback, while
  sharing identities and an artifact transport.

JIT-02's baseline compiler still compiles on first call. This proposal does not replace that
policy with a hotness threshold. The later optimizing tier consumes method-entry/back-edge
counts, branch distributions, bounded call-target/type histograms with an explicit "other"
bucket, and compilation/deoptimization histories. Counter saturation, decay, collection windows
and invalidation are recorded. Samples help prioritize work but are not exact branch counts.

Expose why a method became hot, compilation/queue time, tier transitions, code size, inline
decisions, guard failures and deoptimizations. Charge compiler work separately from executing
application code. Scope feedback to a body generation and instantiation; reload, unloading and
hierarchy changes invalidate dependent feedback/code. Speculation still needs guards and a
correct fallback. Missing observations never prove a type or branch impossible.

- **PRF-19 [Proposed]** Support an explicit AOT PGO training/use workflow in the same backend.
  Optimizer input is a versioned `.rflpg` artifact, not an arbitrary CPU trace or untrusted native
  address list. It records input module/body hashes, instantiations, target/ABI, compatible
  compiler/schema version, workload provenance and instrumentation settings.

Validate compatibility before use. The instrumented training image and final optimized image
will have different native build IDs; compatibility is checked against their logical inputs
and the declared training/use contract, not equality of those image IDs. Reject stale or
incompatible input with a diagnostic; continuing without PGO requires an explicit option and
is recorded. A profile is a profitability hint, never permission to violate JIT-07.

Cold-start, steady-state and rendering workloads may favor different layouts/inlining.
Profile merging records weights and compatible identities; do not silently combine different
programs or let one long training run erase latency-critical phases.

## 13. Honest AOT and cross-language benchmarks

- **PRF-20 [Proposed]** Every benchmark classifies actual execution as interpreter, JIT,
  mixed-mode AOT or verified AOT-only for its stated interval. Report interpreted application
  execution, JIT compilation and dynamic-code fallback counters in AOT-produced applications.
  Disabling the JIT alone is insufficient: an interpreter fallback is still not AOT execution.

Provide an opt-in AOT-only benchmark policy that fails with the missing method/instantiation
if application execution would fall back to interpretation or JIT compilation. It does not
require removing the fallback machinery from the binary and does not change production
JIT-04 defaults. Runtime helpers are still native runtime work. Label startup separately if
it used different execution modes from the measured steady-state region.

- **PRF-21 [Proposed]** Make unprofiled optimized runs the performance result; use captures to
  explain that result. Compare on the same machine/target, inputs, algorithm and verified output.
  State compiler/runtime versions, optimization/PGO/CPU-feature flags, heap limits, GC, OS,
  CPU affinity/frequency policy, container restrictions, libraries and rendering backend.

Publish both implementation-matched and idiomatic comparisons if they answer different
questions. No blanket "equivalent optimization level" claim replaces actual flags.
Use C, C++ and Rust as initial external AOT baselines where equivalent implementations exist.
Start with a fixed numeric kernel, mixed-size object churn and CPU scene/packet building;
measure real presentation separately. Include corresponding allocation and reclamation work
in manual-memory baselines rather than excluding their teardown.
Use predeclared warmup and measurement windows, repeated fresh processes and randomized
paired ordering. Report distributions and confidence intervals, not a best-of run.
Validate output/checksums so dead-code elimination cannot remove the workload.

Measure cold launch-to-result, warm throughput/latency, allocation rate, GC pauses and CPU,
peak RSS/committed heap, native resource use and executable/code size separately. Include
collections encountered during the measured workload; do not disable GC or enlarge the heap
only for one language without identifying that experiment. Process exit collection/finalizers
are included in end-to-end process timing and separately identified in region measurements.
JIT results include a warmup curve and compilation cost, not just the final optimized plateau.

## 14. Tools, artifacts and interoperability

- **PRF-22 [Proposed]** Keep the native `.rflp` capture as the authoritative artifact, with
  loss/completeness, identities and units intact. Provide a versioned JSON summary for CI and
  machine-readable comparison results with configuration-mismatch warnings.

Initial exports:

- **Speedscope:** sampled CPU stacks/weights, with separate profiles for incompatible units.
  Byte weights and CPU nanoseconds must not share one scale.
- **Chrome trace JSON, importable by Perfetto:** thread/phase slices, instants, counters, flows,
  GC, compilation and frame correlation. Preserve clock conversion and use separate tracks or
  supported asynchronous events for overlapping non-nested operations.
- **ELF/DWARF and perf jitdump:** external native profiling and disassembly for AOT and JIT.
  Document any lost inline, generic or lifecycle detail rather than claiming lossless export.

Exports declare what they omit; a flame graph is not a substitute for the GC/frame timeline,
and a timeline is not optimizer feedback. Open artifacts locally by default. Do not upload
captures or source to a hosted viewer automatically.

Illustrative Linux target-session commands; all diagnostics flags/tools below are proposed:

```sh
rflc build --debug-info full --out out app
rflprof record --mode cpu --out jit.rflp -- rfl run out/app.rflc
rflprof record --mode runtime --out frames.rflp -- rfl run out/app.rflc
rflc aot --debug-info full --out app out/app.rflc
rflprof record --mode cpu --out aot.rflp -- ./app
rflprof report aot.rflp
rflprof export --format speedscope --out aot.speedscope.json aot.rflp
rflprof export --format chrome-trace --out frames.trace.json frames.rflp
```

For AOT PGO:

```sh
rflc aot --profile-generate --out app.train out/app.rflc
rflprof record --mode optimizer --out train.rflp -- ./app.train
rflprof pgo --out train.rflpg train.rflp
rflc aot --profile-use train.rflpg --out app out/app.rflc
```

The launcher passes capture configuration through a private inherited diagnostics descriptor
before runtime initialization. AOT applications need not consume profiler flags as application
arguments. Recording starts early enough to include boot/runtime initialization and finalization.
Attach reports the unavailable pre-attach interval; it cannot reconstruct startup history.

## 15. VS Code first, reusable IDE integration

- **DBG-08 [Proposed]** Extend the existing extension with `contributes.debuggers` and
  `contributes.breakpoints` for Reflect. Run `rfldbg` as a standalone DAP process over stdio;
  keep application stdout/stderr separate from protocol traffic. Implement normal initialize,
  launch/attach, configuration, stop/continue, stack/scopes/variables and termination flows,
  advertising only supported capabilities. A language server is not required for basic debugging.

Proposed launch configurations, not currently accepted by the highlighting extension:

```json
{
  "version": "0.2.0",
  "configurations": [
    {
      "name": "Reflect: interpreter",
      "type": "reflect",
      "request": "launch",
      "runtimeExecutable": "rfl",
      "program": "${workspaceFolder}/out/app.rflc",
      "execution": "interpret",
      "stopOnEntry": true
    },
    {
      "name": "Reflect: AOT with symbols",
      "type": "reflect",
      "request": "launch",
      "program": "${workspaceFolder}/app",
      "execution": "aot",
      "stopOnEntry": true
    }
  ]
}
```

The AOT configuration preserves native execution and its optimized-debugging limitations;
build with `--debuggable` separately when predictable native local inspection is required.
`execution` is a proposed adapter configuration property, not a new DAP request.

- **PRF-23 [Proposed]** Add Start/Stop Profiling, Attach Profiler, Open Capture, Compare Captures
  and Export commands. Default profiling launches optimized code **without** starting a debugger
  or changing tier policy. A combined debug/profile session is allowed but visibly marked as
  debugger-perturbed, with stop/evaluation intervals recorded and excluded from benchmark claims.

Minimum views: CPU flame graph/call tree with self/inclusive costs; allocation/boxing by
type/site; GC and memory timeline; frame-budget view; and source navigation into matching
artifacts. Add layout/copy and optimizer-remarks views as those providers land.
Selecting a frame filters CPU/allocation/GC data to that interval without pretending the
smaller sample set is exact. Heatmaps distinguish sampled, exact and static-estimate data.

Profile transport is separate from DAP; the extension loads/streams bounded data and can
cancel work. Captures reopen offline. Tool absence only affects invoked diagnostics commands,
not syntax highlighting or Markdown preview.

- **DBG-09 [Proposed]** Run native tools in the supported Linux target environment: VS Code
  Remote SSH, WSL or Dev Containers as appropriate. A Windows editor does not imply a Windows
  native runtime. Launch, executable paths and source remapping belong to the target context;
  explicit root maps resolve local/remote paths, followed by source-hash validation.

Use an opt-in, owner-restricted local socket or private inherited descriptor with peer/session
authorization. No unauthenticated public listener. Remote sessions use an authenticated tunnel;
debug inspection is privileged. Normalize source paths within approved roots; malformed symbols
must not trigger arbitrary file access or code execution. Workspace trust, escaped viewer
content, restrictive webview policy and user-controlled capture sharing apply to the extension.
Snapshots and captures may contain proprietary paths, code locations and object data; offer
explicit redaction/export choices, never claim they are inherently safe to share.

## 16. Implementation order and validation

- **PRF-24 [Proposed]** Implement in independently useful slices, ordered by prerequisites,
  not promised version numbers. Profiler delivery must not wait for every debugger capability.

| Slice | Work | Exit evidence |
|---|---|---|
| A. Identity and metadata | Capture schema/reader, code identities, DEBUG binding, source lookup, native-map interfaces | Round trips, stale-source rejection and code-generation identity tests; no change to current DEBUG bytes |
| B. Interpreter diagnostics | Runtime control, breakpoint overlays, DAP launch/step/inspect; markers and logical frame publication | `.rfla` and source stepping tests; headless capture/report without VS Code |
| C. Native runtime profiling | Allocator/GC provider, asynchronous CPU capture, bounded recorder and CLI/export | Non-safepoint loop sampling, lazy-sweep attribution, allocation estimates and explicit loss/error tests |
| D. Shared native backend | AOT and each available JIT tier emit maps/unwind/symbols; compiled breakpoint capabilities | External native stacks plus Reflect inline/generic/source attribution; optimized code unchanged by symbols |
| E. Critical-path analysis | VS Code profile views, struct/layout/copy detail, frame correlation and benchmark harness | Class/struct/by-reference experiment and real frame-stutter diagnosis |
| F. Optimizer integration | Feedback and invalidation, AOT PGO; tier-2 feedback when JIT-15 lands | Compatible profile consumption, rejection tests and independent unprofiled performance results |

B and C can advance independently after the relevant A interfaces. C and D integrate before
claiming a complete native profiler. AOT runtime profiling can arrive before a JIT exists;
GPU tracks and future concurrent-collector providers are optional later additions. Stage0 can
prototype formats/control logic but is not a native performance acceptance platform.

- **PRF-25 [Proposed]** Extend [existing testing](../testing.md) with feature-gated conformance,
  differential, stress and tool protocol tests:

| Area | Required tests |
|---|---|
| Program semantics | Enabled/disabled/stripped probes preserve application results and exception behavior in every available tier; exceptional/recursive/nested regions balance or report incomplete |
| Breakpoints | Variable-width original instructions, exact-once resume, branches, exceptions/finally, entry/exit, invalid locations and missing symbols |
| Debug inspection | Readonly/byref/struct/box locations, optimized-away values, no getters/user execution, expired handles and pending stops |
| Identity | Line-only edits with equal contentHash, stale DEBUG/extension/symbols, shared generics, inlining, reload, layer unloading and address reuse |
| Sampling | Calls absent from long busy loops, mixed interpreted/native stacks, partial prologues, recursion, truncation and periodic-workload bias |
| GC/allocation | Known-size allocations, sampled-estimator checks across size distributions, cached/eliminated boxes, lazy sweep, weak/finalizer phases and future moving-GC stress |
| Value costs | Known materialized copies versus eliminated copies, ABI moves/zeroing/spills, reference-containing structs, specializations and counter overhead |
| Recording | Overflow, bounded memory, slow/disconnected reader, permission denial, disk-full, malformed lengths, crash prefixes, unsupported records and accurate error status |
| AOT/PGO | Strict AOT fallback failure, mixed-mode classification, training/use compatibility, stale profile rejection and guarded optimization correctness |
| IDE/export | DAP transcripts and actual VS Code launch/attach; remote source matching; offline reopening; Speedscope schema and Perfetto import tests |

Model retained probes as diagnostic trace effects and specify erasure for well-formed
instrumentation, excluding intentional debug-state observations, timing/resource observations
and explicit stops. New language/runtime-visible rules need the relevant formal-model review
before stability; tool UI and statistical accuracy are tested engineering properties, not
claims derived from the language soundness proof.

- **PRF-26 [Proposed]** Set initial performance acceptance budgets on a published pinned suite:

  - stripped markers emit no probe instructions/bookkeeping and no managed allocations;
  - retained but disabled markers introduce no managed allocations and at most 1% median
    throughput overhead per benchmark;
  - CPU capture at 99 Hz and maximum depth 128 targets at most 3% geometric-mean overhead and
    5% on any benchmark;
  - runtime capture with a mean allocation sampling interval of 64 KiB targets at most 5%
    geometric-mean overhead and 10% on any benchmark;
  - detail tracing and snapshots instead publish measured overhead, pause and memory bounds.

These are proposed release gates, not measured results or universal guarantees. Use at least
20 independent paired process runs, predeclared durations and 95% confidence intervals for
the profiled/unprofiled ratios. If noise cannot resolve a budget, the result is inconclusive,
not a pass. Include allocation-heavy, copy-heavy, long-loop and rendering workloads; report
frame-tail changes as well as throughput. Publish recorder memory limits and loss counts for
each configuration. A fast capture that loses the critical interval does not meet the gate.

## 17. Decisions to settle before implementation

- **DBG-10 [Open]** Assign `DEBUG_EXT`'s ancillary ID, exact canonical encoding, column
  convention and generated-source ownership rules. Recommend UTF-16 code-unit columns for
  VS Code interoperability, with DAP line/column base conversion in the adapter.
- **DBG-11 [Open]** Specify the first native debug-codegen restrictions, complete stop/attach
  lifecycle and the bounded evaluator grammar. Recommend read-only evaluation and no arbitrary
  target function calls initially.
- **PRF-27 [Open]** Freeze `.rflp`/`.rflpg` byte schemas, provider/unit registry, compatibility
  rules, buffer limits and sample algorithms before producers ship. Recommend a small native
  recorder with exporters, rather than making an external viewer format the runtime protocol.
- **PRF-28 [Open]** Confirm named benchmark workloads, representative hardware, confidence
  calculation and overhead budgets. Select the first real rendering case and first external
  AOT comparison; do not promise a speed ranking before measuring them.

## References and prior art

- [Reflect bytecode/DEBUG](../bytecode.md), [VM](../vm.md), [JIT/AOT](../jit-aot.md),
  [memory](../memory.md) and [struct/ref-safety semantics](../type-system.md).
- [Debug Adapter Protocol overview](https://microsoft.github.io/debug-adapter-protocol/overview)
  and [specification](https://microsoft.github.io/debug-adapter-protocol/specification):
  editor-independent debugging and capability negotiation, not a high-volume profiler transport.
- [VS Code debugger extension guide](https://code.visualstudio.com/api/extension-guides/debugger-extension):
  adapter registration and the standard debugger UI.
- [DWARF 5](https://dwarfstd.org/dwarf5std.html): native line, inline and location information.
- [Linux perf jitdump specification](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/plain/tools/perf/Documentation/jitdump-specification.txt):
  timestamped JIT code/debug/unwind metadata and runtime-close semantics.
- [Speedscope file schema](https://www.speedscope.app/file-format-schema.json):
  sampled/evented stack profiles and explicit value units.
- [Perfetto external trace formats](https://perfetto.dev/docs/getting-started/other-formats):
  Chrome JSON import, timeline events and overlap limitations.
