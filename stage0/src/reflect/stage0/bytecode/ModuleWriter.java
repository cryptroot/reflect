package reflect.stage0.bytecode;

import reflect.stage0.lib.ArrayList;
import reflect.stage0.lib.HashMap;
import reflect.stage0.lib.List;
import reflect.stage0.lib.Map;
import reflect.stage0.lib.Nullable;

/**
 * Writes a module (BC-11): it sorts the tables by their keys and numbers the rows, makes the
 * heap references in the canonical order of BC-24 while it writes the rows, lays out the sections,
 * and writes DEBUG from the line entries and local names of the bodies. Content that breaks a rule,
 * or exceeds a limit of BC-21, is an error, never a truncated module.
 */
public final class ModuleWriter {
    static final int MODULE_REF_FLAGS = Flags.REQUIRES_TRANSITIVE | Flags.REQUIRES_STATIC;
    static final int VISIBILITY = Flags.PUBLIC | Flags.PROTECTED | Flags.PRIVATE;
    static final int TYPE_FLAGS = VISIBILITY | Flags.TYPE_ABSTRACT | Flags.TYPE_FINAL | Flags.TYPE_SEALED
            | Flags.TYPE_UNSEALED;
    // A TypeDef row holds at most one of these (bytecode.md §3.1).
    static final int SEALING = Flags.TYPE_FINAL | Flags.TYPE_SEALED | Flags.TYPE_UNSEALED;
    static final int FIELD_FLAGS = VISIBILITY | Flags.FIELD_STATIC | Flags.FIELD_FINAL | Flags.FIELD_CONST
            | Flags.FIELD_BACKING;
    static final int METHOD_FLAGS = VISIBILITY | Flags.METHOD_STATIC | Flags.METHOD_VIRTUAL | Flags.METHOD_ABSTRACT
            | Flags.METHOD_FINAL | Flags.METHOD_CONSTRUCTOR | Flags.METHOD_NATIVE | Flags.METHOD_EXTERN
            | Flags.METHOD_UNSAFE | Flags.METHOD_MUTATING | Flags.METHOD_CONST | Flags.METHOD_PRECOMPILE
            | Flags.METHOD_SYNTHESIZED;
    static final int PARAM_FLAGS = Flags.PARAM_SCOPED | Flags.PARAM_THIS;
    // The type parameters of a definition without any, and of a MemberRef, whose type's parameters are not
    // known to this module. A field, a method and a body see those of their type and method (scope).
    static final Signatures.Scope DEFINITION = new Signatures.Scope(0, 0);
    static final Signatures.Scope REFERENCE = new Signatures.Scope(-1, 0);
    // A TypeSpec row serves every type and method that names it, so each use checks its VAR and MVAR (BC-03).
    static final Signatures.Scope ANY = new Signatures.Scope(-1, -1);

    private final ModuleDef module;
    private final HeapWriter idents = new HeapWriter(SectionId.IDENTS);
    private final HeapWriter literals = new HeapWriter(SectionId.LITERALS);
    private final HeapWriter blobs = new HeapWriter(SectionId.BLOBS);
    private final List<ModuleRef> moduleRefs = new ArrayList<>();
    private final Map<ModuleRef, Integer> moduleRefRows = new HashMap<>();
    private final List<Export> exports = new ArrayList<>();
    private final List<TypeDef> typeDefs = new ArrayList<>();
    private final Map<TypeDef, Integer> typeDefRows = new HashMap<>();
    private final List<TypeRef> typeRefs = new ArrayList<>();
    private final Map<TypeRef, Integer> typeRefRows = new HashMap<>();
    private final List<TypeSpec> typeSpecs = new ArrayList<>();
    private final Map<TypeSpec, Integer> typeSpecRows = new HashMap<>();
    private final Map<TypeSpec, byte[]> typeSpecBlobs = new HashMap<>();
    private final List<InterfaceImplRow> interfaceImpls = new ArrayList<>();
    private final List<FieldDef> fields = new ArrayList<>();
    private final Map<FieldDef, Integer> fieldRows = new HashMap<>();
    private final List<MethodDef> methods = new ArrayList<>();
    private final Map<MethodDef, Integer> methodRows = new HashMap<>();
    private final List<String> methodOwners = new ArrayList<>();
    private final List<TypeDef> methodTypes = new ArrayList<>();
    private final List<ParamDef> params = new ArrayList<>();
    private final Map<ParamDef, Integer> paramRows = new HashMap<>();
    private final Map<TypeDef, Integer> firstFields = new HashMap<>();
    private final Map<TypeDef, Integer> firstMethods = new HashMap<>();
    private final Map<MethodDef, Integer> firstParams = new HashMap<>();
    private final List<GenericParamRow> typeParams = new ArrayList<>();
    private final Map<GenericParamDef, Integer> typeParamRows = new HashMap<>();
    private final Map<TypeDef, Integer> firstTypeParams = new HashMap<>();
    private final Map<MethodDef, Integer> firstMethodTypeParams = new HashMap<>();
    private final List<ConstraintRow> constraints = new ArrayList<>();
    private final List<MemberRef> memberRefs = new ArrayList<>();
    private final Map<MemberRef, Integer> memberRefRows = new HashMap<>();
    private final Map<MemberRef, byte[]> memberRefSignatures = new HashMap<>();
    private final List<MethodSpec> methodSpecs = new ArrayList<>();
    private final Map<MethodSpec, Integer> methodSpecRows = new HashMap<>();
    private final Map<MethodSpec, Integer> methodSpecMethods = new HashMap<>();
    private final Map<MethodSpec, byte[]> methodSpecBlobs = new HashMap<>();
    private final List<OverrideRow> overrides = new ArrayList<>();
    // The type that lists each Field and Method row, which a use of a member of a generic type needs (bytecode.md
    // §3.1).
    private final Map<Handle, TypeDef> owners = new HashMap<>();

    private ModuleWriter(ModuleDef module) {
        this.module = module;
    }

    public static byte[] write(ModuleDef module) throws ModuleFormatException {
        check(nameProblem("module name", module.name(), true, false));
        var writer = new ModuleWriter(module);
        writer.numberModuleRefs();
        writer.sortExports();
        writer.numberTypeDefs();
        check(mainProblem(module.main()));
        writer.numberTypeRefs();
        writer.numberTypeSpecs();
        writer.sortInterfaceImpls();
        writer.numberMembers();
        writer.numberTypeParams();
        writer.sortConstraints();
        writer.numberMemberRefs();
        writer.numberMethodSpecs();
        writer.sortOverrides();
        return writer.file();
    }

    private void numberModuleRefs() throws ModuleFormatException {
        for (ModuleRef ref : module.requires()) {
            if (moduleRefRows.containsKey(ref)) {
                throw new ModuleFormatException("the module lists the ModuleRef " + ref.name() + " twice");
            }
            checkFlags(ref.flags(), MODULE_REF_FLAGS, "ModuleRef " + ref.name());
            check(nameProblem("ModuleRef name", ref.name(), true, false));
            check(requiresItself(module.name(), ref.name()));
            moduleRefRows.put(ref, 0);
            moduleRefs.add(ref);
        }
        moduleRefs.sort((left, right) -> Utf8.compare(left.name(), right.name()));
        for (int i = 0; i < moduleRefs.size(); i++) {
            if (i > 0 && Utf8.compare(moduleRefs.get(i - 1).name(), moduleRefs.get(i).name()) == 0) {
                throw new ModuleFormatException("two ModuleRef rows have the name " + moduleRefs.get(i).name() + " (BC-24)");
            }
            moduleRefRows.put(moduleRefs.get(i), i + 1);
        }
    }

