package reflect.stage0.vm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import reflect.stage0.bytecode.FieldDef;
import reflect.stage0.bytecode.Flags;
import reflect.stage0.bytecode.MethodDef;
import reflect.stage0.bytecode.MethodHandle;
import reflect.stage0.bytecode.MethodSig;
import reflect.stage0.bytecode.SigCode;
import reflect.stage0.bytecode.TypeDef;
import reflect.stage0.bytecode.TypeHandle;
import reflect.stage0.bytecode.TypeSig;
import reflect.stage0.lib.Nullable;

/**
 * A run-time type (VM-03): a type of a module that VM0 has loaded at its first use (VM-13), with its type
 * arguments when it is an instantiation, which is a run-time type of its own (GEN-02), its base class (VM-13)
 * and its interfaces, the slots of its instance fields, those of the base class first (VM-02), its vtable and
 * interface table (VM-04), the storage of its static fields, the state of its initialization (VM-07), and the
 * methods and fields that VM0 has linked. An array type is one too, by its element type, with the base class
 * reflect.core.Array (VM-32).
 */
final class RuntimeType {
    private final RuntimeModule module;
    private final @Nullable TypeDef definition;
    private final List<Closed> arguments;
    private final @Nullable Closed element;
    private final String name;
    private final @Nullable RuntimeType base;
    private final List<RuntimeType> interfaces = new ArrayList<>();
    private final Map<MethodKey, RuntimeMethod> methods = new HashMap<>();
    private final Map<FieldDef, RuntimeField> fields = new IdentityHashMap<>();
    // The implementation of each interface method that a call on an object of the class has named.
    private final Map<RuntimeMethod, RuntimeMethod> itable = new IdentityHashMap<>();
    private final @Nullable Object[] zeros;
    private final @Nullable Object[] statics;
    private final @Nullable MethodDef initializer;
    // Whether the type is reflect.core.Throwable or a subclass of it, whose newobj records a stack trace (VM-21).
    private final boolean throwable;
    private RuntimeMethod[] vtable = new RuntimeMethod[0];
    private boolean started;
    // The cause of a failed initialization (VM-07), or null.
    private @Nullable Instance failure;

    /**
     * The run-time type of a type of the module with these type arguments, one per type parameter, which its fields
     * name as VAR (BC-03), so each instantiation keeps the values of its fields in the storage of its own arguments.
     */
    RuntimeType(Vm vm, RuntimeModule module, TypeDef definition, List<Closed> arguments, @Nullable RuntimeType base) {
        this.module = module;
        this.definition = definition;
        this.arguments = List.copyOf(arguments);
        element = null;
        name = name(definition, arguments);
        this.base = base;
        int inherited = base == null ? 0 : base.zeros.length;
        int own = 0;
        int shared = 0;
        for (FieldDef field : definition.fields()) {
            if ((field.flags() & Flags.FIELD_STATIC) == 0) {
                own++;
            } else {
                shared++;
            }
        }
        zeros = new Object[inherited + own];
        if (base != null) {
            System.arraycopy(base.zeros, 0, zeros, 0, inherited);
        }
        statics = new Object[shared];
        int slot = inherited;
        int index = 0;
        for (FieldDef field : definition.fields()) {
            int storage = vm.storage(module, field.type(), new Context(arguments, List.of()));
            if (storage == Values.STRUCT) {
                throw new Stop(name() + "::" + field.name() + ": VM0 does not run fields of structs yet, such as "
                        + Spelling.name(field.type()));
            }
            if ((field.flags() & Flags.FIELD_STATIC) == 0) {
                zeros[slot] = Values.zero(storage);
                fields.put(field, new RuntimeField(this, field, slot++, storage));
            } else {
                statics[index] = Values.zero(storage);
                fields.put(field, new RuntimeField(this, field, index++, storage));
            }
        }
        MethodDef found = null;
        for (MethodDef method : definition.methods()) {
            if ((method.flags() & (Flags.METHOD_CONSTRUCTOR | Flags.METHOD_STATIC))
                    == (Flags.METHOD_CONSTRUCTOR | Flags.METHOD_STATIC)) {
                found = method;
            }
        }
        initializer = found;
        throwable = base != null && base.throwable
                || module.name().equals("reflect.core") && name.equals("reflect.core.Throwable");
    }

