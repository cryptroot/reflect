# Reflect documentation

Reflect is a statically typed, object-oriented language with reified generics, reflection at run
time and at compile time, and a virtual machine that runs its own bytecode. This is the reference
documentation of the language, its virtual machine, its library and its implementation. Start with
the group that matches the question; each document states its own scope in its first paragraph.

## Reading the documents

Every rule has an ID such as `ARC-01`, which never changes meaning and is never reused. A rule
without a tag is normative. A rule tagged **[Proposed]** is a non-normative default
recommendation; an objection suspends that default until the issue is resolved. A rule tagged
**[Details proposed]** is normative in substance. Its exact forms, names, signatures and lowering
are proposed defaults, except for details named in the tag. A rule tagged **[Open]** has no resolved
normative rule. A paragraph that starts with *Rationale:* or *Note:* is not normative. The full
conventions are in [architecture.md](architecture.md) §0.

## The language

- [grammar.md](grammar.md): lexical structure, the EBNF grammar, operator precedence and
  ambiguities.
- [type-system.md](type-system.md): the static and dynamic rules of modules, types, null safety,
  numerics, statements, members, generics, exceptions, lambdas and unsafe code.
- [reflection.md](reflection.md): reflection at run time and compile time, annotations,
  generators, compile-time evaluation, analyzers, proxies, emit and hot reload.

## The library

- [stdlib.md](stdlib.md): what each standard module contains.

## Execution

- [bytecode.md](bytecode.md): the `.rflc` module format, the instruction set, verification and the
  `.rfla` assembly syntax.
- [vm.md](vm.md): the virtual machine `rfl`: loading, linking, the interpreter and the run-time
  services.
- [memory.md](memory.md): allocation, garbage collection, finalization and weak references.
- [jit-aot.md](jit-aot.md): the x86-64 backend, used ahead of time and by the JIT.

## The implementation and the project

- [architecture.md](architecture.md): design goals, principles, repository layout, components,
  build and Docker images, and the conventions for reading the documents.
- [bootstrapping.md](bootstrapping.md): how Reflect builds itself: stage0, VM0, R0, the fixpoint
  and the retirement of Java.
- [testing.md](testing.md): conformance, bootstrap, differential and fuzz tests.
- [formal-model.md](formal-model.md): Featherweight Reflect and the soundness proofs in Lean 4.
- [development.md](development.md): the contributor guide: environment, Docker jobs, branches,
  commits, tags and the stage0 tools.
- [roadmap.md](roadmap.md): the versions from v0.0.1 to v1.0.0 and their exit tests.
- [headroom.md](headroom.md): features that early decisions could rule out, and the cheap step
  that keeps each possible.
- [references.md](references.md): prior art, grouped by topic.

## Examples

- [examples.md](examples.md): code examples of the language, cited by the reference documents.

## Unscheduled proposals

These documents describe features that no release includes. Their rules are proposals; they do
not amend the reference documents above.

- [proposals/meta-analysis.md](proposals/meta-analysis.md): evaluates the proposals against the
  baseline and orders their implementation.
- [proposals/debugging-and-profiling.md](proposals/debugging-and-profiling.md): proposal for
  release-build performance profiling and a debugger.
- [proposals/entity-component-systems.md](proposals/entity-component-systems.md): proposal for
  first-class entity-component systems.
- [proposals/gpu.md](proposals/gpu.md): proposal for GPU access, Reflect-G and a GPU-resident
  interpreter.
- [proposals/intent-contracts-and-transactions.md](proposals/intent-contracts-and-transactions.md):
  proposal for method contracts and transactions.
- [proposals/reflectscript.md](proposals/reflectscript.md): proposal for sandboxed scripting and
  browser hosting.
- [proposals/rendering.md](proposals/rendering.md): proposal for platform-agnostic rendering, GUI
  and terminal UI.
- [proposals/shapes.md](proposals/shapes.md): proposal for reified structural shapes.
- [proposals/static-initialisation.md](proposals/static-initialisation.md): proposal for ordered
  static initialisation.
- [proposals/threading.md](proposals/threading.md): proposal for threads, atomics and lock-free
  semantics.
- [proposals/wide-arithmetic-and-simd.md](proposals/wide-arithmetic-and-simd.md): proposal for
  128-bit arithmetic and SIMD.