    /** Why the type cannot be the main class, or null: VM-12 runs main without type arguments (bytecode.md §3.1). */
    static @Nullable String mainProblem(@Nullable TypeDef main) {
        return main != null && !main.typeParams().isEmpty() ? "the main class " + main.qualifiedName()
                + " has type parameters, but VM-12 runs main without type arguments (bytecode.md §3.1)" : null;
    }

    /** Why the module cannot require the module of this name, or null: a requires cycle is an error (MOD-03). */
    static @Nullable String requiresItself(String module, String required) {
        return module.equals(required) ? "the module " + module + " requires itself; a requires cycle is an error (MOD-03)"
                : null;
    }

    // Nothing names an Export row, so its rows need only their order and unique keys (BC-24).
    private void sortExports() throws ModuleFormatException {
        for (Export export : module.exports()) {
            if (export.kind() != Flags.EXPORTS && export.kind() != Flags.OPENS) {
                throw new ModuleFormatException("Export " + export.namespace() + " has the undefined kind "
                        + export.kind() + " (BC-20)");
            }
            if (export.namespace().isEmpty()) {
                throw new ModuleFormatException("an Export row names the global namespace, which no module exports (MOD-01)");
            }
            check(nameProblem("Export namespace", export.namespace(), true, false));
            check(nameProblem("Export target", export.target(), true, true));
            exports.add(export);
        }
        exports.sort(ModuleWriter::compareExports);
        for (int i = 1; i < exports.size(); i++) {
            if (compareExports(exports.get(i - 1), exports.get(i)) == 0) {
                throw new ModuleFormatException("two Export rows have the key of " + describe(exports.get(i)) + " (BC-24)");
            }
        }
    }

    /** The directive that gives the Export row: exports or opens, the namespace, and the target. */
    static String describe(Export export) {
        return (export.kind() == Flags.OPENS ? "opens " : "exports ") + export.namespace()
                + (export.target().isEmpty() ? "" : " to " + export.target());
    }

    // The key of BC-11 is every column: the namespace, the kind, then the target, whose empty name,
    // every module, comes first.
    static int compareExports(Export left, Export right) {
        int order = Utf8.compare(left.namespace(), right.namespace());
        if (order == 0) {
            order = compareRows(left.kind(), right.kind());
        }
        return order != 0 ? order : Utf8.compare(left.target(), right.target());
    }

    private void numberTypeDefs() throws ModuleFormatException {
        for (TypeDef type : module.types()) {
            if (typeDefRows.containsKey(type)) {
                throw new ModuleFormatException("the module lists the type " + type.name() + " twice");
            }
            typeDefRows.put(type, 0);
            typeDefs.add(type);
        }
        for (TypeDef type : typeDefs) {
            checkType(type);
        }
        typeDefs.sort(ModuleWriter::compareTypeDefs);
        for (int i = 0; i < typeDefs.size(); i++) {
            if (i > 0 && compareTypeDefs(typeDefs.get(i - 1), typeDefs.get(i)) == 0) {
                throw new ModuleFormatException("two TypeDef rows have the key of " + typeDefs.get(i).qualifiedName() + " (BC-24)");
            }
            typeDefRows.put(typeDefs.get(i), i + 1);
        }
    }

    private void checkType(TypeDef type) throws ModuleFormatException {
        check(typeProblem(type));
        check(baseProblem(type));
        check(Signatures.useProblem(type.base(), scope(type), module.name()), "the base type of " + type.qualifiedName());
        TypeDef outer = type.enclosing();
        if (outer != null && !typeDefRows.containsKey(outer)) {
            throw new ModuleFormatException("type " + type.name() + " is nested in a type that the module does not list");
        }
    }

    /**
     * Why the type cannot have its base type, or null (bytecode.md §3.1): only a class or a class record has one, and a
     * base that the module defines is a class that is not FINAL and not a record. A VM checks a base of another module
     * when it loads the type.
     */
    static @Nullable String baseProblem(TypeDef type) {
        TypeHandle base = type.base();
        if (base == null) {
            return null;
        }
        if (type.kind() != Flags.KIND_CLASS && type.kind() != Flags.KIND_RECORD) {
            return "type " + type.qualifiedName() + " has a base type, but only a class or a class record has one (bytecode.md §3.1)";
        }
        if (!(base instanceof TypeDef def)) {
            return null;
        }
        String what = def.kind() == Flags.KIND_RECORD ? "a record" : def.kind() != Flags.KIND_CLASS ? "not a class"
                : (def.flags() & Flags.TYPE_FINAL) != 0 ? "final" : null;
        return what == null ? null : "type " + type.qualifiedName() + " extends " + def.qualifiedName() + ", which is "
                + what + " (bytecode.md §3.1)";
    }

    /**
     * The first rule that the type breaks on its own, or null: its name and namespace (bytecode.md §3.1), a defined
     * kind, defined flags with at most one visibility and at most one of FINAL, SEALED and UNSEALED (bytecode.md §3.1),
     * a backing type exactly for an enum, and namespace 0 when nested (BC-11). That the module lists it,
     * and its enclosing type, the writer checks.
     */
    static @Nullable String typeProblem(TypeDef type) {
        String owner = "type " + type.name();
        String problem = nameProblem("TypeDef name", type.name(), false, false);
        if (problem == null) {
            problem = nameProblem("TypeDef namespace", type.namespace(), true, true);
        }
        if (problem == null && (type.kind() < Flags.KIND_CLASS || type.kind() > Flags.KIND_ANNOTATION)) {
            return owner + " has the undefined kind " + type.kind() + " (BC-20)";
        }
        if (problem == null) {
            problem = flagsProblem(type.flags(), TYPE_FLAGS, owner);
        }
        if (problem == null) {
            problem = visibilityProblem(type.flags(), owner);
        }
        int sealing = type.flags() & SEALING;
        if (problem == null && (sealing & (sealing - 1)) != 0) {
            problem = owner + " has more than one of FINAL, SEALED and UNSEALED (bytecode.md §3.1)";
        }
        if (problem == null && type.kind() == Flags.KIND_ENUM && !integral(type.backing())) {
            problem = "enum " + type.name() + " has the backing type code " + type.backing()
                    + "; the backing type is one of I8, U8, I16, U16, I32, U32, I64 and U64 (DAT-05)";
        }
        if (problem == null && type.kind() != Flags.KIND_ENUM && type.backing() != 0) {
            problem = owner + " is not an enum, but has a backing type (BC-11)";
        }
        if (problem == null && type.enclosing() != null && !type.namespace().isEmpty()) {
            problem = "nested " + owner + " has a namespace; a nested type has namespace 0 (BC-11)";
        }
        return problem;
    }

