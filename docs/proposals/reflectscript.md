# Proposal: ReflectScript, Sandboxed Scripting and Browser Hosting

**ReflectScript** names an interpreter-first, embeddable scripting profile of Reflect. It uses
Reflect's language and module ABI, but executes guest code in an isolated runtime whose access
to the host is explicitly granted. Lua is the model for embedding and host-owned interpreter
states, not for replacing Reflect's type system with dynamic tables or importing Lua's C API.

The primary target is scripting inside Reflect applications. A Firefox fork with optional
ReflectScript page execution is a separate, experimental consumer of the same sandbox and
embedding contracts; it is not a requirement for using or building Reflect.

This work is not implemented or assigned a release. All rules here are **[Proposed]** unless
marked **[Open]**; they do not amend the baseline [language](../type-system.md),
[grammar](../grammar.md), [module format](../bytecode.md), [VM](../vm.md),
[dependency policy](../architecture.md) or [roadmap](../roadmap.md).
Conventions: [architecture.md](../architecture.md) section 0.

## 1. Scope and precedent

- **RSC-01 [Proposed]** Make scripting an execution and hosting profile, not a second language.
  A script is ordinary, statically typed Reflect packaged as ordinary Reflect modules. The host
  chooses its entry points, services, limits and lifetime.

| Design | Execution environment | Boundary |
|---|---|---|
| Ordinary Reflect | The application's runtime, interpreter/JIT/AOT as selected | Modules, visibility, ref safety and explicit unsafe authorization |
| ReflectScript | A separate runtime and managed heap for each sandbox | The same language rules, plus mandatory verification, capability checks and resource limits |
| [Reflect-G](gpu.md) | A checked device profile, optionally interpreted on the GPU | Device-supported operations and explicit device-resource bindings |

Like Lua, a host can create a state, load code, pass arguments, expose selected functionality
and retain that state across calls. Unlike Lua, ReflectScript keeps nominal types, reified
generics, checked exceptions, functional interfaces and Reflect's explicit conversion rules.
Lua's coroutines are not independent heaps; ReflectScript's independent sandboxes must not be
implemented merely as multiple stacks sharing one runtime.

Non-goals are Lua source/binary compatibility, a JavaScript replacement, automatic GPU
execution, a new native FFI, unrestricted plugin loading, or advancing threads and
`async`/`await` ahead of CON-01/CON-03. Interpreting code is not itself a security boundary.

## 2. Source language and scripting workflow

- **RSC-02 [Proposed]** Preserve Reflect syntax and semantics for every admitted operation:
  visibility and module readability; nominal and reified types; nullability and run-time null
  checks; structs and ref safety; dispatch; per-instantiation statics; checked exceptions;
  initialization; arithmetic, conversions, evaluation order and string behavior.

In particular, scripting does not make `Object` dynamically callable, introduce truthiness,
erase generic arguments, make arrays covariant, or turn failed casts into `null`. Integer
wrapping and `checked` behavior follow NUM-03; floating-point operations and bit preservation
follow NUM-04; strings remain UTF-16 code-unit sequences under NUM-05.

Keep `.rfl` source, `module-info.rfl` descriptors and `.rflc` modules. A script need not declare
`main`: the embedding host can select an exported method with a checked signature. There are
no new top-level statements, global variables, delegate types or implicit imports of host APIs.
Closures use Reflect's existing functional-interface lowering and capture rules.

A future REPL may compile explicit declarations and calls into ordinary modules, but it must
specify binding, replacement and state retention before being offered. This proposal does not
silently add an `eval` language construct or a second grammar for script files.

- **RSC-03 [Proposed]** Separate source compilation from script execution:

```text
Reflect sources + descriptors -> rflc -> ordinary .rflc modules
modules + host policy         -> bounded loader, verifier and sandbox admission
admitted code                 -> Reflect interpreter in an isolated ScriptContext
host                          <-> copied values / typed capability handles
```

Precompiled modules are the first required input. Source-loading convenience is an optional
compiler service, not a compiler dependency of the VM; preserve ARC-11. It uses the same
parser, checker and diagnostics as ordinary Reflect and a host-supplied module path.
Compiler work has its own limits. Generators, analyzers and `const` evaluation cannot inherit
the embedding application's ambient file or network authority; run them under a separately
bounded compile-time policy, following META-09/REFL-10. Guest-selected compiler plugins are
disabled in the initial profile.

