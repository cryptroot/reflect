# Bytecode and module files

The `.rflc` module format, its metadata, the instruction set, verification, the `.rfla`
assembly syntax, binary compatibility and the format's limits. The reader, writer, assembler,
disassembler and verifier form one library, `reflect.bytecode`, shared by `rflc`, `rfla`, `rfld`,
emit and the VM (ARC-11). Conventions: [architecture.md](architecture.md) §0.

## 1. Overview

- **BC-01** Bytecode is stack-based like CIL: compact, easy to emit and to verify.
  The VM translates each method into a register form on first execution (vm.md §6); that form is
  also the baseline JIT's input (jit-aot.md §4).
- **BC-10** Everything is little-endian. Table columns have fixed widths (BC-11);
  integers in blobs and code use LEB128 (unsigned) or SLEB128 (signed); other fixed-width fields
  are noted. Format versions change freely before v1.0. Which versions a reader accepts: BC-20.
  - [Proposed] From v1.0 a minor version only adds.

  *Rationale:* A fixed-width row is read in place, and a later minor can append a column to it; a
  LEB128 row would allow neither.

## 2. File layout

- **BC-02** A module file is a header, a section directory and the sections. This
  document describes format 0.1: formatMajor 0 and formatMinor 1.

  | Offset | Size | Header field | Content |
  |---|---|---|---|
  | `0` | `4` | `magic` | `RFLC` |
  | `4` | `2` | `formatMajor` | u16 |
  | `6` | `2` | `formatMinor` | u16 |
  | `8` | `4` | `flags` | header flags, u32; other bits zero (BC-20) |
  | `12` | `16` | `reserved` | zero |
  | `28` | `4` | `sectionCount` | u32, the number of directory entries |
  | `32` | `32` | `contentHash` | the module's identity (BC-22) |

  | Header flag | Name | Meaning |
  |---|---|---|
  | `01` | `UNSAFE` | the module declares `unsafe;` (UNS-02) |
  | `02` | `DELTA` | the module is a hot-reload delta (REFL-07); until v0.5 a reader rejects it, as it rejects the `DELTA` section |

  The section directory follows the header: sectionCount entries of 12 bytes, each an id, an
  offset from the start of the file and a length, all u32, sorted by id. Each section starts at
  an offset that is a multiple of 8 bytes: the first one where the directory ends, rounded up,
  and each later one where the section before it ends, rounded up. Zero bytes fill the gaps, and
  the file ends where its last section ends. Bit 31 of an ID marks an ancillary section:

  | ID | Section | Content |
  |---|---|---|
  | `00000001` | `IDENTS` | identifiers and namespace names, UTF-8 |
  | `00000002` | `LITERALS` | string literals, UTF-16LE code units (unpaired surrogates allowed) |
  | `00000003` | `BLOBS` | signatures (BC-03), constant values (§3.1) and annotation values |
  | `00000004` | `TABLES` | table directory, then the rows of each table (§3.1) |
  | `00000005` | `CODE` | method bodies (§6) |
  | `00000006` | `DELTA` | base module hash and change list, only in delta modules (reflection.md §8); its layout comes with v0.5, and until then a reader rejects it |
  | `80000001` | `DEBUG` | ancillary, optional: contentHash, the source files (relative path and SHA-256), then per method token its line table and local names (§6) |

  IDENTS, LITERALS and BLOBS are heaps. A heap is a run of entries, from its empty entry at offset
  0, one zero byte, to its end. An entry is a ULEB128 length, then that many units: UTF-8 bytes in
  IDENTS, UTF-16LE code units of two bytes in LITERALS, bytes in BLOBS. Heaps are referenced by the byte offset of an
  entry's length from the start of the heap (BC-22); table rows by a **token**
  `(table << 24) | row`, rows counted from 1, token 0 meaning none (CIL's scheme). A token names an
  existing row of a table that its column admits (§3.1), so its row number is at most the row
  count of the table. The writer deduplicates heap entries in the order of a canonical traversal,
  so equal inputs give equal
  bytes (BOOT-05). Ancillary sections sort last, so stripping them removes their directory
  entries and the end of the file.

- **BC-20** Unknown content. An ancillary section is one a reader may skip: the
  module means the same without it. Every other section is critical. A reader:
  1. rejects a format version it does not accept: before v1.0 (formatMajor 0), every formatMinor
     other than its own; from v1.0, a newer formatMinor;
  2. rejects an unknown critical section, an unknown table, and a flag bit it does not know, in
     the header or in a flags column;
  3. skips an unknown ancillary section and keeps its bytes, so tools write it back unchanged and
     the round trip of BC-08 holds;
  4. treats a known ancillary section that describes critical content as absent when it does not
     start with the module's contentHash: it is a stale copy, and the reader keeps its bytes as in
     item 3.

  From v1.0 the writer stamps the lowest formatMinor its content needs; an ancillary section needs
  no newer minor. Critical content holds no source positions: line tables, local names and source
  files live in DEBUG, keyed by method token. Stripping DEBUG or moving a line therefore changes no
  critical byte.

  A reader that rejects a module names the byte offset of the fault in its message, in the form
  `offset 0x<HEX>: ` with uppercase hexadecimal digits.
  *Rationale:* Without the two kinds of section, a minor version after v1.0 could not add a section
  that older readers skip safely, nor a flag that they are sure to reject.

- **BC-22** Identity. contentHash is the SHA-256 of header bytes 4 to 27
  (formatMajor, formatMinor, flags and reserved), followed by each critical section as its id
  (u32), its length (u32) and its bytes, in directory order. Every offset inside a section is
  relative to the start of the section it points into, so stripping an ancillary section, which
  shrinks the directory, changes no hashed byte; nor does moving a line (BC-20). Deltas name their
  base by contentHash (REFL-07), incremental builds key on it (CMP-04), and a signature section
  can sign it. Two builds that differ only in lines share one contentHash; the SHA-256 of each
  source file in DEBUG tells a debugger which source a DEBUG matches. A signature over contentHash
  does not cover DEBUG.
  *Rationale:* If contentHash covered every section, stripping DEBUG or moving a line would change
  the identity of a module, and a delta would lose its base.

- **BC-24** Canonical form. Each valid module has exactly one encoding, so the round
  trip of BC-08 is exact by construction. A module that breaks one of these rules is invalid, and
  a reader rejects it:
  1. LEB128 values are minimal and fit their field: no value has a redundant last byte, `<i8>` and
     the `Constant` value of a `long` or a `ulong` fit 64 bits, the `Constant` value of a smaller
     integer or a `char` fits its type, that of an enum the backing type that it states, and
     every other LEB128 value fits 32 bits. Since a branch offset spans other branches, a body can
     have more than one layout of minimal values; it takes the smallest, in which each branch is as
     short as in any other. The writer finds it by repeating the layout until no size changes;
     sizes only grow, so the repetition ends at the smallest layout.
  2. Padding, `reserved` and every flag that the format does not define are zero.
  3. A section is present only when it has content, and the directory lists the sections by ID
     with no ID twice (BC-02). IDENTS, LITERALS, BLOBS and TABLES are always present, CODE when a
     method has a body, and DEBUG only when a method has a line entry or a named local.
  4. TABLES lists the present tables only, and each row has the size that its table and the
     formatMinor give. `Module` has exactly one row.
  5. A table with a key is sorted by it, and no two of its rows have equal keys; the other tables
     keep the runs of §3.1, and their first-row columns follow from those runs.
  6. Heap entries are unique, and every entry except the empty one at offset 0 is referenced from
     a critical section. The entries come in the order of their first reference, met by visiting
     the tables in ID order, their rows in order and their columns in order, a `Constant` value
     before the LITERALS entry it holds, then the bodies in CODE in order, each with its `locals`
     before the operands of its instructions.
  7. Bodies follow BC-17, `Method.code` is 0 for a method without a body, and regions and frames
     follow the orders of BC-18 and BC-19.
  8. Signatures follow BC-03: a primitive is its code, and `GENERIC` is set exactly when a method
     has type parameters, and a `MethodSpec` has one type argument per type parameter of its
     method.
  9. DEBUG lists methods by token, line entries by offset and locals by index, and each file that
     a line entry names once, in the order of first use.
  10. contentHash holds the value of BC-22, and no value exceeds a limit of BC-21.

  The writer writes no module that breaks a constraint that §2 to §6 state on the header, the
  tables, the signatures, the bodies and DEBUG, and the reader rejects such a module, with the
  byte offset in its message (BC-20). Rules that describe behaviour (§5) and verification (§7)
  are enforced when code runs and by the verifier: VM0 reports a violation that it meets while
  linking as a `TypeLoadError`. A reader checks canonical form by writing the model it read
  again and accepting the module only if the bytes are equal; it names the first byte that
  differs, and leaves the kept sections out of the comparison.

## 3. Metadata tables

- **BC-11** Tables, their IDs and their main
  columns, sorted by the key in parentheses; a table without a key keeps its rows in runs by owner
  (§3.1):

  | ID | Table | Columns |
  |---|---|---|
  | `01` | `Module` | name, version (BLD-01), flags, `main` class (VM-12) |
  | `02` | `ModuleRef` (name) | name, flags `transitive`, `static` |
  | `03` | `Export` (namespace, kind, target) | namespace, kind `exports`/`opens`, target module name; one row per target |
  | `04` | `Service` (service) | kind `provides`/`uses`, service type, provider types |
  | `05` | `TypeDef` (namespace, name, enclosing type) | name, namespace, kind (class, interface, struct, ref struct, record, record struct, enum, annotation), modifiers, base type, enum backing type, enclosing type, first field, first method, first generic parameter |
  | `06` | `TypeRef` (scope, namespace, name) | resolution scope (module reference or enclosing type reference), namespace, name |
  | `07` | `TypeSpec` (signature) | signature blob: primitives, nullable types, arrays, instantiations, type parameters, intersections, pointers |
  | `08` | `Field` | flags (visibility, static, final, const, backing field), name, type signature |
  | `09` | `Method` | flags (visibility, static, virtual, abstract, final, constructor, native, extern, unsafe, mutating, const, precompile, synthesized), name, method signature, code offset, first parameter, first generic parameter |
  | `0A` | `Param` | flags (`scoped`, extension `this`), name; `ref`, `in` and `out` are in the parameter's type, and variadic in the method signature (BC-03) |
  | `0B` | `GenericParam` (owner, index) | owner, index, name, kind (`class`, `struct`, none) |
  | `0C` | `GenericConstraint` (param, bound) | parameter, bound type |
  | `0D` | `InterfaceImpl` (class, interface) | class, interface type |
  | `0E` | `Override` (class, overridden method) | class, implementing method, overridden method (instance, static or constructor slot) |
  | `0F` | `MemberRef` (parent, name, signature) | parent type, name, signature |
  | `10` | `MethodSpec` (method, instantiation) | method, instantiation blob |
  | `11` | `Property` (owner, name) | owner, name, type, flags |
  | `12` | `Event` (owner, name) | owner, name, type, flags |
  | `13` | `Accessor` (owner) | property, event or indexer; kind `get`/`set`/`add`/`remove`; method |
  | `14` | `Annotation` (target) | target token, annotation type, value blob, retention |
  | `15` | `Constant` (field) | `const` field, value blob (primitives, strings, enums, class references, read-only arrays) |
  | `16` | `Provenance` (member) | generated member, generator type (`generatedBy`, ex §6.7) |
  | `17` | `TupleNames` (owner) | signature owner, element names blob |

  Every column is a little-endian u32, so any row is read in place without decoding the rows
  before it, and a row has four bytes per column. The row size follows from the table and the
  formatMinor; TABLES states it, and the reader checks it. A later minor may append columns to a
  table. A reader treats the columns appended since a module's minor as zero, and the zero value
  of an appended column means what modules meant before it existed (a variance column's 0 is
  invariant). Because TABLES states every row size, a tool skips a table that it does not know.
  LEB128 stays in blobs and code.
  *Rationale:* LEB128 rows would lose random access and leave no way to append a column.
  - [Proposed] The tables `Service`, `Property`, `Event`, `Accessor`, `Annotation`, `Provenance`
    and `TupleNames` have an ID but no layout. Each gets its layout in the version that first
    needs it; until then a reader rejects it as unknown (BC-20).

- **BC-26 [Open]** No rule rejects a cycle of base types, such as `a.A extends a.B` and
  `a.B extends a.A`: the writer and the reader check the kind and the flags of a base of the
  module, but not the chain, and VM0 loads each base before its class, so it recurses until its
  stack overflows, and reports `reflect.core.StackOverflowError`. The JVM throws
  `ClassCircularityError`. Settle before v0.1, where `rflc0` writes modules: a rule of BC-11 for
  bases of the module, and a `TypeLoadError` for a cycle through another module. Settling it and
  VM-26 removes the paths that VM0 has to the fault of the JVM's own stack (BOOT-04); a test
  reaches that fault through such a cycle.

- **BC-12** Overrides are explicit rows: the compiler records which slot
  each `override` fills, so the VM builds vtables and static dispatch tables without matching names at
  link time. Each `VIRTUAL` or `ABSTRACT` instance method starts a slot, unless an `Override` row of
  its class names a method of a base class; then it fills that method's slot, and a class method
  fills at most one such slot. A class has one row per interface method that one of its methods
  implements (MEM-03), and an interface method that overrides a method of a superinterface has one
  too. A row names the method that source overrides, an override included, as BC-09 assumes, and
  `callvirt` of a class method takes the slot from the vtable of the receiver's class. Loading
  checks each row: the method that it names exists in a supertype, is a `VIRTUAL` or `ABSTRACT`
  instance method that is not `FINAL`, and has the parameter types of the override (MEM-02). A
  violation, such as a row whose overridden method is not in any supertype, is a link error
  (`TypeLoadError`).
  Return types are covariant (MEM-02). An override that returns a reference subtype of the base's
  return type fills the base slot itself, so explicit rows need no bridge for it. Loading checks
  that an override's return type converts without a bridge to the return type of the method it
  replaces in the slot, the nearest one in its base classes, so a module compiled against an older
  base cannot widen it, and an implementation's to that of the interface method that its row
  names; otherwise `TypeLoadError`.
  - [Proposed] When the return type needs boxing or nullable wrapping, the row names the
    synthesized bridge that converts the result, and that bridge fills the base slot; the override
    keeps a slot of its own, which a subclass may override with the same type.
- **BC-13 [Proposed]** Annotations with retention `SOURCE` are not written; `CLASS` ones are
  written but invisible to run-time reflection; `RUNTIME` ones are visible (META-01).

### 3.1 Table layouts

TABLES starts with its directory: the number of present tables, then for each present table,
in ID order, its ID, its row count and its row size, all u32. The rows of each table follow in
directory order without padding. A table is present when it has at least one row, and rows are
numbered from 1.

The layouts below cover the tables that format 0.1 uses. The other tables get theirs in the version
that first needs them; until then a reader rejects them as unknown (BC-20). Each column is a
u32, in the order given:

| Table | Column | Content |
|---|---|---|
| `Module` | `name` | IDENTS offset of the module name |
| `Module` | `major` | version major (BLD-01) |
| `Module` | `minor` | version minor |
| `Module` | `patch` | version patch |
| `Module` | `flags` | no flag is defined yet |
| `Module` | `main` | `TypeDef` row of the descriptor's `main` class (VM-12), a type without type parameters, or 0 |
| `ModuleRef` | `name` | IDENTS offset of a required module |
| `ModuleRef` | `flags` | `ModuleRef` flags |
| `Export` | `namespace` | IDENTS offset, not 0, since no module exports the global namespace (MOD-01) |
| `Export` | `kind` | `Export` kind |
| `Export` | `target` | IDENTS offset of the module it is qualified to, or 0 for every module |
| `TypeDef` | `name` | IDENTS offset of the simple name |
| `TypeDef` | `namespace` | IDENTS offset, 0 for a nested type |
| `TypeDef` | `kind` | `TypeDef` kind |
| `TypeDef` | `flags` | visibility and `TypeDef` flags |
| `TypeDef` | `base` | token of a `TypeDef`, `TypeRef` or `TypeSpec` row, or 0 |
| `TypeDef` | `backing` | the signature code of an enum's integral backing type (DAT-05): `I8`, `U8`, `I16`, `U16`, `I32`, `U32`, `I64` or `U64`, not `CHAR`; otherwise 0 |
| `TypeDef` | `enclosing` | `TypeDef` row of the enclosing type, or 0 |
| `TypeDef` | `fields` | first `Field` row |
| `TypeDef` | `methods` | first `Method` row |
| `TypeDef` | `typeParams` | first `GenericParam` row |
| `TypeRef` | `scope` | token of a `ModuleRef` row, or of the `TypeRef` row of the enclosing type |
| `TypeRef` | `namespace` | IDENTS offset, 0 for a nested type |
| `TypeRef` | `name` | IDENTS offset |
| `TypeSpec` | `signature` | BLOBS offset of a bare type (BC-03) that no `TypeDef` or `TypeRef` row is |
| `Field` | `flags` | visibility and `Field` flags |
| `Field` | `name` | IDENTS offset |
| `Field` | `signature` | BLOBS offset of a `FIELD` signature |
| `Method` | `flags` | visibility and `Method` flags |
| `Method` | `name` | IDENTS offset |
| `Method` | `signature` | BLOBS offset of a `METHOD` signature |
| `Method` | `code` | CODE offset of the body, or 0 for a method without one |
| `Method` | `params` | first `Param` row |
| `Method` | `typeParams` | first `GenericParam` row |
| `Param` | `flags` | `Param` flags |
| `Param` | `name` | IDENTS offset |
| `GenericParam` | `owner` | token of the `TypeDef` or `Method` row that declares it |
| `GenericParam` | `index` | position among the owner's type parameters, from 0 |
| `GenericParam` | `name` | IDENTS offset |
| `GenericParam` | `kind` | `GenericParam` kind |
| `GenericConstraint` | `param` | `GenericParam` row |
| `GenericConstraint` | `bound` | token of a `TypeDef`, `TypeRef` or `TypeSpec` row |
| `InterfaceImpl` | `class` | `TypeDef` row |
| `InterfaceImpl` | `interface` | token of a `TypeDef` row of an interface or an annotation type, or of a `TypeRef` or `TypeSpec` row |
| `Override` | `class` | `TypeDef` row |
| `Override` | `implementation` | `Method` row of the method, or of its bridge, that fills the slot: a `VIRTUAL` or `ABSTRACT` instance method of the class |
| `Override` | `overridden` | token of the `Method` row of another type, or of the `MemberRef` row with a `METHOD` signature, whose slot it fills |
| `MemberRef` | `parent` | token of a `TypeRef` or `TypeSpec` row |
| `MemberRef` | `name` | IDENTS offset |
| `MemberRef` | `signature` | BLOBS offset of a `FIELD` or `METHOD` signature |
| `MethodSpec` | `method` | token of a `Method` or `MemberRef` row of a `GENERIC` method |
| `MethodSpec` | `instantiation` | BLOBS offset of an `INSTANTIATION` signature, with one type argument per type parameter of the method (BC-03) |
| `Constant` | `field` | `Field` row of a `const` field |
| `Constant` | `value` | BLOBS offset of the value |

- IDENTS offset 0 holds the empty identifier. A type in the global namespace and a nested type
  have namespace 0; a nested type takes its namespace from its outermost enclosing type.
- A class or a class record with base 0 extends `reflect.core.Object`; only `reflect.core.Object`
  of module `reflect.core`, an interface, an annotation type and a value type have no base class.
  `InterfaceImpl` rows list the interfaces that an interface extends, or that a class or a struct
  implements. Only a class or a class record has a base type, and its base is a class that is
  neither `FINAL` nor a record: a reader checks a base that the module defines, and a VM one of
  another module when it loads the type, as it checks that an `InterfaceImpl` row of another module
  names an interface.
- Each name has the form that `.rfla` spells: the name of a type, a field, a method, a
  parameter, a type parameter, a `MemberRef` and a local in DEBUG is an `Ident` of §8.1, and a
  module name, a namespace and the target of an `Export` row are a `QName`. Only a namespace, the
  name of a parameter and the target of an `Export` row may be empty: the global namespace, a
  parameter without a name and an export to every module.
- A `requires` cycle is an error (MOD-03), so no `ModuleRef` row holds the module's own name.
- `fields`, `methods`, `params` and `typeParams` give the first row of the owner's run of rows.
  The run ends where the next owner's run starts, or at the end of the table. An empty run starts
  where the next one does, so a column whose table has no rows holds 1. `GenericParam` rows owned
  by types come before those owned by methods, so the run of the last type ends where the run of
  the first method starts. `Field`, `Method`, `Param` and `GenericParam` keep each run in
  declaration order, and the runs in the order of their owners.
- A `GenericParam` row holds the token of the owner whose run holds it and its position in that
  run, so the rows are sorted by their key; `VAR n` and `MVAR n` name the type parameter at
  position n (BC-03). No two type parameters of one owner share a name, and one of a method may
  share a name with one of its type, which it hides in `.rfla`. The `GenericConstraint` rows
  of a type parameter list each of its bounds once.
- A reference names a member by its type, its name and its signature, so no two `Field` rows
  of a type have the same name and type, and no two `Method` rows the same name and signature.
  Overloads, and fields of one name with other types, stay valid, as in CIL.
- A `MemberRef` row whose parent is the `TypeSpec` row of an instantiation of a type of the module
  names a `Field` row of that type with its name and type, or a `Method` row with its name and
  signature, which the reader checks. A member that the type inherits is named through the type
  that declares it. A VM finds a member of a type of another module when it
  links the reference (VM-16).
- A token names a type by name through its `TypeDef` or `TypeRef` row, and any other type through
  the `TypeSpec` row of that type, so each type has one token (BC-24). A `TypeSpec` row holds a
  primitive, a nullable type, an array, an instantiation, a type parameter, an intersection or
  a pointer, never a type by name, `VOID`, a wildcard or `BYREF`.
- The `TypeDef` row of a type with type parameters names no instantiation, so no instruction,
  region, stack map frame, base type, interface or bound names it, and no instruction or `Override`
  row names a `Field` or `Method` row of the type. Code names the type through the `TypeSpec` row of
  an instantiation, `Box<!0>` in the code of `Box` itself and `Box<int>` elsewhere, and its members
  through `MemberRef` rows whose parent is that `TypeSpec` row. The `main` class has no type
  parameters, since VM-12 runs `main` without type arguments. A VM rejects the `TypeRef` row
  of a generic type of another module where a use names it, when it loads the type (VM-13).
- A `MethodSpec` row names a `Method` or `MemberRef` row of a `GENERIC` method. A row for a
  member of a type with type parameters is valid while no use names it. An instruction that names
  the row is refused, as if it named the member. An `Override` row never names a `MethodSpec`
  row (BC-11).
- Keys compare column by column: identifiers by their UTF-8 bytes, signatures by their bytes, and
  the other columns as unsigned numbers.
- A constructor is named `new` and a static initializer `static`. Both have the `CONSTRUCTOR`
  flag, and a static initializer also has `STATIC`. Both words are reserved in source, so no
  method name can clash with them.
- A method has a body unless it is `ABSTRACT`, `NATIVE` or `EXTERN`.
- A field has a `Constant` row exactly when it is `CONST`. The value blob holds the value in the
  encoding of the field's type: `BOOLEAN` as one byte, 0 or 1; signed integers as SLEB128; unsigned
  integers and `CHAR` as ULEB128; `F32` and `F64` as their IEEE 754 bit patterns;
  `reflect.core.String` as a ULEB128 offset into LITERALS; an enum as the signature code of its
  backing type, `I8` to `U64`, in one byte, then the value in the encoding of that type, as CIL's
  `Constant` table states the type of an enum's value. An integer or a `char` lies in the
  range of its type, and the value of an enum in that of its code. A reader so decodes the value of
  an enum of another module, whose backing type it does not know: for an enum of the module the code
  is its backing type, and a VM checks that the type of another module is an enum with that backing
  type when `ldconst` links. A `Constant` holds a primitive, a `reflect.core.String` or an
  enum. [Proposed] Class references and read-only arrays come with the version that first needs
  them.

Flags and kinds of the columns follow. A flag that the table does not list is zero (BC-20).
`TypeDef`, `Field` and `Method` flags hold at most one visibility flag; with none, the member is
package-private (MOD-08). `TypeDef` flags hold at most one of `FINAL`, `SEALED` and `UNSEALED`.

| Column | Value | Name | Meaning |
|---|---|---|---|
| visibility | `01` | `PUBLIC` | `public` |
| visibility | `02` | `PROTECTED` | `protected` |
| visibility | `04` | `PRIVATE` | `private` |
| `TypeDef` kind | `00` | `CLASS` | class |
| `TypeDef` kind | `01` | `INTERFACE` | interface |
| `TypeDef` kind | `02` | `STRUCT` | struct |
| `TypeDef` kind | `03` | `REF_STRUCT` | `ref struct` |
| `TypeDef` kind | `04` | `RECORD` | class record |
| `TypeDef` kind | `05` | `RECORD_STRUCT` | `record struct` |
| `TypeDef` kind | `06` | `ENUM` | enum |
| `TypeDef` kind | `07` | `ANNOTATION` | annotation type |
| `TypeDef` flags | `08` | `ABSTRACT` | `abstract` |
| `TypeDef` flags | `10` | `FINAL` | `final` |
| `TypeDef` flags | `20` | `SEALED` | `sealed` |
| `TypeDef` flags | `40` | `UNSEALED` | `unsealed` |
| `Field` flags | `08` | `STATIC` | `static` |
| `Field` flags | `10` | `FINAL` | `final` (BC-23) |
| `Field` flags | `20` | `CONST` | `const`, which is also `STATIC` and has a `Constant` row |
| `Field` flags | `40` | `BACKING` | backing field of a property (MEM-13) |
| `Method` flags | `0008` | `STATIC` | `static` |
| `Method` flags | `0010` | `VIRTUAL` | `virtual` |
| `Method` flags | `0020` | `ABSTRACT` | `abstract` |
| `Method` flags | `0040` | `FINAL` | `final` |
| `Method` flags | `0080` | `CONSTRUCTOR` | constructor or static initializer |
| `Method` flags | `0100` | `NATIVE` | `native` (LIB-03) |
| `Method` flags | `0200` | `EXTERN` | `extern` |
| `Method` flags | `0400` | `UNSAFE` | `unsafe` |
| `Method` flags | `0800` | `MUTATING` | `mutating` (DAT-02) |
| `Method` flags | `1000` | `CONST` | `const` |
| `Method` flags | `2000` | `PRECOMPILE` | `@Precompile` (JIT-03) |
| `Method` flags | `4000` | `SYNTHESIZED` | made by the compiler |
| `Param` flags | `01` | `SCOPED` | `scoped` |
| `Param` flags | `02` | `THIS` | receiver of an extension method (MEM-09) |
| `ModuleRef` flags | `01` | `TRANSITIVE` | `requires transitive` |
| `ModuleRef` flags | `02` | `STATIC` | `requires static` |
| `Export` kind | `00` | `EXPORTS` | `exports` |
| `Export` kind | `01` | `OPENS` | `opens` |
| `GenericParam` kind | `00` | `NONE` | no kind bound |
| `GenericParam` kind | `01` | `CLASS` | `T extends class` |
| `GenericParam` kind | `02` | `STRUCT` | `T extends struct` |

## 4. Signatures

- **BC-03** A type signature is a code byte followed by its operands. A
  signature in BLOBS starts with its kind, `FIELD`, `METHOD`, `LOCALS` or `INSTANTIATION`; a
  `TypeSpec` blob is a bare type. `<tok>` is a ULEB128 token of a `TypeDef` or `TypeRef` row; `<n>`
  and `<count>` are ULEB128.

  | Code | Name | Meaning | Operands |
  |---|---|---|---|
  | `01` | `VOID` | `void`, only as a return type | |
  | `02` | `BOOLEAN` | `boolean` | |
  | `03` | `I8` | `byte` | |
  | `04` | `U8` | `ubyte` | |
  | `05` | `I16` | `short` | |
  | `06` | `U16` | `ushort` | |
  | `07` | `CHAR` | `char` | |
  | `08` | `I32` | `int` | |
  | `09` | `U32` | `uint` | |
  | `0A` | `I64` | `long` | |
  | `0B` | `U64` | `ulong` | |
  | `0C` | `F32` | `float` | |
  | `0D` | `F64` | `double` | |
  | `10` | `CLASS` | reference type by name | `<tok>` |
  | `11` | `VALUETYPE` | value type by name | `<tok>` |
  | `12` | `GENERICINST` | instantiation | a `CLASS` or `VALUETYPE` type, `<count>`, the type arguments |
  | `13` | `VAR` | type parameter of the type (`!0`) | `<n>` |
  | `14` | `MVAR` | type parameter of the method (`!!0`) | `<n>` |
  | `15` | `NULLABLE` | nullable reference type `T?` | type |
  | `16` | `ARRAY` | one-dimensional array | element type |
  | `17` | `PTR` | pointer | element type |
  | `18` | `BYREF` | `ref`, `in` or `out` reference | BYREF kind, type |
  | `19` | `WILDCARD` | `?`, `? extends T`, `? super T` | WILDCARD kind, then the bound unless the kind is `ANY` |
  | `1A` | `INTERSECTION` | canonical intersection | `<count>`, the components: the class first, then the interfaces by qualified name (GEN-06) |
  | `20` | `FIELD` | field signature | type |
  | `21` | `METHOD` | method signature | METHOD flags, `<count>` type parameters if `GENERIC`, `<count>` parameters, return type, parameter types |
  | `22` | `LOCALS` | local variable signature | `<count>`, the types |
  | `23` | `INSTANTIATION` | type arguments of a `MethodSpec`, one per type parameter of its method | `<count>`, the types |

  | BYREF kind | Name | Meaning |
  |---|---|---|
  | `00` | `REF` | `ref` |
  | `01` | `IN` | `in`, a `ref readonly` |
  | `02` | `OUT` | `out` |

  | WILDCARD kind | Name | Meaning |
  |---|---|---|
  | `00` | `ANY` | `?` |
  | `01` | `EXTENDS` | `? extends T` |
  | `02` | `SUPER` | `? super T` |

  | METHOD flag | Name | Meaning |
  |---|---|---|
  | `01` | `STATIC` | no `this` argument |
  | `02` | `GENERIC` | the method has type parameters, and their count follows |
  | `04` | `VARIADIC` | the last parameter is variadic (MEM-10) |

  A kind byte and the flags byte are one byte each. In a signature a primitive is always its code,
  never `VALUETYPE` of its struct: `reflect.core.Int32` is `I32`. A token may name the struct's own
  `TypeDef` or `TypeRef` row, which `.rfla` writes in brackets (BC-08). A nullable value type
  is an instantiation of the nullable wrapper; a tuple is an instantiation of `TupleN` with names in
  `TupleNames`. `scoped` is a parameter flag and `ref struct` a type flag. A signature also
  follows these rules:

  - `VOID` appears only as a return type, and `WILDCARD` only as a type argument.
  - `CLASS` names a reference type: a class, an interface, a record or an annotation type.
    `VALUETYPE` names a value type: a struct, a ref struct, a record struct or an enum (TYP-01).
    The writer and the reader check the kind for a type of the module. Whether a VM checks it
    for a type of another module is open: VM-25 (vm.md).
  - `GENERICINST` has at least one type argument, and for a type that the module defines, one per
    type parameter. A type of the module with type parameters stands only in a `GENERICINST`, so
    `CLASS` or `VALUETYPE` alone never names it. A VM checks both for a type of another module when
    it loads the type (VM-13).
  - `INTERSECTION` has at least two components, each `CLASS` or a `GENERICINST` of `CLASS`. The
    class comes first. The interfaces follow by qualified name, compared as UTF-8 bytes, and no
    name appears twice, since two instantiations of one interface have no common type (GEN-06,
    ex §3.7). A reader knows the kind only of a type that the module defines, so it checks the
    first component against the second only when the first is an interface of the module.
  - `NULLABLE` wraps `CLASS`, a `GENERICINST` of `CLASS`, `ARRAY`, `VAR` or `MVAR`. Value types,
    pointers, references, wildcards and intersections have no nullable form (TYP-01).
  - `VAR` names a type parameter of the type that declares the member, and `MVAR` one of the
    method. In a `MemberRef`, `MVAR` names one of its own `GENERIC` count, and `VAR` is not
    checked, since the parent's type parameters are declared in another module.
  - A `TypeSpec` row serves every type and method that names it, and so does the `TypeSpec`
    parent of a `MemberRef` row, so each use checks their `VAR` and `MVAR` against the type
    parameters in its scope: those of the type for a base type, an interface, a bound of a type
    parameter of the type and an `Override` row, and those of the type and the method for a bound
    of a type parameter of the method and for the instructions, regions and frames of a body, and
    so does the `MethodSpec` row of an instruction. A row
    that nothing names has no scope.
  - The last parameter of a `VARIADIC` signature is an `ARRAY` (MEM-10).
  - The signature of a `Method` row has `STATIC` exactly when the row has it, `GENERIC` exactly
    when the method has `GenericParam` rows, with one type parameter per row (BC-24), and one
    parameter per `Param` row.
  - The types that a signature lists have depth 1, and a type inside another is one deeper: an
    element, a bound, a type argument, a component, or the type of `NULLABLE` or `BYREF`. The
    named type of a `GENERICINST` keeps the depth of the instantiation. `int[][]` has depth 3,
    and BC-21 limits the depth to 255.
  - `BYREF` has depth 1: it stands only as a type that a signature lists, that of a field, a
    parameter, a return value or a local, never inside another type, as in CIL. An array, a
    pointer, a type argument, a bound and a `BYREF` hold no `BYREF`, so `.rfla` spells every type. A
    type argument of a `MethodSpec` is never a `BYREF`, and it holds none.

## 5. Instruction set

- **BC-04** Opcodes are one byte;
  `0xFE` prefixes a second byte. Arithmetic is typed like the JVM's, so the interpreter never
  inspects stack types;
  `boolean`, `byte`, `short` and `char` values widen to `i32` on the stack and narrow with `conv` on
  store, and unsigned values share the slots of their signed widths. A field of type `boolean`,
  `byte`, `ubyte`, `short`, `ushort` or `char` keeps the low 8 or 16 bits of the `i32` that `stfld`
  or `stsfld` stores, and `ldfld` and `ldsfld` widen them by the field's type: `byte` and `short`
  sign-extend, the others zero-extend. An array keeps its elements in the storage kind of its
  element type, which `ldelem.k` and `stelem.k` name: `i8` for `boolean`, `byte` and `ubyte`, `i16`
  for `short`, `ushort` and `char`, the width of the other primitives, and `ref` for references. A
  store keeps the low 8 or 16 bits of an `i32`, as a field does, and `ldelem.i8`, `ldelem.u8`,
  `ldelem.i16` and `ldelem.u16` widen them by their suffix. A `ldelem.k` or `stelem.k` of another
  storage kind than the array's is code that the verifier rejects (BC-07), and VM0 stops at it. An
  enum value is its backing
  integer (DAT-05), on the stack and in a field, a local or an array element, which keeps it as one
  of the backing type does: the arrays of an enum take the storage kind of its backing type, as an
  array type of their own. `box` and `unbox` name a primitive, its struct, an enum or a type
  parameter. For a primitive, its struct or an enum, a box
  keeps the value as a field of that type does, and `unbox` gives it back widened by the type;
  any other type that is not a value type is a `TypeLoadError` when the instruction links, and a
  struct that is not a primitive waits for v0.4. A type parameter names its type argument, so
  `box` leaves a reference, and `unbox` casts one: the cast `(T) o` of source is `unbox !!0` (CIL's
  `unbox.any`). The nullable form (`!0?`, `!!0?`) leaves null too, and `unbox` passes it (NUL-05). An
  instruction exists only where it changes the result: equality and stores ignore signedness
  (`ceq.i32` serves `u32`, `stelem.i8` serves `u8`), and conversions exist only where bits change.
  Other pairs compose: a `double` narrows to `byte` through `conv.f64.i32` then
  `conv.i32.i8`, which gives Java's result, 44 for `(byte) 300.0` (NUM-03). Float arithmetic and the
  conversions between `f32` and `f64` give the canonical NaN of NUM-04 for every NaN result, and
  `neg` changes only the sign bit (MA-01). Operands: `<tok>` is a ULEB128 token, `<n>` a
  ULEB128 index, `<str>` a ULEB128 offset into LITERALS, `<i4>` and `<i8>` SLEB128 constants,
  `<r4>` and `<r8>` IEEE 754 bit patterns of 4 and 8 bytes, `<off>` an SLEB128 branch offset from
  the next instruction; `switch` takes a ULEB128 count, then that many `<off>`, each from the
  instruction after the switch. `ldarg`, `starg` and `ldarga` name an argument of the method, `this`
  first unless it is static; `ldloc`, `stloc` and `ldloca` name a local of its `LOCALS` signature. A
  `<tok>` names a field, a method or a type, as §8.1 gives for each instruction: a field is a
  `Field` row or a `MemberRef` with a `FIELD` signature, a method a `Method` row that is not
  `GENERIC`, a `MemberRef` with a `METHOD` signature that is not `GENERIC`, or a `MethodSpec` row,
  and a type a `TypeDef`, `TypeRef` or `TypeSpec` row. Suffix sets: `t` is one of `i32 i64
  f32 f64`, `u` adds `u32 u64`, `k` is a storage kind, `i8 u8 i16 u16 i32 i64 f32 f64 ref` for loads
  and `i8 i16 i32 i64 f32 f64 ref` for stores.
  The opcode table (§5.1) lists every instruction; an opcode it does not list is invalid, and the
  free places in each range let the family grow. Debuggers write `breakpoint` into loaded code; a
  module never contains it.
  *Rationale:* `unbox` accepts a box of exactly its type, unlike CIL's `unbox` of an enum, which
  accepts a box of the backing type, so a box keeps its own type. A `static final` field stays a
  run-time constant (META-07), which is why only a `const` field has a `Constant` row and `ldconst`.

  | Family | Opcodes | Instructions and stack effect |
  |---|---|---|
  | constants, stack | `00`-`0F` | `nop`; `ldnull` → null; `ldc.i4 <i4>`, `ldc.i8 <i8>`, `ldc.r4 <r4>`, `ldc.r8 <r8>` → value; `ldstr <str>` → `String`; `ldtype <tok>` → `Class<T>`; `ldconst <tok>` → constant of a `const` field, an enum's as its backing integer, no active use of its class; a field that is not `const` is a `TypeLoadError` when the instruction links; `dup`; `pop` |
  | locals | `10`-`17` | `ldarg <n>`, `starg <n>`, `ldarga <n>`, `ldloc <n>`, `stloc <n>`, `ldloca <n>` |
  | arithmetic | `18`-`47` | `add.t sub.t mul.t` (integers wrap); `div` and `rem` over `t` and `u` (integer division by zero throws); `neg.t`; `and or xor not` over `i32 i64`; `shl`, `shr` (arithmetic), `shr.un` (logical) over `i32 i64`, with an `i32` count masked to 5 or 6 bits, the width of the value |
  | comparison | `48`-`67` | `ceq.t`; `clt cle cgt cge` over `t` and `u` → `i32` 0 or 1 (floats per IEEE); `ceq.ref` identity, or class and contents for two boxes without identity (DAT-09) |
  | conversion | `68`-`87` | `conv.<from>.<to>` from `i32 u32 i64 u64 f32 f64` where bits change (wrapping, float to integer saturating) |
  | control | `88`-`B7` | `br <off>`; `brtrue`, `brfalse`, `brnull`, `brnonnull` `<off>`; fused `beq.t bne.t`, and `blt ble bgt bge` over `t` and `u`, `<off>`; `switch <count> <off>...`; `leave <off>` (empties the stack, ends each `catch` handler that holds it but not its target, runs innermost first the `finally` handler of each region whose `try` holds it but not its target, and goes to the target); `endfinally` (empties the stack, and resumes the `leave` or the exception that started its `finally` handler); `ret` |
  | objects | `B8`-`C7` | `newobj <tok>` (args → object); `newobj.svirt <tok>` (class, args → object, virtual constructor of the class); `ldfld <tok>`; `stfld <tok>`; `ldflda <tok>`; `ldsfld`, `stsfld`, `ldsflda <tok>` (a static field that is not `const`; a `const` field is a `TypeLoadError` when the instruction links); `getclass` (object → `Class<?>`); `instanceof <tok>` (false for null; a box is an instance of its value type, of the interfaces of that type and of `Object`; a type parameter tests its type argument; a type with wildcards admits an instance whose type arguments fit each wildcard, TYP-02, and a value type is a subtype only of itself, so `List<int>` is a `List<?>` but not a `List<? extends Object?>`); `castclass <tok>` (of a reference type, or a type parameter that names one; of a type with wildcards, which checks each argument as `instanceof` does; a value type is a link error); `checkalive` (object → object, DAT-08) |
  | value types | `C8`-`CF` | `box <tok>` (value → box, whose run-time type is the enum or the struct of the primitive that `<tok>` names, TYP-03; a type parameter boxes its type argument, and leaves a reference or null); `unbox <tok>` (box of exactly that type → a copy of its value, never a reference into the box, DAT-09; a type parameter casts a reference, and its nullable form passes null); `ldobj`, `stobj`, `cpobj`, `initobj <tok>`; `sizeof <tok>` → `i32` |
  | arrays | `D0`-`E7` | `newarr <tok>` (length → array of the element type that `<tok>` names, each element at its zero value, of an array type that extends `reflect.core.Array`, NUL-07); `ldlen` → `i32`; `ldelem.k`, or `ldelem <tok>` for structs and type parameters; `stelem.k`, `stelem <tok>` for structs and type parameters; `ldelema <tok>` |
  | calls | `E8`-`EF` | `call <tok>`; `call.recv <tok>`; `callvirt <tok>`; `call.svirt <tok>`; `call.constrained <tok> <tok>`; `ldrecv` → `Class<?>` |
  | exceptions | `F0`-`F3` | `throw` (`Throwable` →; throws it, or `NullPointerException` for null); `rethrow` (throws again the exception of the innermost `catch` handler that holds it) |
  | checked arithmetic | `FE 00`-`FE 1F` | `add.ovf sub.ovf mul.ovf` over `i32 i64 u32 u64`; `div.ovf` and `neg.ovf` over `i32 i64`; overflow throws `ArithmeticException` (NUM-03) |
  | checked conversion | `FE 20`-`FE 3F` | `conv.ovf.<from>.<to>` where a value can fail to fit; throws `ArithmeticException` instead of wrapping or saturating |
  | references | `FE 40`-`FE 5F` | `ldind.k`, `stind.k`, `ldind <tok>`, `stind <tok>` through `ref` values and pointers |
  | unsafe only | `FE 60`-`FE 6F` | `localloc` (size → pointer); `ptradd <tok>`, `ptrdiff <tok>` (scaled by the element size); `conv.ptr.i64`, `conv.i64.ptr`; `syscall <n> <n>`, the call number and the argument count (UNS-04) |
  | reserved | `FF` | `breakpoint` for debuggers |

  - [Proposed] Checked arithmetic and conversion, `ldind`, `stind` and the unsafe family, `call.recv`,
    `call.svirt`, `ldrecv`, `newobj.svirt`, `ldflda`, `ldsflda`, `ldelema`, `checkalive`, and the
    value-type instructions other than `box` and `unbox` have the effects that the table gives, but
    no implementation runs them: VM0 stops at an instruction that the R0 column of §5.1 does not
    mark (VM-29).

- **BC-14** Checks performed by instructions: every dereference checks null
  (`NullPointerException`), and so
  does `call` of an instance method with its receiver, before the method runs, as the JVM's
  `invokespecial` does, and `throw` with its exception, as the JVM's `athrow` does;
  `ldelem`, `stelem` and `ldelema` then check the index against the
  length of the array (`IndexOutOfBoundsException`), and `newarr` throws
  `NegativeArraySizeException` for a negative length, as the JVM does; `unbox` throws
  `ClassCastException` for a reference that is not a box of exactly its type, and a type
  parameter that names a reference casts it as `castclass` does; a
  reference `stelem` checks no element type, since arrays are invariant (NUL-07); `castclass` throws
  `ClassCastException`, or `NullPointerException` for null to a non-null type (NUL-05), and a type
  with wildcards checks each argument as `instanceof` does; `checkalive` throws
  `ObjectDestroyedException`. VM0 stops (exit code 2) at a closed type with a wildcard outside a
  type test; member access through a wildcard type waits for v0.1.
  - [Proposed] `stfld`, `stsfld`, `stelem`, `stobj` and `stind` of references run the write
    barrier (memory.md §5).
- **BC-15** A class handle on the stack is a `Class<T>`
  reference, whose `T` is its type. Every run-time type owns its `Class<T>` object from creation, so
  `ldtype`, `getclass` and `ldrecv` never allocate, and two loads give one object; VM0 makes it at
  the first `ldtype` or `getclass` of the type. `T?` has a class object of its own, whose run-time
  type is `Class<T?>`, a primitive shares the one of its struct (NUM-01), and `getclass` of a box
  gives the one of its value type. VM0 requires the class `reflect.core.Class<T>`, as it requires
  `reflect.core.Object`. `ldtype` of a generic definition waits for reflection (v0.5).
- **BC-05** Receivers (SVD-09): `call C::m` on
  a static passes `C` as `R`. Every frame of VM0 holds the type of its method as `R`, and VM0 reads
  VAR there through it, so the caches of a method hold for each of its frames. Calls to
  `reflect.vm.Magic` methods are intrinsics of the AOT compiler (BOOT-08), not instructions.
  - [Proposed] `call.recv C::m` pops a class handle (a subtype of `C`) and passes it as `R`;
    `call.svirt C::m` pops one and dispatches through it; `ldrecv` pushes the current frame's `R`.
    These instructions are outside R0, and a frame that they give another `R` needs caches of its
    own.

  ex §11.1:

  ```text
  .method public static reflect.core.String describe()
  {
      ldstr       "Kind: "
      ldrecv
      call.svirt  demo.kinds.Kind::get_value()
      call        static reflect.core.String reflect.core.String::concat(reflect.core.String, reflect.core.String)
      ret
  }

      call        demo.kinds.Kind::describe()  // Kind.describe(): R = Kind, implicit
      ldloc       k
      getclass
      call.recv   demo.kinds.Kind::describe()  // k.describe(): R = run-time class of k
  ```

- **BC-16** `call.constrained T m` calls the member
  `m` of a type parameter's bound without a box. The receiver is a pointer that `ldarga` or
  `ldloca` makes. Only `call.constrained` takes such a pointer in R0. Any other instruction that
  takes it stops VM0. The call runs the first rule that applies to the value of `T`:
  1. Reference type: `m` runs as `callvirt` runs it. A null receiver throws
     `NullPointerException` (BC-14).
  2. Value type with an own method `m`: the own method runs, with the value as its receiver. An
     own method is one that an override row names `m` (BC-11).
  3. Any other value type: the value is boxed, and `m` runs on the box as `callvirt` runs it. Until
     v0.4, `callvirt` on a box runs the method of `reflect.core.Object`, and an interface call on
     a box stops VM0 (VM-33).

  Example: in `max<T>(T a, T b)`, the instructions `ldarga a`, `ldarg b` and
  `call.constrained T int reflect.core.Comparable<T>::compareTo(!0)` call `Int32.compareTo` for `int`
  (rule 2), and `String.compareTo` for `reflect.core.String` (rule 1). A struct that is not a
  primitive stops VM0 before v0.4. The signature spells `!0`, the parameter of `Comparable`, because
  the signature is the one that the member declares.

### 5.1 Opcode table

Every instruction of BC-04 with its opcode and operands. A two-byte opcode shows both bytes. `R0`
marks the instructions that R0 code needs (BOOT-02), which VM0 implements. Stack gives the values
that the instruction pops, then the values that it pushes. A number counts values; `args`
are the arguments of the method that the operand names, its parameters after `this` unless its
signature is `STATIC`; `params` are its parameters; `result` is 1 when it returns a value and 0
for `void`; `class` is a class handle; `return` is 1 when the method that holds the instruction
returns a value; `all` is every value on the stack; `n` is the second operand. The document test
compares this table, the tables of §2 to §6 and the limits of §10 with the constants of stage0, in
both directions.

| Opcode | Instruction | Operands | Stack | R0 |
|---|---|---|---|---|
| `00` | `nop` | | 0 → 0 | R0 |
| `01` | `ldnull` | | 0 → 1 | R0 |
| `02` | `ldc.i4` | `<i4>` | 0 → 1 | R0 |
| `03` | `ldc.i8` | `<i8>` | 0 → 1 | R0 |
| `04` | `ldc.r4` | `<r4>` | 0 → 1 | R0 |
| `05` | `ldc.r8` | `<r8>` | 0 → 1 | R0 |
| `06` | `ldstr` | `<str>` | 0 → 1 | R0 |
| `07` | `ldtype` | `<tok>` | 0 → 1 | R0 |
| `08` | `ldconst` | `<tok>` | 0 → 1 | R0 |
| `09` | `dup` | | 1 → 2 | R0 |
| `0A` | `pop` | | 1 → 0 | R0 |
| `10` | `ldarg` | `<n>` | 0 → 1 | R0 |
| `11` | `starg` | `<n>` | 1 → 0 | R0 |
| `12` | `ldarga` | `<n>` | 0 → 1 | R0 |
| `13` | `ldloc` | `<n>` | 0 → 1 | R0 |
| `14` | `stloc` | `<n>` | 1 → 0 | R0 |
| `15` | `ldloca` | `<n>` | 0 → 1 | R0 |
| `18` | `add.i32` | | 2 → 1 | R0 |
| `19` | `add.i64` | | 2 → 1 | R0 |
| `1A` | `add.f32` | | 2 → 1 | R0 |
| `1B` | `add.f64` | | 2 → 1 | R0 |
| `1C` | `sub.i32` | | 2 → 1 | R0 |
| `1D` | `sub.i64` | | 2 → 1 | R0 |
| `1E` | `sub.f32` | | 2 → 1 | R0 |
| `1F` | `sub.f64` | | 2 → 1 | R0 |
| `20` | `mul.i32` | | 2 → 1 | R0 |
| `21` | `mul.i64` | | 2 → 1 | R0 |
| `22` | `mul.f32` | | 2 → 1 | R0 |
| `23` | `mul.f64` | | 2 → 1 | R0 |
| `24` | `div.i32` | | 2 → 1 | R0 |
| `25` | `div.i64` | | 2 → 1 | R0 |
| `26` | `div.f32` | | 2 → 1 | R0 |
| `27` | `div.f64` | | 2 → 1 | R0 |
| `28` | `div.u32` | | 2 → 1 | |
| `29` | `div.u64` | | 2 → 1 | |
| `2A` | `rem.i32` | | 2 → 1 | R0 |
| `2B` | `rem.i64` | | 2 → 1 | R0 |
| `2C` | `rem.f32` | | 2 → 1 | R0 |
| `2D` | `rem.f64` | | 2 → 1 | R0 |
| `2E` | `rem.u32` | | 2 → 1 | |
| `2F` | `rem.u64` | | 2 → 1 | |
| `30` | `neg.i32` | | 1 → 1 | R0 |
| `31` | `neg.i64` | | 1 → 1 | R0 |
| `32` | `neg.f32` | | 1 → 1 | R0 |
| `33` | `neg.f64` | | 1 → 1 | R0 |
| `34` | `and.i32` | | 2 → 1 | R0 |
| `35` | `and.i64` | | 2 → 1 | R0 |
| `36` | `or.i32` | | 2 → 1 | R0 |
| `37` | `or.i64` | | 2 → 1 | R0 |
| `38` | `xor.i32` | | 2 → 1 | R0 |
| `39` | `xor.i64` | | 2 → 1 | R0 |
| `3A` | `not.i32` | | 1 → 1 | R0 |
| `3B` | `not.i64` | | 1 → 1 | R0 |
| `3C` | `shl.i32` | | 2 → 1 | R0 |
| `3D` | `shl.i64` | | 2 → 1 | R0 |
| `3E` | `shr.i32` | | 2 → 1 | R0 |
| `3F` | `shr.i64` | | 2 → 1 | R0 |
| `40` | `shr.un.i32` | | 2 → 1 | R0 |
| `41` | `shr.un.i64` | | 2 → 1 | R0 |
| `48` | `ceq.i32` | | 2 → 1 | R0 |
| `49` | `ceq.i64` | | 2 → 1 | R0 |
| `4A` | `ceq.f32` | | 2 → 1 | R0 |
| `4B` | `ceq.f64` | | 2 → 1 | R0 |
| `4C` | `clt.i32` | | 2 → 1 | R0 |
| `4D` | `clt.i64` | | 2 → 1 | R0 |
| `4E` | `clt.f32` | | 2 → 1 | R0 |
| `4F` | `clt.f64` | | 2 → 1 | R0 |
| `50` | `clt.u32` | | 2 → 1 | |
| `51` | `clt.u64` | | 2 → 1 | |
| `52` | `cle.i32` | | 2 → 1 | R0 |
| `53` | `cle.i64` | | 2 → 1 | R0 |
| `54` | `cle.f32` | | 2 → 1 | R0 |
| `55` | `cle.f64` | | 2 → 1 | R0 |
| `56` | `cle.u32` | | 2 → 1 | |
| `57` | `cle.u64` | | 2 → 1 | |
| `58` | `cgt.i32` | | 2 → 1 | R0 |
| `59` | `cgt.i64` | | 2 → 1 | R0 |
| `5A` | `cgt.f32` | | 2 → 1 | R0 |
| `5B` | `cgt.f64` | | 2 → 1 | R0 |
| `5C` | `cgt.u32` | | 2 → 1 | |
| `5D` | `cgt.u64` | | 2 → 1 | |
| `5E` | `cge.i32` | | 2 → 1 | R0 |
| `5F` | `cge.i64` | | 2 → 1 | R0 |
| `60` | `cge.f32` | | 2 → 1 | R0 |
| `61` | `cge.f64` | | 2 → 1 | R0 |
| `62` | `cge.u32` | | 2 → 1 | |
| `63` | `cge.u64` | | 2 → 1 | |
| `64` | `ceq.ref` | | 2 → 1 | R0 |
| `68` | `conv.i32.i8` | | 1 → 1 | R0 |
| `69` | `conv.i32.u8` | | 1 → 1 | |
| `6A` | `conv.i32.i16` | | 1 → 1 | R0 |
| `6B` | `conv.i32.u16` | | 1 → 1 | R0 |
| `6C` | `conv.i32.i64` | | 1 → 1 | R0 |
| `6D` | `conv.i32.f32` | | 1 → 1 | R0 |
| `6E` | `conv.i32.f64` | | 1 → 1 | R0 |
| `6F` | `conv.u32.i64` | | 1 → 1 | |
| `70` | `conv.u32.f32` | | 1 → 1 | |
| `71` | `conv.u32.f64` | | 1 → 1 | |
| `72` | `conv.i64.i32` | | 1 → 1 | R0 |
| `73` | `conv.i64.f32` | | 1 → 1 | R0 |
| `74` | `conv.i64.f64` | | 1 → 1 | R0 |
| `75` | `conv.u64.f32` | | 1 → 1 | |
| `76` | `conv.u64.f64` | | 1 → 1 | |
| `77` | `conv.f32.i32` | | 1 → 1 | R0 |
| `78` | `conv.f32.u32` | | 1 → 1 | |
| `79` | `conv.f32.i64` | | 1 → 1 | R0 |
| `7A` | `conv.f32.u64` | | 1 → 1 | |
| `7B` | `conv.f32.f64` | | 1 → 1 | R0 |
| `7C` | `conv.f64.i32` | | 1 → 1 | R0 |
| `7D` | `conv.f64.u32` | | 1 → 1 | |
| `7E` | `conv.f64.i64` | | 1 → 1 | R0 |
| `7F` | `conv.f64.u64` | | 1 → 1 | |
| `80` | `conv.f64.f32` | | 1 → 1 | R0 |
| `88` | `br` | `<off>` | 0 → 0 | R0 |
| `89` | `brtrue` | `<off>` | 1 → 0 | R0 |
| `8A` | `brfalse` | `<off>` | 1 → 0 | R0 |
| `8B` | `brnull` | `<off>` | 1 → 0 | R0 |
| `8C` | `brnonnull` | `<off>` | 1 → 0 | R0 |
| `8D` | `beq.i32` | `<off>` | 2 → 0 | R0 |
| `8E` | `beq.i64` | `<off>` | 2 → 0 | R0 |
| `8F` | `beq.f32` | `<off>` | 2 → 0 | R0 |
| `90` | `beq.f64` | `<off>` | 2 → 0 | R0 |
| `91` | `bne.i32` | `<off>` | 2 → 0 | R0 |
| `92` | `bne.i64` | `<off>` | 2 → 0 | R0 |
| `93` | `bne.f32` | `<off>` | 2 → 0 | R0 |
| `94` | `bne.f64` | `<off>` | 2 → 0 | R0 |
| `95` | `blt.i32` | `<off>` | 2 → 0 | R0 |
| `96` | `blt.i64` | `<off>` | 2 → 0 | R0 |
| `97` | `blt.f32` | `<off>` | 2 → 0 | R0 |
| `98` | `blt.f64` | `<off>` | 2 → 0 | R0 |
| `99` | `blt.u32` | `<off>` | 2 → 0 | |
| `9A` | `blt.u64` | `<off>` | 2 → 0 | |
| `9B` | `ble.i32` | `<off>` | 2 → 0 | R0 |
| `9C` | `ble.i64` | `<off>` | 2 → 0 | R0 |
| `9D` | `ble.f32` | `<off>` | 2 → 0 | R0 |
| `9E` | `ble.f64` | `<off>` | 2 → 0 | R0 |
| `9F` | `ble.u32` | `<off>` | 2 → 0 | |
| `A0` | `ble.u64` | `<off>` | 2 → 0 | |
| `A1` | `bgt.i32` | `<off>` | 2 → 0 | R0 |
| `A2` | `bgt.i64` | `<off>` | 2 → 0 | R0 |
| `A3` | `bgt.f32` | `<off>` | 2 → 0 | R0 |
| `A4` | `bgt.f64` | `<off>` | 2 → 0 | R0 |
| `A5` | `bgt.u32` | `<off>` | 2 → 0 | |
| `A6` | `bgt.u64` | `<off>` | 2 → 0 | |
| `A7` | `bge.i32` | `<off>` | 2 → 0 | R0 |
| `A8` | `bge.i64` | `<off>` | 2 → 0 | R0 |
| `A9` | `bge.f32` | `<off>` | 2 → 0 | R0 |
| `AA` | `bge.f64` | `<off>` | 2 → 0 | R0 |
| `AB` | `bge.u32` | `<off>` | 2 → 0 | |
| `AC` | `bge.u64` | `<off>` | 2 → 0 | |
| `AD` | `switch` | `<count> <off>...` | 1 → 0 | R0 |
| `AE` | `leave` | `<off>` | all → 0 | R0 |
| `AF` | `endfinally` | | all → 0 | R0 |
| `B0` | `ret` | | return → 0 | R0 |
| `B8` | `newobj` | `<tok>` | params → 1 | R0 |
| `B9` | `newobj.svirt` | `<tok>` | class, params → 1 | |
| `BA` | `ldfld` | `<tok>` | 1 → 1 | R0 |
| `BB` | `stfld` | `<tok>` | 2 → 0 | R0 |
| `BC` | `ldflda` | `<tok>` | 1 → 1 | |
| `BD` | `ldsfld` | `<tok>` | 0 → 1 | R0 |
| `BE` | `stsfld` | `<tok>` | 1 → 0 | R0 |
| `BF` | `ldsflda` | `<tok>` | 0 → 1 | |
| `C0` | `getclass` | | 1 → 1 | R0 |
| `C1` | `instanceof` | `<tok>` | 1 → 1 | R0 |
| `C2` | `castclass` | `<tok>` | 1 → 1 | R0 |
| `C3` | `checkalive` | | 1 → 1 | |
| `C8` | `box` | `<tok>` | 1 → 1 | R0 |
| `C9` | `unbox` | `<tok>` | 1 → 1 | R0 |
| `CA` | `ldobj` | `<tok>` | 1 → 1 | |
| `CB` | `stobj` | `<tok>` | 2 → 0 | |
| `CC` | `cpobj` | `<tok>` | 2 → 0 | |
| `CD` | `initobj` | `<tok>` | 1 → 0 | |
| `CE` | `sizeof` | `<tok>` | 0 → 1 | |
| `D0` | `newarr` | `<tok>` | 1 → 1 | R0 |
| `D1` | `ldlen` | | 1 → 1 | R0 |
| `D2` | `ldelem.i8` | | 2 → 1 | R0 |
| `D3` | `ldelem.u8` | | 2 → 1 | R0 |
| `D4` | `ldelem.i16` | | 2 → 1 | R0 |
| `D5` | `ldelem.u16` | | 2 → 1 | R0 |
| `D6` | `ldelem.i32` | | 2 → 1 | R0 |
| `D7` | `ldelem.i64` | | 2 → 1 | R0 |
| `D8` | `ldelem.f32` | | 2 → 1 | R0 |
| `D9` | `ldelem.f64` | | 2 → 1 | R0 |
| `DA` | `ldelem.ref` | | 2 → 1 | R0 |
| `DB` | `ldelem` | `<tok>` | 2 → 1 | R0 |
| `DC` | `stelem.i8` | | 3 → 0 | R0 |
| `DD` | `stelem.i16` | | 3 → 0 | R0 |
| `DE` | `stelem.i32` | | 3 → 0 | R0 |
| `DF` | `stelem.i64` | | 3 → 0 | R0 |
| `E0` | `stelem.f32` | | 3 → 0 | R0 |
| `E1` | `stelem.f64` | | 3 → 0 | R0 |
| `E2` | `stelem.ref` | | 3 → 0 | R0 |
| `E3` | `stelem` | `<tok>` | 3 → 0 | R0 |
| `E4` | `ldelema` | `<tok>` | 2 → 1 | |
| `E8` | `call` | `<tok>` | args → result | R0 |
| `E9` | `call.recv` | `<tok>` | class, args → result | |
| `EA` | `callvirt` | `<tok>` | args → result | R0 |
| `EB` | `call.svirt` | `<tok>` | class, args → result | |
| `EC` | `call.constrained` | `<tok> <tok>` | args → result | R0 |
| `ED` | `ldrecv` | | 0 → 1 | |
| `F0` | `throw` | | 1 → 0 | R0 |
| `F1` | `rethrow` | | 0 → 0 | R0 |
| `FF` | `breakpoint` | | 0 → 0 | |
| `FE 00` | `add.ovf.i32` | | 2 → 1 | |
| `FE 01` | `add.ovf.i64` | | 2 → 1 | |
| `FE 02` | `add.ovf.u32` | | 2 → 1 | |
| `FE 03` | `add.ovf.u64` | | 2 → 1 | |
| `FE 04` | `sub.ovf.i32` | | 2 → 1 | |
| `FE 05` | `sub.ovf.i64` | | 2 → 1 | |
| `FE 06` | `sub.ovf.u32` | | 2 → 1 | |
| `FE 07` | `sub.ovf.u64` | | 2 → 1 | |
| `FE 08` | `mul.ovf.i32` | | 2 → 1 | |
| `FE 09` | `mul.ovf.i64` | | 2 → 1 | |
| `FE 0A` | `mul.ovf.u32` | | 2 → 1 | |
| `FE 0B` | `mul.ovf.u64` | | 2 → 1 | |
| `FE 0C` | `div.ovf.i32` | | 2 → 1 | |
| `FE 0D` | `div.ovf.i64` | | 2 → 1 | |
| `FE 0E` | `neg.ovf.i32` | | 1 → 1 | |
| `FE 0F` | `neg.ovf.i64` | | 1 → 1 | |
| `FE 20` | `conv.ovf.i32.i8` | | 1 → 1 | |
| `FE 21` | `conv.ovf.i32.u8` | | 1 → 1 | |
| `FE 22` | `conv.ovf.i32.i16` | | 1 → 1 | |
| `FE 23` | `conv.ovf.i32.u16` | | 1 → 1 | |
| `FE 24` | `conv.ovf.i32.u32` | | 1 → 1 | |
| `FE 25` | `conv.ovf.u32.i32` | | 1 → 1 | |
| `FE 26` | `conv.ovf.i64.i32` | | 1 → 1 | |
| `FE 27` | `conv.ovf.i64.u32` | | 1 → 1 | |
| `FE 28` | `conv.ovf.i64.u64` | | 1 → 1 | |
| `FE 29` | `conv.ovf.u64.i32` | | 1 → 1 | |
| `FE 2A` | `conv.ovf.u64.u32` | | 1 → 1 | |
| `FE 2B` | `conv.ovf.u64.i64` | | 1 → 1 | |
| `FE 2C` | `conv.ovf.f32.i32` | | 1 → 1 | |
| `FE 2D` | `conv.ovf.f32.u32` | | 1 → 1 | |
| `FE 2E` | `conv.ovf.f32.i64` | | 1 → 1 | |
| `FE 2F` | `conv.ovf.f32.u64` | | 1 → 1 | |
| `FE 30` | `conv.ovf.f64.i32` | | 1 → 1 | |
| `FE 31` | `conv.ovf.f64.u32` | | 1 → 1 | |
| `FE 32` | `conv.ovf.f64.i64` | | 1 → 1 | |
| `FE 33` | `conv.ovf.f64.u64` | | 1 → 1 | |
| `FE 40` | `ldind.i8` | | 1 → 1 | |
| `FE 41` | `ldind.u8` | | 1 → 1 | |
| `FE 42` | `ldind.i16` | | 1 → 1 | |
| `FE 43` | `ldind.u16` | | 1 → 1 | |
| `FE 44` | `ldind.i32` | | 1 → 1 | |
| `FE 45` | `ldind.i64` | | 1 → 1 | |
| `FE 46` | `ldind.f32` | | 1 → 1 | |
| `FE 47` | `ldind.f64` | | 1 → 1 | |
| `FE 48` | `ldind.ref` | | 1 → 1 | |
| `FE 49` | `ldind` | `<tok>` | 1 → 1 | |
| `FE 4A` | `stind.i8` | | 2 → 0 | |
| `FE 4B` | `stind.i16` | | 2 → 0 | |
| `FE 4C` | `stind.i32` | | 2 → 0 | |
| `FE 4D` | `stind.i64` | | 2 → 0 | |
| `FE 4E` | `stind.f32` | | 2 → 0 | |
| `FE 4F` | `stind.f64` | | 2 → 0 | |
| `FE 50` | `stind.ref` | | 2 → 0 | |
| `FE 51` | `stind` | `<tok>` | 2 → 0 | |
| `FE 60` | `localloc` | | 1 → 1 | |
| `FE 61` | `ptradd` | `<tok>` | 2 → 1 | |
| `FE 62` | `ptrdiff` | `<tok>` | 2 → 1 | |
| `FE 63` | `conv.ptr.i64` | | 1 → 1 | |
| `FE 64` | `conv.i64.ptr` | | 1 → 1 | |
| `FE 65` | `syscall` | `<n> <n>` | n → 1 | |

## 6. Method bodies

- **BC-17** A body in the CODE section holds: maximum stack depth, the local variable
  signature (a blob), the instruction bytes, exception regions and stack maps. Its line table and
  local names are in DEBUG, keyed by the method's token, so a body never refers to DEBUG (BC-20).
  The bodies follow one another in the order of their `Method` rows from CODE offset 0, without
  padding, and `Method.code` gives the offset of each. The flags tell which methods have a body
  (§3.1), so the first body has `code` 0, as a method without one has:

  | Body field | Encoding | Content |
  |---|---|---|
  | `maxStack` | ULEB128 | maximum stack depth |
  | `locals` | ULEB128 | BLOBS offset of a `LOCALS` signature, which lists at least one type, or 0 for a method without locals |
  | `codeSize` | ULEB128 | number of instruction bytes |
  | `code` | `codeSize` bytes | the instructions (§5.1); every branch offset lands on the first byte of an instruction |
  | `regionCount` | ULEB128 | number of exception regions |
  | `regions` | | the regions (BC-18) |
  | `frameCount` | ULEB128 | number of stack map frames |
  | `frames` | | the frames (BC-19) |

  A local holds the zero value of its type, 0, 0.0 or null, until the first store to it, as CIL's
  `localsinit` gives: a frame of BC-19 gives each local a verification type, and has none for an
  unset local.

- **BC-18** An exception region is
  `(kind, tryStart, tryEnd, handlerStart, handlerEnd, type)` with kind `catch` or `finally`;
  multi-catch writes one region per type; the type token may name a `TypeSpec` of `VAR` or `MVAR`,
  resolved through the frame's type context (ex §11.2).
  Regions nest properly: a `try` and a handler each hold at least one instruction, a handler does
  not overlap its own `try`, and any two tries and handlers of a body are disjoint or one holds the
  other. Regions are ordered innermost first: by `tryEnd` ascending, then `tryStart` descending,
  then `handlerStart`, `handlerEnd` and `type` ascending, so the regions of a multi-catch, which
  share their `try` and handler, have one order. The search takes one pass, as on the JVM:
  an exception goes to the first region, in this order, whose `try` holds the instruction where the
  exception occurs and that is a `finally`, or a `catch` of a supertype of the exception's run-time
  type, whose type links when an exception first reaches the region (VM-16). A catch type that
  fails to link gives a `TypeLoadError`, which replaces the exception, and the search goes on at
  the next region. A `catch` handler
  starts with the exception alone on the stack. A `finally` handler starts with an empty stack, and
  its `endfinally` resumes the search at the next region, so a `finally` runs even when nothing
  catches the exception (EXC-07). Without such a region, the exception leaves the
  frame, and the caller searches from its call. An exception in a handler replaces the exception or
  the `leave` that the handler runs for. Control leaves a `try` or a `catch` handler only by
  `leave`, `throw`, `rethrow` or an exception, and a `finally` handler only by `endfinally`, `throw`
  or an exception; a handler starts only through its region, and `ret` stands outside every `try`
  and handler. The verifier checks the places of `ret` and `rethrow` and the entry of handlers
  (BC-07). VM0 stops (exit code 2) at an `endfinally` outside a running `finally` handler, a
  `rethrow` outside a `catch` handler that caught, a `leave` out of a running `finally` handler, a
  `ret` inside a `try` or a handler, and a `throw` of a value that is not a `Throwable`. Source
  `return`, `break` and `continue` cannot leave a `finally` block (EXC-07), which binds `rflc0`
  from v0.1.

  | Region field | Encoding | Content |
  |---|---|---|
  | `kind` | u8 | region kind |
  | `tryStart` | ULEB128 | code offset of the first instruction of the `try` |
  | `tryEnd` | ULEB128 | code offset after its last instruction |
  | `handlerStart` | ULEB128 | code offset of the first instruction of the handler |
  | `handlerEnd` | ULEB128 | code offset after its last instruction |
  | `type` | ULEB128 | for `CATCH`, token of a `TypeDef`, `TypeRef` or `TypeSpec` row; for `FINALLY`, 0 |

  | Region kind | Name | Meaning |
  |---|---|---|
  | `00` | `CATCH` | `catch` of `type` and its subtypes |
  | `01` | `FINALLY` | `finally`, which runs on every exit (EXC-07) |

- **BC-19** Stack maps record the verification type of every argument, local and
  stack slot at each branch target and handler start (the JVM's `StackMapTable`). Verification
  types: `i32`, `i64`, `f32`, `f64`, `null`, reference to `T`, uninitialized object of class `C`
  (before its constructor runs), `ref T` and `ref readonly T` (DAT-02), pointer, struct `S`,
  `Class<T>`. A body has at most one frame per offset, in offset order. A frame lists one
  verification type per argument and local, and at most `maxStack` on the stack. `rfla` stores the
  frames of `.stackmap` as written and computes none; VM0 does not read them.
  *Rationale:* Only the register form (VM-05) and the verifier (BC-07) read stack maps.

  | Frame field | Encoding | Content |
  |---|---|---|
  | `offset` | ULEB128 | code offset of a branch target or handler start |
  | `slotCount` | ULEB128 | number of argument and local slots |
  | `slots` | | verification types of the arguments, then of the locals |
  | `stackCount` | ULEB128 | stack depth |
  | `stack` | | verification types from the bottom of the stack |

  A verification type is a tag byte. A tag that names a type is followed by a ULEB128 token of a
  `TypeDef`, `TypeRef` or `TypeSpec` row:

  | Verification type | Name | Operand |
  |---|---|---|
  | `01` | `I32` | |
  | `02` | `I64` | |
  | `03` | `F32` | |
  | `04` | `F64` | |
  | `05` | `NULL` | |
  | `06` | `REF` | `<tok>`, the type |
  | `07` | `UNINIT` | `<tok>`, the class whose constructor has not run |
  | `08` | `BYREF` | `<tok>`, `T` of `ref T` |
  | `09` | `BYREF_READONLY` | `<tok>`, `T` of `ref readonly T` |
  | `0A` | `PTR` | |
  | `0B` | `STRUCT` | `<tok>`, the struct |
  | `0C` | `CLASS` | `<tok>`, `T` of `Class<T>` |

  - [Proposed] `rflc0` writes stack maps from v0.1, and `rfla` computes them before `rfl` runs
    hand-written tests (v0.6).

### 6.1 DEBUG layout

DEBUG (BC-02) holds no offset into another section, so a tool can strip it or keep it apart
(BC-22):

| DEBUG field | Encoding | Content |
|---|---|---|
| `contentHash` | 32 bytes | the module's contentHash; a DEBUG that does not start with it is stale (BC-20) |
| `fileCount` | ULEB128 | number of source files |
| `files` | | per file that a line entry names: its path relative to the module root, not empty and with `/` separators, as a ULEB128 length and UTF-8 bytes; then the SHA-256 of the file, 32 bytes |
| `methodCount` | ULEB128 | number of methods |
| `methods` | | per method that has a line entry or a named local, by increasing token: the token of its `Method` row (ULEB128), its lines and its locals |

- Lines: a ULEB128 count, then per entry the code offset of an instruction, the index of a file
  in `files` and a line number counted from 1, each ULEB128, by increasing offset. An entry holds
  from its offset to the offset of the next entry, or to the end of the code.
- Locals: a ULEB128 count, then per named local its index (ULEB128) and its name, as a ULEB128
  length and UTF-8 bytes, by increasing index. A name is not empty, and BC-21 limits its length as
  that of an identifier.

See also: [Debugging and Performance Profiling](proposals/debugging-and-profiling.md), an
unscheduled proposal that is not part of the language.

## 7. Verification

- **BC-07 [Proposed]** The verifier (v0.7; until then dynamic code needs `unsafe;`) type-checks
  each method in one linear pass against its stack maps (Leroy; Rose's lightweight
  verification). It checks:
  - stack and local types at every instruction, with exact generic and array types and type
    contexts;
  - that objects are initialized before use and constructors call a constructor of their class or
    its base;
  - stores to final fields and calls of constructors (BC-23);
  - references: no `ref` stored in the heap, captured or returned beyond its frame; no write
    through `ref readonly`; no `mutating` call on a read-only reference;
  - ref structs never boxed, stored in heap objects or used as type arguments;
  - access to private and package-private members, `final`, `sealed` and `permits` at link time;
  - unsafe-only instructions only in modules flagged `unsafe`;
  - properly nested exception regions and `leave`/`endfinally` use.

  It does not check nullability, which dereferences check anyway, or checked exceptions, a source
  rule as on the JVM. Code that `rflc` writes always verifies; the VM verifies every module that is
  not part of a trusted release (the stdlib and the toolchain).

- **BC-23** Final fields stay final:
  - `stfld` of a final instance field occurs only in a constructor of the field's declaring type,
    and its target is that constructor's `this`; `stsfld` of a static final occurs only in the
    static initializer of its declaring type; no instruction stores a `const` field;
  - a class constructor runs only on a new object: through `newobj`, `newobj.svirt`, or a call
    from a constructor of the class or of a subclass on its own `this`; no bytecode runs a class
    constructor again on a finished object;
  - outside those initializers, `ldflda` and `ldsflda` of a final field give a `ref readonly`, so
    no store and no `mutating` call changes a final struct in place (DAT-02);
  - a violation is a link error, `TypeLoadError` at the use (VM-13): VM0 checks the method when
    the instruction links and the target when it runs.
  - [Proposed] The verifier checks both before the method runs (BC-07).

  Once set, a final never changes: the JIT and AOT may fold a static final after its class is
  initialized, and an instance final after its object's constructor returns (JIT-08). Reflection
  and hot reload keep the rule (REFL-03, REFL-07).

## 8. Assembly syntax

- **BC-08** `.rfla` maps one-to-one to
  the binary, so `rfld` then `rfla` reproduces a module byte for byte (ex §12.2). Directives:
  `.module name version`, `.main`, `.requires`, `.exports`, `.opens`, `.unsafe`, `.source`,
  `.class`, `.field`, `.method`, `.property`, `.event`, `.override`, `.annotation`, `.locals`,
  `.maxstack`, `.try`, `.catch`, `.finally`, `.line`, `.stackmap`, `.typeref`, `.typespec`,
  `.memberref`, `.methodspec`, `.section`; labels end in `:`; type names use the canonical
  spelling (GEN-12), with `!0` and `!!0` for type parameters, and `@` before a name makes it a
  name, never a word of the grammar.
  `.main` names the descriptor's `main` class (VM-12), and `.unsafe` sets the header flag `UNSAFE`.
  A reference to another module states the signature that its row holds, so `rfla` reads no
  other module. A type of another module belongs to the required module whose name is its
  namespace or the longest prefix of it at a dot; otherwise the text names the module in brackets,
  `[reflect.core]reflect.meta.Type`. Brackets also name the struct of a primitive, whose name
  alone is the primitive, and brackets that hold the module's own name name a type of the module.
  A token names any type that no `TypeDef` or `TypeRef` row is, such as `int` or
  `reflect.core.Object?`, through the `TypeSpec` row of that type. `rfld` prints a `TypeRef`,
  `TypeSpec` or `MemberRef` row that nothing else names as `.typeref`, `.typespec` or `.memberref`,
  and a section it cannot print as directives, such as an unknown ancillary section
  (BC-20), as `.section <id> hex "..."`, so the round trip covers them too. §8.1 gives the grammar;
  `.property`, `.event` and `.annotation` join it with their tables. A value type of the module
  may be written without `valuetype`, since `rfla` takes the kind from its `TypeDef` row; a type
  of another module is a value type only with `valuetype`.
  *Rationale:* Without the full form, `rfla` cannot tell an enum of another module from a class,
  because it reads no other module.

  ```text
  .module demo 0.1.0
  .requires reflect.core

  .class public abstract demo.kinds.Kind {
      .property static virtual reflect.core.String value { .get get_value }
      .field private static reflect.core.String value$field
      .method public static virtual reflect.core.String get_value() {
          ldsfld   demo.kinds.Kind::value$field
          ret
      }
  }
  ```

### 8.1 Grammar

The grammar of `.rfla`, in the notation of grammar.md §3.1, for the tables of §3.1. White space
separates tokens, and a `//` comment runs to the end of its line. Five character classes stay
outside the grammar: `IdStart` and `IdPart` are the characters of Unicode `ID_Start` and
`ID_Continue` (LEX-02), `Digit` is `0` to `9`, `HexDigit` is a digit or a letter from `a` to `f`
in either case, and `Char` is any character but `"`, `\` and a line end.

```text
File         = ModuleDecl TopLevel* ;
TopLevel     = Main | Requires | Exports | Opens | Unsafe | Source | Section | Class | TypeRef
             | TypeSpec | MemberRef | MethodSpec ;
ModuleDecl   = ".module" QName Version ;
Main         = ".main" TypeName ;
Requires     = ".requires" ( "transitive" | "static" )* QName ;
Exports      = ".exports" QName ToModules? ;
Opens        = ".opens" QName ToModules? ;
ToModules    = "to" QName ( "," QName )* ;
Unsafe       = ".unsafe" ;
Source       = ".source" String Hex ;
Section      = ".section" Int Hex ;
TypeRef      = ".typeref" ModuleScope? TypeName ;
TypeSpec     = ".typespec" Type ;
MemberRef    = ".memberref" ( FieldRef | MethodRef ) ;
MethodSpec   = ".methodspec" MethodRef ;

Class        = ".class" TypeFlag* TypeKind? TypeName TypeParams? Backing? Extends? Implements?
               "{" Member* "}" ;
TypeFlag     = "public" | "protected" | "private" | "abstract" | "final" | "sealed" | "unsealed" ;
TypeKind     = "interface" | "struct" | "ref" "struct" | "record" "struct"? | "enum"
             | "annotation" ;
Backing      = ":" Type ;
Extends      = "extends" Type ;
Implements   = "implements" Types ;
Member       = Field | Method | Class ;
Field        = ".field" FieldFlag* Type Ident ( "=" Constant )? ;
FieldFlag    = "public" | "protected" | "private" | "static" | "final" | "const" | "backing" ;
Constant     = Int | Real | String | "true" | "false" | Type Int ;
Method       = ".method" MethodFlag* ReturnType Ident TypeParams? "(" Params? ")"
               "{" BodyItem* "}" ;
MethodFlag   = "public" | "protected" | "private" | "static" | "virtual" | "abstract" | "final"
             | "native" | "extern" | "unsafe" | "mutating" | "const" | "precompile"
             | "synthesized" ;
Params       = Param ( "," Param )* ;
Param        = ( "scoped" | "this" )* Type "..."? Ident? ;
TypeParams   = "<" TypeParam ( "," TypeParam )* ">" ;
TypeParam    = Ident ( "extends" Bound ( "&" Bound )* )? ;
Bound        = "class" | "struct" | Type ;

BodyItem     = Label ":" | Instruction | Locals | MaxStack | Override | Region | Line | StackMap ;
Locals       = ".locals" "(" ( Local ( "," Local )* )? ")" ;
Local        = Type Ident? ;
MaxStack     = ".maxstack" Int ;
Override     = ".override" MethodRef ;
Region       = ".try" Label Label ( ".catch" Type | ".finally" ) Label Label ;
Line         = ".line" String? Int ;
StackMap     = ".stackmap" "(" VTypes? ")" "(" VTypes? ")" ;
VTypes       = VType ( "," VType )* ;
VType        = "i32" | "i64" | "f32" | "f64" | "null" | "ptr"
             | ( "ref" | "uninit" | "byref" | "byref.readonly" | "struct" | "class" ) Type ;
Instruction  = Mnemonic Operand* ;
Operand      = Int | Real | String | Index | Label | Targets | Type | FieldRef | MethodRef ;
Index        = Int | Ident ;
Targets      = "(" ( Label ( "," Label )* )? ")" ;
FieldRef     = Type? Type "::" Ident ;
MethodRef    = ( "static"? ReturnType )? Type "::" Ident ( TypeArgs | Count )? "(" ( Types "..."? )? ")" ;

Type         = ( "ref" | "in" | "out" ) Type | BaseType Suffix* ;
BaseType     = Primitive | "valuetype"? ModuleScope? TypeName TypeArgs? | TypeVar | Intersection ;
ModuleScope  = "[" QName "]" ;
TypeVar      = "!" Digits | "!!" Digits ;
Intersection = "(" Type ( "&" Type )+ ")" ;
Suffix       = "?" | "[" "]" | "*" ;
TypeArgs     = "<" TypeArg ( "," TypeArg )* ">" ;
TypeArg      = Type | "?" ( ( "extends" | "super" ) Type )? ;
Count        = "<" Digits ">" ;
Types        = Type ( "," Type )* ;
ReturnType   = "void" | Type ;
Primitive    = "boolean" | "byte" | "ubyte" | "short" | "ushort" | "char" | "int" | "uint"
             | "long" | "ulong" | "float" | "double" ;
TypeName     = QName ( "/" Ident )* ;
QName        = Ident ( "." Ident )* ;
Mnemonic     = Ident ( "." Ident )* ;
Label        = Ident ;
Ident        = ( IdStart | "_" | "$" ) ( IdPart | "$" )* ;

Version      = Digits "." Digits "." Digits ;
Int          = "-"? ( Digits | "0x" HexDigits ) ;
Real         = "-"? Digits ( "." Digits )? Exponent? | "inf" | "-inf" | "bits" Int ;
Exponent     = ( "e" | "E" ) ( "+" | "-" )? Digits ;
String       = '"' ( Char | Escape )* '"' ;
Escape       = '\"' | "\\" | "\n" | "\t" | "\r" | "\0" | "\u" HexDigit HexDigit HexDigit HexDigit ;
Hex          = "hex" '"' ( HexDigit HexDigit )* '"' ;
Digits       = Digit+ ;
HexDigits    = HexDigit+ ;
```

- An `@` before an `Ident` or a `QName` makes it a name, never a quoted word of the grammar, as in
  C#: `.class @record {` declares a type named `record`, `.requires @static` requires a module
  named `static`, and `@nop` is no instruction.
- A `Class` inside another declares a nested type and names only itself. Elsewhere a nested type
  follows its enclosing type after `/` (GEN-12).
- A name alone, without `valuetype`, brackets, a namespace or type arguments, resolves to a type
  parameter in scope before a type: one of the method whose text it stands in, then one of its type.
  A nested type has type parameters of its own only. A primitive keyword means its struct. The
  signature of a `FieldRef` or a `MethodRef`, its field type, return type and parameter types, is the
  one that the member declares, whose `!n` and `!!n` name the type parameters of the member's own
  type and method, so the name of a type parameter in scope is an error there; the type that holds
  the member keeps the names. A `TypeVar` is `!` or `!!` and digits only, so `!!K` is invalid.
  `valuetype` marks a value type.
- `TypeParams` declare the type parameters of a `.class` or a `.method` in order, so `!n` and
  `!!n` name them by position. After `extends`, `class` or `struct` gives the kind and comes
  first; each type after it is a bound, one `GenericConstraint` row each (GEN-01). No two type
  parameters of one owner share a name. The return type of a method may name the type
  parameters that follow its name.
- A type that the module does not define belongs to the required module whose name equals its
  namespace or is the longest prefix of it at a dot. `ModuleScope` names a required module
  instead, and `rfld` prints it only where that rule gives another module. With the module's
  own name, `ModuleScope` names a type of the module, since a module does not require itself
  (MOD-03).
- Without brackets the struct of a primitive is the primitive, which a token names through a
  `TypeSpec` row; in brackets it is the struct's own row: `[reflect.core]reflect.core.Int32`
  is the `TypeRef` row, and in module `reflect.core` the `TypeDef` row. A signature names the
  primitive by its code (BC-03).
- The short form of `FieldRef` and `MethodRef`, without the leading field type, `static` or
  return type, refers only to a member of a type of the module being assembled, or of an
  instantiation of one, and `rfld` always prints the full form. A reference to a member of an
  instantiation, in either form, is a `MemberRef` row with the signature that the member declares.
  `TypeArgs` after a method name instantiate it (a `MethodSpec`), and `...` after its
  types marks a variadic method (MEM-10). `Count` after a method name in a `.memberref` or an
  `.override` gives the count of type parameters of the `GENERIC` method itself, as in `<1>`.
- `.override` in a method makes the method fill the slot of the method it names (BC-12).
- `.typeref` declares the `TypeRef` row of a type of another module, `.typespec` the `TypeSpec` row
  of a type that no `TypeDef` or `TypeRef` row is, and `.memberref` the `MemberRef` row of a
  member of another module or of an instantiation, in the full form; a `MethodRef` has `static` or
  parentheses after its name. `.methodspec` gives the `MethodSpec` row of an instantiation of a
  `GENERIC` method, whose `MethodRef` has `TypeArgs`, one per type parameter. Rows that a
  column, a signature, an instruction or a `MethodSpec` row names need no directive, and gain
  nothing by one; `rfld` writes the directives only for the other rows.
- A `Method` named `new` is a constructor and one named `static` a static initializer, so both
  get the `CONSTRUCTOR` flag (§3.1). Only the last `Param` takes `...`, which makes the method
  variadic (MEM-10). A method without a body holds no `BodyItem` but `.override`.
- A `Label` names the offset of the instruction that follows it. `Region` lines may appear
  anywhere in a body, and `.rfla` writes regions in this label form, with no block form.
  *Rationale:* A block form would force a handler to follow its `try`, so a module with handlers
  elsewhere could not round-trip.
- `.locals` gives the types of the locals and, in DEBUG, their names; an `Index` names an
  argument or a local by number or by name. `.maxstack` sets the maximum stack depth; without it,
  `rfla` computes the depth from the Stack column of §5.1 along every path through the code. The
  first instruction has depth 0, a `catch` handler starts at 1, with its exception on the stack,
  and a `finally` handler at 0. `leave` empties the stack. `br`, `leave`, `ret`, `throw`,
  `rethrow` and `endfinally` have no fall-through. Two paths into one instruction must bring equal
  depths, and no instruction may pop more than the stack holds; otherwise `rfla` reports `RFA0304`.
  Unreachable instructions do not count. `rflc0` (v0.1) and the verifier (v0.7) apply the same
  effects.
- `.source` declares a source file and its SHA-256. `.line` with a path starts lines in that
  file; without one, it continues the file of the method's previous `.line`. A `.line` and a
  `.stackmap` describe the instruction that follows them. `rfla` stores the frames of `.stackmap`
  as written and computes none (BC-19).
- `.section` holds an unknown ancillary section, with its ID in hexadecimal (BC-20).
- A `Field` has `=` and a `Constant` exactly when it is `const`, and its type decides how the
  `Constant` is read: `true` or `false` for a `boolean`, an `Int` in the range of an integer
  type or a `char`, a `Real` for a `float` or a `double`, a `String` for a `reflect.core.String`,
  and for an enum its backing type, an integer type by keyword or by its struct, then an `Int` in
  the range of that type. The operand kind of an instruction decides how an operand is read.
- `Real` gives a decimal value rounded to the nearest float, `inf`, `-inf`, or with `bits` the
  exact IEEE 754 bit pattern, which covers NaN payloads.
- `String` holds UTF-16 code units; `\u` gives one code unit, so an unpaired surrogate can be
  written.

The operands of an instruction follow its operand kind in §5.1:

| Operands | Syntax |
|---|---|
| | nothing |
| `<i4>` | `Int` |
| `<i8>` | `Int` |
| `<r4>` | `Real` |
| `<r8>` | `Real` |
| `<str>` | `String` |
| `<tok>` | `FieldRef` for `ldfld`, `stfld`, `ldflda`, `ldsfld`, `stsfld`, `ldsflda` and `ldconst`; `MethodRef` for `newobj`, `newobj.svirt`, `call`, `call.recv`, `callvirt` and `call.svirt`; `Type` for the others |
| `<n>` | `Index` |
| `<off>` | `Label` |
| `<count> <off>...` | `Targets` |
| `<tok> <tok>` | `Type`, then `MethodRef` |
| `<n> <n>` | `Int`, then `Int` |

An instruction names a `GENERIC` method only through a `MethodSpec` row, so a `MethodRef`
operand names one only with `TypeArgs`. A `.memberref` or an `.override` names the `GENERIC` method
itself with `Count`, and never with `TypeArgs`. A `.methodspec` takes `TypeArgs` only, and it
needs them (RFA0101).

### 8.2 Diagnostics

`rfla` reports the first defect that it finds and writes no module. A diagnostic has a code,
and the line and column where the defect starts, which count code points from 1; a tab is one
column. The codes are grouped by hundreds: `RFA00xx` for the characters of the text, `RFA01xx` for
its syntax, `RFA02xx` for names and `RFA03xx` for content. Tests match the code and the position
(TST-01), so a code keeps its meaning. `rfla` is a lexer and a recursive-descent parser over the
grammar of §8.1. The document test compares the names in the table below with the codes that
`rfla` declares. Two rows with one key break BC-24, so two `.requires` of one
module are `RFA0301`, and the message names the rule.

| Code | Name | Defect |
|---|---|---|
| `RFA0001` | `CHARACTER` | a character that starts no token |
| `RFA0002` | `UNCLOSED` | a string that does not end on its line |
| `RFA0003` | `ESCAPE` | a backslash that starts no escape of §8.1 |
| `RFA0004` | `ENCODING` | a byte sequence that is not UTF-8 |
| `RFA0101` | `SYNTAX` | a token that the grammar does not allow at its place |
| `RFA0103` | `RANGE` | a number outside the range of its place |
| `RFA0104` | `REPEATED` | a word or a directive twice where one is allowed |
| `RFA0201` | `NO_TYPE` | a name of a type that the module does not define, where it must |
| `RFA0202` | `NO_MODULE` | a type of another module whose namespace names no required module |
| `RFA0203` | `NOT_REQUIRED` | a module in brackets that the module does not require |
| `RFA0204` | `NO_INSTRUCTION` | a mnemonic that no instruction of §5.1 has |
| `RFA0205` | `NO_MEMBER` | a field or method that the module does not define, where it must |
| `RFA0206` | `NO_LABEL` | a label that the body does not mark |
| `RFA0207` | `NO_VARIABLE` | a name that no argument or local of the method has, or more than one has |
| `RFA0208` | `NO_SOURCE` | a `.line` whose file no `.source` declares, or that names no file and follows no `.line` of its method |
| `RFA0301` | `FORMAT` | content that breaks a rule of the format, which the message names |
| `RFA0302` | `LIMIT` | content over a limit of BC-21 |
| `RFA0303` | `LATER` | reserved: syntax whose table a later version adds; `rfla` never raises it |
| `RFA0304` | `STACK` | a stack depth that `rfla` cannot compute: two paths that bring one instruction different depths, or an instruction that pops more values than the stack holds |

### 8.3 Canonical text

- **BC-25** `rfld` prints the canonical text of a module:
  the text that `rfla` assembles back to the same bytes (BC-08), and that `rfld` then prints again
  unchanged. Lines end in LF, each level of nesting indents by four spaces, and `rfld` prints no
  comments.
  1. The text follows the order of the binary. `.module` comes first, then `.unsafe`, `.main`,
     `.requires` per `ModuleRef` row and `.exports` or `.opens` per `Export` row. Each top-level
     type follows in `TypeDef` row order after one blank line, with its `.field` and `.method` rows
     in row order, then its nested types in row order. A `.class` and a `.method` with type
     parameters list them after their name, each with `extends`, the word of its kind and its bounds
     in row order, joined by `&`, when it has a kind or a bound. After one more blank line come
     `.typeref` per `TypeRef` row that no column, signature, `TypeSpec` row, instruction,
     `MethodSpec` row or other `TypeRef` row names, `.typespec` per `TypeSpec` row that no column,
     instruction, region or stack map frame names, `.memberref` per `MemberRef` row that no
     instruction, `Override` row or `MethodSpec` row names, `.methodspec` per `MethodSpec`
     row that no instruction names, in row order, `.source` per source file in the order of
     DEBUG, which is the order of first use, and `.section` per section kept as bytes, by ID.
  2. A token names a type by its qualified name (GEN-12), with its module in brackets where the name
     alone means another row, the primitive or a type parameter: where the prefix rule of BC-08
     gives another module or none, where the module defines a top-level type of that name, before
     the struct of a primitive, and before a type of the module in the global namespace whose name a
     type parameter in scope has. The module's own name stands in brackets before its own
     struct. A token of a `TypeSpec` row names the row's type as a signature spells it (item
     5), `valuetype` included.
  3. `@` comes before a type name or a module name that is a quoted word of §8.1; nested type
     names after `/`, namespaces, member names, parameter names and local names follow a type or a
     `/`, and the name of a type parameter follows `<` or `,` where it is declared, so they need
     none. The document test compares the quoted words that `rfld` knows with the grammar.
     *Rationale:* `record`, `scoped` and `sealed` are contextual keywords, and `annotation` and
     `i32` are not keywords of the source, so valid source yields such names.
  4. Flags and kinds are words, in the order of their bits; `CONSTRUCTOR` has none, since the name
     `new` or `static` gives it. Versions are three unsigned decimal numbers; `.section` IDs are
     uppercase hexadecimal after `0x`, and hex strings are pairs of uppercase hexadecimal digits.
  5. A signature spells a primitive by its struct, and `void` as `void`. It puts `valuetype`
     before each value type, the module's own too; the token of a `TypeDef` or `TypeRef` row holds
     no such bit, so it has none. `...` follows the type of the last parameter of a variadic method,
     and `!n` and `!!n` name type parameters by number.
  6. A reference to a field or a method takes its full form: the field's type, or `static` and
     the return type, before the type that holds it.
  7. The braces of a method start with one `.override` per `Override` row of the method, in row
     order. A body follows them with `.maxstack` in every body, then `.locals` with the names that DEBUG
     holds, when the body has locals. The labels `L0`, `L1` and so on mark the branch targets, the
     switch targets and the bounds of regions, numbered in code order; the label of the end of the
     code follows the last instruction. Before an instruction come its label, its `.line` and its
     `.stackmap`, in this order. A `.line` names its file when the file is not the file of the
     method's previous `.line`. The `.try` lines follow the code, in the order of BC-18.
  8. An operand takes the form that the binary holds. Arguments and locals go by number. `Int`
     operands of `<i4>` and `<i8>` are signed decimal numbers, and the other numbers are unsigned. A
     float is the shortest decimal that reads back to the same bits, which keeps `-0.0`, in the
     form of Java's `Float.toString` and `Double.toString` (`100.0`, `1.0E10`), `inf`, `-inf`, or
     `bits` and its bit pattern as uppercase hexadecimal after `0x` when it is a NaN, as in
     `bits 0x7FC00001`. A string writes printable ASCII as it is, escapes `"`, `\`,
     tab, LF, CR and NUL by §8.1, and writes each other code unit as `\u` with four uppercase
     hexadecimal digits. The `.field` of a `const` field ends with `=` and the value of its
     `Constant` row: `true` or `false` for a `boolean`, a signed decimal number for a signed
     type, an unsigned decimal number for an unsigned type and a `char`, a float or a string in the
     form of an operand, and for an enum the backing type that the row states, by its struct as a
     signature spells it, then the number of that type, as `= reflect.core.Int32 1`.

## 9. Binary compatibility

- **BC-06 [Proposed]** Instance calls into another module always use `callvirt`, which the VM
  turns into a direct call when the target is not virtual; otherwise a library that later makes a
  method `virtual` would leave old callers bypassing overrides. Calls within a module use `call`
  for non-virtual targets.
- **BC-09** Narrowing the return type of a member that a subclass in another module overrides
  with a wider one is a breaking change: the subclass fails the load check of BC-12.
  - [Proposed] Compatible changes: adding types, members, interfaces with default
    methods; making a class non-final (BC-05); making a method virtual (BC-06); adding an
    annotation. Breaking changes: removing or renaming members, changing signatures or nullability,
    adding a `static abstract` or an abstract member, sealing a class, removing an override that a
    subclass's `Override` row names, changing a struct's layout that unsafe code depends on.

## 10. Limits

- **BC-21** Limits of the format. The writer and `rfla` report a diagnostic
  instead of writing a module that exceeds one, and every reader rejects such a module, so all
  tools accept the same modules and none writes a truncated module. A tier may still decline to
  compile a large method and leave it to the interpreter.

  | Item | Limit |
  |---|---|
  | rows per table | 16,777,215 (2^24 − 1, the row bits of a token) |
  | size of a section, a heap or the file | 4,294,967,295 bytes (2^32 − 1, u32 offsets and lengths) |
  | code of one method | 16,777,215 bytes (2^24 − 1) |
  | locals of one method | 65,535 |
  | stack depth of one method | 65,535 |
  | parameters of one method | 65,535 |
  | exception regions of one method | 65,535 |
  | nesting depth of a signature | 255 |
  | length of an identifier | 65,535 UTF-8 bytes |
