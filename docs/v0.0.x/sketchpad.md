# v0.0.x sketchpad

Working document for v0.0.x: progress, housekeeping for the main documents, questions and
answers, and the engineering log. The plan is [README.md](README.md); the project-wide decision
log is [../sketchpad.md](../sketchpad.md).

- Branch `v0.0.x` was created from `research` at `6408e3d` on 2026-10-19.
- Inputs: [roadmap.md](../roadmap.md) (row v0.0.x), [bootstrapping.md](../bootstrapping.md),
  [bytecode.md](../bytecode.md), [vm.md](../vm.md), [testing.md](../testing.md),
  [formal-model.md](../formal-model.md), [headroom.md](../headroom.md).

## Progress log

| Stage | Content | Status |
|---|---|---|
| plan | README and this sketchpad | written 2026-10-19; Q45 to Q56 answered 2026-10-19; Q57 to Q62 asked 2026-10-19 and answered 2026-10-20; Q63 to Q71 asked and answered 2026-10-20; Q72 to Q74 asked and answered 2026-10-21; Q75 to Q79 asked and answered 2026-10-22; Q80 to Q86 asked and answered 2026-10-23; Q87 to Q92 asked and answered 2026-10-23; Q93 and Q94 asked and answered 2026-10-23; Q95 to Q105 asked and answered 2026-10-27; Q106 to Q111 asked and answered 2026-11-10; Q112 to Q119 asked and answered 2026-11-12; Q120 to Q129 asked and answered 2026-11-13; Q130 asked and answered 2026-11-13; Q131 to Q133 asked and answered 2026-11-20 |
| v0.0.0 | Docker environment, skeleton, Lean in Docker | done; Linux, PowerShell 7 and native Windows checks pass (D.3); tag `v0.0.0` on `7039022`, 2026-10-20 |
| v0.0.1 | encoding tables, constants, document test | done; `all` passes on Windows and Linux (D.4); tag `v0.0.1`, 2026-10-20 |
| v0.0.2 | model, writer, reader | done; `all` passes with 132 tests, 0 failures; tag `v0.0.2`, 2026-10-22 |
| v0.0.3 | assembler; suite runner for rejected files | done; `all` passes with 170 tests, 0 failures, and the `bytecode` job with 8 files, 0 failures; tag `v0.0.3`, 2026-10-22 |
| v0.0.4 | disassembler, round trip | done; `all` passes on Windows with 190 tests, 0 failures, and the `bytecode` job with 8 files, 0 failures, each file of `format/` round-tripped; the Linux run of Q53 is pending (D.5); tag `v0.0.4` on `0de78e4`, 2026-10-23 |
| v0.0.5 | VM0 loader and core interpreter | done; `all` passes on Windows with 221 tests, 0 failures, and the `bytecode` job with 29 files, 0 failures, the 19 programs of `run/core/` and `hello.rfla` among them; the opcode report lists 44 of the 159 R0 opcodes, all of later stages; the Linux run of Q53 is pending (D.6); tag `v0.0.5` on `6ea5055`, 2026-10-24 |
| v0.0.6 | VM0 objects and dispatch | done; `all` passes on Windows with 262 tests, 0 failures, and the `bytecode` job with 49 files, 0 failures, the 20 programs of `run/objects/` among them; the opcode report lists 31 of the 159 R0 opcodes, all of later stages; the Linux run of Q53 is pending (D.7); tag `v0.0.6` on `7c5cb72`, 2026-11-10 |
| v0.0.7 | VM0 arrays, strings and boxing | done; `all` passes on Windows with 281 tests, 0 failures, and the `bytecode` job with 70 files, 0 failures, the 21 programs of `run/arrays/`, `run/boxes/`, `run/enums/` and `run/strings/` among them; the opcode report lists 11 of the 159 R0 opcodes, all of later stages; the Linux run of Q53 is pending (D.8); tag `v0.0.7` on `d9a43b7`, 2026-11-11 |
| v0.0.8 | VM0 exceptions | done; `all` passes on Windows with 297 tests, 0 failures, and the `bytecode` job with 85 files, 0 failures, the 15 programs of `run/exceptions/` among them; the opcode report lists 7 of the 159 R0 opcodes, all of v0.0.9; the Linux run of Q53 is pending (D.9); tag `v0.0.8` on `2f9365a`, 2026-11-13 |
| v0.0.9 | VM0 reified types and generics; exit test | done; `all` passes on Windows with 381 tests, 0 failures, and the `bytecode` job with 101 files, 0 failures, the 9 programs of `run/generics/` and the integration test among them; the opcode report lists none of the 159 R0 opcodes; the Linux run of Q53 and the squash into `main` are pending (D.10, Q129); tag `v0.0.9` on `f071310`, 2026-11-27 |

## 0. Conventions

- Question IDs continue the sequence of [../sketchpad.md](../sketchpad.md) Part B, so no ID
  means two things.
- Status tags and rule IDs: [architecture.md](../architecture.md) §0.
- Dates use ISO 8601. Dated notes, decision history and engineering issues belong here, not in
  the README.
- When a question is answered, its answer is dated here, and the README states only the result.

## A. Housekeeping

### A.1 Changes the main documents need

These follow from the plan. Each is made in the stage named, or when its question is answered.

| Document | Change | When |
|---|---|---|
| [architecture.md](../architecture.md) §9 | a rule that every job runs in Docker on Windows and Linux hosts, Lean included, and that a host needs only Docker and git (README §5) | done in v0.0.0 |
| [architecture.md](../architecture.md) §3 | the layout gains `.gitattributes`, `docker/dev.ps1`, `docker/dev.sh`, `docker/ci.sh` and `tests/bytecode/` (README §6.1) | done in v0.0.0 |
| [bootstrapping.md](../bootstrapping.md) BOOT-10 | the package list gains `reflect.stage0.bytecode` and `reflect.stage0.tools` | done in v0.0.0 (Q47) |
| [bootstrapping.md](../bootstrapping.md) BOOT-11, BOOT-12 | one writer, written in stage0, instead of a Java port of a Reflect writer; the transliterator also prints `reflect.bytecode` | Q47 |
| [bytecode.md](../bytecode.md) | encoding tables, the R0 mark on opcodes, the canonical form, the `main` column and `.main`, the `.rfla` grammar, `RFA` codes, the Stack column of §5.1 | done in v0.0.1; the `RFA` codes and the Stack column in v0.0.3 (Q77, Q79) |
| [testing.md](../testing.md) §7 | the home of `.rfla` tests (`tests/bytecode/format`, `lib`, `run` and `invalid`) and the `RFA` form of `expect-error` | done in v0.0.3 (TST-13) |
| [bytecode.md](../bytecode.md) BC-03, BC-08, BC-11, §8.1 | names that are identifiers (Q83), `@` (Q82), brackets for the module itself and for a primitive's struct (Q81), `BYREF` only at the top of a signature (Q84), one member per name and signature (Q85), `.typeref` and `.memberref` (Q80), and the canonical text, BC-25 (Q86) | done in v0.0.4 |
| [type-system.md](../type-system.md) GEN-12 | brackets before a primitive's struct, and the module's own name before its own struct (Q81) | done in v0.0.4 |
| [testing.md](../testing.md) §7 | the round trip of each `.rfla` file in `test` (TST-09, TST-13) | done in v0.0.4 (TST-13) |
| [examples.md](../examples.md) §11.1, §11.2 | the hidden `$receiver` argument becomes the implicit `R` of BC-05 (A.2 item 3); the `.try` blocks become regions in label form, and calls into other modules state their signatures (A.2 item 9) | with [../sketchpad.md](../sketchpad.md) A.6 |
| [headroom.md](../headroom.md) and the rules its entries cite | an answered entry changes the owning rules and records where it went | done 2026-10-20 (Q57 to Q62) |
| [type-system.md](../type-system.md) MOD-03 | the module path supplies the module of `requires m` as the file `m.rflc` of exactly one directory (Q88) | done in v0.0.5 |
| [type-system.md](../type-system.md) NUM-05 | `String.valueOf` writes numbers in Java's text (Q87) | done in v0.0.5 |
| [bytecode.md](../bytecode.md) BC-04, BC-17 | the `i32` count of a 64-bit shift, and locals that start at zero (Q91) | done in v0.0.5 |
| [type-system.md](../type-system.md) NUM-04, DAT-09; [bytecode.md](../bytecode.md) BC-04; [proposals/meta-analysis.md](../proposals/meta-analysis.md) MA-01 | the canonical NaN, and *Went to* in MA-01 (Q92) | done in v0.0.5 |
| [testing.md](../testing.md) TST-01 | how `test` compares the output, the exit code and an uncaught exception (Q90) | done in v0.0.5 |
| [bytecode.md](../bytecode.md) BC-11, §3.1 | the flags `FINAL`, `SEALED` and `UNSEALED` (Q95), base types (Q96), and the rows of `Override`, `TypeSpec` and `Constant` (Q97 to Q99) | done in v0.0.6 |
| [bytecode.md](../bytecode.md) BC-04, BC-12, BC-14 | the slots that overrides fill (Q97), the null check of `call` (Q100), and stores to small fields (Q104) | done in v0.0.6 |
| [bytecode.md](../bytecode.md) BC-08, §8.1, BC-25 | `.typespec`, and the text of `.override`, of constants and of `TypeSpec` tokens (Q97 to Q99) | done in v0.0.6 |
| [type-system.md](../type-system.md) DAT-06, EXC-05, MEM-06, MEM-07 | `permits` at load (Q95), `AbstractMemberError` for instance members (Q101), errors in static initializers (Q102), and the default text of an object (Q103) | done in v0.0.6 |
| [vm.md](../vm.md) VM-04, VM-07, VM-13 | interface calls and defaults (Q97), errors in static initializers (Q102), and the load checks (Q95, Q96) | done in v0.0.6 |
| [bytecode.md](../bytecode.md) BC-04, BC-14 | `newarr`, the storage of elements, index checks and negative lengths (Q106), enum values and boxes (Q107), and type tests of value types (Q108) | done in v0.0.7 |
| [bytecode.md](../bytecode.md) §3.1, BC-08, §8.1, BC-25 | the `Constant` of an enum and its text (Q109) | done in v0.0.7 |
| [type-system.md](../type-system.md) EXC-05, TYP-03, MEM-07, NUM-05 | `NegativeArraySizeException` (Q106), unboxing to the exact type (Q107), `Object.equals` and the comparison of strings (Q110) | done in v0.0.7, with the negative length in NUL-07 |
| [testing.md](../testing.md) TST-01 | the `args` directive (Q111) | done in v0.0.7 |
| [type-system.md](../type-system.md) EXC-05, EXC-07, MEM-06 | the exceptions that VM0 raises (Q112), `Runtime.exit` and `finally` (Q114), no exit from a `finally` block (Q116), and later uses of a failed class (Q119) | done in v0.0.8 |
| [bytecode.md](../bytecode.md) BC-04, BC-14, BC-18 | `throw`, `rethrow`, `leave` and `endfinally`, the search of regions, and control at their bounds (Q115, Q116) | done in v0.0.8 |
| [vm.md](../vm.md) VM-06, VM-07, VM-20, VM-21 | the search (Q115), the state failed (Q119), the limit of frames (Q118) and the traces of VM0 (Q117) | done in v0.0.8, with the failures of loading and linking in VM-13 and VM-16 (Q112) |
| [bootstrapping.md](../bootstrapping.md) BOOT-04 | the limit of frames in place of the JVM's `StackOverflowError` (Q118) | done in v0.0.8 |
| [testing.md](../testing.md) TST-01 | `expect-throws` names the exact type (Q113) | done in v0.0.8 |
| [bytecode.md](../bytecode.md) BC-03, BC-11, §3.1, BC-24 | type parameters and their rows, with a name of their own in each owner (Q130), references to members of instantiations (Q120), which name a member that the type declares when the module defines it (Q133), the columns that the row of a generic type never fills (Q132), and `MethodSpec` rows, through which instructions name generic methods (Q121) | done in v0.0.9 |
| [bytecode.md](../bytecode.md) BC-08, §8.1, BC-25 | type parameters, numbers in the signatures of references (Q131), the count of a generic method and `.methodspec` (Q121) | done in v0.0.9 |
| [bytecode.md](../bytecode.md) BC-04, BC-05, BC-14, BC-15, BC-16 | `ldtype` and `getclass` (Q123), `box`, `unbox` and `castclass` of type parameters (Q124), `R` in frames (Q105), and `call.constrained`, `ldarga` and `ldloca` (Q126) | done in v0.0.9 |
| [type-system.md](../type-system.md) GEN-04, NUL-05, TYP-03 | type tests with wildcards (Q125), casts to type parameters (Q124) and the class objects of nullable types (Q123) | done in v0.0.9, with Q123 in NUL-01, and Q124 and Q125 in [bytecode.md](../bytecode.md) BC-04 and BC-14, as NUL-05 and GEN-04 state their rules already |
| [vm.md](../vm.md) VM-03, VM-17, VM-20 | instantiations, the type context of VM0 and `R` in frames (Q105) | done in v0.0.9, with the type arguments of a load in VM-13 (Q120) |
| [testing.md](../testing.md) TST-01, TST-13 | multi-module tests of `.rfla` (Q127) and the opcode check (Q128) | done in v0.0.9, both in TST-13 |

### A.2 Inconsistencies found while planning

1. GEN-12 spells primitives by struct name in `.rfla` (`reflect.core.Int32`), but ex §11.2 writes
   `int` (Q52).
2. BC-08 names type parameters by index (`!0`, `!!0`); ex §11.1 also uses names (`!!K`) (Q52).
3. ex §11.1 still passes the receiver class as a hidden `$receiver` argument after `ldtype`.
   BC-05 replaced this with the implicit `R` of `call`, and with `call.recv` and `ldrecv`.
4. BC-04 calls the operand of `ldstr` an index (`<n>`); BC-02 says heaps are referenced by byte
   offset. Fixed 2026-10-20 with Q67: `ldstr <str>` takes an offset into LITERALS.
5. The `Module` table of BC-11 has no column for the descriptor's `main` class, which VM-12
   reads. v0.0.1 adds the column and the `.main` directive. Fixed 2026-10-20 in v0.0.1.
6. BOOT-11 speaks of "a Java port of the writer". Under Q47 there is one writer.
7. TST-09 puts verifier rejections in hand-written `.rfla` files, but names no directory.
8. Two rule IDs have two definitions. LIB-03 is stated in architecture.md §6 and restated in
   stdlib.md §1. OPR-08 is split: type-system.md §10 gives its timing, and grammar.md §5 its
   token rule (Q56).
9. ex §11.1 and §11.2 call members of other modules in the short form, such as
   `call reflect.io.Console::println(reflect.core.Object?)` (Q69), and ex §11.2 writes
   exception regions as blocks (Q71). Found 2026-10-20 in v0.0.1.
10. README §7.7 makes VM0 check `permits` at load (v0.0.6), but BC-11 has no table that lists
    the permitted subtypes of a sealed type (DAT-06). Settle before v0.0.6: a `Permits` table, or
    a check that every subtype of a sealed type is in its module. Found 2026-10-20 in v0.0.1.
    Settled 2026-10-27 with Q95: no table; VM0 checks the module and the flags of each subtype of a
    sealed type.
11. A `MethodRef` states no `GENERIC` count unless it instantiates the method, so a `MemberRef`
    row with `GENERIC` that no `MethodSpec` names has no text. Settle with `MethodSpec` in
    v0.0.9. Found 2026-10-22 in v0.0.3 (Q78). Q80 keeps it for v0.0.9; until then `rfld`
    reports such a row. Settled 2026-11-13 with Q121: `max<1>(...)` names such a method, and
    `.methodspec` a `MethodSpec` row that no instruction names.
12. The reader accepts `TypeRef` and `MemberRef` rows that nothing in the module references, but
    `rfla` makes these rows only at their first use, so `rfld` cannot print such a module. Settle
    in v0.0.4: a rule of BC-24 that every such row is referenced, or a directive that declares
    one. Found 2026-10-22 in v0.0.3 (Q78). Settled 2026-10-23 with Q80: `.typeref` and
    `.memberref`.
13. BC-03 keeps the structs of primitives out of signatures, but the reader accepts a `TypeRef`
    row for `reflect.core.Int32` that an instruction or a base type names. In `.rfla` that name is
    the primitive (Q52), so only the brackets of Q76 can print the row. Settle in v0.0.4. Found
    2026-10-22 in v0.0.3 (Q78). Settled 2026-10-23 with Q81: brackets name the struct's row.
14. A name that equals a word the grammar takes at its place cannot be written there: a type in
    the global namespace named `record` or `final` after `.class`, or a parameter type named
    `scoped`. Settle in v0.0.4, when `rfld` must print every name. Found 2026-10-22 in v0.0.3.
    Settled 2026-10-23 with Q82: `@`.
15. The writer and the reader accept any UTF-8 string as a name, such as an empty type name or
    a type name with a dot, but `.rfla` spells only identifiers and dotted names. Found
    2026-10-23 while v0.0.4 was planned. Settled 2026-10-23 with Q83.
16. The reader accepts `BYREF` inside another type, such as an array of `ref int`, which `.rfla`
    cannot spell, since `ref` binds before suffixes. Found 2026-10-23 while v0.0.4 was planned.
    Settled 2026-10-23 with Q84.
17. Two fields of a type can share a name and a type, and two methods a name and a signature,
    so a reference cannot tell them apart. Found 2026-10-23 while v0.0.4 was planned. Settled
    2026-10-23 with Q85.