## 3. Scripting backend and ABI compatibility

- **RSC-04 [Proposed]** Reuse the canonical bytecode semantics, verifier, interpreter and
  runtime services rather than maintain another interpreter with slightly different rules.
  VM-05's register form and quickening may be reused, but mutable caches belong to the sandbox.
  No lowering to Lua, JavaScript or a device program is required.

The initial guest tier is interpreter-only, equivalent in intent to explicit interpreted
execution. An annotation such as `@Precompile` cannot override the host's tier restriction.
Trusted runtime implementation code can be AOT-compiled, but must preserve sandbox accounting
and checks. A later guest JIT/AOT profile needs equivalent policy enforcement, safepoints,
stack maps and budgeting; native code is not accepted merely because its source was Reflect.

- **RSC-05 [Proposed]** Define ABI compatibility precisely:

| Surface | Guarantee |
|---|---|
| Module ABI | Use the same supported `.rflc` format, tokens, signatures, dependencies and binary-compatibility rules; no script-only opcode set is required |
| Language/type ABI | Keep type arguments, nullability, struct semantics, receiver class `R`, method dictionaries, dispatch and exception contracts |
| Managed invocation | Inside one runtime, use the normal interpreted/compiled adapters and the matching target's Reflect calling convention |
| Host boundary | Use checked copies and typed handle proxies; never reinterpret an address from another heap as a managed reference |
| Process or foreign host | Use a separately versioned embedding protocol; Reflect's managed ABI is not a C, JavaScript, WebIDL or IPC ABI |

An admitted library module can run in ordinary Reflect or ReflectScript without recompilation.
An ordinary Reflect host can also load a script module in its own runtime if it intentionally
does not need sandboxing. These are execution choices for the same module, not equivalent
trust guarantees.

Compatibility does not mean that every Reflect module is sandbox-admissible, that native
machine-code artifacts are portable, or that every method signature can cross a heap boundary.
Unsupported bridge signatures fail when bound, not after being silently boxed or reinterpreted.
Module/version mismatch, missing members and unsupported profiles are explicit load errors.
No new format number, opcode, file extension or foreign calling convention is assigned here.

## 4. Isolation and authority

### 4.1 Independent runtime state

- **RSC-06 [Proposed]** A `ScriptContext` owns a distinct `Runtime`, heap, collector roots,
  frames, statics, initialization states, interned objects, layers, handles and pending work.
  Names here are illustrative APIs. Multiple child layers in the host heap do not satisfy this
  isolation model.

Immutable module bytes and genuinely immutable implementation data may be shared. Managed
objects, `Class<T>` mirrors, generic dictionaries with mutable entries, quickening caches and
static storage must not accidentally become shared state. The same module/type definition can
exist in two contexts without sharing its run-time objects, identity or initialization.

Preserve [memory-management](../memory.md) rules within each context: precise roots, barriers,
handles across safepoints and future moving-GC support. Ordinary `ref`, `Span<T>` and ref structs
remain useful inside the guest, but cannot address host storage or survive a bridge call by
being retained by the host. A `GC.collect()` request affects only the guest context.

The threat model treats scripts, bytecode, arguments and imported resources as untrusted; the
runtime implementation and explicitly registered host adapters are trusted. Heap separation
does not prove an implementation free of vulnerabilities or prevent timing/resource side
channels. An OS process sandbox supplies an additional boundary where hostile content requires
it, especially in a browser.

### 4.2 Capabilities, not ambient process access

- **RSC-07 [Proposed]** Start with no ambient host-resource authority. The host supplies a
  policy and concrete capabilities; module readability, public visibility, `opens`, possession
  of a type name and successful verification do not themselves grant a capability.

| Facility | Initial contract |
|---|---|
| Math, collections, text, ordinary allocation | Available through admitted libraries, within context limits |
| Files and streams | Only explicitly granted resources/ranges of authority; no host working-directory inheritance |
| Network, clocks, randomness, environment | Denied unless explicitly exposed with a defined policy |
| Console and diagnostics | A bounded, host-selected sink, not unrestricted host stdout/stderr |
| Arguments and process state | Context-local inputs; no access to the embedding application's environment |
| `Runtime.exit` | Terminates the script context and reports its code; never exits the embedding process |
| Native memory, pointers, syscalls, process creation | Unavailable to guest code |
| DOM, storage, rendering or GPU access | Optional host capabilities, never consequences of running a script |

