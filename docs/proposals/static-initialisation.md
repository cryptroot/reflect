# Proposal: Ordered Static Initialisation

Guarantee the order of dependent static initialisers, within and between types, including types
in other modules. Keep lazy initialisation as the default. Add opt-in named dependencies and an
optional before-main phase. An unsafe cycle must fail, not expose unfinished static storage.

This feature is not implemented or assigned a release. All rules here are **[Proposed]**.
They do not amend the baseline [language rules](../type-system.md), [VM rules](../vm.md),
[grammar](../grammar.md) or [module format](../bytecode.md).
Conventions: [architecture.md](../architecture.md) section 0.

## 1. Existing guarantees and the missing contract

Reflect already specifies textual order for static field initialisers and `static { }` blocks
(MEM-06). VM-07 specifies lazy initialisation, superclasses first, once per run-time type or
generic instantiation. It also permits recursive initialisation requests to see default values.
This last rule can expose `null` in a non-null static field.

The existing implementation and tests establish the baseline, not this proposal:

| Evidence | What it covers |
|---|---|
| [RuntimeType.initialize](../../stage0/src/reflect/stage0/vm/RuntimeType.java) | VM0's initialisation entry point and its existing recursive-request behaviour |
| [init.rfla](../../tests/bytecode/run/objects/init.rfla) | First active use, superclass order, once-only execution and the main type before `main` |
| [reentry.rfla](../../tests/bytecode/run/objects/reentry.rfla) | Recursive calls observe `A.x = 0` before the initializer assigns `1` |
| [MEM-06](../type-system.md#6-classes-interfaces-members-mem) and [VM-07](../vm.md#7-class-initialization) | The current source and VM contracts |

Java does not require a `static { }` block for the motivating example. Static field initialisers
can allocate objects and call instance methods. JLS sections
[12.4.1](https://docs.oracle.com/javase/specs/jls/se25/html/jls-12.html#jls-12.4.1) and
[12.4.2](https://docs.oracle.com/javase/specs/jls/se25/html/jls-12.html#jls-12.4.2) specify textual
order, but also permit recursive requests to proceed before initialisation finishes. The problem
is not a general ban on reference types. It is unsafe recursion and the absence of an explicit
application-level order between otherwise independent types.

## 2. The local guarantee

- **INI-01 [Proposed]** Within one type, execute static field initialisers and `static { }`
  blocks in textual order. Finish evaluating and storing one field's value before evaluating
  the next initialiser. Do not reorder fields to satisfy dependencies. If an operation fails,
  do not execute later initialisers.

Assume `SomeType` has a normal constructor and the instance method shown returns `SomeOtherType`:

```reflect
@Initialisation
class Values {
    public static SomeType someObject = new SomeType();
    public static SomeOtherType otherObject =
        someObject.nonStaticFunctionReturningClassOrStruct();
}
```

The required sequence is:

1. Complete `new SomeType()` successfully.
2. Store the resulting reference in `someObject` and mark that field ready.
3. Read `someObject` and call its instance method.
4. Store the returned value in `otherObject` and mark that field ready.
5. Complete `Values` initialisation before the triggering external use proceeds.

The same order applies when `SomeOtherType` is a struct. This is run-time execution, not
compile-time constant evaluation. Allocation and instance calls are permitted.

The guarantee is conditional on successful completion, not a promise that arbitrary code cannot
throw or loop forever. A callback that reads an unfinished static field fails under section 4.
There is no requirement to wrap these declarations in a `static { }` block. `final` is optional
for ordering; it can prevent later reassignment, but does not make the referenced object immutable.

## 3. An opt-in type marker

- **INI-02 [Proposed]** Introduce a compiler-recognised type annotation, provisionally named
  `reflect.core.Initialisation`. Its elements are `Class<?>[] after`, defaulting to an empty
  array, and `boolean startup`, defaulting to `false`. Its presence opts the type into checked
  initialisation, even when both elements have their default values. The marker is not inherited.

```reflect
@Initialisation
class Provider {
    public static final SomeType someObject = new SomeType();
}

@Initialisation(after = { Provider.class }, startup = true)
class Consumer {
    public static final SomeOtherType otherObject =
        Provider.someObject.nonStaticFunctionReturningClassOrStruct();
}
```

`Provider` must finish successfully before any field initialiser or static block belonging to
`Consumer` starts. With `startup = true`, `Consumer` and its prerequisites must also finish before
the entry type is initialised for `main`.

These are illustrative annotation spellings, not additions to the current grammar. Reading a
dependency type token from metadata must not itself execute that type's initialiser.
The marker applies only to types that can own run-time statics under the baseline language rules.
It orders static initialisation, not individual instance constructors or arbitrary method calls.

An ordinary read of `Provider.someObject` already requests `Provider` initialisation under VM-07.
The explicit dependency adds an earlier boundary: it precedes *all* of `Consumer`'s initialiser,
including side effects that appear before that read, and can be checked without executing it.

## 4. Ready fields, not default storage

- **INI-03 [Proposed]** Checked initialisation distinguishes allocated storage from a ready
  field. A field becomes ready after an explicit assignment successfully completes its store,
  whether from its declaration initialiser, a static block or permitted helper code. Before
  then, a read must fail, even if the storage contains a representable default such as `0` or
  `null`. Apply this rule to reads through helpers, constructors and reflection, not only direct
  source references. Existing final-field store restrictions still apply (BC-23).

Within the current initialiser, reads of earlier ready fields and calls to the current type's
methods are allowed. Constructing the current type is also allowed. These operations do not
claim that the whole type is ready; any static reads they perform remain checked.

```reflect
@Initialisation
class Broken {
    public static final SomeOtherType otherObject = build();
    public static final SomeType someObject = new SomeType();

    private static SomeOtherType build() {
        return someObject.nonStaticFunctionReturningClassOrStruct();
    }
}
```

`build()` reads `Broken.someObject` before its assignment. Diagnose this statically when proven;
otherwise fail at that read with a provisional `UninitialisedStaticError`. Do not invoke the
instance method with a default-null receiver. Moving `someObject` above `otherObject` repairs the
order; adding an inter-type dependency does not reorder these fields.

A field intentionally left at a legal default becomes ready when the whole type completes, not
when storage is allocated. To read that default during checked initialisation, write an explicit
initialiser, such as `static int count = 0;`. A non-null field still requires a valid assignment
before successful completion. A read-modify-write operation is also a read and needs a ready field.

Readiness does not freeze a mutable field. After initialisation, normal mutation and thread-safety
rules apply. This proposal does not prevent constructor escape or prove the invariants of an
arbitrary object graph.

## 5. Named dependencies and visible cycles

- **INI-04 [Proposed]** `after = { A.class, B.class }` requires successful completion of both
  types before the annotated type's own initialiser starts. Retain the superclass-first rule:
  initialise the superclass, then named prerequisites in listed order, recursively, then the
  type's own textual initialisers. A prerequisite already completed is not run again.

Use a directed graph with an edge `prerequisite -> dependent`. Include superclass edges as well
as explicit `after` edges. Dependencies are transitive. A shared prerequisite in a diamond runs
once. List order makes traversal repeatable, but does not override an edge discovered recursively.
There is no process-wide total order among unrelated lazy types.

Cross-module references must name accessible types in declared module dependencies. A type-level
edge does not initialise every type in that module. File order, module mapping order and linker
input order do not establish an initialisation dependency.

- **INI-05 [Proposed]** Reject a declared cycle, including a self-dependency or a conflict with
  superclass order. The compiler rejects cycles visible in its compilation inputs. The loader
  or AOT linker validates the resolved prerequisite closure before executing that chain, so
  separately compiled modules cannot bypass the check. Report the full cycle and its edge sites.

For example, `A after B` and `B after A` are an error, not a priority tie. No initialiser in that
rejected chain may execute. This preflight applies to the resolved declared graph; it does not
claim to discover every call, callback or reflectively selected type in arbitrary code.

## 6. Hidden cycles and failure

- **INI-06 [Proposed]** Enter a checked initialisation context before starting a marked type's
  prerequisites. Types newly initialised to satisfy active uses in that context also use checked
  initialisation for that attempt, even if unmarked. An unmarked prerequisite already completed
  remains completed; no new promise is made about its past initialisation or internal invariants.

Record an active initialisation stack. If initialisation of `A` starts `B`, and an active use in
`B` requests unfinished `A`, fail with a provisional `InitialisationCycleError`. Include the path,
such as `A -> B -> A`, and the requesting operation. Fail even if the requested field of `A`
has already been assigned: completing `A` and consuming one of its fields are different contracts.

Re-entry into the topmost type on the initialisation stack is the local case in section 4,
including calls through helper methods whose types have already finished initialisation. It
still cannot read an unready field. A request to an earlier stack entry is an inter-type cycle.
A baseline type already running when a checked context starts cannot count as a completed
prerequisite; a request back to it fails. Thus an unmarked helper cannot bypass the checked
contract by observing another running type's default storage. Initialisation chains that never
enter a checked context keep MEM-06/VM-07's existing behaviour.

- **INI-07 [Proposed]** A readiness or cycle violation irreversibly fails the offending checked
  attempt and the running types in the detected cycle. Catching its diagnostic inside user code
  cannot turn that attempt into success. A dependent type must fail if a prerequisite fails; its
  own initialiser must not start. Do not retry failed initialisers implicitly.

Keep MEM-06's exception policy: an ordinary exception is wrapped in `ExceptionInInitializerError`
at first use; an error reaches first use unchanged. Later uses receive a new
`ExceptionInInitializerError` retaining the recorded cause. The proposed readiness and cycle
diagnostics are errors for this purpose; their public names remain provisional.

Failure does not roll back completed prerequisites, heap mutations, IO or other earlier side
effects. Partially stored fields must not become externally usable as a successful type. This is
not a transaction; see the separate [transaction proposal](intent-contracts-and-transactions.md).

## 7. Optional before-main initialisation

- **INI-08 [Proposed]** `startup = true` registers an explicit start-up root in module metadata.
  After resolving the application's boot module graph, the launcher collects those roots without
  initialising every type. Validate their declared prerequisite closure, then run them on the
  launch thread through the same initialisation mechanism used for lazy first use.

The launch sequence is:

1. Load and link enough metadata to resolve the boot module graph and start-up roots.
2. Validate declared dependencies, including the entry type as the final start-up node.
3. Initialise the start-up roots and their prerequisites successfully.
4. Initialise the entry type, then invoke `main`.

Treat every other start-up root as a prerequisite of the entry type. If the entry type also has
`startup = true`, merge it into that final node rather than scheduling it twice. A root that needs
the unfinished entry type creates a phase cycle: reject a declared edge during preflight, or fail
an early dynamic active use. Do not initialise the entry type ahead of the promised phase boundary.

Visit otherwise unrelated roots in stable module-identity and qualified-type-name order, not file
discovery order. Applications that need a semantic order must declare an edge rather than depend
on that tie-break. An active use can initialise a later root early only if its prerequisites are
satisfied; its scheduled visit then does nothing.

If any root fails, do not invoke `main`; report the failure and return a failing process status.
Types outside the root dependency and active-use closure remain lazy. A later plugin layer does
not retroactively add roots to the boot phase. A plugin activation phase would need its own
contract and is not included here.

## 8. Type identity and enforcement

- **INI-09 [Proposed]** Preserve per-instantiation statics (GEN-02, VM-07). Each closed generic
  type has separate state, ready fields and dependencies. Dependency tokens must name exact
  run-time types, including type arguments and layer identity; an open generic definition cannot
  mean every possible instantiation. Reject `startup = true` on an open generic declaration in
  the first subset. Reading a `const` field still does not trigger initialisation (Q98).

- **INI-10 [Proposed]** Enforce the contract in the VM and module verifier, not only in a source
  annotation processor. Record dependency tokens, start-up roots and sufficient field-readiness
  information in versioned, semantically required metadata. Hand-written bytecode, reflective
  access, generated code and optimised code must not bypass the checks. Reject an unsupported
  checked contract rather than ignoring an annotation or treating allocated storage as ready.

The metadata and store protocol must also support unmarked types newly initialised inside a
checked context. If an older module lacks information required for that protocol, reject its
participation with a compatibility diagnostic; do not silently fall back to default-value reads.
No opcode value, flag bit or metadata table number is reserved by this draft.

- **INI-11 [Proposed]** The interpreter, JIT, AOT code and boot images must preserve the same
  order, failures and observable effects. Pre-running an initialiser is permitted only under
  BOOT-13/HR-08's existing observational-equivalence restrictions, not because it has this marker.
  Do not replay a completed initialiser or change its dependency contract through hot reload.
  Preserve layer lifetimes and the prohibition on parent-to-child references (VM-15).

The first implementation can use Reflect's existing single-threaded execution model. Before
enabling this contract with threads, specify owner/waiter behaviour, safe publication and a
wait-for graph that detects cross-thread initialisation cycles. Blocking on each type alone is
not sufficient. These are delivery gates under the [threading proposal](threading.md), not a
claim that this draft solves arbitrary deadlocks, user-created waits or non-terminating code.

## 9. Why dependencies instead of priorities or a marker interface

- **INI-12 [Proposed]** Use named prerequisites as the semantic contract. Do not add numeric
  priorities or use interface inheritance to encode initialisation scheduling in this feature.

| Alternative | Reason not to use it as the contract |
|---|---|
| Numeric priority | `10` before `20` does not identify a required prerequisite; equal values and library composition still need dependency and cycle rules |
| Marker interface | A capability or subtype relation does not express which exact run-time type must finish first; it would also complicate value types and instantiations |
| Automatically sort all field reads | Arbitrary method calls, virtual dispatch, reflection and side effects prevent a general static dependency analysis; reordering would change source semantics |
| Only use `static { }` | Orders statements locally, but does not add a cross-type dependency, a before-main root or strict cycle handling |
| Only rely on first active use | Sufficient for many acyclic programs, including the motivating local example; it does not establish order before unrelated earlier side effects |

The proposed annotation is a marker *type* with compiler/VM meaning. It is not a base type that
application classes must implement. Large start-up workflows with IO, cancellation or recovery
can still use an explicit application bootstrap method instead of static initialisation.

## 10. Required conformance tests

The following are acceptance specifications, not passing tests of an implemented feature. Add
source-lowering tests and bytecode/VM tests before adoption. Keep the existing unmarked
[re-entry test](../../tests/bytecode/run/objects/reentry.rfla) unchanged as a compatibility check.
Use traces and constructor/method counters to verify sequence and once-only execution.

| Case | Required result |
|---|---|
| INI-T01: motivating two-field class example | Constructor completes and its result is stored before the instance call; both execute once |
| INI-T02: struct return instead of class return | Same order; the stored struct has the returned value |
| INI-T03: field, static block, field | Trace follows textual order, including side effects |
| INI-T04: own helper and singleton construction | Re-entry into the current type succeeds when it reads only ready fields |
| INI-T05: direct and helper-mediated forward reads | Compile-time diagnostic when proven; otherwise readiness error before observing a default |
| INI-T06: default-valued and explicitly assigned fields | Unassigned fields cannot be read early; an explicit `= 0`, static-block assignment or permitted helper assignment makes a field ready |
| INI-T07: declared `A after B after A` | Reject before any initialiser in that declared chain executes; report both edges |
| INI-T08: declared self-dependency | Reject with the self-edge identified |
| INI-T09: hidden initialisation cycle through an unmarked type | Cycle error with full active path; no default-value read |
| INI-T10: cycle reading an already assigned field | Still fail the inter-type cycle; field readiness is not type completion |
| INI-T11: diamond and repeated active uses | Shared prerequisite and each dependent run once |
| INI-T12: unused lazy marked type | No constructor, instance call or other initialiser side effect |
| INI-T13: start-up roots and entry-type trace | Prerequisites, roots, entry-type initialiser, then `main`; an entry root is not run twice |
| INI-T14: root uses the entry type early | Reject the declared phase cycle or fail the dynamic request; never run `main` |
| INI-T15: reversed source/module input order | Declared edges and root traversal order remain unchanged across modules |
| INI-T16: dependency conflicts with superclass order | Reject the combined graph before the affected chain runs |
| INI-T17: prerequisite throws, then later use | No dependent-body effects; preserve first-use and later-use error/cause policy; no retry |
| INI-T18: user catches a readiness/cycle diagnostic | The failed type cannot later become done or be used successfully |
| INI-T19: unmarked legacy re-entry outside checked context | Existing `reentry.rfla` trace is unchanged |
| INI-T20: reflection and hand-written/generated bytecode | The same unfinished read fails; metadata cannot be stripped to bypass the contract |
| INI-T21: closed generic instances and constants | Independent once-only state per instance; a constant read alone does not trigger lazy initialisation |
| INI-T22: incomplete older-module metadata | Explicit compatibility failure before unsafe participation, not legacy fallback |
| INI-T23: interpreter, JIT, AOT and eligible boot image | Equivalent traces, values and failures; no moved environment-dependent effects |
| INI-T24: before-main failure and later plugin load | Failed root prevents `main`; later layer does not rerun or expand the boot phase |
| INI-T25: future concurrent first uses and wait cycle | One owner, safe visibility after success, and cycle failure instead of an initialisation wait deadlock |

Before merging an implementation, run mutation checks in an isolated copy: swap the two stores,
remove a prerequisite edge, permit an unready read, ignore a dynamic back-edge, or run the entry
type before the roots. The corresponding tests must fail. Do not apply those mutations to the
working tree or run a full suite with a mutation present.

## 11. Adoption gates

This proposal deliberately makes the stronger contract opt-in. Adopting it requires an explicit
amendment to MEM-06/VM-07 for checked contexts, plus source, verifier, bytecode, reflection and
diagnostic specifications. Existing decided baseline rules remain unchanged by this draft.

Before implementation, settle the annotation and error names, the exact metadata encoding, the
verified field-assignment/readiness protocol and its cost, and the formal extension needed under
ARC-09. Before concurrent use, also settle the owner/waiter and cycle-detection protocol in
section 8. These integration details do not weaken the required order or permit default-value
fallbacks.