    /**
     * The run-time type of the arrays of an element type (VM-03, VM-32), which extends reflect.core.Array: it
     * has the vtable of that class, and no fields, interfaces or initializer of its own.
     */
    RuntimeType(RuntimeType array, Closed element) {
        module = array.module;
        definition = null;
        arguments = List.of();
        this.element = element;
        name = element.name() + "[]";
        base = array;
        zeros = new Object[0];
        statics = new Object[0];
        initializer = null;
        throwable = false;
        vtable = array.vtable;
        started = true;
    }

    RuntimeModule module() {
        return module;
    }

    /** The TypeDef row of the type, or null for an array type. */
    @Nullable TypeDef definition() {
        return definition;
    }

    /**
     * The name of the type as GEN-12 spells it, such as demo.zoo.Dog, demo.Box<reflect.core.String?> or
     * reflect.core.Int32[].
     */
    String name() {
        return name;
    }

    /** The name of an instantiation as GEN-12 spells it: the definition, then its type arguments in angle brackets. */
    static String name(TypeDef definition, List<Closed> arguments) {
        return spell(definition.qualifiedName(), arguments);
    }

    /**
     * A name with its type arguments as GEN-12 spells them: the name, then the arguments in angle brackets, such as
     * pick&lt;reflect.core.Int32&gt; for a method instantiation (VM-21).
     */
    static String spell(String name, List<Closed> arguments) {
        if (arguments.isEmpty()) {
            return name;
        }
        var names = new ArrayList<String>();
        for (Closed argument : arguments) {
            names.add(argument.name());
        }
        return name + "<" + String.join(", ", names) + ">";
    }

    /**
     * The context that VAR n and MVAR n name in the signatures of the type, with the type arguments of the type and no
     * method arguments (GEN-09, VM-17). A method of the type keeps the context with its own method arguments.
     */
    Context context() {
        return new Context(arguments, List.of());
    }

    /** The type arguments of an instantiation, which VAR n names in the signatures of its definition (BC-03), or none. */
    List<Closed> arguments() {
        return arguments;
    }

    /** The base class, or null for reflect.core.Object, an interface and a value type (VM-13). */
    @Nullable RuntimeType base() {
        return base;
    }

    /** Whether the type is a struct, a ref struct, a record struct or an enum (TYP-01). */
    boolean isValueType() {
        return definition != null && valueType(definition);
    }

    /** Whether a definition is a struct, a ref struct, a record struct or an enum (TYP-01). */
    static boolean valueType(TypeDef definition) {
        int kind = definition.kind();
        return kind == Flags.KIND_STRUCT || kind == Flags.KIND_REF_STRUCT || kind == Flags.KIND_RECORD_STRUCT
                || kind == Flags.KIND_ENUM;
    }

    /** The signature code of the backing type of an enum (DAT-05), or 0 for any other type. */
    int backing() {
        return definition == null ? 0 : definition.backing();
    }

    /** Whether the type is an interface or an annotation type, which has no instances of its own. */
    boolean isInterface() {
        return definition != null && (definition.kind() == Flags.KIND_INTERFACE
                || definition.kind() == Flags.KIND_ANNOTATION);
    }

    /** Whether the type is reflect.core.Throwable or a subclass of it, whose newobj records a stack trace (VM-21). */
    boolean isThrowable() {
        return throwable;
    }