Denial is observable: use the API's specified access/policy exception and a structured host
diagnostic. Do not return an empty file, zero time, a dummy DOM object or a success-shaped
fallback. Deterministic embedding can forbid nondeterministic services, but sandboxing by
itself does not make host inputs or event order deterministic.

## 5. Admission, reflection and privileged calls

- **RSC-08 [Proposed]** Admit code before it can execute, including initializers. Bound parsing,
  metadata expansion, dependency resolution, verification and generic instantiation. Resolve
  the supplied module graph under MOD-03: exactly one module per name, no dependency cycles,
  normal visibility and no ambient fallback search path.

Verify every executable guest method, regardless of an annotation, signature, cached approval
or claim that it came from `rflc`. Check all newly admitted code before later execution too.
Reject untrusted modules declaring `unsafe;`, unsafe operations, `extern`, VM magic,
`@Uninterruptible` escape paths and unapproved native declarations. Follow generated methods,
generic instantiations and indirect targets; a safe-looking entry method is not enough.

Trusted stdlib/runtime modules are a separately identified part of the implementation, not a
way to bless guest bytecode. Their native bindings remain restricted by UNS-03/LIB-03.
Admitting `reflect.core` does not expose all its privileged members to the guest: enforce
member-level restrictions and service checks as well as module admission.

BC-07 does not prove source nullability or checked-exception discipline. Keep that distinction:
source is checked by `rflc`, bytecode is checked for its specified safety properties, and
boundary arguments/results are validated separately. Do not promise stronger null guarantees
than baseline Reflect's documented construction and hot-reload behavior.

- **RSC-09 [Proposed]** Every privileged native or bridge operation consults the active script
  context and the presented capability, even when reached through trusted library code,
  reflection, a callback or a generated adapter. Never derive authority only from the callee's
  trusted module or replace the guest's authority with the host's during a call.

The execution-context identity survives dispatch and any future inlining or tier transition;
Reflect's existing caller-module access checks still apply independently. A public helper must
not become a confused deputy. Check revocation and operation scope immediately before the
effect, not just when loading a module or creating a proxy.

- **RSC-10 [Proposed]** Keep ordinary reflection over the context's admitted types and objects,
  with REFL-03's access checks and no `setAccessible` override. Host implementation metadata
  and objects are not made visible by reflecting on a guest proxy.

Initial dynamic loading is host-mediated only. Guest emit, proxies and hot reload are disabled
until a profile specifies their admission and lifetime rules; they cannot use the pre-verifier
`unsafe` allowance to bypass the sandbox. Later support must verify new/replaced code, preserve
the same authority and limits, and keep old bodies alive while frames use them. A library may
be compatible with Reflect's ABI yet require a later scripting profile.

## 6. Host values, handles and callbacks

- **RSC-11 [Proposed]** Support two explicit crossing mechanisms:

| Mechanism | Meaning | Required checks |
|---|---|---|
| Copy | Transfer a value into independently owned guest/host storage | Declared schema, exact type/nullability, size/depth limits and complete validation |
| Handle proxy | Create a guest-local implementation of a declared interface for a host-owned resource | Context, type, allowed operations, identity/generation, lifetime and revocation |

The initial copy set comprises primitives, strings, reference-free structs and bounded acyclic
arrays/records with registered copy schemas. `T extends struct` alone does not establish a
reference-free layout. Arbitrary object graphs, cycles and implicit copies of host classes are
not accepted. Copies create local objects, not shared identity; construct them through supported
initialization paths without bypassing constructors or writing final fields reflectively.

Preserve numeric widths and required bit patterns, UTF-16 code units and the distinction
between a missing argument and a nullable value. Do not use JSON or JavaScript `Number` as an
implicitly lossless carrier for all Reflect values. Pointers, `ref`/`in`/`out` parameters,
ref structs, raw method addresses and managed object headers cannot cross the bridge.

A handle is an unforgeable authority issued through the context's handle table, not a guessable
integer accepted without validation. Knowing an identifier does not permit constructing a
capability. Returned proxies are narrowed to the registered interface and do not provide a cast,
reflection path or pointer back to the underlying host object.