    /**
     * The first rule that the field of the type breaks, or null: its name, defined flags with at most one
     * visibility, CONST with STATIC, and its type, which may name the type parameters of the type.
     */
    static @Nullable String fieldProblem(TypeDef type, FieldDef field, String owner, String module) {
        String problem = nameProblem("Field name", field.name(), false, false);
        if (problem == null) {
            problem = flagsProblem(field.flags(), FIELD_FLAGS, owner);
        }
        if (problem == null) {
            problem = visibilityProblem(field.flags(), owner);
        }
        if (problem == null && (field.flags() & Flags.FIELD_CONST) != 0 && (field.flags() & Flags.FIELD_STATIC) == 0) {
            problem = owner + " is const but not static; a const field is also STATIC (BC-11)";
        }
        if (problem == null) {
            String types = Signatures.problem(field.type(), Signatures.OTHER, scope(type), module);
            problem = types == null ? null : owner + ": " + types;
        }
        return problem;
    }

    /** Why the type cannot implement the interface (BC-11), or null; the kind of a TypeRef is not known. */
    static @Nullable String interfaceProblem(TypeDef type, TypeHandle implemented) {
        return implemented instanceof TypeDef def && !interfaceKind(def.kind()) ? "type " + type.qualifiedName()
                + " implements " + def.qualifiedName() + ", which is not an interface (BC-11)" : null;
    }