18. README §7.6 checks v0.0.5 with programs that print factorials, Fibonacci numbers and Collatz
    sequences, but the natives that turn numbers into text arrive in v0.0.7 (README §7.8 commit
    5), as boxing does. Found 2026-10-23 while v0.0.5 was planned. Settled 2026-10-23 with Q87.
19. BC-04 does not give the type of the count of a 64-bit shift, and BC-17 does not give the value
    of a local before its first store. VM0 needs both. Found 2026-10-23 while v0.0.5 was planned.
    Settled 2026-10-23 with Q91.
20. README §6.2 makes the argument of `Runtime.exit` the exit code, but no rule says whether the
    `finally` regions of EXC-07 run before the program ends, nor the collection and finalizers of
    MOD-09. VM0 ends the run at the call, as Java's `System.exit` and .NET's `Environment.Exit` skip
    `finally` blocks. Settle with `finally` in v0.0.8. Found 2026-10-24 in v0.0.5. Settled
    2026-11-12 with Q114: the run ends at the call, and no `finally` runs.
21. TST-01 compares the type of an uncaught exception with `expect-throws`, but does not say whether
    a subtype of the type named matches, as `catch` does. The faults of v0.0.5 have no hierarchy, so
    `test` compares qualified names. Settle with the exception classes in v0.0.8. Found 2026-10-24 in
    v0.0.5. Settled 2026-11-12 with Q113: the exact type.
22. No rule says what a class with base 0 extends, and `TypeDef.base` holds one type, so an
    interface has no way to state the interfaces that it extends, although the grammar gives
    `extends` to every kind. Found 2026-10-27 while v0.0.6 was planned. Settled 2026-10-27 with Q96.
23. A `Constant` of an enum holds its value "as its backing type" (§3.1), but the reader does not
    know the backing type of an enum of another module, so it can neither decode such a value nor
    check that it is minimal. Settle in v0.0.7, with enums. Found 2026-10-27 while v0.0.6 was
    planned (Q98). Settled 2026-11-10 with Q109: the blob starts with the code of the backing
    type, which the text states before the value.
24. EXC-05 raises `AbstractMemberError` only for an unimplemented static abstract, but VM-04 puts
    the stub that throws it in abstract instance slots too. Found 2026-10-27 while v0.0.6 was
    planned. Settled 2026-10-27 with Q101.
25. A `TypeSpec` row that no column, signature or instruction names has no text, as Q80 found for
    `TypeRef` and `MemberRef` rows. Found 2026-10-27 while v0.0.6 was planned. Settled 2026-10-27
    with Q99: `.typespec`.
26. README §7.7 makes frames record the receiver class `R` of static calls in v0.0.6, but no
    instruction reads `R` before v0.0.9, so no test can check it. Found 2026-10-27 while v0.0.6 was
    planned. Settled 2026-10-27 with Q105.
27. No rule rejects a cycle of base types, such as `a.A extends a.B` and `a.B extends a.A`: the
    writer and the reader check the kind and the flags of a base of the module (Q96), but not the
    chain, and VM0 loads each base before its class, so it recurses until its stack overflows, and
    reports `reflect.core.StackOverflowError`. The JVM throws `ClassCircularityError`. Settle before
    v0.1, where `rflc0` writes modules: a rule of BC-11 for bases of the module, and a
    `TypeLoadError` for a cycle through another module. Found 2026-11-10 in v0.0.6.
28. EXC-05 lists no exception for a negative array length, which `newarr` must throw (README
    §7.8). Found 2026-11-10 while v0.0.7 was planned. Settled 2026-11-10 with Q106:
    `NegativeArraySizeException`.
29. `callvirt` of a method of `reflect.core.Object` can reach a box, but a value type is no subtype
    of `Object` (TYP-02) and has no vtable, and no rule says which method such a call runs. Found
    2026-11-10 while v0.0.7 was planned. Settled 2026-11-10 with Q108 until v0.4: the method of
    `Object` runs, and structs settle how a value type overrides it.
30. README §7.9 lists the exceptions of EXC-05 that VM0 raises from v0.0.8, which commit 1 of v0.0.8
    adds to the stub `reflect.core`, but the list leaves out `AbstractMemberError` (Q101) and
    `NegativeArraySizeException` (Q106), which VM0 raises as faults since v0.0.6 and v0.0.7. Settle
    when v0.0.8 is planned. Found 2026-11-11 in v0.0.7. Settled 2026-11-12 with Q112: the stubs
    declare both, and `reflect.io.IOException`, which `Console.write` throws.
31. BC-03 makes `CLASS` name a reference type and `VALUETYPE` a value type, which the writer and the
    reader check for a type of the module, but no rule checks it for a type of another module. VM0
    reads the `TypeDef` row of a `VALUETYPE` type of another module for the storage of a field or a
    local (Q107), and stops for one that is no enum as for a struct, but it does not resolve a
    `CLASS` type there, so a field of an enum of another module that `CLASS` names starts at null.
    The CLR throws `TypeLoadException` for such a signature when it loads the type. Settle before
    v0.1, with item 27: a `TypeLoadError` when VM0 meets a type of another module of the other kind.
    Found 2026-11-11 in v0.0.7.
32. BC-04 names `leave`, `endfinally` and `rethrow` but does not say what they do, and no rule says
    how control enters and leaves a `try` or a handler, so neither VM0 nor `rflc0` knows whether a
    `ret` may stand in a `try`, or a `leave` leave a `finally` handler. Found 2026-11-12 while
    v0.0.8 was planned. Settled 2026-11-12 with Q116: CIL's rules.
33. README §7.9 maps the JVM's `StackOverflowError` to the Reflect one, but the JVM can throw it
    inside VM0's own code, such as the linking of a type, which it would leave half done, and the
    depth of an overflow changes with the JIT (D.6). Found 2026-11-12 while v0.0.8 was planned.
    Settled 2026-11-12 with Q118: a limit of 200,000 frames.
34. README §6.2 gave exit code 1 after a fault only until v0.0.8, and had VM0 print only the text of
    an uncaught exception, but Q118 keeps an overflow of the JVM's stack the fault of Q94, and Q117
    prints the frames and the causes too. Found 2026-11-13 in v0.0.8. Settled 2026-11-13: README §6.2
    states both.
35. A `Field` or `Method` row names a member of a type, but no rule says how a token names a member
    of an instantiation, such as the static field `count` of `Box<String>`, which is not that of
    `Box<String?>` (VM-03). Found 2026-11-13 while v0.0.9 was planned. Settled 2026-11-13 with Q120:
    a `MemberRef` whose parent is a `TypeSpec` of the instantiation.
36. NUL-01 makes `Class<String>` and `Class<String?>` two types, but no rule says whether `T?` has a
    class object of its own, nor which one `getclass` gives for a box. Found 2026-11-13 while v0.0.9
    was planned. Settled 2026-11-13 with Q123: `T?` has one of its own, and a box gives that of its
    value type.
37. `box` and `unbox` name value types and `castclass` names reference types (Q107, Q108), but a
    type parameter may stand for either, so generic code has no instruction for `(T) o`, nor for a
    `T` that it passes as an `Object?`. Found 2026-11-13 while v0.0.9 was planned. Settled 2026-11-13
    with Q124: CIL's `box` and `unbox.any`.
38. TYP-02 makes `C<T>` a subtype of `C<?>` for every `T`, value types included, but a value of a
    value type is no reference: an element of a `List<?>` whose argument is `int` reaches code that
    expects an `Object?` as an unboxed value on VM0, and as a value without a header on `rfl`. VM0
    runs type tests with wildcards from v0.0.9, but no member access through a wildcard type.
    Settle before v0.1, where `rflc0` first writes such access: the VM boxes such a result, the
    compiler boxes it after a test of the type argument, or `?` admits reference types only. Found
    2026-11-13 while v0.0.9 was planned (Q125).
39. README §7.10 tests `call.constrained` with `compareTo` when `T` is `int`, but VM0 runs no method
    of a value type before v0.4 (Q108), and the stub declares neither `Comparable<T>` nor a method
    of `Int32`. Found 2026-11-13 while v0.0.9 was planned. Settled 2026-11-13 with Q126:
    `Int32.compareTo` is a native of the stub.
40. README §6.3 makes a directory under `run/` one multi-module test, but `test` runs each file of
    `run/` as a program, and the integration test of §7.10 has two modules. Found 2026-11-13 while
    v0.0.9 was planned. Settled 2026-11-13 with Q127.
41. README §6.2 lets the opcode report fail nothing before v0.0.9, but does not say how it fails
    from then on, and a part of the suite never runs every R0 opcode. Found 2026-11-13 while v0.0.9
    was planned. Settled 2026-11-13 with Q128: the option `--cover-r0`.
42. `rfla` reads type parameters by name (Q52), but no rule says whether two type parameters of one
    owner may share a name, which then has two meanings. Found 2026-11-13 in v0.0.9. Settled
    2026-11-13 with Q130: no two share a name.
43. The signature of a reference to a member of an instantiation is the one that the member declares
    (Q120), so its `!n` name the type parameters of the parent's definition, but `rfla` reads a name
    there as a type parameter of the code that holds the reference (Q52): in `Pair<A, B>`,
    `ldfld B demo.Box<B>::item` gives `!1`, which `Box<T>` does not declare. Found 2026-11-20 in
    v0.0.9. Settled 2026-11-20 with Q131: such a name is an error.
44. Q120 keeps the row of a generic type out of code, bases, interfaces and `Override` rows, but no
    rule says whether a bound of a type parameter or the descriptor's `main` class may name it, and
    VM-12 runs `main` without type arguments. Found 2026-11-20 in v0.0.9. Settled 2026-11-20 with
    Q132: neither may.
45. The reader checks no `MemberRef` against the type of its parent, which another module defines,
    but a `MemberRef` whose parent instantiates a type of the module can name a member that the type
    does not declare, which `rfla` reports in the short form only. Found 2026-11-20 in v0.0.9.
    Settled 2026-11-20 with Q133: the writer and the reader reject it.
46. When VM0 loads a class (VM-13), it loads the base before it keeps the class. So a class whose
    base names it as a type argument, such as `m.Foo extends m.Base<m.Foo>`, recurses as the cycle
    of item 27 does, and the run ends with `reflect.core.StackOverflowError`, although the class is
    valid. An interface links after the class is kept, so `reflect.core.String implements
    reflect.core.Comparable<reflect.core.String>` of the stub loads. Settle before v0.1 with item
    27: a state of loading that type arguments see and bases do not would settle both. Found
    2026-11-20 in v0.0.9.
47. GEN-04 allows wildcards in nested type arguments. VM0 closes a type argument such as `m.Box<?>`
    as an exact type. Closing `?` stops VM0, so `instanceof m.Box<m.Box<?>>` and
    `newobj void m.Box<m.Box<?>>::new()` end with "VM0 does not run ? yet". Settle before v0.1,
    where `rflc0` first writes modules. Found 2026-11-26 in v0.0.9 (Q125).

## B. Questions and answers

Answer in chat, in the question prompts, or by editing the **Answer** lines.

### B.1 Batch 5: the v0.0.x plan (asked 2026-10-19)

**Q45. Integration branch.** Only `research` exists, and a version branch needs a branch to
start from and to merge into. *Recommendation:* create `main` from `research`; `v0.0.x` starts
at the same commit (`6408e3d`) and merges into `main` with a merge commit; `research` keeps the
design history. **Answer:** 2026-10-19: Recommendation rejected. `main` is still created from `research`, but version branches reach `main` by squashed merge, one commit per version (v0.1 is one commit, v0.2 is one commit), so `main` stays lean.

**Q46. Branches for stages.** *Recommendation:* one branch per version (`v0.0.x`) and an
annotated tag per finished stage (`v0.0.N`); a short-lived stage branch only when two stages
run in parallel. **Answer:** 2026-10-19: Accepted as recommended.

**Q47 (BOOT-10, BOOT-12). Is stage0's bytecode library R0-shaped Java?** `rflc` needs
`reflect.bytecode` in Reflect by v0.2 (ARC-11). If `reflect.stage0.bytecode` is R0-shaped Java
(BOOT-03), and uses only the facade and the `java.lang` types that the transliterator maps, the
transliterator prints `reflect.bytecode` from it. The format then has one implementation instead
of a Java one and a Reflect one. Costs: SHA-256 and the UTF-8 and UTF-16LE codecs are written by
hand, and the facade `reflect.stage0.lib` must exist from v0.0.2. *Recommendation:* yes.
**Answer:** 2026-10-19: Yes, as recommended.

**Q48 (BOOT-10). Java unit tests.** *Recommendation:* a small harness in `stage0/test` (an
annotation, a runner and assertions) instead of JUnit: there is nothing to download, and the
harness leaves with stage0 at v0.6. **Answer:** 2026-10-19: Accepted as recommended.

**Q49. `reflect.core` and `reflect.io` before the stdlib exists.** VM0 needs `Object`, `String`,
the exceptions and `Console` to run a program. *Recommendation:* hand-written `.rfla` stub
modules in `tests/bytecode/lib/`, with the native names of ex §2.11. v0.1 replaces them with
stdlib sources and keeps the native table. Types built into VM0 instead would bypass the loader,
which the stubs test. **Answer:** 2026-10-19: Accepted as recommended.

**Q50 (BC-19). Stack maps in `rfla`.** VM0 does not read them; the register form of `rfl` (VM-05)
and the verifier (BC-07) do. *Recommendation:* in v0.0.x, `rfla` stores `.stackmap` directives
as written and computes nothing; `rflc0` writes stack maps from v0.1; `rfla` learns to compute
them before `rfl` runs hand-written tests (v0.6). **Answer:** 2026-10-19: Accepted as recommended. In v0.0.x `rfla` stores `.stackmap` directives as written and computes nothing.

**Q51 (LEAN-04). The Lean toolchain in the image.** *Recommendation:* the Dockerfile pins the
Lean version and the SHA-256 of its release archive, downloads the archive with `curl`, checks
it, and unpacks it to `/opt/lean`, without elan. The image holds one version, so elan's
toolchain switching is not needed, and one download path is simpler to check behind a proxy.
The `lean` job fails if `formal/lean-toolchain` names another version. **Answer:** 2026-10-19: Accepted as recommended.

**Q52 (GEN-12, BC-08). Spelling in `.rfla`.** GEN-12 spells primitives by struct name
(`reflect.core.Int32`), and BC-08 names type parameters by index (`!0`, `!!0`); ex §11 writes
`int` and `!!K`. *Recommendation:* `rfld` prints the canonical spelling; `rfla` also accepts
primitive keywords and type-parameter names, so hand-written tests stay readable. Canonical text
is the fixpoint of the round trip. **Answer:** 2026-10-19: Accepted as recommended.

**Q53 (BLD-06, TST-05). Hosted CI.** The repository has no remote. *Recommendation:* once it has
one, a hosted Linux runner runs `docker/dev.sh all` on every push to a version branch. Until
then, the developer runs `all` on Windows and on Linux before each tag. **Answer:** 2026-10-19: Accepted as recommended.

**Q54 (LEAN-04). Editing Lean on Windows.** The Lean language server needs the toolchain, which
exists only in the image. *Recommendation:* a `.devcontainer/devcontainer.json` that opens the
repository in `reflect-build` with the VS Code Lean extension, added in v0.0.0. **Answer:** 2026-10-19: Accepted as recommended.

**Q55 (RM-03). Where VM0 ends in v0.0.x.** The roadmap's exit test passes at v0.0.5 (hello
world). *Recommendation:* continue to v0.0.9, so hand-written modules test the whole R0
instruction subset before `rflc0` can hide VM0 faults behind compiler faults. Alternative: end
v0.0.x at v0.0.5 and grow VM0 in v0.1 together with `rflc0`. **Answer:** 2026-10-19: Accepted as recommended; v0.0.x continues to v0.0.9.

**Q56. A job that checks the documents.** *Recommendation:* a `docs` job that checks relative
links, and that each cited rule ID has exactly one definition. Add it after the broken links of
[../sketchpad.md](../sketchpad.md) A.1 are fixed and LIB-03 and OPR-08 have one definition each
(each has two today, A.2 item 8). **Answer:** 2026-10-19: Accepted as recommended; the `docs` job is added after those fixes.

### B.2 Batch 6: headroom (asked 2026-10-19, answered 2026-10-20)

These come from [../headroom.md](../headroom.md) and bind in the stage named. An accepted answer
changes the owning rules, and the HR entry records where it went.

**Q57 (BC-02, BC-10; HR-01). Unknown content.** No rule says what a reader does with a section
or flag it doesn't know, so a minor version after v1.0 can't add a section that older readers
skip safely, nor a flag they are sure to reject. *Recommendation:* bit 31 of a section ID marks
the section ancillary. Readers reject a newer formatMinor, an unknown critical section and an
unknown flag bit, and skip an unknown ancillary section; the model keeps it as opaque bytes, so
the v0.0.2 rewrite check still holds. The writer stamps the lowest formatMinor its content
needs. DEBUG becomes ancillary, and an ancillary section that describes critical content starts
with that content's hash. Binding in v0.0.1 (commits 4 and 5). **Answer:** 2026-10-20: Accepted,
with four additions found in review: (1) a body held an index into the DEBUG line table (BC-17),
so a longer line table in one method shifted the indexes of later ones and changed CODE; DEBUG is
now keyed by method token, and critical content holds no source positions; (2) before v1.0 a
reader accepts only its own format `0.N`, since BC-10 let formats change freely but no rule said
which versions the v0.0.2 reader checks; (3) `.rfla` gets `.section <id> hex "..."`, so the round
trip covers unknown ancillary sections; (4) a DEBUG whose contentHash differs is treated as absent,
not rejected. DELTA becomes section 6 and DEBUG `0x80000001`. Rules: BC-02, BC-08, BC-10, BC-17,
BC-20, VM-21, IC-12.