- **RSC-12 [Proposed]** The host owns resource lifetime. Handles have explicit release or
  bounded leases; context closure revokes all of them. Reject stale generations and cross-context
  use. Retain resources while accepted operations are in flight, and do not reuse their identity
  or storage until those operations have retired.

Callbacks are registered functional-interface endpoints associated with a context, lifetime and
queue budget. The initial bridge queues callbacks for a subsequent guest turn instead of
allowing synchronous host-to-guest reentry during a guest-to-host call. Reentrant APIs must be
rejected or given a separately specified profile, not allowed accidentally by a callback stub.

Avoid unmanaged cycles between host resources and guest closures. Explicit subscriptions,
release/lease rules and bounded handle tables are the initial mechanism; neither finalizers nor
an assumed cross-runtime cycle collector provide the security or cleanup contract.

## 7. Illustrative embedding contract

- **RSC-13 [Proposed]** Put the embedding facade in an optional proposed `reflect.script`
  module. Keep compiler services and browser adapters separate; `reflect.core` gains no
  dependency on them. API names and packaging below are illustrative.

| Host operation | Contract |
|---|---|
| Create | Supply limits, admitted modules, a diagnostic sink and an initially closed capability set |
| Register | Bind a host capability to an exact interface/signature using a trusted adapter |
| Load | Validate the module graph without running guest code before admission succeeds |
| Bind | Select an accessible entry and validate argument/result transfer schemas |
| Invoke/resume | Execute a bounded turn and return an explicit outcome |
| Pump | Deliver permitted queued callbacks under the same policy and accounting |
| Close | Revoke entry points and handles, retire work and release context-owned state |

For example, the host and guest can share an ordinary API module:

```reflect
module demo.host.api {
    version "0.1.0";
    exports demo.host;
}
```

```reflect
namespace demo.host;

public interface TextTarget {
    public void setText(String value);
}
```

The script is another ordinary module, with no scripting-specific syntax:

```reflect
module demo.greeting {
    version "0.1.0";
    requires demo.host.api;
    exports demo.greeting;
}
```

```reflect
import demo.host.TextTarget;

namespace demo.greeting;

public final class Greeting {
    public static String message(String name) {
        return "Hello, " + name + "!";
    }

    public static void render(TextTarget target, String name) {
        target.setText(message(name));
    }
}
```

An ordinary Reflect application can call `Greeting.message` directly in its own runtime.
A sandboxed host instead binds the same method signature, copies the name and receives a
copied string. To invoke `render`, it supplies a guest-local `TextTarget` proxy for one granted
target, not its own managed UI object. The host could implement that capability with a label,
a test recorder or a browser DOM adapter without changing the script's language or ABI.
Readability of `demo.host.api` alone creates no target and grants no UI authority.

## 8. Scheduling, limits and outcomes

- **RSC-14 [Proposed]** Begin with one active guest execution per context, consistent with
  CON-01. The host invokes methods and pumps events in turns. Multiple contexts do not imply
  parallel guest threads, shared memory, language coroutines or `async`/`await`.

The interpreter can suspend at defined safe instruction boundaries while retaining frames and
roots, then resume the same invocation. Suspension is a host scheduling mechanism: it does not
unwind `finally`, repeat initialization, rerun preceding effects or introduce a source-level
yield expression. Do not suspend while holding an unmodelled native frame, borrow or host lock.
Long-running I/O uses bounded host requests and later completion callbacks rather than blocking
the application's event loop.

- **RSC-15 [Proposed]** Require finite, host-configured limits and account for more than guest
  heap bytes:

| Resource | Required accounting |
|---|---|
| Execution | Canonical instruction fuel, per-turn work and total invocation/context allowance |
| Memory | Guest heap, frames, metadata, interned objects, caches and context-attributable native buffers |
| Loading/compilation | Input/decoded bytes, graph size, signature depth, instantiations and compiler work |
| Host interaction | Handles, callback depth, queued events, pending requests and transferred bytes |
| Runtime services | Allocation/GC work, finalizers and size-dependent library/native operations |

Charge fuel before the corresponding work. Quickening cannot make an unbounded loop free;
one charged instruction cannot conceal an unbounded copy, regex, native call or collection.
Bound and charge such work separately, or make it incrementally resumable. Reserve enough
host-controlled bookkeeping capacity to report exhaustion and tear down the context.