    /**
     * Whether the type is this one, a class of its base chain, or an interface that one of them implements,
     * directly or through the interfaces that an interface extends (TYP-02, VM-13). An array type is a subtype
     * only of itself and of its base classes, since arrays are invariant (NUL-07).
     */
    boolean isSubtypeOf(RuntimeType other) {
        for (RuntimeType type = this; type != null; type = type.base) {
            if (type == other) {
                return true;
            }
            for (RuntimeType implemented : type.interfaces) {
                if (implemented.isSubtypeOf(other)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The instantiation of a generic definition that this type is, or that a supertype of it is: this type, a class of its
     * base chain, or an interface of one of them, directly or through another interface (TYP-02). A type has at most one
     * instantiation of each interface (GEN-06), so the first one found is the only one, or null when there is none.
     */
    private @Nullable RuntimeType supertype(TypeDef generic) {
        if (generic.equals(definition)) {
            return this;
        }
        if (base != null && base.supertype(generic) instanceof RuntimeType found) {
            return found;
        }
        for (RuntimeType implemented : interfaces) {
            if (implemented.supertype(generic) instanceof RuntimeType found) {
                return found;
            }
        }
        return null;
    }

    /** A new object of the type, with every field at its zero value (BC-17). */
    Instance allocate() {
        return new Instance(this, zeros.clone());
    }

    /** A new array of the array type with this length, with every element at its zero value (VM-32). */
    ArrayInstance allocate(int length) {
        return new ArrayInstance(this, element.elements(length));
    }

    /** The values of the static fields, one storage per class (MEM-05), each at zero until its first store. */
    @Nullable Object[] statics() {
        return statics;
    }

    /**
     * Initializes the type at its first active use, once (VM-07): its base class first, then its static
     * initializer. Every later request, one from that initializer included, proceeds and sees the values
     * that the fields hold; with one thread, the states running and done behave alike. An initializer that
     * ends with an exception or an error fails the type, with it as the cause (VM-07): the first use gets an
     * ExceptionInInitializerError, or the error unchanged (VM-07), and every later use a new
     * ExceptionInInitializerError with the same cause. A type whose base class fails becomes failed with the
     * cause of its base, and its first use gets what the base threw (JLS §12.4.2).
     */
    void initialize(Vm vm) {
        @Nullable Instance cause = failure;
        if (cause != null) {
            throw new Thrown(vm.initializerError(cause));
        }
        if (started) {
            return;
        }
        started = true;
        if (base != null) {
            try {
                base.initialize(vm);
            } catch (Thrown thrown) {
                failure = base.failure;
                throw thrown;
            }
        }
        MethodDef code = initializer;
        if (code == null) {
            return;
        }
        Instance exception;
        try {
            Interpreter.invoke(vm, method(code), new Object[0]);
            return;
        } catch (Fault fault) {
            // A fault of the call itself, such as the StackOverflowError of the limit of frames (VM-20).
            exception = vm.raise(fault);
        } catch (Thrown thrown) {
            exception = thrown.exception();
        }
        failure = exception;
        throw new Thrown(vm.isError(exception) ? exception : vm.initializerError(exception));
    }

    /** The run-time method of a method without type parameters that the type lists. */
    RuntimeMethod method(MethodDef method) {
        return method(method, List.of());
    }

    /**
     * The run-time method of one instantiation of a method that the type lists: one per definition and closed type
     * arguments, each with its own links (VM-35). Nullability is part of the key (NUL-01, GEN-02).
     */
    RuntimeMethod method(MethodDef method, List<Closed> typeArguments) {
        return methods.computeIfAbsent(new MethodKey(method, typeArguments),
                key -> new RuntimeMethod(this, method, typeArguments));
    }

    /**
     * The method of this type that an Override row names as the method, or null when the type has none (BC-16).
     * A value type has no vtable slots (BC-12), so the rows of its own methods decide. A primitive type lists none.
     */
    @Nullable RuntimeMethod ownMethod(Vm vm, RuntimeMethod method) {
        if (definition == null) {
            return null;
        }
        for (MethodDef declared : definition.methods()) {
            RuntimeMethod candidate = method(declared);
            if (candidate.overrides(vm, method)) {
                return candidate;
            }
        }
        return null;
    }

    /** The key of a run-time method: its definition, and the closed type arguments of its instantiation. */
    private record MethodKey(MethodDef definition, List<Closed> typeArguments) {
    }

    /**
     * Links the type after its base class: the interfaces of its InterfaceImpl rows (VM-13), and the checks of its
     * sealed supertypes (DAT-06), then, for a class, its vtable (VM-04, BC-12): the slots of the base class,
     * then for each VIRTUAL or ABSTRACT instance method, in row order, the slot of each method of a base class
     * that an Override row of the method names, or else a new slot. A row may name an override, whose slot is
     * the one that it fills. Loading checks each row of the type's methods (BC-12), the return types once the
     * vtable stands, since they may load other types. Value types arrive in v0.0.7. The interfaces and the rows of an
     * instantiation name its type arguments as VAR (BC-03).
     */
    void link(Vm vm) {
        for (TypeHandle implemented : definition.interfaces()) {
            RuntimeType type = vm.type(module, implemented, context());
            // The reader checks an interface of the module, and this one of another module (VM-13).
            if (!type.isInterface()) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, name() + " implements " + type.name() + ", which is not an"
                        + " interface (VM-13)");
            }
            interfaces.add(type);
        }
        checkSealing();
        boolean isClass = !isInterface() && !isValueType();
        List<RuntimeMethod> slots = new ArrayList<>(base == null || !isClass ? List.of() : Arrays.asList(base.vtable));
        // Each row with the method whose return type it keeps or narrows: the one that the slot held, or the
        // interface method that it names.
        var rows = new ArrayList<RuntimeMethod[]>();
        for (MethodDef definition : definition.methods()) {
            RuntimeMethod method = method(definition);
            for (MethodHandle overridden : definition.overrides()) {
                stopGeneric(method);
                RuntimeMethod target = vm.method(module, overridden, context());
                stopGeneric(target);
                RuntimeMethod replaced = overridable(vm, method, target);
                int slot = replaced.slot();
                if (!isClass || slot < 0) {
                    rows.add(new RuntimeMethod[] {method, replaced});
                } else if (method.slot() < 0) {
                    rows.add(new RuntimeMethod[] {method, slots.get(slot)});
                    slots.set(slot, method);
                    method.setSlot(slot);
                } else if (method.slot() != slot) {
                    throw new Fault(Fault.TYPE_LOAD_ERROR, method.signature() + " fills a second slot, that of "
                            + replaced.signature() + " (BC-12)");
                }
            }
            if (isClass && method.hasSlot() && method.slot() < 0) {
                method.setSlot(slots.size());
                slots.add(method);
            }
        }
        vtable = slots.toArray(new RuntimeMethod[0]);
        for (RuntimeMethod[] row : rows) {
            RuntimeType replaced = row[1].type();
            TypeSig from = row[0].definition().signature().returnType();
            TypeSig to = row[1].definition().signature().returnType();
            boolean converts = parameterized(from) || parameterized(to)
                    ? converts(vm.closed(module, from, row[0].context()),
                            vm.closed(replaced.module(), to, row[1].context()))
                    : converts(vm, from, module, to, replaced.module());
            if (!converts) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, "the return type of " + row[0].signature() + " does not convert"
                        + " to that of " + row[1].signature() + " (BC-12)");
            }
        }
    }