**Q58 (BC-02, REFL-07, CMP-04; HR-02). What the content hash covers.** BC-02 hashes all
sections, so stripping DEBUG or moving a line changes the module's identity: a delta no longer
finds its base (REFL-07), and the build key of every module that reads it changes (CMP-04).
*Recommendation:* with Q57, the hash covers formatMajor, formatMinor, flags, and each critical
section as (ID, length, bytes) in directory order. A stripped module keeps its identity, and a
signature section can sign the hash. Binding in v0.0.2 (the writer). **Answer:** 2026-10-20:
Accepted, with additions from review: (1) every offset inside a section is relative to the section
it points into, since stripping DEBUG removes a directory entry and would move file offsets in
TABLES (required); (2) `reserved` moves before `sectionCount`, so the hash covers header bytes 4 to
27 and any later header field; (3) DEBUG lists each source file with its SHA-256, since two builds
that differ only in lines now share one contentHash; (4) CMP-04 also keys on the whole-file hashes
of the compiler, generators and analyzers, whose DEBUG reaches stack traces; CMP-04 did not list
the compiler before. A signature over contentHash does not cover DEBUG. Rules: BC-02, BC-22,
CMP-04, REFL-07.

**Q59 (BC-02, BC-10, BC-11, VM-13; HR-03, HR-04). Fixed-width rows and stated limits.** BC-10
doesn't say whether table columns are fixed-width or LEB128. LEB128 rows lose random access
(VM-13 decodes on demand) and leave no way to append a column; and no rule states a limit beyond
the 24-bit rows of a token. *Recommendation:* columns have fixed widths, and heap offsets,
tokens and row numbers are u32. TABLES gives each table's row count and row size; the size
follows from the table and the formatMinor, so the canonical form stays unique. In a module of
an earlier minor, a reader treats columns appended since as zero. LEB128 stays in blobs and
code. bytecode.md lists every limit (rows, heap and section sizes, code length, locals, stack
depth, parameters, exception regions), and the writer and `rfla` report a diagnostic instead of
writing a truncated module. Binding in v0.0.1 (commits 3 and 4). **Answer:** 2026-10-20: Accepted,
with three notes from review: readers check the stated row size, which is redundant for them but
lets tools skip tables; the zero value of an appended column means what modules meant before the
column existed; the limits add signature nesting depth (255) and identifier length (65,535 bytes),
and readers reject a module over a limit, so the limits bind every tool. Rules: BC-02, BC-10,
BC-11, BC-21, VM-09, VM-13.

**Q60 (VM-13, BC-07, REFL-03, REFL-07; HR-09). Final fields stay final.** No rule says which
code may store to a final field, and reflection reaches the private members of an opened
namespace (REFL-03). If a final can change, the JIT and AOT can't fold it; HotSpot still doesn't
trust instance finals by default, because reflection and deserialization may change them.
*Recommendation:* `stfld` on a final field only in a constructor of the declaring type, `stsfld`
on a static final only in its static initializer. VM0 checks this at load (v0.0.6 commit 7), the
verifier later (BC-07). `Field.set` on a final throws `IllegalAccessException` even with
`opens`, and hot reload never changes a final (REFL-07). v1 has no `with` expressions and no
`init` accessors; either would need its own rule. Binding in v0.0.6. **Answer:** 2026-10-20:
Accepted, with four additions from review: the recommendation restricted where a store occurs but
not which object it targets, so the target must be the constructor's own `this`; a class
constructor runs only on a new object, so no bytecode re-runs one on a finished object;
`ldflda` and `ldsflda` of a final outside its initializer give `ref readonly`; no instruction
stores a `const` field. A violation is a link error (`TypeLoadError`). TXN-13 already keeps
allocation and class initialization out of transactions, so rollback never restores a final.
Rules: BC-07, BC-23, VM-16, MEM-05, REFL-03, REFL-07, EXC-05, JIT-08, TXN-13.

**Q61 (OPR-04, BC-04, VM-02, DAT-01, DAT-02; HR-10). Boxes without identity.** `ceq.ref` and
Object-typed `==` compare identity (OPR-04), so a program can tell two boxes of one value apart,
and the VM can't cache, share or remove a box that a comparison might see. *Recommendation:*
`ceq.ref` on two boxes compares class and contents (primitives as `equals` does, struct fields
recursively); a box has no identity hash; constructing a `WeakReference` to a box throws. Boxes
stay immutable: `unbox` copies, and reflection can't set a box's fields; how `mutating` methods
meet interfaces (DAT-02) is settled by v0.4. The cost is a slow path when two references differ
and their static types admit boxes; the comment "identity, always" in ex §8.5 changes. Binding
in v0.0.6 (commit 5, `ceq.ref`) and v0.0.7 (commit 4, `box`). **Answer:** 2026-10-20: Accepted,
with one change from review: primitive fields compare by bit pattern, as JEP 401 does, not as
`equals` does. `equals` canonicalizes NaN (NUM-04), so two NaNs with different bits would be equal,
and sharing such boxes would change the bits a program reads. `WeakReference` is bounded
`T extends class`, and a box as referent or weak-table key throws `IllegalArgumentException`, as
does `Field.set` on a box. Consequence: C#'s mutable struct enumerator behind an interface has no
equivalent; struct iterators work through STM-04. Rules: DAT-09, BC-04, OPR-04, MEM-07, DAT-01,
DAT-02, VM-02, GC-05, REFL-03; ex §8.5.

**Q62 (NUL-07, NUL-05, BC-14, EXC-05; HR-11). Invariant reference arrays.** This reopens a
decided rule. Java made arrays covariant because it had no generics; Reflect has generics but
copies the covariance and its cost, a check of element type and nullability on every reference
store. *Recommendation:* reference arrays are invariant; covariant use goes through generic
methods, the `Array` base class and, later, a read-only covariant view. ex §2.10 and §7.8,
NUL-05, NUL-07, BC-14 and EXC-05 change. Adding covariance later is compatible; removing it is
not. Alternative: keep NUL-07 as decided. Binding in v0.0.7 (commit 2). **Answer:** 2026-10-20:
Accepted; reference arrays are invariant, nullability included. The array-store part of Q09 becomes
a static guarantee: a `String[]` is never seen as a `String?[]`. Review added the rules the
recommendation did not list (TYP-02, NUL-01, MEM-10, BC-07) and two consequences: a `String[]`
passed to `Object?...` becomes one element, and the compiler warns; and "adding covariance later
is compatible" holds only for a read-only covariant view, a new type, since covariant arrays would
change what existing array casts and type tests return (`o instanceof Shape[]` on a `Square[]`).
Rules:
NUL-07, TYP-02, NUL-01, NUL-05, MEM-10, EXC-05, BC-04, BC-07, BC-14; ex §2.10, §7.8.

### B.3 Batch 7: follow-ups to batch 6 (asked and answered 2026-10-20)

Q63 to Q65 were found while batch 6 was applied; Q66 follows from the answer to Q65.

**Q63 (RM-04; README §4, §8). How a version branch reaches `main`.** README §4 and §8 still said
"merge commit", but the answer to Q45 chose a squashed merge. **Answer:** 2026-10-20: `main` keeps
one squashed commit per version, as Q45 says. README §4 and §8 and RM-04 now say so.

**Q64 (REFL-07, VM-10). Hot reload and non-null fields.** A delta may add fields to existing
objects, which start at zero, so an added non-null reference field reads `null` in objects made
before the delta. **Answer:** 2026-10-20: Hot reload cannot guarantee null safety in v0; this is
acceptable for now. REFL-07, VM-10, NUL-04 and ex §10.6 record the hole, and headroom.md §8 lists
it with a way out (initial values carried in the delta). `rflc delta` warns about each such field
[Proposed]. Memory safety holds, since every dereference checks null.