A per-turn fuel limit may yield with an opaque resume token; a total resource limit terminates
the context. Fuel is not a hard wall-clock guarantee. A host deadline/cancellation request is
observed at bounded execution/service boundaries; an unresponsive native operation requires
process-level containment rather than a false promise of safe forced unwinding.

- **RSC-16 [Proposed]** Make host-visible outcomes distinguish at least:
  **returned value**, **uncaught guest exception**, **suspended invocation**, **policy/load
  rejection** and **context termination** with a reason such as exit, cancellation or limit.
  Diagnostics carry context/invocation identity and permitted method/bytecode locations.

Ordinary Reflect exceptions, resource errors and `finally` behavior remain ordinary language
behavior while the context executes. An uncaught guest exception can fail one invocation
without closing an otherwise valid context; a failed static initializer keeps VM-07's recorded
failure. A script cannot evade a host resource limit by catching an exception and looping.

External context termination is not a catchable Reflect exception or a normal exit from each
guest `try`. It need not execute guest `finally` blocks or finalizers. Host-owned cleanup must
therefore release resources without running arbitrary guest code; any graceful cleanup attempt
has a separate bounded allowance. Finalizers during ordinary execution retain GC-04's defined
points and are also metered.

Failure or cancellation does not roll back prior guest writes or completed host effects.
Outstanding requests carry cancellation/retirement status, and late responses cannot resurrect
a closed context. Do not report a timeout as proof that an external operation stopped, replay
side effects automatically, or convert an exception or partial operation into a normal result.

## 9. Optional Firefox-fork experiment

### 9.1 Deployment boundary

- **RSC-17 [Proposed]** Treat browser hosting as an explicitly enabled, embedding-first
  experiment that coexists with JavaScript. No upstream Firefox support, Web standard status
  or portable browser support is implied.

Start with an external-code loader for verified module bundles. Inline source, dynamic source
compilation, workers, extension APIs and privileged browser scripting are separate later
profiles. Page scripts do not inherit extension or browser-chrome privileges.

A concrete first experiment can run the interpreter in a dedicated OS-sandboxed child service
and keep DOM resources in a content-process broker. Typed messages connect them; the service
does not receive browser object addresses. An in-process embedding is a different integration
choice requiring its own packaging and containment review. Neither may execute untrusted
scripts in Firefox's privileged parent process or weaken existing site/process isolation.

Use a distinct script context per document/realm and security principal, including partition
and navigation identity. Sharing a browser process is not permission to share a heap or
capabilities. Sharing immutable code bytes must not merge per-origin state.

### 9.2 Loading and Web policy

- **RSC-18 [Proposed]** ReflectScript code is executable content, not a data-loading loophole.
  Apply the document's scripting restrictions, origin/principal checks, CSP, fetch/CORS rules,
  integrity checks, permissions policy and relevant secure-context requirements to the entry
  bundle and its dependencies.

The current HTML script model does not execute arbitrary non-JavaScript MIME types. A fork
needs an explicit registration/opt-in design and feature detection; this proposal assigns no
MIME type, HTML attribute or HTTP header. Existing inert data blocks must not become executable
merely because their type string resembles ReflectScript. Disabled support must remain inert
and allow deliberate application fallback, not silently run code as JavaScript.

The first page profile permits only externally fetched bundles authorized as scripts under the
document's policy. Do not bypass `script-src` by fetching through an unrestricted native
network service. Documents forbidden to run scripts, including sandboxed frames without
script permission, cannot run ReflectScript. Later inline/source-compilation support needs
explicit nonce/hash, dynamic-code and Trusted Types integration where applicable; existing
JavaScript permissions do not automatically authorize a new compilation path.

A bundle supplies an immutable, complete module-name mapping that materializes a virtual module
path with MOD-03's uniqueness and dependency rules. `requires` does not become an ambient URL
fetch or a host-filesystem lookup. Authorize and validate all required resources before
execution; pin dependency bytes and policy identity for caching. Browser integrity checks apply
to the fetched bytes, not just the module hash that can exclude DEBUG content.

### 9.3 DOM, JavaScript and lifecycle

- **RSC-19 [Proposed]** Expose DOM and selected Web APIs through narrow, typed capability
  adapters using browser-enforced WebIDL and security checks. A guest DOM handle is bound to
  its document/principal and operations, not a generic XPCOM, SpiderMonkey or browser-chrome
  reference. Recheck authority on each use.