    // The key of BC-11: namespace, name, and the enclosing type, whose row follows the same order. The
    // recursion ends, since a type gets its enclosing type when it is made, so no chain is a cycle.
    private static int compareTypeDefs(TypeDef left, TypeDef right) {
        int order = Utf8.compare(left.namespace(), right.namespace());
        if (order == 0) {
            order = Utf8.compare(left.name(), right.name());
        }
        if (order != 0) {
            return order;
        }
        TypeDef a = left.enclosing();
        TypeDef b = right.enclosing();
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1;
        }
        return compareTypeDefs(a, b);
    }

    private void numberTypeRefs() throws ModuleFormatException {
        for (TypeRef ref : module.typeRefs()) {
            if (typeRefRows.containsKey(ref)) {
                throw new ModuleFormatException("the module lists the TypeRef " + ref.name() + " twice");
            }
            typeRefRows.put(ref, 0);
            typeRefs.add(ref);
        }
        for (TypeRef ref : typeRefs) {
            String owner = "TypeRef " + ref.name();
            check(nameProblem("TypeRef name", ref.name(), false, false));
            check(nameProblem("TypeRef namespace", ref.namespace(), true, true));
            TypeScope scope = ref.scope();
            if (scope instanceof ModuleRef required) {
                if (!moduleRefRows.containsKey(required)) {
                    throw new ModuleFormatException(owner + " names the module " + required.name()
                            + ", which the module does not require");
                }
            } else if (scope instanceof TypeRef outer) {
                if (!ref.namespace().isEmpty()) {
                    throw new ModuleFormatException("nested " + owner + " has a namespace; a nested type has namespace 0 (BC-11)");
                }
                if (!typeRefRows.containsKey(outer)) {
                    throw new ModuleFormatException(owner + " is nested in a TypeRef that the module does not list");
                }
            }
        }
        typeRefs.sort(this::compareTypeRefs);
        for (int i = 0; i < typeRefs.size(); i++) {
            if (i > 0 && compareTypeRefs(typeRefs.get(i - 1), typeRefs.get(i)) == 0) {
                throw new ModuleFormatException("two TypeRef rows have the key of " + typeRefs.get(i).qualifiedName() + " (BC-24)");
            }
            typeRefRows.put(typeRefs.get(i), i + 1);
        }
    }

    // The key of BC-11: the scope token, then namespace and name. ModuleRef tokens come first.
    private int compareTypeRefs(TypeRef left, TypeRef right) {
        int order = compareScopes(left.scope(), right.scope());
        if (order == 0) {
            order = Utf8.compare(left.namespace(), right.namespace());
        }
        return order != 0 ? order : Utf8.compare(left.name(), right.name());
    }

    private int compareScopes(TypeScope left, TypeScope right) {
        if (left instanceof ModuleRef a) {
            if (right instanceof ModuleRef b) {
                return compareRows(moduleRefRows.getOrDefault(a, 0), moduleRefRows.getOrDefault(b, 0));
            }
            return -1;
        }
        if (right instanceof ModuleRef) {
            return 1;
        }
        return compareTypeRefs((TypeRef) left, (TypeRef) right);
    }

    // The key of BC-11 is the blob, a bare type whose tokens name TypeDef and TypeRef rows (BC-03), so the
    // rows are sorted once those are numbered.
    private void numberTypeSpecs() throws ModuleFormatException {
        for (TypeSpec spec : module.typeSpecs()) {
            String owner = "TypeSpec " + spec.qualifiedName();
            if (typeSpecRows.containsKey(spec)) {
                throw new ModuleFormatException("the module lists the " + owner + " twice");
            }
            check(Signatures.specProblem(spec.type(), module.name()), owner);
            typeSpecBlobs.put(spec, Signatures.spec(spec.type(), this::signatureToken));
            typeSpecRows.put(spec, 0);
            typeSpecs.add(spec);
        }
        typeSpecs.sort(this::compareTypeSpecs);
        for (int i = 0; i < typeSpecs.size(); i++) {
            if (i > 0 && compareTypeSpecs(typeSpecs.get(i - 1), typeSpecs.get(i)) == 0) {
                throw new ModuleFormatException("two TypeSpec rows have the key of " + typeSpecs.get(i).qualifiedName()
                        + " (BC-24)");
            }
            typeSpecRows.put(typeSpecs.get(i), i + 1);
        }
    }

    private int compareTypeSpecs(TypeSpec left, TypeSpec right) {
        return Blob.compare(typeSpecBlobs.getOrDefault(left, new byte[0]), typeSpecBlobs.getOrDefault(right, new byte[0]));
    }

    // The key of BC-11 is the TypeDef row, then the token of the interface. The interface of a TypeDef
    // is an interface or an annotation type; the kind of a TypeRef is not known to this module.
    private void sortInterfaceImpls() throws ModuleFormatException {
        for (int i = 0; i < typeDefs.size(); i++) {
            TypeDef type = typeDefs.get(i);
            for (TypeHandle implemented : type.interfaces()) {
                int token = typeToken(implemented, "an interface of " + type.qualifiedName());
                check(interfaceProblem(type, implemented));
                check(Signatures.useProblem(implemented, scope(type), module.name()), "an interface of "
                        + type.qualifiedName());
                interfaceImpls.add(new InterfaceImplRow(i + 1, token, implemented));
            }
        }
        interfaceImpls.sort(ModuleWriter::compareInterfaceImpls);
        for (int i = 1; i < interfaceImpls.size(); i++) {
            InterfaceImplRow row = interfaceImpls.get(i);
            if (compareInterfaceImpls(interfaceImpls.get(i - 1), row) == 0) {
                throw new ModuleFormatException("type " + typeDefs.get(row.type() - 1).qualifiedName() + " implements "
                        + row.implemented().qualifiedName() + " twice (BC-24)");
            }
        }
    }

    private static int compareInterfaceImpls(InterfaceImplRow left, InterfaceImplRow right) {
        int order = compareRows(left.type(), right.type());
        return order != 0 ? order : compareRows(left.token(), right.token());
    }

    static boolean interfaceKind(int kind) {
        return kind == Flags.KIND_INTERFACE || kind == Flags.KIND_ANNOTATION;
    }

    // Field and Method rows keep the runs of their types in row order, and Param rows the runs of
    // their methods. An empty run starts where the next one does, so with no rows it starts at 1. A
    // body may name a member of a type that comes later, so each member has its type first.
    private void numberMembers() throws ModuleFormatException {
        for (TypeDef type : typeDefs) {
            for (FieldDef field : type.fields()) {
                owners.put(field, type);
            }
            for (MethodDef method : type.methods()) {
                owners.put(method, type);
            }
        }
        for (TypeDef type : typeDefs) {
            firstFields.put(type, fields.size() + 1);
            for (int i = 0; i < type.fields().size(); i++) {
                FieldDef field = type.fields().get(i);
                String owner = "field " + type.qualifiedName() + "::" + field.name();
                if (fieldRows.containsKey(field)) {
                    throw new ModuleFormatException(owner + " belongs to two types or appears twice");
                }
                check(fieldProblem(type, field, owner, module.name()));
                check(Constants.problem(field, owner, module.name()));
                check(fieldRepeats(type, i, field));
                fields.add(field);
                fieldRows.put(field, fields.size());
            }
            firstMethods.put(type, methods.size() + 1);
            for (int i = 0; i < type.methods().size(); i++) {
                MethodDef method = type.methods().get(i);
                String owner = "method " + type.qualifiedName() + "::" + method.name();
                if (methodRows.containsKey(method)) {
                    throw new ModuleFormatException(owner + " belongs to two types or appears twice");
                }
                check(methodProblem(type, method, owner, module.name()));
                check(methodRepeats(type, i, method));
                MethodBody body = method.body();
                if (body != null) {
                    check(Code.problem(body, Code.arguments(method.signature()), scope(type, method), module.name(),
                            owners), owner);
                }
                methods.add(method);
                methodRows.put(method, methods.size());
                methodOwners.add(owner);
                methodTypes.add(type);
                firstParams.put(method, params.size() + 1);
                for (ParamDef param : method.params()) {
                    if (paramRows.containsKey(param)) {
                        throw new ModuleFormatException("a parameter of " + owner + " belongs to two methods or appears twice");
                    }
                    checkFlags(param.flags(), PARAM_FLAGS, "parameter " + param.name() + " of " + owner);
                    check(nameProblem("Param name", param.name(), false, true));
                    params.add(param);
                    paramRows.put(param, params.size());
                }
            }
        }
    }

    // GenericParam rows keep the runs of their owners, first the types and then the methods, each in row
    // order, and each run in the order of its type parameters, so the rows are sorted by owner and index.
    private void numberTypeParams() throws ModuleFormatException {
        for (int i = 0; i < typeDefs.size(); i++) {
            TypeDef type = typeDefs.get(i);
            firstTypeParams.put(type, typeParams.size() + 1);
            numberTypeParams((TableId.TYPE_DEF << 24) | (i + 1), "type " + type.qualifiedName(), type.typeParams(),
                    scope(type));
        }
        for (int i = 0; i < methods.size(); i++) {
            MethodDef method = methods.get(i);
            firstMethodTypeParams.put(method, typeParams.size() + 1);
            numberTypeParams((TableId.METHOD << 24) | (i + 1), methodOwners.get(i), method.typeParams(),
                    scope(methodTypes.get(i), method));
        }
    }

    // The scope is that of the bounds, which may name the type parameters of the owner, and of its type.
    private void numberTypeParams(int token, String owner, List<GenericParamDef> params, Signatures.Scope scope)
            throws ModuleFormatException {
        for (int i = 0; i < params.size(); i++) {
            GenericParamDef param = params.get(i);
            if (typeParamRows.containsKey(param)) {
                throw new ModuleFormatException("type parameter " + param.name() + " of " + owner
                        + " belongs to two owners or appears twice");
            }
            check(typeParamProblem(param, owner));
            check(typeParamRepeats(owner, params, i, param));
            typeParams.add(new GenericParamRow(token, i, param, owner, scope));
            typeParamRows.put(param, typeParams.size());
        }
    }

    /** The first rule that a type parameter of the owner breaks on its own, or null: its name (bytecode.md §3.1) and a defined kind. */
    static @Nullable String typeParamProblem(GenericParamDef param, String owner) {
        String problem = nameProblem("GenericParam name", param.name(), false, false);
        if (problem == null && (param.kind() < Flags.GENERIC_NONE || param.kind() > Flags.GENERIC_STRUCT)) {
            problem = "type parameter " + param.name() + " of " + owner + " has the undefined kind " + param.kind()
                    + " (BC-20)";
        }
        return problem;
    }

    /**
     * Why the type parameter cannot follow the first count type parameters of its owner, or null: rfla reads
     * a type parameter by its name, so no two of one owner share it (bytecode.md §3.1).
     */
    static @Nullable String typeParamRepeats(String owner, List<GenericParamDef> params, int count, GenericParamDef param) {
        for (int i = 0; i < count; i++) {
            if (params.get(i).name().equals(param.name())) {
                return owner + " has two type parameters " + param.name() + " (bytecode.md §3.1)";
            }
        }
        return null;
    }

    // The key of BC-11 is the GenericParam row, then the token of the bound.
    private void sortConstraints() throws ModuleFormatException {
        for (int i = 0; i < typeParams.size(); i++) {
            GenericParamRow row = typeParams.get(i);
            for (TypeHandle bound : row.param().bounds()) {
                String what = "a bound of type parameter " + row.param().name() + " of " + row.owner();
                int token = typeToken(bound, what);
                check(Signatures.useProblem(bound, row.scope(), module.name()), what);
                constraints.add(new ConstraintRow(i + 1, token, bound));
            }
        }
        constraints.sort(ModuleWriter::compareConstraints);
        for (int i = 1; i < constraints.size(); i++) {
            ConstraintRow row = constraints.get(i);
            if (compareConstraints(constraints.get(i - 1), row) == 0) {
                GenericParamRow param = typeParams.get(row.param() - 1);
                throw new ModuleFormatException("type parameter " + param.param().name() + " of " + param.owner()
                        + " has the bound " + row.bound().qualifiedName() + " twice (BC-24)");
            }
        }
    }

    private static int compareConstraints(ConstraintRow left, ConstraintRow right) {
        int order = compareRows(left.param(), right.param());
        return order != 0 ? order : compareRows(left.token(), right.token());
    }

    /** The type parameters that the members of the type may name: those of the type (BC-03). */
    static Signatures.Scope scope(TypeDef type) {
        return new Signatures.Scope(type.typeParams().size(), 0);
    }

    /** The type parameters that the body of the method of the type may name: those of the type and the method. */
    static Signatures.Scope scope(TypeDef type, MethodDef method) {
        return new Signatures.Scope(type.typeParams().size(), method.typeParams().size());
    }

    private void numberMemberRefs() throws ModuleFormatException {
        for (MemberRef ref : module.memberRefs()) {
            String owner = "MemberRef " + ref.parent().qualifiedName() + "::" + ref.name();
            if (memberRefRows.containsKey(ref)) {
                throw new ModuleFormatException("the module lists the " + owner + " twice");
            }
            if (ref.parent() instanceof TypeDef) {
                throw new ModuleFormatException(owner + " has a TypeDef as parent; a MemberRef names a member of a"
                        + " TypeRef or TypeSpec (BC-11)");
            }
            if ((parentToken(ref) & 0xFFFFFF) == 0) {
                throw new ModuleFormatException(owner + " has a parent that the module does not list");
            }
            check(nameProblem("MemberRef name", ref.name(), false, false));
            MemberSig signature = ref.signature();
            if (signature instanceof FieldSig field) {
                check(Signatures.problem(field.type(), Signatures.OTHER, REFERENCE, module.name()), owner);
            } else {
                check(Signatures.problem((MethodSig) signature, REFERENCE, module.name()), owner);
            }
            check(memberRefProblem(ref), owner);
            memberRefSignatures.put(ref, Signatures.member(signature, this::signatureToken));
            memberRefRows.put(ref, 0);
            memberRefs.add(ref);
        }
        memberRefs.sort(this::compareMemberRefs);
        for (int i = 0; i < memberRefs.size(); i++) {
            if (i > 0 && compareMemberRefs(memberRefs.get(i - 1), memberRefs.get(i)) == 0) {
                MemberRef ref = memberRefs.get(i);
                throw new ModuleFormatException("two MemberRef rows have the key of " + ref.parent().qualifiedName()
                        + "::" + ref.name() + " (BC-24)");
            }
            memberRefRows.put(memberRefs.get(i), i + 1);
        }
    }

    // The key of BC-11 is the token of the method, then the bytes of the type arguments. The token names a row that
    // is numbered already, so the rows are sorted once the Method and MemberRef rows are numbered (bytecode.md §3.1).
    private void numberMethodSpecs() throws ModuleFormatException {
        for (MethodSpec spec : module.methodSpecs()) {
            String owner = "MethodSpec " + spec.qualifiedName();
            if (methodSpecRows.containsKey(spec)) {
                throw new ModuleFormatException("the module lists the " + owner + " twice");
            }
            check(methodSpecProblem(spec, module.name()));
            methodSpecMethods.put(spec, memberToken(spec.method(), owner + " names"));
            methodSpecBlobs.put(spec, Signatures.instantiation(spec.arguments(), this::signatureToken));
            methodSpecRows.put(spec, 0);
            methodSpecs.add(spec);
        }
        methodSpecs.sort(this::compareMethodSpecs);
        for (int i = 0; i < methodSpecs.size(); i++) {
            if (i > 0 && compareMethodSpecs(methodSpecs.get(i - 1), methodSpecs.get(i)) == 0) {
                throw new ModuleFormatException("two MethodSpec rows have the key of " + methodSpecs.get(i).qualifiedName()
                        + " (BC-24)");
            }
            methodSpecRows.put(methodSpecs.get(i), i + 1);
        }
    }

    private int compareMethodSpecs(MethodSpec left, MethodSpec right) {
        int order = compareRows(methodSpecMethods.getOrDefault(left, 0), methodSpecMethods.getOrDefault(right, 0));
        return order != 0 ? order : Blob.compare(methodSpecBlobs.getOrDefault(left, new byte[0]),
                methodSpecBlobs.getOrDefault(right, new byte[0]));
    }

    /**
     * Why the MethodSpec row cannot instantiate its method, or null: the method is a Method row or a MemberRef
     * with a METHOD signature (BC-11), it is GENERIC (bytecode.md §3.1), and the row gives one type argument for each
     * of its type parameters, each of which a signature may list (BC-03). The row names no instantiation of a member of
     * a generic type, so code that names the row is checked for that (bytecode.md §3.1).
     */
    static @Nullable String methodSpecProblem(MethodSpec spec, String module) {
        String row = "MethodSpec " + spec.qualifiedName();
        if (spec.method() instanceof MethodSpec) {
            return row + " names a MethodSpec, which is not a Method or MemberRef row (BC-11)";
        }
        MemberSig signature = spec.method() instanceof MethodDef def ? def.signature()
                : ((MemberRef) spec.method()).signature();
        if (!(signature instanceof MethodSig method)) {
            return row + " names a MemberRef of a field, which is not a method (BC-11)";
        }
        if ((method.flags() & SigCode.METHOD_GENERIC) == 0) {
            return row + " instantiates a method that is not GENERIC (bytecode.md §3.1)";
        }
        if (spec.arguments().size() != method.typeParams()) {
            return row + " gives " + spec.arguments().size() + " type arguments, but the method has "
                    + method.typeParams() + " type parameters (bytecode.md §3.1)";
        }
        String problem = Signatures.instantiationProblem(spec.arguments(), ANY, module);
        return problem == null ? null : row + ": " + problem;
    }

    /** The type of the module that a TypeSpec row instantiates, whose members the module defines (bytecode.md §3.1), or
     * null. */
    static @Nullable TypeDef instantiated(TypeHandle handle) {
        return handle instanceof TypeSpec spec && spec.type() instanceof TypeSig.GenericInst generic
                && generic.type().type() instanceof TypeDef def ? def : null;
    }

    /**
     * Why the MemberRef names no member of its parent, or null: a parent that instantiates a type of the
     * module names a Field row of that type with the name and the type of the MemberRef, or a Method row with
     * its name and signature, which bytecode.md §3.1 makes unique. A VM finds a member of a type of
     * another module when it links the reference (VM-16).
     */
    static @Nullable String memberRefProblem(MemberRef ref) {
        TypeDef type = instantiated(ref.parent());
        if (type == null) {
            return null;
        }
        String name = type.qualifiedName() + "::" + ref.name();
        if (ref.signature() instanceof FieldSig field) {
            for (FieldDef member : type.fields()) {
                if (member.name().equals(ref.name()) && member.type().equals(field.type())) {
                    return null;
                }
            }
            return "the module defines no field " + name + " of this type (bytecode.md §3.1)";
        }
        for (MethodDef member : type.methods()) {
            if (member.name().equals(ref.name()) && member.signature().equals(ref.signature())) {
                return null;
            }
        }
        return "the module defines no method " + name + " with this signature (bytecode.md §3.1)";
    }

    // The key of BC-11: parent token, name, then the bytes of the signature.
    private int compareMemberRefs(MemberRef left, MemberRef right) {
        int order = compareRows(parentToken(left), parentToken(right));
        if (order == 0) {
            order = Utf8.compare(left.name(), right.name());
        }
        return order != 0 ? order : Blob.compare(memberRefSignatures.getOrDefault(left, new byte[0]),
                memberRefSignatures.getOrDefault(right, new byte[0]));
    }

    // The token of the parent of a MemberRef, a TypeRef or a TypeSpec, with row 0 when the module does not list it.
    private int parentToken(MemberRef ref) {
        return ref.parent() instanceof TypeRef parent ? (TableId.TYPE_REF << 24) | typeRefRows.getOrDefault(parent, 0)
                : (TableId.TYPE_SPEC << 24) | typeSpecRows.getOrDefault((TypeSpec) ref.parent(), 0);
    }

    // The key of BC-11 is the TypeDef row, then the token of the overridden method. A method gives one
    // row per method that it overrides, and the row's type is the type of the method.
    private void sortOverrides() throws ModuleFormatException {
        for (int i = 0; i < typeDefs.size(); i++) {
            TypeDef type = typeDefs.get(i);
            for (MethodDef method : type.methods()) {
                for (MethodHandle overridden : method.overrides()) {
                    int token = memberToken(overridden, "method " + type.qualifiedName() + "::" + method.name()
                            + " overrides");
                    check(overrideProblem(type, method, overridden));
                    String what = "method " + type.qualifiedName() + "::" + method.name() + " overrides "
                            + overriddenName(token);
                    check(Signatures.memberProblem(overridden, owners.get(overridden)), what);
                    check(Signatures.useProblem(overridden, scope(type), module.name()), what);
                    overrides.add(new OverrideRow(i + 1, methodRows.getOrDefault(method, 0), token));
                }
            }
        }
        overrides.sort(ModuleWriter::compareOverrides);
        for (int i = 1; i < overrides.size(); i++) {
            OverrideRow row = overrides.get(i);
            if (compareOverrides(overrides.get(i - 1), row) == 0) {
                throw new ModuleFormatException("type " + typeDefs.get(row.type() - 1).qualifiedName() + " overrides "
                        + overriddenName(row.token()) + " twice (BC-24)");
            }
        }
    }

    private static int compareOverrides(OverrideRow left, OverrideRow right) {
        int order = compareRows(left.type(), right.type());
        return order != 0 ? order : compareRows(left.token(), right.token());
    }

    // The method that the token of an Override row names, as the messages of the writer name it.
    private String overriddenName(int token) {
        int row = token & 0xFFFFFF;
        if (token >>> 24 == TableId.METHOD) {
            return methodOwners.get(row - 1);
        }
        MemberRef ref = memberRefs.get(row - 1);
        return "MemberRef " + ref.parent().qualifiedName() + "::" + ref.name();
    }

    /**
     * Why the method of the type cannot fill the slot of the overridden method (BC-11, BC-12), or null: the
     * method is a VIRTUAL or ABSTRACT instance method, and the overridden method is a method of another
     * type or a MemberRef with a METHOD signature. That the module lists the overridden method, the
     * writer checks.
     */
    static @Nullable String overrideProblem(TypeDef type, MethodDef method, MethodHandle overridden) {
        String owner = "method " + type.qualifiedName() + "::" + method.name();
        if (!hasSlot(method.flags())) {
            return owner + " overrides a method, but is not a VIRTUAL or ABSTRACT instance method (BC-11)";
        }
        if (overridden instanceof MethodSpec spec) {
            return owner + " overrides MethodSpec " + spec.qualifiedName() + ", which is not a Method or MemberRef row (BC-11)";
        }
        if (overridden instanceof MemberRef ref && !(ref.signature() instanceof MethodSig)) {
            return owner + " overrides MemberRef " + ref.parent().qualifiedName() + "::" + ref.name()
                    + ", which is not a method (BC-11)";
        }
        for (MethodDef other : type.methods()) {
            if (other == overridden) {
                return owner + " overrides method " + type.qualifiedName() + "::" + other.name() + " of its own type (BC-11)";
            }
        }
        return null;
    }

    /** Whether a method with these flags starts or fills a slot: a VIRTUAL or ABSTRACT instance method (BC-12). */
    static boolean hasSlot(int flags) {
        return (flags & Flags.METHOD_STATIC) == 0 && (flags & (Flags.METHOD_VIRTUAL | Flags.METHOD_ABSTRACT)) != 0;
    }

    /**
     * The first rule that the method breaks, or null: its name, defined flags with at most one visibility,
     * the name of a constructor, the limit of parameters, its signature, which has STATIC exactly when
     * the method has, which may name the type parameters of the type, one type parameter per GenericParam
     * row and one Param row per parameter, and a body exactly when it is not ABSTRACT, NATIVE or EXTERN
     * (BC-11, BC-21, BC-24). The rules of the body itself are those of Code.
     */
    static @Nullable String methodProblem(TypeDef type, MethodDef method, String owner, String module) {
        String problem = nameProblem("Method name", method.name(), false, false);
        if (problem == null) {
            problem = flagsProblem(method.flags(), METHOD_FLAGS, owner);
        }
        if (problem == null) {
            problem = visibilityProblem(method.flags(), owner);
        }
        String name = constructorName(method.flags(), method.name());
        if (problem == null && name != null) {
            problem = owner + ": " + name;
        }
        if (problem == null && method.params().size() > Limits.MAX_PARAMS) {
            problem = owner + " has " + method.params().size() + " parameters, more than the limit of " + Limits.MAX_PARAMS
                    + " (BC-21)";
        }
        MethodSig signature = method.signature();
        String types = Signatures.problem(signature, scope(type), module);
        if (problem == null && types != null) {
            problem = owner + ": " + types;
        }
        if (problem == null && ((signature.flags() & SigCode.METHOD_STATIC) != 0) != ((method.flags() & Flags.METHOD_STATIC) != 0)) {
            problem = owner + ": the signature has STATIC exactly when the method has (BC-11)";
        }
        if (problem == null && signature.typeParams() != method.typeParams().size()) {
            problem = owner + ": the signature has " + signature.typeParams() + " type parameters, but the method has "
                    + method.typeParams().size() + " GenericParam rows (BC-24)";
        }
        if (problem == null && signature.params().size() != method.params().size()) {
            problem = owner + ": the signature has " + signature.params().size() + " parameters, but the method has "
                    + method.params().size() + " Param rows (BC-11)";
        }
        MethodBody body = method.body();
        if (problem == null && Code.hasBody(method.flags()) != (body != null)) {
            problem = owner + (body == null ? " has no body" : " has a body")
                    + "; a method has one exactly when it is not ABSTRACT, NATIVE or EXTERN (BC-11)";
        }
        return problem;
    }

    private static void check(@Nullable String problem, String owner) throws ModuleFormatException {
        if (problem != null) {
            throw new ModuleFormatException(owner + ": " + problem);
        }
    }

    private static void check(@Nullable String problem) throws ModuleFormatException {
        if (problem != null) {
            throw new ModuleFormatException(problem);
        }
    }

    private int signatureToken(TypeHandle type) throws ModuleFormatException {
        return typeToken(type, "a type in a signature");
    }

    // The token of a row that an instruction names.
    private int token(Handle handle) throws ModuleFormatException {
        if (handle instanceof TypeHandle type) {
            return typeToken(type, "a type in an instruction");
        }
        return memberToken(handle, "an instruction names");
    }

    // The token of a Field, Method or MemberRef row; a row that the module does not list is an error
    // whose message starts with what names it.
    private int memberToken(Handle handle, String what) throws ModuleFormatException {
        int row;
        int table;
        String name;
        if (handle instanceof FieldDef field) {
            row = fieldRows.getOrDefault(field, 0);
            table = TableId.FIELD;
            name = "the field " + field.name();
        } else if (handle instanceof MethodDef method) {
            row = methodRows.getOrDefault(method, 0);
            table = TableId.METHOD;
            name = "the method " + method.name();
        } else if (handle instanceof MethodSpec spec) {
            row = methodSpecRows.getOrDefault(spec, 0);
            table = TableId.METHOD_SPEC;
            name = "the MethodSpec " + spec.qualifiedName();
        } else {
            var ref = (MemberRef) handle;
            row = memberRefRows.getOrDefault(ref, 0);
            table = TableId.MEMBER_REF;
            name = "the MemberRef " + ref.parent().qualifiedName() + "::" + ref.name();
        }
        if (row == 0) {
            throw new ModuleFormatException(what + " " + name + ", which the module does not list");
        }
        return (table << 24) | row;
    }

    /** Why the name does not fit its column, or null: an Ident, or a QName where dotted, and empty only where optional (bytecode.md §3.1). */
    static @Nullable String nameProblem(String what, String name, boolean dotted, boolean optional) {
        boolean fits = name.isEmpty() ? optional : dotted ? Lexer.isQualifiedName(name) : Lexer.isIdentifier(name);
        return fits ? null : "the " + what + " is \"" + name + "\", not " + (dotted ? "a dotted name of identifiers"
                : "an identifier") + " (BC-11)";
    }

    /**
     * Why the field cannot follow the first count fields of its type, or null: a reference names a field
     * by its name and type, so no two fields of a type share both (BC-11, bytecode.md §3.1).
     */
    static @Nullable String fieldRepeats(TypeDef type, int count, FieldDef field) {
        for (int i = 0; i < count; i++) {
            FieldDef other = type.fields().get(i);
            if (other.name().equals(field.name()) && other.type().equals(field.type())) {
                return "type " + type.qualifiedName() + " has two fields " + field.name() + " of one type (BC-11)";
            }
        }
        return null;
    }

    /** Why the method cannot follow the first count methods of its type, or null: as for fields, by name and signature. */
    static @Nullable String methodRepeats(TypeDef type, int count, MethodDef method) {
        for (int i = 0; i < count; i++) {
            MethodDef other = type.methods().get(i);
            if (other.name().equals(method.name()) && other.signature().equals(method.signature())) {
                return "type " + type.qualifiedName() + " has two methods " + method.name() + " with one signature (BC-11)";
            }
        }
        return null;
    }

    /** Why the name does not fit the CONSTRUCTOR and STATIC flags (§3.1), or null when it does. */
    static @Nullable String constructorName(int flags, String name) {
        boolean constructor = (flags & Flags.METHOD_CONSTRUCTOR) != 0;
        String expected = (flags & Flags.METHOD_STATIC) != 0 ? "static" : "new";
        if (constructor && !name.equals(expected)) {
            return "a constructor is named new and a static initializer static, so this one is " + expected + " (BC-11)";
        }
        if (!constructor && (name.equals("new") || name.equals("static"))) {
            return "only constructors and static initializers are named new and static (BC-11)";
        }
        return null;
    }

    private byte[] file() throws ModuleFormatException {
        var tables = new TablesWriter();
        tables.begin(TableId.MODULE, 1);
        tables.u32(idents.ident(module.name()));
        tables.u32(module.major());
        tables.u32(module.minor());
        tables.u32(module.patch());
        tables.u32(0);
        tables.u32(typeDefRow(module.main(), "the module's main class"));
        if (tables.begin(TableId.MODULE_REF, moduleRefs.size())) {
            for (ModuleRef ref : moduleRefs) {
                tables.u32(idents.ident(ref.name()));
                tables.u32(ref.flags());
            }
        }
        if (tables.begin(TableId.EXPORT, exports.size())) {
            for (Export export : exports) {
                tables.u32(idents.ident(export.namespace()));
                tables.u32(export.kind());
                tables.u32(idents.ident(export.target()));
            }
        }
        if (tables.begin(TableId.TYPE_DEF, typeDefs.size())) {
            for (TypeDef type : typeDefs) {
                tables.u32(idents.ident(type.name()));
                tables.u32(idents.ident(type.namespace()));
                tables.u32(type.kind());
                tables.u32(type.flags());
                tables.u32(typeToken(type.base(), "the base type of " + type.qualifiedName()));
                tables.u32(type.backing());
                tables.u32(typeDefRow(type.enclosing(), "the enclosing type of " + type.qualifiedName()));
                tables.u32(firstFields.getOrDefault(type, 0));
                tables.u32(firstMethods.getOrDefault(type, 0));
                tables.u32(firstTypeParams.getOrDefault(type, 0));
            }
        }
        if (tables.begin(TableId.TYPE_REF, typeRefs.size())) {
            for (TypeRef ref : typeRefs) {
                tables.u32(scopeToken(ref.scope()));
                tables.u32(idents.ident(ref.namespace()));
                tables.u32(idents.ident(ref.name()));
            }
        }
        if (tables.begin(TableId.TYPE_SPEC, typeSpecs.size())) {
            for (TypeSpec spec : typeSpecs) {
                tables.u32(blobs.blob(typeSpecBlobs.getOrDefault(spec, new byte[0])));
            }
        }
        if (tables.begin(TableId.FIELD, fields.size())) {
            for (FieldDef field : fields) {
                tables.u32(field.flags());
                tables.u32(idents.ident(field.name()));
                tables.u32(blobs.blob(Signatures.field(field.type(), this::signatureToken)));
            }
        }
        // The heap entries of the bodies follow those of every table (BC-24), so the code columns are
        // filled in once the bodies are laid out.
        int[] codeColumns = new int[methods.size()];
        if (tables.begin(TableId.METHOD, methods.size())) {
            for (int i = 0; i < methods.size(); i++) {
                MethodDef method = methods.get(i);
                tables.u32(method.flags());
                tables.u32(idents.ident(method.name()));
                tables.u32(blobs.blob(Signatures.method(method.signature(), this::signatureToken)));
                codeColumns[i] = tables.position();
                tables.u32(0);
                tables.u32(firstParams.getOrDefault(method, 0));
                tables.u32(firstMethodTypeParams.getOrDefault(method, 0));
            }
        }
        if (tables.begin(TableId.PARAM, params.size())) {
            for (ParamDef param : params) {
                tables.u32(param.flags());
                tables.u32(idents.ident(param.name()));
            }
        }
        if (tables.begin(TableId.GENERIC_PARAM, typeParams.size())) {
            for (GenericParamRow row : typeParams) {
                tables.u32(row.token());
                tables.u32(row.index());
                tables.u32(idents.ident(row.param().name()));
                tables.u32(row.param().kind());
            }
        }
        if (tables.begin(TableId.GENERIC_CONSTRAINT, constraints.size())) {
            for (ConstraintRow row : constraints) {
                tables.u32(row.param());
                tables.u32(row.token());
            }
        }
        if (tables.begin(TableId.INTERFACE_IMPL, interfaceImpls.size())) {
            for (InterfaceImplRow row : interfaceImpls) {
                tables.u32(row.type());
                tables.u32(row.token());
            }
        }
        if (tables.begin(TableId.OVERRIDE, overrides.size())) {
            for (OverrideRow row : overrides) {
                tables.u32(row.type());
                tables.u32(row.implementation());
                tables.u32(row.token());
            }
        }
        if (tables.begin(TableId.MEMBER_REF, memberRefs.size())) {
            for (MemberRef ref : memberRefs) {
                tables.u32(typeToken(ref.parent(), "the parent of a MemberRef"));
                tables.u32(idents.ident(ref.name()));
                tables.u32(blobs.blob(memberRefSignatures.getOrDefault(ref, new byte[0])));
            }
        }
        if (tables.begin(TableId.METHOD_SPEC, methodSpecs.size())) {
            for (MethodSpec spec : methodSpecs) {
                tables.u32(methodSpecMethods.getOrDefault(spec, 0));
                tables.u32(blobs.blob(methodSpecBlobs.getOrDefault(spec, new byte[0])));
            }
        }
        // The key of BC-11 is the field, so the rows follow the Field rows of the const fields (bytecode.md §3.1). A
        // string's value holds its LITERALS offset, so its literal comes before those of the bodies (BC-24).
        int constants = 0;
        for (FieldDef field : fields) {
            constants += field.constant() == null ? 0 : 1;
        }
        if (tables.begin(TableId.CONSTANT, constants)) {
            for (int i = 0; i < fields.size(); i++) {
                FieldDef field = fields.get(i);
                Constant value = field.constant();
                if (value != null) {
                    tables.u32(i + 1);
                    tables.u32(blobs.blob(Constants.encode(field.type(), value, literals)));
                }
            }
        }
        // The bodies follow one another in the order of their Method rows (BC-17).
        var code = new ByteSink();
        int[][] starts = new int[methods.size()][];
        for (int i = 0; i < methods.size(); i++) {
            MethodDef method = methods.get(i);
            MethodBody body = method.body();
            starts[i] = new int[0];
            if (body != null) {
                tables.set(codeColumns[i], code.size());
                starts[i] = Code.body(body, code, blobs, literals, this::token, methodOwners.get(i));
            }
        }
        var sections = new ArrayList<Section>();
        sections.add(new Section(SectionId.IDENTS, idents.toByteArray()));
        sections.add(new Section(SectionId.LITERALS, literals.toByteArray()));
        sections.add(new Section(SectionId.BLOBS, blobs.toByteArray()));
        sections.add(new Section(SectionId.TABLES, tables.toByteArray()));
        if (code.size() > 0) {
            sections.add(new Section(SectionId.CODE, code.toByteArray()));
        }
        int flags = module.unsafe() ? Header.FLAG_UNSAFE : 0;
        // DEBUG starts with the contentHash, which leaves the ancillary sections out (BC-22).
        byte[] hash = ModuleFile.contentHash(flags, sections);
        byte[] debug = Debug.write(methods, starts, methodOwners, hash);
        if (debug.length > 0) {
            sections.add(new Section(SectionId.DEBUG, debug));
        }
        for (Section section : module.ancillary()) {
            String id = ModuleFormatException.hex(section.id() & 0xFFFFFFFFL);
            if (!SectionId.isAncillary(section.id())) {
                throw new ModuleFormatException("section " + id + " is kept as bytes, but it is not ancillary");
            }
            // A reader would read this DEBUG instead of keeping it (BC-20).
            if (section.id() == SectionId.DEBUG && !Debug.stale(section.content(), hash)) {
                throw new ModuleFormatException("section " + id + " is kept as bytes, but it starts with the module's"
                        + " contentHash, so it is not a stale DEBUG (BC-20)");
            }
            sections.add(section);
        }
        return ModuleFile.write(flags, sections);
    }

    private int typeDefRow(@Nullable TypeDef type, String what) throws ModuleFormatException {
        if (type == null) {
            return 0;
        }
        int row = typeDefRows.getOrDefault(type, 0);
        if (row == 0) {
            throw new ModuleFormatException(what + " is " + type.qualifiedName() + ", which the module does not list");
        }
        return row;
    }

    /** The token of a TypeDef, TypeRef or TypeSpec row, or 0 for none. */
    private int typeToken(@Nullable TypeHandle handle, String what) throws ModuleFormatException {
        if (handle == null) {
            return 0;
        }
        int row;
        int table;
        if (handle instanceof TypeDef type) {
            row = typeDefRows.getOrDefault(type, 0);
            table = TableId.TYPE_DEF;
        } else if (handle instanceof TypeRef ref) {
            row = typeRefRows.getOrDefault(ref, 0);
            table = TableId.TYPE_REF;
        } else {
            row = typeSpecRows.getOrDefault((TypeSpec) handle, 0);
            table = TableId.TYPE_SPEC;
        }
        if (row == 0) {
            throw new ModuleFormatException(what + " is " + handle.qualifiedName() + ", which the module does not list");
        }
        return (table << 24) | row;
    }

    private int scopeToken(TypeScope scope) {
        if (scope instanceof ModuleRef required) {
            return (TableId.MODULE_REF << 24) | moduleRefRows.getOrDefault(required, 0);
        }
        return (TableId.TYPE_REF << 24) | typeRefRows.getOrDefault((TypeRef) scope, 0);
    }

    static int compareRows(int left, int right) {
        return left < right ? -1 : left == right ? 0 : 1;
    }

    static boolean integral(int code) {
        return code == SigCode.I8 || code == SigCode.U8 || code == SigCode.I16 || code == SigCode.U16
                || code == SigCode.I32 || code == SigCode.U32 || code == SigCode.I64 || code == SigCode.U64;
    }

    private static void checkFlags(int flags, int defined, String owner) throws ModuleFormatException {
        check(flagsProblem(flags, defined, owner));
    }

    private static @Nullable String flagsProblem(int flags, int defined, String owner) {
        return (flags & ~defined) == 0 ? null : owner + " has the undefined flags "
                + ModuleFormatException.hex((flags & ~defined) & 0xFFFFFFFFL) + " (BC-20)";
    }

    private static @Nullable String visibilityProblem(int flags, String owner) {
        int visibility = flags & VISIBILITY;
        return (visibility & (visibility - 1)) == 0 ? null : owner + " has more than one visibility flag (BC-11)";
    }

    // A GenericParam row: the token of its owner, its index, the type parameter, the owner as messages name it,
    // and the scope of its bounds.
    private record GenericParamRow(int token, int index, GenericParamDef param, String owner, Signatures.Scope scope) {
    }

    // A GenericConstraint row: the GenericParam row, the token of the bound, and the bound.
    private record ConstraintRow(int param, int token, TypeHandle bound) {
    }

    // An InterfaceImpl row: the TypeDef row of the type, the token of the interface, and the interface.
    private record InterfaceImplRow(int type, int token, TypeHandle implemented) {
    }

    // An Override row: the TypeDef row of the type, the Method row of the implementation, and the token
    // of the overridden method.
    private record OverrideRow(int type, int implementation, int token) {
    }
}