    // VM0 stops at the load when an Override row names a generic method (BOOT-02). The check runs before the MVAR of
    // the signature is read, so the message names the method, not a type parameter.
    private static void stopGeneric(RuntimeMethod method) {
        if ((method.definition().signature().flags() & SigCode.METHOD_GENERIC) != 0) {
            throw new Stop("VM0 does not run generic virtual methods yet, such as " + method.name());
        }
    }

    // The method that an Override row of the method names (BC-12): a method of a supertype with a slot, a
    // VIRTUAL or ABSTRACT instance method, which is not FINAL and takes the parameter types of the override
    // (MEM-02). Another one is a TypeLoadError at the load.
    private RuntimeMethod overridable(Vm vm, RuntimeMethod method, RuntimeMethod replaced) {
        String problem = !isSubtypeOf(replaced.type()) ? ", but " + replaced.type().name() + " is no supertype of "
                + name() + " (BC-12)"
                : !replaced.hasSlot() ? ", which is not a virtual or abstract instance method (BC-12)"
                : (replaced.definition().flags() & Flags.METHOD_FINAL) != 0 ? ", which is final (MEM-02)"
                : !sameParameters(vm, method, replaced) ? ", whose parameter types differ (MEM-02)" : null;
        if (problem != null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, method.signature() + " overrides " + replaced.signature() + problem);
        }
        return replaced;
    }

    // Whether the methods take the same parameter types (MEM-02): the types with their modules, as the signatures spell
    // them, or the closed types when a signature names a type parameter, whose type argument stands there (BC-03).
    private static boolean sameParameters(Vm vm, RuntimeMethod method, RuntimeMethod other) {
        MethodSig mine = method.definition().signature();
        MethodSig theirs = other.definition().signature();
        if (!parameterized(mine.params()) && !parameterized(theirs.params())) {
            return method.parameters().equals(other.parameters());
        }
        int variadic = SigCode.METHOD_VARIADIC;
        if (mine.params().size() != theirs.params().size() || (mine.flags() & variadic) != (theirs.flags() & variadic)) {
            return false;
        }
        for (int i = 0; i < mine.params().size(); i++) {
            if (!vm.closed(method.type().module, mine.params().get(i), method.context()).equals(
                    vm.closed(other.type().module, theirs.params().get(i), other.context()))) {
                return false;
            }
        }
        return true;
    }

    // Whether a value of the type from, which a signature of the module source holds, converts without a bridge to
    // the type to of the module target (BC-12, MEM-02): it is that type, or a reference subtype of it (TYP-02), where
    // a type converts to the nullable form of its supertypes, and every reference type to reflect.core.Object. VM0
    // loads only the types whose subtyping it needs.
    private static boolean converts(Vm vm, TypeSig from, RuntimeModule source, TypeSig to, RuntimeModule target) {
        if (Spelling.type(from, source.name(), true).equals(Spelling.type(to, target.name(), true))) {
            return true;
        }
        if (to instanceof TypeSig.NullableRef nullable) {
            TypeSig inner = from instanceof TypeSig.NullableRef wrapped ? wrapped.type() : from;
            return converts(vm, inner, source, nullable.type(), target);
        }
        if (!reference(from) || !(to instanceof TypeSig.Named named) || named.valueType()) {
            return false;
        }
        if (Spelling.type(to, target.name(), true).equals("[reflect.core]reflect.core.Object")) {
            return true;
        }
        return from instanceof TypeSig.Named type && vm.type(source, type.type()).isSubtypeOf(vm.type(target, named.type()));
    }

    // Whether the type is a reference type that is not nullable: a class or an interface, an instantiation of one, an
    // array or an intersection (TYP-01).
    private static boolean reference(TypeSig type) {
        return type instanceof TypeSig.Named named && !named.valueType()
                || type instanceof TypeSig.GenericInst instance && !instance.type().valueType()
                || type instanceof TypeSig.ArrayOf || type instanceof TypeSig.Intersection;
    }

    // Whether a type names a type parameter, at any depth, so that only the type arguments of a run-time type close it.
    private static boolean parameterized(TypeSig type) {
        return switch (type) {
            case TypeSig.TypeVar variable -> true;
            case TypeSig.GenericInst instance -> parameterized(instance.arguments());
            case TypeSig.NullableRef nullable -> parameterized(nullable.type());
            case TypeSig.ArrayOf array -> parameterized(array.element());
            case TypeSig.PointerTo pointer -> parameterized(pointer.element());
            case TypeSig.ByRef reference -> parameterized(reference.type());
            case TypeSig.Wildcard wildcard -> wildcard.bound() != null && parameterized(wildcard.bound());
            case TypeSig.Intersection intersection -> parameterized(intersection.components());
            case TypeSig.Primitive primitive -> false;
            case TypeSig.Named named -> false;
        };
    }

    private static boolean parameterized(reflect.stage0.lib.List<TypeSig> types) {
        for (TypeSig type : types) {
            if (parameterized(type)) {
                return true;
            }
        }
        return false;
    }

    // Whether a value of the closed type from converts without a bridge to the closed type to (BC-12, MEM-02), by the
    // rules of the other converts, where a type argument stands for its type parameter.
    private static boolean converts(Closed from, Closed to) {
        if (from.equals(to)) {
            return true;
        }
        RuntimeType source = from.type();
        RuntimeType target = to.type();
        if (source == null || target == null || source.isValueType() || from.nullable() && !to.nullable()) {
            return false;
        }
        return Vm.isObject(target) || source.isSubtypeOf(target);
    }

    // A direct supertype that is SEALED, the base type or an interface, belongs to the module of the type, which is
    // FINAL, SEALED or UNSEALED, or a record or a value type, which nothing extends; and UNSEALED stands only on a
    // type with a sealed direct supertype (DAT-06). A violation is a TypeLoadError at the load (VM-13).
    private void checkSealing() {
        var direct = new ArrayList<RuntimeType>(interfaces);
        if (base != null) {
            direct.add(0, base);
        }
        boolean sealed = false;
        for (RuntimeType supertype : direct) {
            if ((supertype.definition.flags() & Flags.TYPE_SEALED) == 0) {
                continue;
            }
            sealed = true;
            if (supertype.module != module) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, name() + " has the sealed supertype " + supertype.name() + " of"
                        + " the module " + supertype.module.name() + ", which permits only its own types (DAT-06)");
            }
            int kind = definition.kind();
            int sealing = Flags.TYPE_FINAL | Flags.TYPE_SEALED | Flags.TYPE_UNSEALED;
            if ((definition.flags() & sealing) == 0 && kind != Flags.KIND_RECORD && !isValueType()) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, name() + " has the sealed supertype " + supertype.name()
                        + ", so it is final, sealed or unsealed (DAT-06)");
            }
        }
        if ((definition.flags() & Flags.TYPE_UNSEALED) != 0 && !sealed) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, name() + " is unsealed, but no direct supertype of it is sealed (DAT-06)");
        }
    }

    /** The method in the slot of a method of the type or of a base class, which the slot of this type holds. */
    RuntimeMethod implementation(RuntimeMethod method) {
        return vtable[method.slot()];
    }

    /**
     * The method that a call of an interface method runs on an object of this class (VM-04, BC-12): the
     * method in the slot of the nearest class, this one first, with an Override row for the interface
     * method or for an interface method that overrides it; else the one most specific default of the
     * interfaces of the class, or an abstract method when none is. Two defaults that conflict are a
     * TypeLoadError at the call (VM-16). The interface table keeps each result.
     */
    RuntimeMethod implementation(Vm vm, RuntimeMethod method) {
        RuntimeMethod found = itable.get(method);
        if (found == null) {
            found = classImplementation(vm, method);
            if (found == null) {
                found = defaultImplementation(vm, method);
            }
            itable.put(method, found);
        }
        return found;
    }

    private @Nullable RuntimeMethod classImplementation(Vm vm, RuntimeMethod method) {
        for (RuntimeType type = this; type != null; type = type.base) {
            if (type.definition == null) {
                continue;
            }
            for (MethodDef definition : type.definition.methods()) {
                RuntimeMethod candidate = type.method(definition);
                if (candidate.slot() < 0) {
                    continue;
                }
                for (MethodHandle overridden : definition.overrides()) {
                    if (vm.method(type.module, overridden, type.context()).overrides(vm, method)) {
                        return vtable[candidate.slot()];
                    }
                }
            }
        }
        return null;
    }

    // The most specific methods are those that no other method of the interfaces overrides; one of them
    // with a body is the default (MEM-03). The method itself is a candidate, so without a default one of
    // them is abstract.
    private RuntimeMethod defaultImplementation(Vm vm, RuntimeMethod method) {
        var candidates = new ArrayList<RuntimeMethod>();
        for (RuntimeType implemented : allInterfaces()) {
            for (MethodDef definition : implemented.definition.methods()) {
                RuntimeMethod candidate = implemented.method(definition);
                if (candidate.hasSlot() && candidate.overrides(vm, method)) {
                    candidates.add(candidate);
                }
            }
        }
        var defaults = new ArrayList<RuntimeMethod>();
        RuntimeMethod abstractMethod = method;
        for (RuntimeMethod candidate : candidates) {
            boolean overridden = false;
            for (RuntimeMethod other : candidates) {
                overridden |= other != candidate && other.overrides(vm, candidate);
            }
            if (!overridden && candidate.isAbstract()) {
                abstractMethod = candidate;
            } else if (!overridden) {
                defaults.add(candidate);
            }
        }
        if (defaults.size() > 1) {
            var names = new ArrayList<String>();
            for (RuntimeMethod found : defaults) {
                names.add(found.signature());
            }
            throw new Fault(Fault.TYPE_LOAD_ERROR, "the defaults " + String.join(" and ", names) + " of "
                    + method.signature() + " conflict in " + name());
        }
        return defaults.isEmpty() ? abstractMethod : defaults.get(0);
    }

    // The interfaces of the class and of its base classes, and those that they extend, each once.
    private List<RuntimeType> allInterfaces() {
        var all = new ArrayList<RuntimeType>();
        for (RuntimeType type = this; type != null; type = type.base) {
            type.addInterfaces(all);
        }
        return all;
    }

    private void addInterfaces(List<RuntimeType> all) {
        for (RuntimeType implemented : interfaces) {
            if (!all.contains(implemented)) {
                all.add(implemented);
                implemented.addInterfaces(all);
            }
        }
    }

    /** The run-time field of a field that the type lists, with its slot among the instance or the static fields. */
    RuntimeField field(FieldDef field) {
        return fields.get(field);
    }

    /**
     * A closed type, which names no type parameter, as the element type of an array type (VM-32) and a type argument of
     * an instantiation (GEN-02) are: a primitive, or a run-time type and whether the type is its nullable form (NUL-01),
     * with the signature code of the primitive whose storage kind its values take: the primitive itself, the backing
     * type of an enum (VM-33), Values.STRUCT for a struct, or 0 for references. Closed types are equal when they are
     * one primitive, or one run-time type with one nullability, so each array type and each instantiation has one
     * run-time type.
     */
    record Closed(int storage, @Nullable RuntimeType type, boolean nullable) {
        /** The type as GEN-12 spells it. */
        String name() {
            return type == null ? Spelling.struct(storage) : type.name() + (nullable ? "?" : "");
        }

        /** The Java class of the array that keeps the elements of the storage kind of the type (BC-04, VM-32). */
        Class<?> kind() {
            return switch (storage) {
                case SigCode.BOOLEAN, SigCode.I8, SigCode.U8 -> byte[].class;
                case SigCode.I16, SigCode.U16, SigCode.CHAR -> short[].class;
                case SigCode.I32, SigCode.U32 -> int[].class;
                case SigCode.I64, SigCode.U64 -> long[].class;
                case SigCode.F32 -> float[].class;
                case SigCode.F64 -> double[].class;
                default -> Object[].class;
            };
        }

        /** A Java array of the storage kind of the type, as the elements of its arrays (BC-04), each at zero. */
        Object elements(int length) {
            return java.lang.reflect.Array.newInstance(kind().getComponentType(), length);
        }
    }

    /**
     * A type argument that a type test names (GEN-04, VM-36): an exact closed type, or a wildcard with its closed
     * bound, which is null for `?`. An argument admits an actual type argument as TYP-02 gives it: an exact type must
     * be equal to it, nullability included; `? extends U` admits a subtype of U; `? super L` admits a supertype of L;
     * and `?` admits any type argument, a value type too.
     */
    record Argument(int kind, @Nullable Closed type) {
        /** The kind of an argument that names an exact type, which no wildcard kind takes (GEN-04). */
        static final int EXACT = -1;

        /** The argument as GEN-12 spells it, with its wildcard, such as ? extends reflect.core.String. */
        String name() {
            return switch (kind) {
                case SigCode.WILDCARD_ANY -> "?";
                case SigCode.WILDCARD_EXTENDS -> "? extends " + type.name();
                case SigCode.WILDCARD_SUPER -> "? super " + type.name();
                default -> type.name();
            };
        }

        /** Whether an actual type argument of an instantiation fits the argument (TYP-02, VM-36). */
        boolean admits(Closed actual) {
            return switch (kind) {
                case SigCode.WILDCARD_ANY -> true;
                case SigCode.WILDCARD_EXTENDS -> converts(actual, type);
                case SigCode.WILDCARD_SUPER -> converts(type, actual);
                default -> actual.equals(type);
            };
        }
    }

    /**
     * A generic type with a wildcard among its type arguments, which a type test names (GEN-04, VM-36). A type is an
     * instance of it when it has an instantiation of the definition whose type arguments admit each argument. GEN-05 gives
     * a supertype closed arguments only, so the arguments of the instantiation are closed types.
     */
    record Pattern(TypeDef definition, List<Argument> arguments) {
        /** The name as GEN-12 spells it, such as demo.Box<? extends reflect.core.String>. */
        String name() {
            var names = new ArrayList<String>();
            for (Argument argument : arguments) {
                names.add(argument.name());
            }
            return definition.qualifiedName() + "<" + String.join(", ", names) + ">";
        }

        /** Whether the definition is a value type, whose type tests VM0 does not run yet (VM-33). */
        boolean valueType() {
            return RuntimeType.valueType(definition);
        }

        /** Whether the type has an instantiation of the definition whose type arguments admit each argument. */
        boolean admits(RuntimeType type) {
            RuntimeType instantiation = type.supertype(definition);
            if (instantiation == null) {
                return false;
            }
            for (int i = 0; i < arguments.size(); i++) {
                if (!arguments.get(i).admits(instantiation.arguments().get(i))) {
                    return false;
                }
            }
            return true;
        }
    }
}