Specify every conversion: signed/unsigned ranges, 64-bit integers, floating-point values,
DOMString versus USVString, nullability, optional arguments and Web exceptions. Use explicit
lossless integer carriers or reject unsupported values rather than round through JavaScript
`Number`. Browser-defined string conversion at an adapter does not redefine Reflect strings.
Stable live wrappers preserve the selected DOM API's identity contract within a context.

JavaScript interoperability initially uses explicit copied messages or registered handle
endpoints, not a shared heap or universal dynamic object. Callback delivery follows RSC-12 and
the browser's event-loop ordering. Browser promises do not require new Reflect `await` syntax.
Bindings with synchronous reentrancy or ordering requirements that the initial bridge cannot
preserve are unavailable rather than approximated.

- **RSC-20 [Proposed]** Define navigation, document destruction, back/forward-cache freezing and
  restoration, permission revocation and process loss as explicit context transitions.
  Invalidate document-scoped handles before new work can use them; preserve in-flight resource
  retirement even after the guest is closed. Freeze only where pending work and capabilities
  can be suspended safely; otherwise dispose and recreate under a documented policy.

Integrate resource limits, cancellation and diagnostics with the browser so a script cannot
monopolize the content event loop. Developer tools show permitted source/bytecode locations
and distinguish guest failures from policy denial and runtime faults. Do not leak privileged
paths, object addresses or another principal's data through traces or error objects.

## 10. Packaging and dependency policy

- **RSC-21 [Proposed]** An execution descriptor names the module graph/content hashes, exact
  entry signatures, supported Reflect/module ABI, scripting profile, transfer schemas and
  requested capabilities/limits. The host grants a subset explicitly; a request is not authority.
  Reject missing required capabilities or unsupported versions before guest execution.

The descriptor is a versioned execution contract alongside ordinary modules, not skippable
ancillary metadata on which safety secretly depends. If later folded into `.rflc`, it
needs the normal critical-format/versioning decision. Neither a content hash nor a profile
annotation substitutes for verification or authorizes a native binding.

Cache identities include relevant module bytes, runtime/profile version, admitted trusted
library/binding versions and policy configuration. Reusing verified immutable data must not
reuse another context's grants, statics, object identities or mutable caches.

- **RSC-22 [Proposed]** Preserve ARC-02, LIB-07, UNS-04 and the baseline Linux x86-64 target.
  Maintain the runtime, verifier, compiler service and Reflect-side bridge in Reflect. Core
  builds and the bootstrap fixpoint need neither Firefox, C/C++ glue, a JavaScript engine,
  a browser SDK nor a new dynamic loader.

A Firefox fork necessarily has foreign implementation and integration code. Treat it as an
optional external host: its browser-side broker belongs to that experiment, not an implicitly
approved maintained layer inside Reflect. The IPC arrangement is not a claim that the current
static ELF is already an embeddable foreign library. Bringing foreign glue into the maintained
Reflect toolchain, selecting in-process foreign linkage, or supporting another native target
requires an explicit architecture/platform decision; this proposal grants none.

- **RSC-23 [Proposed]** Other proposals confer no implicit sandbox privileges.
  [GPU access](gpu.md) and [rendering](rendering.md) need separately granted, bounded adapters;
  a sandbox is not automatically Reflect-G. [Transactions](intent-contracts-and-transactions.md)
  cannot undo completed host/DOM effects. [Threading](threading.md) and shared memory remain
  separate profiles with their own publication and isolation rules. Compile-time execution
  remains subject to its own deterministic-input policy.

## 11. Validation and proof

- **RSC-24 [Proposed]** Extend [testing](../testing.md) and the [formal model](../formal-model.md)
  before stabilization. A type-safe bytecode interpreter alone is not evidence that native
  authority, resource accounting or a browser binding is secure.