**Q65 (LIB-04, MEM-02, MEM-03, DAT-02, DAT-09, STM-04). Default iterators.** LIB-04 gave
`ArrayList` a struct iterator, but MEM-03 has no explicit interface implementation, so one
`iterator()` could not return both a struct and an `Iterator<T>`. **Answer:** 2026-10-20: the
default iterators are structs that implement `Iterator<T>`. To make that consistent: an override
may return a value type that implements the base's return type, and `rflc` emits a bridge that
boxes it (MEM-02, BC-12), so MEM-03 stands; an interface member may be declared `mutating`, and
`Iterator<T>.next()` is, so generic code never mutates a read-only location (DAT-02, Swift's
rule); the boxes of a struct that implements such a member with a `mutating` method are ordinary
objects with identity, which `next()` updates in place (DAT-09, C#'s boxed enumerators), while
every other box keeps the rules of Q61; struct iterators arrive with structs in v0.4 (BOOT-02).
This replaces the consequence noted under Q61. Rules: LIB-04, MEM-02, BC-12, DAT-02, DAT-09,
STM-04, BC-04, VM-02, VM-13, GC-05, REFL-03; grammar.md §3.4; ex §2.9.

**Q66 (MEM-02, BC-12, SVD-05; LEAN-01). Covariant returns.** MEM-02 only proposed that overrides
may narrow return types, Q65 added struct returns through a bridge, and FR-core's `OverrideOk`
required the exact return type. **Answer:** 2026-10-20: cemented. An override implements the
member it overrides, and its return type may be any type derived from the base's: a subtype, or a
type that boxes or wraps into it. `virtual Object function()` can be overridden by
`override MyClass function()`, so derived types specialize their returns instead of returning the
base class. Applied as: MEM-02 [Decided] (parameters stay exact; get-only properties and indexers
narrow too, settable ones keep the exact type); BC-12 (a reference subtype fills the base slot
itself, since `Override` rows are explicit; boxing and wrapping use a bridge; loading checks the
return type against the method replaced, the nearest base one); BC-09 (narrowing a return type
breaks a subclass in another module that overrides with a wider one); VM-13; ex §2.5
(`Dog.newborn` returns `Dog` where `Animal.newborn` returns `Animal?`, and a widening override is
rejected); README v0.0.6 commits 3 and 7. FR-core follows FGJ: `OverrideOk` asks for a subtype,
and `formal/Reflect/Core/Examples.lean` checks that a narrowing override is accepted and a
widening one rejected; with the exact-type rule put back, that file fails to build.

### B.4 Batch 8: the opcode space (asked and answered 2026-10-20)

Found while the exact opcode table of v0.0.1 was written.

**Q67 (BC-04; README §7.2). The family ranges are too small.** README §7.2 puts every opcode
inside the ranges of BC-04. Counted with one opcode per typed variant, and with the refinements
of Q68, the instructions need 58 arithmetic opcodes (range of 48), 29 comparison (16), 45
conversion (32), 41 control (16), 21 array (8) and 18 reference opcodes (8). R0 alone needs 21
comparison and 33 control opcodes. Ranges mirrored behind `0xFE` still leave control, arrays and
references short. *Recommendation:* re-size the one-byte ranges, so that every unchecked
instruction outside references and unsafe code has one byte (202 opcodes), and put checked
arithmetic, checked conversions, `ldind`, `stind` and the unsafe instructions behind `0xFE`.
Alternatives: keep the ranges and move the rest of each family behind `0xFE`, which makes R0
instructions such as float comparisons two bytes long; or drop the fused branches other than
`i32`, as the JVM does. **Answer:** 2026-10-20: Accepted as recommended. BC-04 gives the new
ranges, and `ldstr` takes a `<str>` offset into LITERALS (A.2 item 4).

**Q68 (BC-04, NUM-03, BC-16). Refinements of the instruction set.** *Recommendation:* (1) no
instruction where signedness does not change the result: `ceq`, `beq` and `bne` exist over `t`
only, and stores over `i8 i16 i32 i64 f32 f64 ref`; (2) conversions only where bits change, 25
unchecked and 20 checked, and other pairs compose, which gives Java's result for a float
narrowed to `byte` (NUM-03); (3) `div.ovf.i32` and `div.ovf.i64`, since NUM-03 makes
`MIN_VALUE / -1` throw in checked code and BC-04 had no checked division; (4) `ldarga` and
`ldloca` in R0, since `call.constrained` takes a reference to the value (BC-16). **Answer:**
2026-10-20: All four accepted. BC-04 and README §7.10 apply them.

### B.5 Batch 9: the `.rfla` syntax (asked and answered 2026-10-20)

Found while the `.rfla` grammar of v0.0.1 was written.

**Q69 (BC-08, BC-03; README §6.3). What `.rfla` states about another module.** A `MemberRef`
row holds the member's full signature, with the `STATIC` flag and the return type, and a
signature says whether a named type is a value type (`CLASS` or `VALUETYPE`). README §6.3 wrote
`call reflect.io.Console::println(reflect.core.Object?)`, which states neither, and `rfla` cannot
tell an enum of another module from a class. *Recommendation:* the text states them, as CIL and
the JVM assemblers do: `call static void reflect.io.Console::println(reflect.core.Object?)`, a
field reference with its type, and `valuetype` before a value type. `rfla` accepts the short form
for members and types of the module it assembles, `rfld` always prints the full form, and `rfla`
reads no other module. Alternative: the short form everywhere, with `rfla` reading the referenced
modules from a module path. **Answer:** 2026-10-20: Accepted as recommended. README §6.3 and the
example of BC-05 use the full form (A.2 item 9).

**Q70 (GEN-12, MOD-05). Nested type names.** GEN-12 spells run-time types by qualified name, but
in `demo.zoo.Enclosure.Tag` nothing marks where the namespace ends, since MOD-05 only warns about
a type name that starts with a lowercase letter. *Recommendation:* the last dotted segment names
the top-level type, and `/` starts each nested type, as in CIL: `demo.zoo.Enclosure/Tag`. GEN-12
adopts the spelling, so one spelling still serves reflection, errors and `.rfla`. Alternative:
`/` in `.rfla` only. **Answer:** 2026-10-20: Accepted as recommended.

**Q71 (BC-08, BC-18; ex §11.2). Exception regions in `.rfla`.** ex §11.2 writes
`.try { ... } .catch !!1 { ... }`. Blocks force each handler to follow its `try`, so a module
with its handlers elsewhere has no block form and could not round-trip. *Recommendation:* the
label form only, one line per region: `.try L0 L1 .catch reflect.core.Exception L2 L3` and
`.try L0 L1 .finally L2 L3`; ex §11.2 changes with A.6 of [../sketchpad.md](../sketchpad.md).
Alternative: the label form and the block form. **Answer:** 2026-10-20: Accepted as recommended
(A.2 item 9).

### B.6 Batch 10: the v0.0.2 library (asked and answered 2026-10-21)

Found while v0.0.2 was planned.

**Q72 (BOOT-03, Q47; README §6.1). How the facade is built.** README §6.1 called
`reflect.stage0.lib` R0-shaped Java "so the transliterator can print" it, but BOOT-03 maps the
facade to `reflect.collections`, which v0.1 writes in Reflect. *Recommendation:* the facade has
R0-shaped members with the names of LIB-04 and delegates to `java.util`; the transliterator maps
it and does not print it; it has no iteration over maps, and every sort uses a total order, so no
output depends on hash order or sort stability (BOOT-05). Alternative: an array list and a hash
map written by hand, which need an unchecked cast to make a `T[]`, and R0-shaped Java has no such
cast. **Answer:** 2026-10-21: Accepted as recommended. README §6.1 and §7.3 say so.

**Q73 (BOOT-03, BOOT-10). Nullable types in stage0 Java.** BOOT-03 maps JSpecify's `@Nullable T`
to `T?`, but the image has no JSpecify, and jobs have no network. *Recommendation:* a `TYPE_USE`
annotation `reflect.stage0.lib.Nullable` with JSpecify's meaning; an unmarked type is non-null, as
in Reflect. Alternatives: JSpecify's jar in the image, or no marks until v0.2. **Answer:**
2026-10-21: Accepted as recommended. BOOT-03 and BOOT-10 name the annotation.

**Q74 (BC-03; README §7.3, §7.10). Signature codes in v0.0.2.** README §7.10 added `GENERICINST`,
`VAR` and `MVAR` in v0.0.9. *Recommendation:* the v0.0.2 codec handles every type code of BC-03
and checks its structural rules: `VOID` only as a return type, `WILDCARD` only as a type argument,
a `GENERIC` count of at least 1, defined kinds and flags, no primitive by its struct name, and a
depth of at most 255. `VAR` and `MVAR` indexes are checked where the type parameters are known:
before v0.0.9 no definition has any, and a `MemberRef`'s `MVAR` is checked against its own
`GENERIC` count. `INSTANTIATION` comes with `MethodSpec`. Alternative: the codes in the order that
VM0 needs them, with the reader rejecting the others until then. **Answer:** 2026-10-21: Accepted
as recommended. README §7.3 and §7.10 follow.

### B.7 Batch 11: the v0.0.3 assembler (asked and answered 2026-10-22)

Found while v0.0.3 was planned.

**Q75 (BC-11; README §7.4, §7.7). Tables for the directives of v0.0.3.** README §7.4 commits 2
and 3 assemble `.exports`, `.opens` and `implements`, but the v0.0.2 model has no `Export` or
`InterfaceImpl` table; README §7.7 added `InterfaceImpl` in v0.0.6, and no stage added `Export`.
*Recommendation:* v0.0.3 adds the two tables that its commits name, with their writer and reader
checks. `Constant`, `Override`, `TypeSpec`, `GenericParam` and `MethodSpec` stay in v0.0.6 and
v0.0.9; `rfla` parses their syntax and rejects it with one code until then. Alternatives:
`Export` only, with `implements` rejected until v0.0.6; or no new table. **Answer:** 2026-10-22:
Accepted as recommended. README §7.4 and §7.7 follow.

**Q76 (BC-08, BC-11, MOD-04). The module of a `TypeRef`.** A `TypeRef` row names its module
through a `ModuleRef`, but the grammar could not say which required module holds
`reflect.io.Console`, and `rfla` reads no other module (Q69). *Recommendation:* the scope is the
required module whose name equals the namespace or is its longest prefix at a dot; when no
required module matches, or the type is in another one, the text names the module in brackets, as
CIL does: `[reflect.core]reflect.meta.Type`, since LIB-01 puts namespace `reflect.meta` in
`reflect.core`. `rfld` prints the brackets only when the prefix rule gives another module, so the
round trip stays exact. Alternatives: brackets on every reference; a directive that maps a
namespace to a module. **Answer:** 2026-10-22: Accepted as recommended. BC-08, its grammar
(`ModuleScope`) and GEN-12 follow.

**Q77 (BC-04, BC-17; README §7.4). Stack effects.** Without `.maxstack`, `rfla` computes the
stack depth from the stack effect of each instruction, but no rule stated the effects, and
`rflc0` (v0.1) and the verifier (v0.7) need the same ones. *Recommendation:* a Stack column in the
opcode table of §5.1, with the effects in `Opcode`, which the document test compares in both
directions. README §7.4 states the computation: depth 0 at entry, 1 at a catch handler and 0 at a
finally handler; `leave` empties the stack; two paths into one instruction agree; unreachable code
does not count. Alternatives: the effects in code only; or `.maxstack` in every body.
**Answer:** 2026-10-22: Accepted as recommended. README §7.4 follows.

**Q78 (BC-08, UNS-02, MEM-10). Two gaps in the grammar.** The grammar could not express the
header flag `UNSAFE`, nor a reference to a `VARIADIC` method of another module, so `rfld` could not
print such a module. *Recommendation:* `.unsafe` sets the header flag, and a `MethodRef` may end
its types with `...`, as a `Param` does. A.2 records three more gaps for later stages.
Alternative: leave both to v0.0.4. **Answer:** 2026-10-22: Accepted as recommended. BC-08 and its
grammar follow (A.2 items 11 to 13).

**Q79 (CMP-02, TST-01; README §6.3). Assembler diagnostics.** *Recommendation:* `rfla` stops at
the first error, so a file in `invalid/` holds one `expect-error`. Codes are grouped by hundreds:
`RFA00xx` lexical, `RFA01xx` syntax, `RFA02xx` names, `RFA03xx` content. Content has one code for a
rule of the format, whose message names the rule, one for a limit of BC-21, one for syntax whose
table comes in a later stage, and one for a stack depth that cannot be computed. Lines and columns
count code points from 1, and a tab is one column. bytecode.md §8.2 lists the codes, and the
document test compares them with the code. Alternatives: every error, with recovery; one code per
rule of the format. **Answer:** 2026-10-22: Accepted as recommended. README §6.3 and §7.4 follow.

### B.8 Batch 12: the v0.0.4 disassembler (asked and answered 2026-10-23)

Found while v0.0.4 was planned. Q80 to Q82 settle A.2 items 12 to 14, and Q83 to Q85 the gaps
found then, A.2 items 15 to 17.

**Q80 (BC-08, BC-24; A.2 items 11, 12). Rows that nothing references.** The reader accepts a
`TypeRef` or `MemberRef` row that nothing in the module names, but `rfla` makes these rows only at
their first use, so `rfld` cannot print such a module. *Recommendation:* BC-24 gains a rule that a
column, a signature or an instruction names every such row, as with heap entries, and an
instruction names a `GENERIC` method only through a `MethodSpec`. Alternative: directives
`.typeref` and `.memberref` that declare a row. **Answer:** 2026-10-23: Alternative chosen.
`.typeref` declares a `TypeRef` row by its name, with the module in brackets where Q76 needs it,
and `.memberref` a `MemberRef` row by the full form of a `FieldRef` or `MethodRef`. `rfld` writes
them only for rows that no column, signature, instruction or other row names. A `GENERIC`
`MemberRef` still has no text, so A.2 item 11 waits for v0.0.9, and `rfld` reports such a row
until then.

**Q81 (BC-03, BC-08, GEN-12, MOD-03; A.2 item 13). The struct of a primitive in a token.** `rfla`
rejects a token that names `reflect.core.Int32`: without brackets the name is the primitive, which
needs a `TypeSpec` row (v0.0.6), and with brackets the signature check rejects it. The reader
accepts the `TypeRef` row, and in module `reflect.core` a token of the `TypeDef` row.
*Recommendation:* a primitive is always its code, in tokens as in signatures, so the writer and the
reader reject such a row and such a token. Alternative: accept the `TypeRef` row, and `rfla` and
`rfld` write it with brackets. **Answer:** 2026-10-23: Alternative chosen. A token may name the
`TypeRef` row of a primitive's struct, `[reflect.core]reflect.core.Int32`; a signature still names
the primitive by its code (BC-03). A follow-up question covered the module's own `TypeDef` of the
struct: brackets that hold the module's own name name a type of the module, and `rfld` writes them
only before a primitive's struct. A `requires` cycle is an error (MOD-03), so `rfla`, the writer and
the reader reject a module that requires itself, and the brackets keep one meaning.

**Q82 (BC-08; A.2 item 14). Names that are words of the grammar.** `.class record {` reads
`record` as the kind. `record`, `scoped` and `sealed` are contextual keywords (LEX-03), and
`annotation` and `i32` are not keywords in source, so valid source can give such names.
*Recommendation:* `@` before a name makes it a name, never a word of the grammar, as in C#. `rfld`
writes `@` before a type name or a module name of one segment that is a quoted word of §8.1, and
the document test compares its list with the grammar. Member, parameter and local names follow a
type, so they never need it. Alternative: a format rule that no global type and no module has such
a name, which rejects modules compiled from valid source. **Answer:** 2026-10-23: Accepted as
recommended.

**Q83 (BC-11; A.2 item 15). Names that are not identifiers.** The writer and the reader accept any
UTF-8 string as a name: an empty type name, `a b`, or a type name with a dot, which reads as a
namespace. *Recommendation:* a type, field, method, parameter, `MemberRef` and local name is an
`Ident` of §8.1, and a module name, a namespace and an `Export` target a `QName`. The empty name
stands only for namespace 0, a parameter without a name and an export to every module. Source
identifiers (LEX-02) and the `$` names of the compiler fit this rule. Alternative: a quoted form
for any name, as ILASM's `'...'`, with quoted segments in dotted names. **Answer:** 2026-10-23:
Accepted as recommended.

**Q84 (BC-03; A.2 item 16). `ref` inside another type.** The reader accepts `ARRAY` or `PTR` of
`BYREF`, but `ref` binds before suffixes in `.rfla`, so such a type has no text. A type argument, a
wildcard bound or a `ref` of `ref` can hold `BYREF` too, and no language gives such types.
*Recommendation:* `BYREF` stands only as a type that a signature lists (depth 1), as in CIL.
Alternative: parentheses in `.rfla`, such as `(ref int)[]`. **Answer:** 2026-10-23: Accepted as
recommended.

**Q85 (BC-11; A.2 item 17). Two members with one name and signature.** `rfla`, the writer and the
reader accept two fields of a type with one name and type, or two methods with one name and
signature. A reference names a member by them (Q69), so `rfld` would print a reference to the
second as one to the first. *Recommendation:* no two `Field` rows of a type have the same name and
type, and no two `Method` rows the same name and signature; `rfla` reports `RFA0301` at the second.
Overloads, and fields of one name with other types, stay valid, as in CIL. Alternative: names
unique per type, as in source. **Answer:** 2026-10-23: Accepted as recommended.

**Q86 (BC-08; README §7.5). The canonical text.** README §7.5 fixed the order, the indentation and
the numbering of labels, but not the form of operands, types and directives. *Recommendation:*
1. `.maxstack` in every body, since the binary holds it, so a body whose depth `rfla` cannot
   compute still round-trips.
2. Operands as the binary holds them: argument and local numbers; integers in decimal; `.section`
   IDs, `bits` and hex strings in uppercase hexadecimal; floats as the shortest decimal that reads
   back to the same bits, `inf`, `-inf`, and `bits` for NaN; strings with the escapes of §8.1, and
   `\u` for each code unit outside printable ASCII.
3. Types in full: primitives by struct name (GEN-12, Q52); `valuetype` before each value type in a
   signature, the module's own types too, and never in a token; member references in full form
   (Q69).
4. The order: `.module`, `.unsafe`, `.main`, `.requires`, one `.exports` or `.opens` per row, the
   classes by `TypeDef` row with nested classes after the fields and methods of their enclosing
   class, then `.source` in DEBUG order and `.section` by ID. In a body: `.maxstack`, `.locals`,
   then before each instruction its label, `.line`, with the path when the file changes, and
   `.stackmap`; the `.try` lines after the code, in the order of BC-18.
5. Labels `L0`, `L1` and so on, only at branch targets and region bounds, numbered in code order;
   one blank line before each top-level class and before the directives after the classes.

Alternatives: no `.maxstack` where `rfla` computes the same depth; non-ASCII characters in strings
as they are. **Answer:** 2026-10-23: Accepted as recommended. With Q80, `.typeref` and `.memberref`
follow the classes, before `.source`. BC-25 states the canonical text.

### B.9 Batch 13: the v0.0.5 interpreter (asked and answered 2026-10-23)

Found while v0.0.5 was planned. Q87 settles A.2 item 18, and Q91 item 19. Q92 follows an
instruction in chat on 2026-10-23: apply MA-01 of
[the meta-analysis](../proposals/meta-analysis.md) in v0.0.5.

**Q87 (NUM-05; README §7.6, §7.8; A.2 item 18). Numbers in the output of v0.0.5.** The programs of
v0.0.5 print numbers, but the natives that turn numbers into text arrive in v0.0.7.
*Recommendation:* the stub `reflect.core` gets `String.valueOf(int)` and `String.valueOf(long)` in
v0.0.5, with Java's signed decimal text. Programs check float results by comparisons and
conversions to `int`, so the default text of floats waits. Alternatives: `valueOf(float)` and
`valueOf(double)` too, with Java's text; or no numbers in v0.0.5, with programs that compare each
result with a constant and print a fixed string. **Answer:** 2026-10-23: First alternative
chosen. v0.0.5 adds `String.valueOf` of `int`, `long`, `float` and `double`. A float or a double
gets the text of Java's `Float.toString` and `Double.toString` from JDK 19: the shortest decimal
that rounds to the value, such as `0.30000000000000004`, `100.0`, `1.0E10`, `NaN`, `Infinity` and
`-0.0`. This fixes the default text of floats in the stdlib, which NUM-05 states. `char` and
`boolean` stay in v0.0.7.

**Q88 (MOD-03, MOD-01, VM-12; README §7.6). How VM0 finds a module.** README §7.6 makes the module
path a list of directories of `.rflc` files, but no rule says which file of a directory holds the
module that `requires m` names, or what a duplicate is. *Recommendation:* the file `m.rflc`, as
.NET probes for `name.dll`. Exactly one directory of the path holds it (MOD-03): none is a missing
module, and two are a duplicate. The module in the file is named `m`. A `requires static` module
that no directory holds is skipped, since it is optional at run time (MOD-01). VM0 resolves the
graph from the main module at start-up (VM-12), rejects a cycle, and reads only the modules that
the graph requires. MOD-03 states the rule for every tool. Alternatives: read every `.rflc` file of
each directory and index the modules by the names in their `Module` tables, as Java's module path
does; or the file name, with the first directory that holds it in place of a duplicate, as Java
does across directories. **Answer:** 2026-10-23: Accepted as recommended.

**Q89 (VM-12, VM-08, BOOT-04; README §6.2). Exit codes of `vm0 run`.** README §6.2 gives the result
of `main`, 1 after an uncaught exception, and 2 when a module cannot be read. It gives no code for
a module graph that does not resolve, a module without a `main` class or method, or code that VM0
cannot run: an instruction outside R0, or one before the stage that brings it.
*Recommendation:* 2 for all three, since VM0 cannot start or cannot run the module; VM0 prints the
reason after `vm0: `. 1 after an uncaught exception, and until v0.0.8 after a fault, with the type
and a message in the form of `Throwable.toString`, such as
`reflect.core.ArithmeticException: division by zero`. A native outside the trusted modules stays a
`TypeLoadError` (VM-08). Alternatives: a new code 3 for code that VM0 cannot run; or a
`TypeLoadError` at the use, which Reflect code could catch from v0.0.8 although `rfl` runs that
code. **Answer:** 2026-10-23: Accepted as recommended.

**Q90 (TST-01; README §6.2, §6.3). How `test` runs a program.** *Recommendation:* `test`
assembles the files of `lib/` first. It runs each file of `run/` on a new VM0 in the JVM of
`test`, with the modules of `lib/` as the module path, so the opcode counts need no file. Standard
output equals the `expect-output` lines, each followed by LF, byte for byte, and the value of a
directive is the text after its colon and one space; without `expect-output`, a program prints
nothing. The exit code is its low 8 bits, as Linux gives it, and equals `expect-exit`, or else 0,
or 1 with `expect-throws`. Standard error is not compared. The directives of a program stand only
in `run/`, as `expect-error` stands only in `invalid/`. After the counts, `test` lists the R0
opcodes that no program runs; the list fails nothing until v0.0.9 (README §8). Alternatives: a
child JVM per program that runs `vm0 run`, as a user does; or `expect-output` lines in order with
other lines between them, as LLVM's FileCheck allows. **Answer:** 2026-10-23: Accepted as
recommended.

**Q91 (BC-04, BC-17, BC-19, LIB-05; A.2 item 19). The count of a 64-bit shift, and a local before
its first store.** *Recommendation:* the count of `shl.i64`, `shr.i64` and `shr.un.i64` is an
`i32`, masked to 6 bits, as `Shiftable<T>` takes an `int` count (LIB-05) and as the JVM and CIL
do. Each local starts at the zero value of its type, 0, 0.0 or null, as CIL's `localsinit` does,
since a frame of BC-19 gives each local a verification type and has none for an unset local.
BC-04 and BC-17 state both. Alternatives: a read before the first store is invalid code, as in
the JVM, with a new verification type `TOP`; or an `i64` count for a 64-bit shift. **Answer:**
2026-10-23: Accepted as recommended.

**Q92 (MA-01; NUM-04, DAT-09, BC-04, WID-07). The canonical NaN.** MA-01 makes an operation that
returns a NaN return the canonical quiet NaN of its format, but gives no bits for `float` and
`double`. Java's arithmetic does not do this: in the build image, `0.0 / 0.0` gives
`0xFFF8000000000000`, and a NaN input keeps its payload (D.6). *Recommendation:* the positive
quiet NaN with payload 0, `0x7FC00000` for `float` and `0x7FF8000000000000` for `double`: Java's
`Float.NaN` and `Double.NaN`, the default NaN of AArch64 and RISC-V, and the positive quiet NaN of
WID-07. `add`, `sub`, `mul`, `div` and `rem`, and the conversions between `f32` and `f64`, return
it for every NaN result; `neg` changes only the sign bit; loads, stores, calls and boxes keep
every bit. NUM-04 states the rule, BC-04 and DAT-09 cite it, and MA-01 records where it went.
Alternative: the default NaN of x86, with the sign bit set (`0xFFC00000` and
`0xFFF8000000000000`), which x86 gives for an invalid operation such as `0.0 / 0.0` but not for a
NaN input with a payload; AArch64 and RISC-V then need a fix-up after every such operation.
**Answer:** 2026-10-23: Accepted as recommended.

### B.10 Batch 14: the stack of VM0 (asked and answered 2026-10-23)

Found while commit 11 of v0.0.5 was written. README §7.6 runs `main` on a thread with a large
stack, but gives no size, and no rule says what VM0 does when that stack overflows before v0.0.8.

**Q93 (BOOT-04; README §7.6). The stack of `main` on VM0.** VM0 makes two Java frames for each
Reflect call, `invoke` and `execute`. In the build image, the JVM's default stack of 1 MiB holds
about 2,000 such calls (D.6). *Recommendation:* 256 MiB, which holds at least 860,000 calls with
`-Xint` and 1,416,000 with the default JIT; an unbounded recursion fills it in 1.3 to 2.2 s. A
thread uses only the part of its stack that its calls reach. Alternatives: 1 GiB, at least
3,441,000 calls, but 5.4 to 8.0 s and 1 GiB of memory for each unbounded recursion; or 64 MiB, at
least 214,000 calls, with less room when `execute` grows in v0.0.8 and v0.0.9. **Answer:**
2026-10-23: Accepted as recommended.

**Q94 (BOOT-04, EXC-05; README §7.6, §7.9). An overflow of that stack before v0.0.8.** BOOT-04 maps
the JVM's `StackOverflowError` to the Reflect one, which v0.0.8 makes real. *Recommendation:*
until then it is a fault, as README §7.6 gives for the exceptions that VM0 raises later: VM0
prints `reflect.core.StackOverflowError: the calls fill the 256 MiB stack of VM0` and exits
with 1. VM0 catches the error at the bottom of the thread, after the JVM has unwound the stack,
so the report has room. Commit 11 adds it with the thread. Alternatives: the same fault with the
others in commit 13, while until then the Java error reaches the caller of `Vm.run`, so `vm0 run`
prints a Java stack trace and `test` stops at the file; or a stop with exit code 2, as for code
that VM0 cannot run, although on `rfl` the same program throws a `StackOverflowError` that it can
catch (EXC-05). **Answer:** 2026-10-23: Accepted as recommended.

### B.11 Batch 15: the v0.0.6 objects (asked and answered 2026-10-27)

Found while v0.0.6 was planned. Q95 settles A.2 item 10, Q96 item 22, Q99 item 25, Q101 item 24 and
Q105 item 26; Q98 leaves item 23 for v0.0.7.

**Q95 (DAT-06, BC-11, VM-13; A.2 item 10). How VM0 checks `permits`.** README §7.7 makes VM0 check
`permits` at load, but BC-11 has no table that lists the permitted subtypes of a sealed type. DAT-06
puts every permitted subtype in the module of its sealed type, and a module compiles as one unit
(MOD-01), so the subtypes that a module defines are the permitted ones. *Recommendation:* no
`Permits` table. When VM0 loads a type, each direct supertype that is `SEALED`, the base type or an
interface of its `InterfaceImpl` rows, belongs to the module of the type, and the type is `FINAL`,
`SEALED` or `UNSEALED`; a record and a value type count as final, since nothing extends them
(DAT-01, DAT-04). `UNSEALED` stands only on a type with a sealed direct supertype. A `TypeDef` row
holds at most one of `FINAL`, `SEALED` and `UNSEALED`, which the writer and the reader check. A
violation is a `TypeLoadError` at the load (VM-13). Alternatives: a `Permits` table, as Java's
`PermittedSubclasses` attribute, whose rows repeat what the `TypeDef` rows say; or a check of
`FINAL` only, which lets another module extend a sealed hierarchy. **Answer:** 2026-10-27: Accepted
as recommended.

**Q96 (TYP-02, BC-11; A.2 item 22). What base 0 means.** Every class of `run/core/` has base 0, but
no rule said what such a class extends, and from v0.0.6 `castclass` and `Object.toString()` need
every class to be an `Object`. `TypeDef.base` holds one type, so no rule said either how an
interface names the interfaces that it extends. *Recommendation:* base 0 has one meaning per kind. A
class or a class record with base 0 extends `reflect.core.Object`, as `class A {}` does in source;
only `reflect.core.Object` has no base class, and `extends reflect.core.Object` means the same as
base 0. An interface, an annotation type and a value type have base 0 and no base class.
`InterfaceImpl` rows list the interfaces that an interface extends, or that a class or a struct
implements, as CIL does. The base of a class is a class that is not `FINAL` and not a record: the
writer and the reader check a `TypeDef` base, and VM0 a `TypeRef` base when it loads the type.
Alternative: every class except `reflect.core.Object` names its base, as JVM class files and CIL do,
so the programs of `run/core/` gain `extends reflect.core.Object`. **Answer:** 2026-10-27: Accepted
as recommended, after a question in chat on how this meets structs. An interface gets no base and
does not become a class: TYP-02 makes every non-null reference type a subtype of `Object`, and a
value of an interface type is a reference to a class instance or a box. A struct stays outside
`Object` and its interfaces (TYP-02), lists them as `InterfaceImpl` rows, and reaches them through
`box` (DAT-01, TYP-03), which VM0 runs from v0.0.7. Only a concrete class or struct implements every
abstract member; a slot that stays abstract holds a stub that throws `AbstractMemberError` (VM-04).

**Q97 (BC-12, BC-25, VM-04, VM-18, MEM-02, MEM-03). Override rows and dispatch.** BC-12 makes
overrides explicit rows, but no rule said which rows a module holds for an interface member, which
slot a row fills when it names an override instead of the method that started the slot, or how VM0
chooses a default method. *Recommendation:* each `VIRTUAL` or `ABSTRACT` instance method starts a
slot, unless an `Override` row of its class names a method of a base class; then it fills that
method's slot, and a class method fills at most one such slot. A row names the method that source
overrides, an override included, as BC-09 assumes, so VM0 follows rows. A class has one row per
interface method that one of its methods implements (MEM-03), and an interface method that overrides
a method of a superinterface has one too. `callvirt` of a class method takes the slot from the
vtable of the receiver's class. An interface method goes to the nearest class, the receiver's class
first, with a row for it or for an interface method that overrides it; else to the one most specific
default of the receiver's interfaces. A row's implementation is a `VIRTUAL` or `ABSTRACT` instance
method of the row's class, and its overridden method is a `Method` row of another type or a
`MemberRef` with a `METHOD` signature, which the writer and the reader check. `rfld` writes the
`.override` lines of a method first in its braces, in row order (BC-25). Alternatives: rows that
name the method that started each slot, so that removing an intermediate override breaks no
subclass; or rows for class slots only, with interface calls found by name and parameter types, as
the JVM's itable does, against BC-12. **Answer:** 2026-10-27: Accepted as recommended.

**Q98 (MEM-05, META-07, BC-11, BC-25; A.2 item 23). Constant rows.** BC-11 gives the `Constant`
table one row per field, and `.rfla` lets any field take `= Constant`, but no rule said which fields
have a row, or what `ldsfld` of a `const` field does. META-07 keeps `static final` a run-time
constant. *Recommendation:* a field has a `Constant` row exactly when it is `CONST`. `ldconst` names
a `const` field and starts no class initialization (VM-07); `ldsfld`, `stsfld` and `ldsflda` of a
`const` field, and `ldconst` of another field, are `TypeLoadError`s when they link. v0.0.6 accepts
constants of `boolean`, the integers, `char`, `float`, `double` and `reflect.core.String`. An enum
waits for v0.0.7, since the reader cannot tell the encoding of an enum of another module (A.2 item
23); class references and read-only arrays wait for their stages. `rfld` writes `=` and the value in
the forms of BC-25 item 8: signed decimal for a signed type, unsigned decimal for an unsigned type
and `char`, `true` or `false`, a float as an operand, and a string with its escapes. Alternative:
rows for `static final` fields too, as Java's `ConstantValue` attribute gives, against META-07.
**Answer:** 2026-10-27: Accepted as recommended.

**Q99 (BC-03, BC-24, BC-25, Q80, Q81; A.2 item 25). TypeSpec rows.** *Recommendation:* a `TypeSpec`
row holds a type that a token names when no `TypeDef` or `TypeRef` row is that type: a primitive
(Q81), a nullable type, an array, an instantiation, a type parameter, an intersection or a pointer;
never a plain named type, `VOID`, a wildcard or `BYREF`, so each type has one token (BC-24). The
rows are sorted by their blobs. `rfld` prints the type, `valuetype` included, where the token
stands, and `.typespec` with the type for a row that nothing names, as Q80 gives `.typeref` (A.2
item 25). VM0 runs `NULLABLE` types in `castclass` and `instanceof` in v0.0.6, and stops at the
others until their stages. Alternative: `NULLABLE` types only in v0.0.6, with `RFA0303` for the
others until their stages, and one writer and reader rule per stage. **Answer:** 2026-10-27:
Accepted as recommended.

**Q100 (BC-06, BC-14, EXC-05). A null receiver of `call`.** *Recommendation:* `call` of an instance
method throws `NullPointerException` for a null receiver, as the JVM's `invokespecial` does. EXC-05
makes `e.m` on a null `e` throw, and BC-06 lets the compiler use `call` for non-virtual targets in
its own module, so the check must be in `call`. Until v0.0.8 it is a fault. Alternative: CIL's
`call`, which runs the method on a null receiver, with `callvirt` for every instance call on a
receiver that may be null, as C# writes it. **Answer:** 2026-10-27: Accepted as recommended.

**Q101 (VM-04, VM-16, EXC-05, Q89; A.2 item 24). The errors of v0.0.6.** *Recommendation:*
`NullPointerException` for a null receiver of `ldfld`, `stfld`, `callvirt` and `call` (Q100), and
for `castclass` of null to a non-null type (NUL-05); `ClassCastException` for a failed `castclass`;
`AbstractMemberError` for a call that reaches an abstract method, so EXC-05 gains instance members,
as VM-04 has them (A.2 item 24); and `TypeLoadError` for what an instruction finds when it links
(VM-16), such as `ldfld` of a static field or `newobj` of a constructor of an abstract class, for
two defaults that conflict, at the call, and for the load checks. VM0 exits with 2 for what it finds
in the values on the stack, such as a receiver of another class. All are faults until v0.0.8.
Alternatives: `InstantiationError` for `newobj` of an abstract class, as the JVM's `new` throws it;
or a conflict of two defaults as a `TypeLoadError` when the class loads. **Answer:** 2026-10-27:
Accepted as recommended.

**Q102 (VM-07, MEM-06, Q89). A fault in a static initializer before v0.0.8.** *Recommendation:* a
fault that is an exception, such as `ArithmeticException`, ends the run as
`reflect.core.ExceptionInInitializerError`, with the fault as its message, so a test with
`expect-throws` stays valid in v0.0.8. An error, such as `TypeLoadError` or `StackOverflowError`,
ends the run unchanged, as JLS 12.4.2 lets an `Error` pass. The class becomes failed (VM-07). MEM-06
and VM-07 gain the rule for errors. Alternatives: every fault becomes `ExceptionInInitializerError`,
errors included, as MEM-06 stated; or no wrapping before v0.0.8. **Answer:** 2026-10-27: Accepted as
recommended.

**Q103 (MEM-07, NUM-05, BOOT-05). The default text of an object.** *Recommendation:*
`reflect.core.Object` declares `public virtual String toString()`, whose default gives the qualified
name of the run-time type (GEN-12), such as `demo.zoo.Dog`, as .NET's `Object.ToString()` gives the
full name of the type, so the text depends only on the type (BOOT-05). `String.toString()` returns
the string, and `String.valueOf(Object?)` gives `"null"` for null and otherwise calls `toString()`.
MEM-07 states the default. Alternatives: Java's name, `@` and the identity hash in hexadecimal, with
hashes numbered in the order of first use; or no default before v0.1. **Answer:** 2026-10-27:
Accepted as recommended.

**Q104 (BC-04, VM-02). Stores to small fields.** BC-04 makes code narrow a `boolean`, `byte`,
`short` or `char` with `conv` before a store, but did not say what such a field holds after a store
of an `i32` that does not fit it. *Recommendation:* the field keeps the low 8 or 16 bits, as
`stelem.i8` and `stelem.i16` keep them for an element, and `ldfld` and `ldsfld` widen them by the
field's type: `byte` and `short` sign-extend; `boolean`, `ubyte`, `ushort` and `char` zero-extend.
Only hand-written code sees this, and VM0 then agrees with `rfl`, whose fields have those sizes
(VM-02). Alternatives: the field keeps the whole `i32`; or the JVM's rule for `boolean`, which keeps
the lowest bit. **Answer:** 2026-10-27: Accepted as recommended.

**Q105 (BC-05, VM-20; A.2 item 26). The receiver class in frames.** README §7.7 made frames record
the receiver class `R` of static calls in v0.0.6, but no instruction reads `R` before v0.0.9, so no
test could check it. *Recommendation:* v0.0.9 commit 5 adds `R` to the frames with its first reader,
the type context of static code; v0.0.6 drops the item, and VM-20 does not change. Alternative:
v0.0.6 records `R`, and a unit test reads it through a method that exists only for tests.
**Answer:** 2026-10-27: Accepted as recommended.

### B.12 Batch 16: the v0.0.7 arrays, strings and boxes (asked and answered 2026-11-10)

Found while v0.0.7 was planned. Q106 settles A.2 item 28, Q108 item 29 and Q109 item 23.

**Q106 (NUL-07, VM-02, VM-03, BC-04, EXC-05; A.2 item 28). Run-time array types.** README §7.8 makes
an array a Java array with its run-time array type, but no rule said what `newarr` names, what an
array type extends on VM0, how VM0 keeps the elements, or what a negative length throws: EXC-05 has no
exception for it. *Recommendation:* `newarr` names the element type, as CIL's `newarr` and the JVM's
`anewarray` do, and as the tests of v0.0.3 write it (`newarr int`), and gives each element its zero
value. VM0 makes one run-time type per array type, by its element type and that type's nullability
(NUL-01), so `m.Dog[]` that two modules name is one type; each extends `reflect.core.Array` (NUL-07,
TYP-02), which the stub declares as an abstract class and VM0 needs as it needs `reflect.core.Object`
(Q96), and its `toString()` gives the spelling of GEN-12, such as `reflect.core.Int32[]` (Q103). The
elements sit in a Java array of their storage kind (BC-04): `byte[]` for `boolean`, `byte` and
`ubyte`, `short[]` for `short`, `ushort` and `char`, then `int[]`, `long[]`, `float[]`, `double[]`,
and `Object[]` for references; an enum takes the kind of its backing type. An `ldelem.k` or
`stelem.k` of another kind is code that a verifier would reject, which stops VM0 (Q101), and a load
widens by its suffix. A negative length throws `NegativeArraySizeException`, a new unchecked
exception of EXC-05, as the JVM's `newarray` throws it; until v0.0.8 a fault. Arrays of structs, of
nullable value types, of instantiations and of type parameters wait for their stages. Alternatives:
`IndexOutOfBoundsException` for a negative length, which EXC-05 already lists; or
`IllegalArgumentException`, as Java's `ArrayList(int)` throws. **Answer:** 2026-11-10: Accepted as
recommended.

**Q107 (DAT-09, TYP-03, NUM-01, Q104). Boxes.** README §7.8 runs `box` and `unbox` for primitives and
enums, but no rule said which run-time type the box of a primitive has on VM0, what a box of a small
type holds, or what `unbox` accepts. *Recommendation:* a box holds the run-time type of its value type
and the value. The type of a primitive is its struct of `reflect.core` (NUM-01), as
`((Object) 42).getClass() == int.class` asks (TYP-03): the stub declares the twelve structs from
`Boolean` to `Float64`, and VM0 needs the one of each box, as it needs `reflect.core.Object` (Q96);
`box int` and `box [reflect.core]reflect.core.Int32` give one type. `box` and `unbox` name a value
type: a primitive, its struct, or an enum; another type is a `TypeLoadError` when they link (VM-16),
and other structs wait for v0.4. A box of a `boolean`, `byte`, `ubyte`, `short`, `ushort` or `char`,
or of an enum with such a backing type, keeps the low 8 or 16 bits of the `i32`, as a field does
(Q104), and `unbox` widens them by the type; fields, locals and array elements of an enum hold its
backing integer, with the same bits. `unbox` throws `NullPointerException` for null and
`ClassCastException` for a reference that is not a box of exactly its type, so an enum and its
backing type are two types (TYP-03), as `ceq.ref` keeps them apart (DAT-09). `ceq.ref` gives 1 for
two boxes of one run-time type whose values have the same bits. Alternatives: `unbox` of an enum
also accepts a box of its backing type and the reverse, as the CLR does; or a box keeps the whole
`i32`, so the `byte` boxes of 300 and 44 differ. **Answer:** 2026-11-10: Accepted as recommended.

**Q108 (TYP-02, TYP-03, Q103, VM-04; A.2 item 29). Type tests and calls on boxes.** A box is a
reference, but a value type is no subtype of `reflect.core.Object` (TYP-02), and VM0 runs no method of
a value type before structs arrive (v0.4). *Recommendation:* a box is an instance of
`reflect.core.Object`, of the interfaces that its value type implements (DAT-01), and of its value
type: `instanceof int` is true for a box of `int`. `castclass` of a value type is a `TypeLoadError`
when it links, since `unbox` is the cast to a value type (TYP-03). A call on a box runs the method of
`reflect.core.Object`, since the value type has none of its own before v0.4, so `toString()` gives the
qualified name of the value type, such as `reflect.core.Int32` (Q103); an interface call on a box
stops VM0 until v0.4. Alternatives: every call on a box stops VM0 until v0.4; or `toString()` of the
box of a primitive gives the text of its value, `42`, as Java's and .NET's do, by a native of VM0
until the stdlib gives the structs their `toString()` (v0.1). **Answer:** 2026-11-10: Accepted as
recommended.

**Q109 (BC-11, BC-24, BC-25, DAT-05, Q98; A.2 item 23). The Constant of an enum.** §3.1 keeps the
value of an enum's `Constant` "as its backing type", but a reader does not know the backing type of
an enum of another module, so it can neither decode the value nor check that it is minimal.
*Recommendation:* the blob starts with the signature code of the backing type, `I8` to `U64`, and
then holds the value in that type's encoding, as CIL's `Constant` table states the underlying type of
an enum constant. A reader decodes it alone and checks that the value fits the code, and for an enum
of the module that the code is its backing type; VM0 checks the code against the backing type of an
enum of another module when `ldconst` links (`TypeLoadError`), and `ldconst` pushes the backing
integer. The text states the backing type before the value, `= int 1`, for every enum, the module's
own too, as a signature states `valuetype` (Q86); `rfld` spells it by its struct,
`= reflect.core.Int32 1` (Q52), as it spells the backing type of an enum. Alternatives: SLEB128 of the
value's 64 bits without a code, which `rfld` writes in signed decimal where it does not know the
backing type, with the range checked by VM0 when `ldconst` links; or no `Constant` of an enum of
another module, so such a field is `static final`. **Answer:** 2026-11-10: Accepted as recommended.

**Q110 (NUM-05, MEM-07, MEM-13, OPR-04; README §7.8). The string natives of v0.0.7.** README §7.8
adds natives for the length, the characters and the comparison of strings, and for the text of
`char` and `boolean`, but no rule named the members. *Recommendation:* in the stub `reflect.core`,
`int get_length()` for the property `length` (NUM-05, MEM-13); `char charAt(int)`, which throws
`IndexOutOfBoundsException` outside the string, a fault until v0.0.8; `Object` gains
`public virtual boolean equals(Object? other)`, written as `ceq.ref` (OPR-04, DAT-09), which `String`
overrides with a native that compares the code units of two strings; `int compareTo(String)` with
Java's result, the difference of the first two code units that differ, or else of the lengths; and
`static String valueOf(char)`, the string of the code unit, and `valueOf(boolean)`, `true` or
`false`. `==` on strings waits for the lowering of operators (v0.1), and other members join with the
tests that need them. Alternatives: `compareTo` gives -1, 0 or 1; or a non-virtual `equals(String)`
without `Object.equals` until v0.1 brings the stdlib. **Answer:** 2026-11-10: Accepted as
recommended.

**Q111 (TST-01; README §6.3, §7.8). The `args` directive.** TST-01 lists `// args: a b c`, but no
rule said how its value splits or where it stands. *Recommendation:* only a file in `run/` holds
`// args:`, at most once; the words of its value, separated by spaces, are the arguments of `main`,
so an argument is not empty and holds no space, and without the directive `main` gets none. `test`
and `vm0 run` pass them as a `reflect.core.String[]`. Alternative: several `// args:` lines, one
argument each, so an argument may hold spaces or be empty. **Answer:** 2026-11-10: Accepted as
recommended.

### B.13 Batch 17: the v0.0.8 exceptions (asked and answered 2026-11-12)

Found while v0.0.8 was planned. Q112 settles A.2 item 30, Q113 item 21, Q114 item 20, Q116 item 32
and Q118 item 33.

**Q112 (EXC-01, EXC-05, Q101, Q106; README §7.9; A.2 item 30). The exception classes of the
stubs.** README §7.9 lists `Throwable`, `Exception`, `RuntimeException`, `Error` and six exceptions
that VM0 raises, but VM0 also raises `AbstractMemberError` (Q101) and `NegativeArraySizeException`
(Q106), `Console.write` raises `reflect.io.IOException`, and no rule names their members.
*Recommendation:* the stub `reflect.core` declares `Throwable` with the fields `message` (`String?`)
and `cause` (`Throwable?`), which only its constructors `new()`, `new(String?)` and
`new(String?, Throwable?)` set, and `getMessage()`, `getCause()` and `toString()`, which gives the
qualified name of the run-time type, then `": "` and the message when there is one, as Java's does.
`Exception`, `RuntimeException`, `Error` and `ExceptionInInitializerError` have the same
constructors, and the others `new()` and `new(String?)`. `NullPointerException`,
`ArithmeticException`, `IndexOutOfBoundsException`, `NegativeArraySizeException` and
`ClassCastException` extend `RuntimeException`, and `ExceptionInInitializerError`, `TypeLoadError`,
`AbstractMemberError`, `StackOverflowError` and `OutOfMemoryError` extend `Error`: the hierarchy of
EXC-01 without Java's intermediate classes, such as `LinkageError`. The stub `reflect.io` declares
`IOException` under `reflect.core.Exception`. VM0 makes each exception that it raises with
`new(String?)` and its message, and an `ExceptionInInitializerError` with
`new(String?, Throwable?)`, whose message is the text of the cause, as Java's `Throwable(Throwable)`
gives it, so the first line still names the failure, as in v0.0.6. VM0 needs these classes and
constructors as it needs `reflect.core.Object`; without one, it cannot run the module and stops with
exit code 2 (Q89).
Alternatives: Java's intermediate classes too (`LinkageError`, `VirtualMachineError`); or an
`ExceptionInInitializerError` without a message, as Java's has. **Answer:** 2026-11-12: Accepted as
recommended.

**Q113 (TST-01; A.2 item 21). `expect-throws` and subtypes.** TST-01 compares the qualified name of
the type of the uncaught exception with `expect-throws`, and from v0.0.8 exceptions have a
hierarchy, in which a `catch` matches subtypes. *Recommendation:* the names are equal, as TST-01
states: a subtype does not match, so a test names the exact type that the program throws, and a VM
that raises a subtype fails the test. Alternative: a subtype matches, as a `catch` does.
**Answer:** 2026-11-12: Accepted as recommended.

**Q114 (EXC-07, MOD-09; README §6.2; A.2 item 20). `Runtime.exit` and `finally`.**
*Recommendation:* `Runtime.exit` ends the run at the call: no `finally` region runs and no `catch`
region sees it, as Java's `System.exit` and .NET's `Environment.Exit` give. EXC-07 covers the exits
from a `try`, and here the run ends instead. Alternative: the `finally` regions run on the way out,
as with Python's `sys.exit`, which raises `SystemExit`. **Answer:** 2026-11-12: Accepted as
recommended.

**Q115 (BC-18, VM-06, VM-16, EXC-07). How VM0 searches the regions.** *Recommendation:* one pass,
as the JVM gives. VM0 searches the regions of the frame in the order of BC-18, and takes the first
whose `try` holds the instruction where the exception occurs and that is a `finally`, or a `catch`
of a supertype of the run-time type of the exception. A `catch` handler starts with the exception on
the stack; a `finally` handler starts with an empty stack, and its `endfinally` resumes the search
at the next region. Without such a region, the exception leaves the frame, and the caller searches
from its call instruction, so a `finally` runs even when nothing catches the exception, as in Java
(EXC-07). An exception in a handler replaces the exception or the `leave` that the handler runs for,
as in Java and C#. A catch type links when an exception first reaches its region (VM-16); if the
link fails, a `TypeLoadError` replaces the exception, and the search goes on at the next region.
Alternative: two passes, as CIL gives: the first finds the `catch`, and the second runs the
`finally` handlers before it, so without a `catch` no `finally` runs, as in .NET. **Answer:**
2026-11-12: Accepted as recommended.

**Q116 (BC-04, BC-07, BC-14, BC-18, EXC-07; A.2 item 32). Control at the bounds of regions.** No
rule says how control enters and leaves a `try` or a handler, and BC-04 does not say what `leave`,
`endfinally` and `rethrow` do. *Recommendation:* CIL's rules (ECMA-335 I.12.4.2.8). Control leaves a
`try` or a `catch` handler only by `leave`, `throw`, `rethrow` or an exception, and a `finally`
handler only by `endfinally`, `throw` or an exception; a handler starts only through its region,
and `ret` stands outside every `try` and handler. `leave` empties the stack, runs innermost first
the `finally` handler of each region whose `try` holds the `leave` but not its target, and then goes
to the target. `endfinally` empties the stack and resumes the `leave` or the exception that started
its handler. `rethrow` throws again the exception of the innermost `catch` handler that holds it.
`throw` of null throws `NullPointerException`, as the JVM's `athrow` does. No `leave` leaves a
`finally` handler, so in source `return`, `break` and `continue` cannot leave a `finally` block, as
C# rejects them (CS0157); this binds `rflc0` in v0.1. The verifier checks the rules (BC-07, v0.7);
until then VM0 stops with exit code 2 (Q89) when it meets an `endfinally` outside a running
`finally` handler, a `rethrow` outside a `catch` handler that caught an exception, a `leave` out of
a running `finally` handler, a `ret` in a `try` or a handler, or a `throw` of a value that is not a
`Throwable`. Alternatives: Java's semantics, in which a `leave` may leave a `finally` handler and
discards what the handler runs for (JLS §14.20.2); or a `ret` in a `try` runs the `finally` handlers
that it leaves, as a `leave` to the end of the method would. **Answer:** 2026-11-12: Accepted as
recommended.

**Q117 (VM-21, EXC-06, MOD-09, Q89). Stack traces of VM0.** *Recommendation:* `newobj` of a class
that extends `reflect.core.Throwable` records the frames from its own outward, at most 1,024, as
HotSpot's default `MaxJavaStackTraceDepth`; a frame is the method and the code offset of its current
instruction, which the reader keeps for each instruction, and a native that runs is a frame without
an offset. VM0 records the frames of the exceptions that it raises in the same way. An uncaught
exception prints its text, then one line per frame, then each cause after `Caused by: ` in the same
form, as Java prints them. A frame shows the file and line of the DEBUG entry that holds its offset,
or else the offset (VM-21), or `native`. The text is the qualified name of the run-time type, then
`": "` and the `message` field when it is not null (Q89); VM0 reads the fields, so no Reflect code
runs after the exception leaves `main`:

```text
reflect.core.ExceptionInInitializerError: reflect.core.ArithmeticException: division by zero
	at m.App::main(m/App.rfl:12)
Caused by: reflect.core.ArithmeticException: division by zero
	at m.Broken::static(offset 7)
	at m.App::main(m/App.rfl:12)
```

Alternatives: the index of the instruction in place of the offset, as VM0's other messages give it;
or a native that the constructors of `Throwable` call, as Java's `fillInStackTrace`. **Answer:**
2026-11-12: Accepted as recommended.

**Q118 (BOOT-04, VM-20, VM-21, Q93, Q94; A.2 item 33). `StackOverflowError` and
`OutOfMemoryError`.** README §7.9 maps the JVM's errors to the Reflect ones. The JVM's
`StackOverflowError` can occur inside VM0's own code, such as the linking of a type, which it then
leaves half done, and its depth changes with the JIT: the stack of 256 MiB holds 860,000 calls with
`-Xint` and 1,416,000 with the default JIT (D.6), so a recursion of 1,000,000 calls overflows on
some runs only. *Recommendation:* VM0 counts its frames, natives included, and a call that would
make more than 200,000 throws `StackOverflowError` at the call, as the limit on the VM stack of
VM-20 does, so an overflow occurs at the same depth on every run, at a call, where VM0 has room to
make the exception. D.6 measured about 310 bytes per call with `-Xint`, so 200,000 frames need
about 60 MiB and leave room for frames four times as large, such as natives that call back;
`run/core/deep.rfla` needs 100,002 frames. The JVM's `StackOverflowError`, which the limit keeps out
of reach, stays the fault of Q94 at the bottom of the thread. A JVM `OutOfMemoryError` in an
instruction, such as `newarr` of 2^31 − 1 longs, becomes the Reflect `OutOfMemoryError`, which VM0
makes as it makes its other exceptions, and one that VM0 cannot make reaches the caller of
`Vm.run`, as now. Alternative: each frame of VM0 maps the JVM's `StackOverflowError`, as README
§7.9 states, with an instance made before `main` runs (VM-21). **Answer:** 2026-11-12: Accepted as
recommended.

**Q119 (VM-07, MEM-06, Q102). The state failed of a class.** *Recommendation:* a class whose
initializer ends with an exception or an error becomes failed, with that exception or error as its
cause. The first use gets an `ExceptionInInitializerError` with that cause, or the error unchanged
(Q102), and every later use a new `ExceptionInInitializerError` with the same cause, after an error
too, as VM-07 states. A class whose base class fails becomes failed with the cause of its base, and
its first use gets what the initialization of the base threw (JLS §12.4.2, step 7). Alternative: a
later use after an error throws that error again. **Answer:** 2026-11-12: Accepted as recommended.

### B.14 Batch 18: the v0.0.9 generics (asked and answered 2026-11-13)

Found while v0.0.9 was planned. Q120 settles A.2 item 35, Q121 item 11, Q123 item 36, Q124 item 37,
Q126 item 39, Q127 item 40 and Q128 item 41; Q125 leaves item 38 for v0.1.

**Q120 (BC-03, BC-11, BC-24, VM-03, VM-17; A.2 item 35). How code names a member of an
instantiation.** A `Field` or `Method` row names a member of a type, but not of which instantiation,
and `Box<String>.count` and `Box<String?>.count` are two fields (VM-03). *Recommendation:* as CIL
does, code names a member of a generic type through a `MemberRef` whose parent is a `TypeSpec` of an
instantiation, `Box<!0>` in the code of `Box` itself and `Box<int>` elsewhere, and whose signature is
the one that the member declares, with `!n` for the type parameters of its type, so two overloads that
one instantiation makes equal stay apart. The row of a generic type, or of one of its members, names
no instantiation, so the writer, the reader and VM0 reject it in code, as a base, as an interface and
in an `Override` row; `ldtype` of a generic definition waits for reflection (v0.5). The short form of
`rfla`, `Box<!0>::item`, finds the member in the module (Q69). Alternatives: a `Field` or `Method` row
of a generic type names the member in the instantiation of the type context, so the code of `Box<T>`
names its own members by row; or the `MemberRef` holds the signature after substitution,
`int Box<int>::item`. **Answer:** 2026-11-13: Accepted as recommended.

**Q121 (BC-08, BC-24, BC-25, Q80; A.2 item 11). The text of generic method references.** A `GENERIC`
`MemberRef` that no `MethodSpec` instantiates, such as one that `.memberref` or `.override` names, has
no text, and neither has a `MethodSpec` row that no instruction names. *Recommendation:* a count in
angle brackets after the name of a method, `max<1>(...)`, names a `GENERIC` method with that many type
parameters without instantiating it, as the messages of VM0 spell it already, and types in the
brackets instantiate it through a `MethodSpec` row. An instruction names a `GENERIC` method only
through a `MethodSpec`, which the writer and the reader check. `.methodspec` declares a `MethodSpec`
row that no instruction names, as `.memberref` declares a `MemberRef` row (Q80). Alternatives: ILASM's
`max<[1]>(...)` for the count; or no `.methodspec`, with a rule of BC-24 that an instruction names
every `MethodSpec` row. **Answer:** 2026-11-13: Accepted as recommended.

**Q122 (GEN-10, BOOT-04). Constraints at run time.** *Recommendation:* VM0 does not check the kinds
and the bounds of an instantiation: GEN-10 makes a violation a compile-time error, VM0 has no verifier
(BOOT-04), and reflective `instantiate` adds the check with reflection in v0.5. The `GenericParam` and
`GenericConstraint` rows are written, read and round-tripped, and VM0 does not read them.
Alternatives: VM0 checks kinds and bounds when it makes an instantiation, as the CLR does, with a
`TypeLoadError` at the use, which needs subtyping of partly loaded types for a bound such as
`E extends Enum<E>`; or VM0 checks the kinds `class` and `struct` only. **Answer:** 2026-11-13:
Accepted as recommended.

**Q123 (BC-15, GEN-02, NUL-01, TYP-03, REFL-13; A.2 item 36). Class objects.** The stub has no
`Class<T>`, and no rule says whether `T?` has a class object of its own. *Recommendation:* the stub
`reflect.core` declares `public final class Class<T>` with a native `get_name()`, the property `name`,
which spells the type as GEN-12 does, and a `toString()` that gives the name, as .NET's
`Type.ToString()` does; VM0 needs the class as it needs `reflect.core.Object`. Each type has one class
object, which VM0 makes at its first `ldtype` or `getclass`, so `ceq.ref` finds two loads of it equal.
`T?` has one of its own, named `reflect.core.String?`, whose run-time type is `Class<String?>`, so a
`Class<String?>` never holds the class object of `String` (NUL-01); `int` and
`[reflect.core]reflect.core.Int32` share one (TYP-03); `getclass` of a box gives that of its value
type; and `ldtype` of a generic definition waits for reflection (v0.5). Alternatives: `ldtype` of `T?`
gives the class object of `T`, as Kotlin's `String?::class` is that of `String`, so class objects exist
for run-time types only; or no `toString()` of its own, so a class object prints as
`reflect.core.Class<...>` (Q103), and tests print its `name`. **Answer:** 2026-11-13: Accepted as
recommended.

**Q124 (BC-04, NUL-05, TYP-03, Q107, Q108; A.2 item 37). `box`, `unbox` and `castclass` of a type
parameter.** Generic code turns a `T` into an `Object?`, as `println(t)` and `t == null` do, and back,
as `(T) o` does, but `box` and `unbox` name value types, `castclass` names reference types, and `T`
may stand for either. *Recommendation:* CIL's rules. `box` of a type parameter boxes a value of a
value type and leaves a reference unchanged; `unbox` of a type parameter unboxes a value type and
casts a reference as `castclass` does, with the null rule of NUL-05, as CIL's `unbox.any` does, so
`(T) o` is `unbox !!0`. `instanceof` takes a type parameter of either kind, and a box is an instance of
its value type (Q108); `castclass` of a type parameter that a value type instantiates is a
`TypeLoadError` when it links, as for a value type (Q108). Alternative: `castclass` of a type parameter
does the work of `unbox.any`, so `(T) o` is `castclass !!0`, and `unbox` keeps to value types.
**Answer:** 2026-11-13: Accepted as recommended.

**Q125 (GEN-04, TYP-02; A.2 item 38). Wildcards.** *Recommendation:* a type test with wildcards
follows TYP-02. `?` admits every type argument, value types included; `? extends U` admits a type
argument `T` with `T <: U`, nullability included, so a `List<String?>` is no `List<? extends String>`;
`? super L` admits one with `L <: T`; and a value type is a subtype only of itself, so a `List<int>` is
a `List<?>` but no `List<? extends Object?>`. Member access through a wildcard type waits for v0.1,
where `rflc0` first writes it: reading an element of a `List<?>` whose argument is `int` gives an `int`
where code expects a reference, which A.2 item 38 records. Alternatives: a value type also matches
`? extends U` when its box converts to `U`, an interface that it implements, `Object` or `Object?`, as
the boxing of TYP-03 does; or v0.0.9 also runs member access through wildcard types, with the
instantiation of the receiver. **Answer:** 2026-11-13: Accepted as recommended.

**Q126 (BC-16, Q68, Q108; A.2 item 39). `call.constrained` on a value type.** README §7.10 tests
`call.constrained` with `compareTo` when `T` is `int`, but VM0 runs no method of a value type before
v0.4 (Q108), and the stub declares neither `Comparable<T>` nor a method of `Int32`.
*Recommendation:* the stub `reflect.core` declares the interface `Comparable<T>` with
`int compareTo(T other)`, which `String` implements with its native, now virtual, and `Int32` with a
native `compareTo(int)`, the first method of a value type that VM0 runs. `call.constrained T m`
dereferences the reference that it takes: when `T` is a reference type, it calls `m` on the reference
as `callvirt` does, with `NullPointerException` for null; when `T` is a value type, it calls with the
value the method of `T` whose `Override` row names `m`, and when `T` has none, it boxes the value and
calls `m` as `callvirt` does, as CIL's `constrained.` does for `toString()` of an `int`. `ldarga` and
`ldloca` make a reference to an argument or a local, which only `call.constrained` takes in R0, since
`ldind` and `stind` are outside it; another use stops VM0. Alternatives: a value type without a method
of its own stops VM0 until v0.4, instead of boxing; or no methods of value types in v0.0.9, so
`compareTo` with an `int` waits for the stdlib (v0.1), and v0.0.9 tests `call.constrained` with
`String`, and with `toString()` of an `int` through a box. **Answer:** 2026-11-13: Accepted as
recommended.

**Q127 (TST-01, TST-13, Q88, Q90; README §6.3; A.2 item 40). Multi-module tests in `test`.** README
§6.3 makes a directory under `run/` one multi-module test, but `test` runs each file of `run/` as a
program, and the integration test of §7.10 has two modules. *Recommendation:* a directory under `run/`
that holds a file `test.rfla` is one test. `test.rfla` holds the expectations and the main module, and
each other `.rfla` file of the directory holds the module that its name names, as `demo.list.rfla`
holds `demo.list`, which the module path finds beside the files of `lib/`, as the file `m.rflc` of
exactly one directory (Q88). Every file of the directory round-trips and has its own `PASS` or `FAIL`
line, and only `test.rfla` runs. The integration test is `run/integration/`. Alternative: no change of
`test`: the library of the integration test joins the stubs in `lib/`, and the application is one
file of `run/`. **Answer:** 2026-11-13: Accepted as recommended.

**Q128 (README §6.2, §8; A.2 item 41). The opcode report from v0.0.9.** README §6.2 lets the report
fail nothing before v0.0.9, but a part of the suite, or a fixture of `SuiteTest`, never runs every R0
opcode. *Recommendation:* `test` gains the option `--cover-r0`, which the jobs `bytecode` and `all`
pass: with it, `test` fails, with exit code 1, when it lists an R0 opcode that no program runs; without
it, the list fails nothing, so a part of the suite still runs alone. Alternatives: `test` always fails
when it lists an opcode; or `docker/ci.sh` checks the line of the report, and `test` does not change.
**Answer:** 2026-11-13: Accepted as recommended.

**Q129 (README §8, RM-04, Q45, Q53). Closing v0.0.x.** README §8 needs `docker/dev.sh all` on a Linux
host before `v0.0.x` is squashed into `main`, and no Linux host here reaches Docker (D.5 to D.9).
*Recommendation:* the tag `v0.0.9` comes after the check on Windows, as for v0.0.4 to v0.0.8; the
Linux run stays pending, and the squash into `main` waits for it. Nothing is pushed. Alternatives:
`docker/dev.sh all` from a Linux container that drives the Docker engine of this machine through its
socket counts as the Linux check, and `v0.0.x` is squashed into `main` locally after it; or the squash
comes now, with the Linux run pending. **Answer:** 2026-11-13: Accepted as recommended.

### B.15 Batch 19: the names of type parameters (asked and answered 2026-11-13)

Found in commit 1 of v0.0.9. Q130 settles A.2 item 42.

**Q130 (BC-11, Q52, Q85; A.2 item 42). Repeated names of type parameters.** `rfla` reads type
parameters by name, those of the method before those of the type (Q52), but no rule says whether two
type parameters of one owner may share a name. *Recommendation:* no two `GenericParam` rows of one
owner share a name, as Java and C# require (C#'s CS0692), and as Q85 keeps two members apart; the
writer and the reader reject a repeat. A type parameter of a method may share the name of one of its
type, which it hides in `rfla` (Q52), as C# allows with the warning CS0693. Alternative: a repeat is
valid, since `rfld` prints the names only where they are declared, and `!n` and `!!n` where they are
used (BC-25), and `rfla` rejects a use of a repeated name. **Answer:** 2026-11-13: Accepted as
recommended.

### B.16 Batch 20: references to the members of instantiations (asked and answered 2026-11-20)

Found in commit 4 of v0.0.9. Q131 settles A.2 item 43, Q132 item 44 and Q133 item 45.

**Q131 (BC-08, BC-25, Q52, Q120; A.2 item 43). Names in the signature of a reference.** The
signature of a `FieldRef` or a `MethodRef` is the one that the member declares, so its `!n` name the
type parameters of the parent's definition (Q120), as in CIL's `ldfld !0 class Box<int32>::item`, but
`rfla` reads a name as a type parameter of the code that holds it (Q52). Inside `Box<T>`,
`ldfld T demo.Box<T>::item` works because the two indexes agree; in `Pair<A, B>`,
`ldfld B demo.Box<B>::item` gives `!1`. *Recommendation:* in the signature of a reference, the field
type, the return type and the parameter types, in code and in `.override`, the name of a type
parameter in scope is an error (`RFA0301`), so the text writes `!n` and `!!n` there, as `rfld` prints
them (BC-25); the parent keeps the names of Q52, so `ldfld !0 demo.Box<B>::item` reads `Box<!1>`.
Alternatives: a name keeps the meaning of Q52 there, so a reference outside the type gives a member
that the module does not define, or a `MemberRef` that VM0 cannot link; or a name in the signature of
a reference to a member of the module means a type parameter of that member's type or method, so one
line can use one name with two meanings. **Answer:** 2026-11-20: Accepted as recommended.

**Q132 (BC-11, VM-12, GEN-01, Q120; A.2 item 44). Bounds and the main class.** Q120 keeps the row of a
generic type out of code, bases, interfaces and `Override` rows, since it names no instantiation.
*Recommendation:* no type has a raw form, so a bound of a type parameter names an instantiation, such
as `demo.Box<?>` or `demo.Box<!0>`, never the row of `demo.Box<T>`; and VM-12 runs `main` without type
arguments, so the descriptor's `main` class has no type parameters, as C# warns with CS0402 for an
entry point in a generic type. The writer, the reader and `rfla` reject both. Alternatives: bounds
only, and VM0 stops for a generic `main` class when it runs; or neither, since VM0 never reads bounds
(Q122) and reflection checks them from v0.5. **Answer:** 2026-11-20: Accepted as recommended.

**Q133 (BC-11, Q69, Q85, Q120; A.2 item 45). The member of an instantiation of a type of the
module.** The reader does not check a `MemberRef` against its parent, a type of another module, and
VM0 finds the member when an instruction links (VM-16). *Recommendation:* the module defines the type
of a `MemberRef` whose parent instantiates a type of the module, such as `demo.Box<int>`, so the row
names a `Field` row of that type with its name and type, or a `Method` row with its name and
signature, which Q85 makes unique; the writer and the reader reject any other, and `rfla` reports
`RFA0205` at the name in the short and the full form, as for a type of the module without type
parameters. An inherited member is named through the type that declares it. Alternative: no check,
as for a type of another module, so VM0 throws `TypeLoadError` when the instruction links, and the
full form of `rfla` writes the row as the text states it. **Answer:** 2026-11-20: Accepted as
recommended.

<!-- questions:end -->

## C. Traceability

| Roadmap content and instructions | Stages | Rules |
|---|---|---|
| these documents | every stage updates the sections it implements; A.1 | architecture.md §0 |
| the `.rflc` format | v0.0.1, v0.0.2 | BC-02, BC-03, BC-04, BC-10, BC-11, BC-12, BC-17, BC-18, BC-19, BC-20, BC-21, BC-22, BOOT-05 |
| the `reflect.bytecode` design | v0.0.2 to v0.0.4 | ARC-11, BC-08, Q47 |
| the assembler | v0.0.3, v0.0.4 | BC-04, BC-08, BC-11, TST-01, TST-09 |
| VM0 in stage0 | v0.0.5 to v0.0.9 | BOOT-04, VM-03, VM-04, VM-06, VM-07, VM-12, VM-13, VM-17, VM-20, VM-21, BC-05, BC-06, BC-12, BC-14, BC-15, BC-16, BC-23, NUL-01, NUL-05, NUL-07, DAT-06, DAT-09, GEN-02, GEN-04, GEN-09, EXC-05, EXC-06, EXC-07, UNS-03, LIB-03 |
| exit test | v0.0.4 (round trip), v0.0.5 (runs on VM0), v0.0.9 (the whole suite) | RM-03 |
| Docker on Windows and Linux, Lean in Docker (instruction, 2026-10-19) | v0.0.0 | BLD-05, BLD-06, TST-05, LEAN-04 |
| a branch per version and frequent small commits (instruction, 2026-10-19) | every stage | RM-04 |
| README for the plan, sketchpad for notes (instruction, 2026-10-19) | every stage | RM-05 |
| features and optimizations to keep possible (instruction, 2026-10-19) | v0.0.1, v0.0.2, v0.0.6, v0.0.7 | HR-01, HR-02, HR-03, HR-04, HR-09, HR-10, HR-11 |
| one NaN rule, MA-01 (instruction, 2026-10-23) | v0.0.5, v0.0.7 | NUM-04, DAT-09, BC-04, Q92 |

## D. Engineering log

### D.1 The Windows machine (2026-10-19)

The documents were drafted on a Linux machine; work continues on a Windows machine. Findings
before v0.0.0:

1. Docker: client and engine 29.6.1; the engine is `linux/amd64`, in the context
   `desktop-linux`.
2. Host tools: a JDK 21 is installed (Liberica 21.0.9); `lean`, `lake` and `elan` are not. Lean
   was installed with elan on the Linux machine (Q44). Here it runs only in Docker.
3. Line ends: the system git configuration sets `core.autocrlf=true`, and the repository has no
   `.gitattributes`. `git ls-files --eol` shows every tracked file as LF in the index and CRLF in
   the working tree, `formal/lean-toolchain` included. v0.0.0 starts with `.gitattributes`.
4. PowerShell: the execution policy is `Unrestricted` in the machine and local-machine scopes, so
   `docker/dev.ps1` runs here. A machine with the Windows default can run it with
   `powershell -ExecutionPolicy Bypass -File docker\dev.ps1 all`.
5. Windows PowerShell 5.1 breaks double quotes inside arguments to native programs. In a probe,
   `docker run ... sh -c` with a script that contained double quotes lost them, and `curl`
   reported "no URL specified". `docker/dev.ps1` must build its `docker` arguments without inner
   double quotes.
6. Network: a TLS-intercepting proxy sits between this machine and the internet. HEAD requests
   with `curl` from a `gcc:14` container (Debian) gave:

   | URL | System trust store | System store plus the proxy CA |
   |---|---|---|
   | `https://github.com/leanprover/lean4/releases` | 200 | not tested |
   | Lean 4.35.0 archive `lean-4.35.0-linux.tar.zst` (redirects to `release-assets.githubusercontent.com`) | TLS failure | 200 |
   | elan archive for x86-64 Linux (same redirect) | TLS failure | 200 |
   | `https://raw.githubusercontent.com/leanprover/elan/master/elan-init.sh` | TLS failure | 200 |
   | `https://releases.lean-lang.org/` | TLS failure | 200 |
   | `http://deb.debian.org/debian/dists/trixie/Release` | 200 | plain HTTP |

   Result: on this machine the image build needs the proxy CA while it downloads Lean
   (`REFLECT_EXTRA_CA`, README §5.5). The CA must not enter the repository or an image layer.
7. Base images: `eclipse-temurin:21-jdk` is Ubuntu 26.04 with `curl`, `tar` and `gzip`, but
   without `zstd`, `unzip` and `git`, and `apt-get update` in it gets HTTP 403 from
   `archive.ubuntu.com` through the proxy. `debian:trixie-slim` (Debian 13) reaches
   `deb.debian.org` and offers `openjdk-21-jdk-headless` 21.0.12.1+1-1~deb13u1 and `zstd` 1.5.7.
   Hence the Debian base of README §5.2.

### D.2 Issues to handle in v0.0.0

1. Record the SHA-256 of the Lean archive when the image first builds, and where the value came
   from (Q51).
2. Record the size of the image; the Lean toolchain makes it large. If size or build time becomes
   a problem, split Lean into its own image (BLD-05 keeps one image).
3. Bind mounts from the Windows file system into the WSL 2 VM can be slower than the VM's own
   disk, and Lake writes many small files. Measure the `lean` job; if it is slow, keep
   `formal/.lake` in a named volume.
4. With `--user uid:gid` on Linux, the container user has no home directory; set `HOME=/tmp` in
   the container.
5. After adding `.gitattributes`, renormalize the working tree and check that the index does not
   change (it holds LF already, D.1 item 3).

### D.3 v0.0.0 implementation (2026-10-19)

- LF normalization left every previously tracked file unchanged.
- Lean 4.35.0, `lean-4.35.0-linux.tar.zst`, is pinned to SHA-256
  `7289597a44543246c9227b8cae501767e095ce17f6d448b95fc4a8dc97268f6d`.
  Source: the `digest` field of the asset in the
  [official release API](https://api.github.com/repos/leanprover/lean4/releases/tags/v4.35.0),
  retrieved 2026-10-19. The Docker build independently checks the downloaded bytes.
- The optional proxy CA is a BuildKit secret. Only the download uses the combined CA bundle;
  neither the system trust store nor an image layer receives the extra certificate.
- Linux checks used Docker 29.8.2, OpenJDK 21.0.12.1 and Lean 4.35.0. In a fresh clone in a
  path with spaces, `all` passed in 3.51 s; a second run passed in 2.39 s and reused the same
  image without building. The cached `lean` job took 1.04 s. These are Linux measurements,
  not measurements of a Windows bind mount.
- The image `reflect-build:a5bb09736f0c` is 4,777,768,003 bytes (4.78 GB). Most of its size
  comes from the full Lean release. Keep the single image for now (BLD-05).
- The unit job passes nine tests, including subprocess fixtures for passing and failing tests,
  invalid test methods, an empty suite, missing classes and CLI usage/errors. An injected
  failing suite confirmed that `all` stops before Lean. Rebuilds remove stale classes, and the
  production JAR contains no test classes.
- Both host wrappers passed eight stubbed argument/failure scenarios: invalid and
  case-mismatched jobs, an unavailable engine, job and build failures, a missing CA file, CA
  secret arguments and interactive shell flags. The Linux wrapper also preserves file
  ownership; the Lean job rejects a mismatched toolchain.
- A no-cache image build with an ephemeral test CA verified the Lean checksum, left the system
  CA bundle byte-identical, and retained neither the secret nor temporary download files.
  This checks secret handling, not connectivity behind an actual intercepting proxy.
- PowerShell 7.4.7 on Linux ran `all` against Docker from a separate fresh clone with spaces in
  its path. The official Dev Container CLI 0.89.0 validated the configuration and built the
  editor image; `all` also passed as its non-root `reflect` user.
- Native Windows PowerShell 5.1 (5.1.26100.9444) ran `docker/dev.ps1 all` against Docker Desktop
  4.81.0 (engine 29.6.1) from a fresh clone in a path with spaces. The TLS-intercepting proxy on
  this host presents a self-issued chain (`Self-Managed Root Certificate Authority - G2`), not
  the root; `REFLECT_EXTRA_CA` needed that host-specific PEM, exported from
  `Cert:\LocalMachine\Root`, to let the Lean download verify. With that CA, the first `all` run
  built the image and passed in 181.0 s and produced the same tag, `reflect-build:a5bb09736f0c`,
  as the Linux build (same Dockerfile hash). A second `all` run reused the image and passed in
  8.4 s; the cached `lean` job alone took 5.8 s. `docker/dev.ps1` rejected an invalid job and a
  case-mismatched job (`Lean`) with exit code 2 in both cases, matching the Linux wrapper.
  `docker image inspect` on this host reports the image at 1,058,456,937 bytes, versus
  4,777,768,003 bytes recorded for the Linux host, for the same tag and Dockerfile hash. This
  size difference is unexplained; it has not been traced to a specific cause (for example, a
  reporting difference between image stores versus an actual content difference) and should not
  be treated as settled.

### D.4 v0.0.1 implementation (2026-10-20)

- bytecode.md states format 0.1: 263 opcodes with 159 marked R0, the signature codes, the IDs of
  23 tables with the layouts of the 16 that v0.0.x uses, the header, the sections and heaps, the
  layouts of bodies, regions, frames and DEBUG, the canonical form (BC-24), the limits and the
  `.rfla` grammar. `reflect.stage0.bytecode` declares the numbers in `Opcode`, `SigCode`,
  `TableId`, `Flags`, `Header`, `SectionId`, `VerificationType` and `Limits`.
- `DocumentTest` compares every table with the constants in both directions, checks the family
  ranges of BC-04, and checks that each grammar rule is defined and reachable. The `unit` job runs
  26 tests. For each commit, a changed number, row or constant made a document test fail with the
  file and line in its message, and the change was then reverted.
- The opcode rows and the `Opcode` entries were generated once from one temporary list, so that
  the first versions agree; from then on, only the document test keeps them in step.
- Details decided while the tables were written, all [Proposed]: every column is a u32; each heap
  starts with its empty entry; visibility takes three flags, and none means package-private; keys
  order every row, so `TypeDef` adds the enclosing type, a nested type has namespace 0, `Export`
  has one row per target, and four tables sort by all their columns; `Param` flags keep only
  `scoped` and `this`, since `ref`, `in`, `out` and variadic are in the signature; constructors
  are named `new` and static initializers `static`; a `Constant` blob uses the encoding of the
  field's type; a module never contains `breakpoint`; frames list the arguments before the
  locals; DEBUG lines hold no column.
- The container prints `§` as `?`, so the messages of `DocumentTest` use ASCII only.
- Twice, `docker image inspect` failed with "file has already been closed" on Docker Desktop's
  pipe. The wrapper then rebuilt `reflect-build:a5bb09736f0c` from its cache, with the same tag.
  Nothing needs to change unless it happens more often.
- Exit check: the tables cover every instruction and every table that v0.0.x uses. The Windows
  run, `docker/dev.ps1 all` (Docker engine 29.6.1), came first; the WSL distribution
  `Ubuntu-24.04` had no Docker Desktop integration, so no Linux run was possible then.
- Linux exit check, 2026-10-20: `sh docker/dev.sh all` passes on Docker 29.8.2 (exit 0). It
  reused image `reflect-build:a5bb09736f0c`, the tag the Windows host produced from the same
  Dockerfile hash. The `unit` job ran 26 tests with 0 failures. `lake build` succeeded with the
  two known `sorry` warnings in `Reflect/Core/Soundness.lean`. This meets Q53 for `v0.0.1`.

### D.5 v0.0.4 implementation (2026-10-23)

- Windows exit check: in a fresh clone of `0de78e4`, `docker/dev.ps1 all` passes in 53.4 s with
  Windows PowerShell 5.1.26100.9711 and Docker 29.6.1. The `unit` job runs 190 tests with 0
  failures. The `bytecode` job passes the 8 files of `format/` and `invalid/`, and each file of
  `format/` round-trips. `lake build` succeeds with the two known `sorry` warnings.
- Linux exit check: pending. No Linux host on this machine reaches Docker. In the WSL
  distributions `Ubuntu-24.04` and `archlinux`, Docker Desktop reports that the command `docker`
  could not be found, and recommends its WSL integration. By a decision in chat on 2026-10-23,
  the tag `v0.0.4` came after the Windows check alone, unlike Q53. The Linux result goes here.
- In the container, `LANG` and `LC_ALL` are unset, so the JVM's `stdout.encoding` and
  `stderr.encoding` are `ANSI_X3.4-1968` (ASCII), while `file.encoding` is `UTF-8`. Text printed
  through `System.out` loses every character outside ASCII: `a.Ä` prints as `a.?`, as D.4 found for
  `§`. `rfld` therefore writes the UTF-8 bytes of the disassembler unchanged, and `RfldTest` checks
  this with `a.Ä`. The console output of VM0 (v0.0.5) meets the same encoding.

### D.6 v0.0.5 implementation (2026-10-23 to 2026-10-24)

- NaN bits in the build image (Q92), measured 2026-10-23 in `reflect-build:a5bb09736f0c` with
  OpenJDK 21, alike with the default compilers, `-Xint` and `-Xcomp`; not a repository test:

  | Java expression | Bits |
  |---|---|
  | `0.0 / 0.0` at run time | `FFF8000000000000` |
  | `0f / 0f` at run time | `FFC00000` |
  | a double NaN with payload 1, `+ 1.0` | `7FF8000000000001` |
  | the float `7F800001` converted to `double` | `7FF8000020000000` |
  | `Double.NaN`, `Float.NaN` | `7FF8000000000000`, `7FC00000` |
  | negation of the double `7FF0000000000001` | `FFF0000000000001` |

  A boxed `Double` or `Float` in an `Object[]` keeps every bit, the signalling NaNs
  `7FF0000000000001` and `7F800001` included. VM0 therefore holds floats as Java values, and
  replaces each NaN result of an arithmetic instruction or of a conversion between `f32` and `f64`
  with the canonical NaN.
- Depth of a recursion on VM0 (Q93), measured 2026-10-23 in `reflect-build:a5bb09736f0c` with
  OpenJDK 21.0.12.1 on 22 processors; not a repository test. In a program whose
  `static void down(int n)` prints `n` every 1,000 calls and then calls `down(n + 1)`, `main` ran
  on the JVM's main thread or on a new thread of each size, each time in a new JVM, until the JVM
  threw `StackOverflowError`:

  | Thread stack | Calls, default JIT | Time | Calls, `-Xint` | Time |
  |---|---|---|---|---|
  | the JVM's main thread (`ThreadStackSize` 1024 KiB) | 2,000 | 0.16 s | 3,000 | 0.16 s |
  | 1 MiB | 2,000 | 0.22 s | not measured | |
  | 8 MiB | 19,000 | 0.28 s | not measured | |
  | 64 MiB | 259,000 to 282,000 | 0.35 to 0.42 s | 214,000 | 0.56 s |
  | 256 MiB | 1,416,000 to 1,457,000 | 1.28 to 1.51 s | 860,000 | 2.18 s |
  | 512 MiB | 3,012,000 | 3.31 s | 1,720,000 | 3.83 s |
  | 1 GiB | 5,984,000 | 5.39 s | 3,441,000 | 7.96 s |

  A count is the last line before the overflow, so the depth is up to 999 calls more. A range
  comes from two runs. A call takes about 310 bytes of stack with `-Xint`, and about 180 bytes in
  the deepest runs with the default JIT. A thread uses only the part of its stack that its calls
  reach: in the same image with `-Xint`, a thread with a stack of 256 MiB raised the resident
  memory of the JVM by 224 kB after 10 Java calls, and by 203,248 kB after 2,000,000.
- Windows exit check, 2026-10-24: in a fresh clone of `6ea5055`, in a path with spaces,
  `docker/dev.ps1 all` passes in 35.5 s with Windows PowerShell 5.1.26100.9711 and Docker 29.6.1.
  The `unit` job runs 221 tests with 0 failures. The `bytecode` job passes 29 files: 4 in
  `format/`, 4 in `invalid/`, 2 in `lib/` and 19 programs in `run/core/`, `hello.rfla` among them,
  so the roadmap's exit test passes. `lake build` succeeds with the two known `sorry` warnings.
- The opcode report of that run lists 44 of the 159 R0 opcodes. Each belongs to a later stage:
  objects and fields, `callvirt`, `ldnull`, `ldconst`, `ceq.ref`, `brnull`, `brnonnull`,
  `instanceof` and `castclass` (v0.0.6); arrays, `box` and `unbox` (v0.0.7); `throw`, `rethrow`,
  `leave` and `endfinally` (v0.0.8); `ldtype`, `getclass`, `ldarga`, `ldloca` and
  `call.constrained` (v0.0.9). Every instruction of v0.0.5 runs in a program of `run/core/`.
- Linux exit check: pending, as for v0.0.4 (D.5). The WSL distributions still have no Docker
  Desktop integration on 2026-10-24. By a decision in chat on 2026-10-24, the tag `v0.0.5` came
  after the Windows check alone, unlike Q53. The Linux result goes here.

### D.7 v0.0.6 implementation (2026-11-09 to 2026-11-10)

- Windows exit check, 2026-11-10: in a fresh clone of `7c5cb72`, in a path with spaces,
  `docker/dev.ps1 all` passes in 66.7 s with Windows PowerShell 5.1.26100.9711 and Docker 29.9.2.
  The `unit` job runs 262 tests with 0 failures. The `bytecode` job passes 49 files, the 20
  programs of `run/objects/` among them. `lake build` succeeds with the two known `sorry` warnings.
- The opcode report of that run lists 31 of the 159 R0 opcodes. Each belongs to a later stage:
  arrays, `box` and `unbox` (v0.0.7); `throw`, `rethrow`, `leave` and `endfinally` (v0.0.8);
  `ldtype`, `getclass`, `ldarga`, `ldloca` and `call.constrained` (v0.0.9). Every instruction of
  v0.0.6 runs in a program of `run/objects/`.
- The commits of the stage were checked by mutation: a copy of the checkout outside the working
  tree took one change at a time, marked as a mutation, and the unit tests and the suite ran on it
  with the host JDK. Each commit message lists the mutations that made its tests fail.
- VM0 checks the return types of `Override` rows after the vtable of the class stands, since the
  check may load other types, and a type that loads while its base is linking would copy an empty
  vtable. It loads a type only when the two return types differ.
- VM0 decides without a bridge only what v0.0.6 can run: the same type, a reference subtype, the
  nullable form of a supertype, and `reflect.core.Object` for a class, an interface, an
  instantiation, an array or an intersection. Subtyping of instantiations waits for v0.0.9.
- A gap found while the base types were checked: A.2 item 27, a cycle of base types.
- Linux exit check: pending, as for v0.0.5 (D.6); no Linux host here reaches Docker. By a decision
  in chat on 2026-11-10, the tag `v0.0.6` came after the Windows check alone, unlike Q53. The Linux
  result goes here.

### D.8 v0.0.7 implementation (2026-11-10 to 2026-11-11)

- Windows exit check, 2026-11-11: in a fresh clone of `d9a43b7`, in a path with spaces,
  `docker/dev.ps1 all` passes in 65.9 s with Windows PowerShell 5.1.26100.9711 and Docker 29.9.2.
  The `unit` job runs 281 tests with 0 failures. The `bytecode` job passes 70 files, the 21
  programs of `run/arrays/`, `run/boxes/`, `run/enums/` and `run/strings/` among them. `lake build`
  succeeds with the two known `sorry` warnings.
- The opcode report of that run lists 11 of the 159 R0 opcodes. Each belongs to a later stage:
  `throw`, `rethrow`, `leave` and `endfinally` (v0.0.8); `ldtype`, `getclass`, `ldarga`, `ldloca`,
  `call.constrained`, and `ldelem` and `stelem` with a token, for structs and type parameters
  (v0.0.9). Every instruction of v0.0.7 runs in a program of the four directories.
- The commits of the stage were checked by mutation, as in D.7. The 15 unit tests that start a JVM
  on `out/stage0/`, those of `TestRunnerTest` and of `reflect.stage0.tools`, fail with the host JDK
  whatever the change, since that JVM ends lines with CRLF and the copy was built into another
  directory; so a mutation ran the other unit test classes and the suite with the host JDK, and the
  two that only `SuiteTest` meets ran the job `unit` in the build image. Each commit message lists
  the mutations that made its tests fail.
- VM0 reads the backing type of an enum from its `TypeDef` row without loading the enum, since an
  enum lists static fields of its own type, whose layout would load the enum again.
- VM0 finds the zero values of the locals of a method when the method first runs, not when its class
  loads: the backing type of an enum may come from another module, and a method that never runs
  needs none, so a local of a struct stops VM0 only in a method that runs.
- A box holds its value as the stack holds it, the low 8 or 16 bits of a small type widened at
  `box`, so `unbox` pushes it unchanged, and `ceq.ref` compares the raw bits of two values, a NaN
  payload included; Java's `Float.equals` and `Double.equals` would merge every NaN.
- Gaps found in the stage: A.2 item 30, the exceptions of v0.0.8, and item 31, `CLASS` and
  `VALUETYPE` of another module.
- Linux exit check: pending, as for v0.0.6 (D.7); the WSL distribution `Ubuntu-24.04` still has no
  Docker Desktop integration on 2026-11-11. By a decision in chat on 2026-11-11, the tag `v0.0.7`
  came after the Windows check alone, unlike Q53. The Linux result goes here.

### D.9 v0.0.8 implementation (2026-11-12 to 2026-11-13)

- Windows exit check, 2026-11-13: in a fresh clone of `2f9365a`, in a path with spaces,
  `docker/dev.ps1 all` passes in 139.4 s with Windows PowerShell 5.1.26100.9711 and Docker 29.9.2.
  The `unit` job runs 297 tests with 0 failures. The `bytecode` job passes 85 files, the 15
  programs of `run/exceptions/` and the `expect-throws` tests of earlier stages among them.
  `lake build` succeeds with the two known `sorry` warnings.
- The opcode report of that run lists 7 of the 159 R0 opcodes, each of v0.0.9: `ldtype`,
  `getclass`, `ldarga`, `ldloca`, `call.constrained`, and `ldelem` and `stelem` with a token, for
  structs and type parameters. Every instruction of v0.0.8 runs in a program of `run/exceptions/`.
- The commits of the stage were checked by mutation, as in D.8. For the last three, a mutation ran
  `VmTest` and the suite, with the other unit test classes of `reflect.stage0.vm` for the limit of
  frames and the state failed, and `CodeTest` and `DebugTest` for the traces, since the reader keeps
  the offsets. Each commit message lists the mutations that made its tests fail.
- VM0 makes its exceptions past the limit of frames: the `StackOverflowError` of the limit runs the
  constructors of its class four frames past it, and while VM0 makes an exception, only the JVM's
  stack bounds the calls. A static initializer whose call the limit stops has failed, with that
  error as its cause, as on the JVM.
- The limit keeps the JVM's `StackOverflowError` from calls, so `VmTest` meets the fault of Q94
  through a cycle of base types, A.2 item 27, the one path to it that VM0 keeps; that test needs
  another path when item 27 is settled.
- The reader keeps the code offset of each instruction in the body, which the writer ignores. Each
  frame marks the instruction that it starts, and `newobj` records the trace before the
  constructor runs, so no frame of a constructor enters it, as Java's `fillInStackTrace` leaves
  them out. VM0 finds the DEBUG entry of an offset among the line entries of the body, which the
  reader gives in increasing offset.
- `test` does not compare standard error (Q90), so `VmTest` checks the traces. Its helper `run`
  leaves out the frames and the causes of an uncaught exception, so the tests of earlier stages
  state only its text, and three tests check whole traces, one with the example of Q117.
- The report of an uncaught exception ends its chain of causes at a cause that it holds already, as
  Java marks a circular reference; without the mark, VM0 would print such a chain forever. Only
  hand-written code makes one, by a constructor that passes `this` as the cause to the constructor
  of its base, as `m.Loop` of `VmTest` does; as in Java, source cannot reach `this` before that
  call.
- A gap found in the stage: A.2 item 34, the exit codes and the report of README §6.2.
- Linux exit check: pending, as for v0.0.7 (D.8); no Linux host was reached on 2026-11-13. By a
  decision in chat on 2026-11-13, the tag `v0.0.8` came after the Windows check alone, unlike Q53.
  The Linux result goes here.

### D.10 v0.0.9 implementation (2026-11-13 to 2026-11-27)

- Windows exit check, 2026-11-27: in a fresh clone of `f071310`, in a path with spaces,
  `docker/dev.ps1 all` passes in 76.2 s with Windows PowerShell 5.1.26100.9711 and Docker 29.9.2.
  The `unit` job runs 381 tests with 0 failures. The `bytecode` job passes 101 files, the 9
  programs of `run/generics/` and the multi-module tests of `run/modules/` and `run/integration/`
  among them. `lake build` succeeds with the two known `sorry` warnings.
- The opcode report of that run lists none of the 159 R0 opcodes, so item 3 of the exit test of
  README §8 holds. The jobs `bytecode` and `all` pass `--cover-r0` (Q128). So from here, a change
  that leaves an R0 opcode unrun fails them.
- The commits of the stage were checked by mutation, as in D.9. Each mutation ran in a fresh copy
  of the checkout, so that no mutation entered the working tree, even when a run stopped half way.
  A mutation ran the unit test classes of the change, or the job `bytecode` for the programs of
  the suite. Each commit message lists the mutations that made its tests fail.
- VM0 keeps one run-time type per definition and list of closed type arguments, nullability
  included. `VAR` in the metadata of an instantiation (its fields, base, interfaces and `Override`
  rows) closes through its type arguments. An override compares closed types only when either
  signature names a type parameter. Otherwise it compares spellings, so the check loads no type.
- Each closed type has one class object. `int` and its struct share one (TYP-03, Q123). VM0 finds
  a native by the name of its definition, so every instantiation of `Class<T>` shares the natives
  of the stub.
- VM0 keeps one run-time method per run-time type, method definition and list of closed method
  arguments. Generic virtual methods and generic overrides stop VM0, as R0 leaves them out
  (BOOT-02; README §7.10).
- Each frame holds its receiver class `R`. Every call passes the type of its method as `R`.
  So the caches of a method (its links, zeros and catch types) hold for each of its frames.
  `call.recv` and `call.svirt` pass another `R` and are outside R0. They would need caches of
  their own.
- The `Override` rows of `String` in the stub name `compareTo(!0)`, the signature that
  `Comparable<T>` declares (Q131), not the signature after substitution.
- In a multi-module test, a file in a directory below that of `test.rfla` round-trips only, since
  README §6.3 makes a module of each other file of that directory.
- VM0 does not check `.exports` (MOD-08). No code of VM0 reads them, so the integration test
  exports its namespace without a check.
- Gaps found in the stage: A.2 items 42 to 45, settled with Q130 to Q133, and items 46 and 47,
  for v0.1. Commit `f071310` records items 46 and 47 with tests in `VmTest`.
- Linux exit check: pending (Q129), as for v0.0.8 (D.9). The tag `v0.0.9` came after the Windows
  check alone. The squash of `v0.0.x` into `main` waits for the Linux run (README §8). Nothing is
  pushed. The Linux result goes here.