| Area | Required evidence |
|---|---|
| Language compatibility | Differential execution of admitted programs under ordinary interpretation and ReflectScript with equivalent inputs/services; compare values, exceptions, effect order and required floating-point bits |
| ABI | The identical `.rflc` library used in both environments; generic dictionaries, receiver classes, structs, nullability, callbacks and rejected incompatible signatures/versions |
| Isolation | Independent statics, initialization failures, heaps, interned identities, caches and collections across two contexts; no cross-context handles or managed references |
| Admission | Malformed modules, excessive metadata, unsafe helpers, forged native bindings, generated/indirect calls and prohibited reflection/dynamic-loading paths |
| Authority | Denial through direct, reflective and trusted-helper paths; revoked/stale capabilities fail before the denied effect and do not touch the protected resource |
| Transfer | Full-width integers, floating-point payloads, unpaired surrogates, nullable/missing arguments, size/depth overflow, cycles and final-field/constructor invariants |
| Scheduling | Infinite loops, recursion, costly single operations, allocation/GC/finalizer pressure, event floods and exact limit transitions with bounded host-control return |
| Lifetime/failure | Suspension without repeated effects, ordinary exception unwinding, sticky initializer failures, close during I/O, late callbacks, cancellation and handle-generation reuse |
| Browser | Origin/partition separation, denied CSP/CORS/integrity/script permissions, navigation/revocation, event ordering, DOM conversion failures and no privileged-process execution |

Model context/heap separation, handle authority and revocation, guest-to-host transitions,
metering/suspension and terminal cleanup. Prove that admitted steps simulate Reflect's semantics
until an explicitly specified host suspension or termination, and that no transition acquires
ungranted authority or manufactures a cross-heap reference. Existing Lean scaffolding is not
a completed proof of these properties; each new obligation needs an explicit proof status.

Measure cold load/verification time, optional source-compilation time, warm-call latency,
bridge/IPC cost, per-context memory and scheduler responsiveness. Report the configured limits
and worst observed boundary-return latency under adversarial workloads, not just throughput.
No Lua comparison, browser mock or successful hello-world establishes isolation or an
unspecified performance threshold.

## 12. Delivery and open decisions

- **RSC-25 [Proposed]** Develop outside the self-hosting critical path:

1. **Specify:** settle the admission profile, copy/handle contracts, context transitions,
   resource cost model and host-visible outcomes. Define negative tests before claiming a
   sandbox.
2. **Standalone reference:** isolate two runtimes, run identical ordinary modules, enforce
   limits and denied authority, and demonstrate bounded cancellation and complete teardown.
3. **Embedding:** add the Reflect facade, typed capability adapters, callbacks and lifetime
   tests. Optional source compilation follows only with its separate compile-time sandbox.
4. **Browser experiment:** implement an external Firefox-fork host behind explicit opt-in,
   with OS containment, complete script-policy enforcement, a small non-reentrant DOM subset
   and lifecycle/DevTools integration. Do not market this as upstream browser support.
5. **Optional profiles:** add verified dynamic code, broader Web APIs, inline source or compiled
   guest tiers only after preserving the same ABI, authority and accounting contracts.

Register implementation/proof status under TST-02/TST-06. Do not label the pre-verifier runtime
a sandbox for hostile code, or require this work for R0, the bootstrap fixpoint or v1.0.

**[Open]** Exact facade/API names; descriptor placement and protocol versioning; copy-schema
registration; concrete cost schedules and supported quota ranges; resumable-operation details;
and the Firefox loader registration, process/broker integration and initial Web API allowlist.
These must be settled for a supported preview, not left as implementation-dependent security
behavior. The core direction is not open in this draft: ordinary typed Reflect, isolated
runtime/heaps, the same Reflect module ABI and an explicit, optional browser boundary.

## 13. Prior art and platform specifications

- [Lua reference manual](https://www.lua.org/manual/5.4/manual.html): embedding and independent
  interpreter states, versus coroutines sharing a state. A hosting precedent, not a dependency
  or a source of Reflect's language semantics.
- [HTML script processing](https://html.spec.whatwg.org/multipage/scripting.html#the-script-element):
  current script kinds and inert data blocks. A ReflectScript loader would be an explicit fork
  extension, not existing HTML support.
- [Content Security Policy](https://w3c.github.io/webappsec-csp/): executable-content restrictions
  that a new runtime must integrate with rather than bypass.
- [Firefox process model](https://firefox-source-docs.mozilla.org/dom/ipc/process_model.html):
  privileged parent, sandboxed content and process-selection boundaries.
- [Web IDL](https://webidl.spec.whatwg.org/): Web API types and conversion contracts; it does not
  by itself implement Reflect bindings, principal checks or sandbox isolation.
