package reflect.stage0.vm;

import java.util.List;

import reflect.stage0.bytecode.Flags;
import reflect.stage0.bytecode.Instruction;
import reflect.stage0.bytecode.Line;
import reflect.stage0.bytecode.MethodBody;
import reflect.stage0.bytecode.MethodDef;
import reflect.stage0.bytecode.MethodHandle;
import reflect.stage0.bytecode.Region;
import reflect.stage0.bytecode.SigCode;
import reflect.stage0.bytecode.TypeSig;
import reflect.stage0.lib.Nullable;

/**
 * A method that VM0 has linked: its arguments, this first unless it is static (BC-04), whether it
 * returns a value, its code with the code offset of each instruction, or its native, its exception
 * regions, and its vtable slot. Each instruction has a slot for what it resolves on its first
 * execution, such as the method that a call names (VM-16).
 */
final class RuntimeMethod {
    private final RuntimeType type;
    private final MethodDef definition;
    private final int arguments;
    // The closed type arguments of the method instantiation, empty for a method without type parameters (README §7.10).
    private final List<RuntimeType.Closed> typeArguments;
    private final Context context;
    private final boolean returnsValue;
    private final Natives.@Nullable Native nativeCode;
    private final int maxStack;
    private final Instruction @Nullable [] code;
    private final int[] offsets;
    private final Region[] regions;
    private final @Nullable RuntimeType[] catchTypes;
    private final @Nullable Object[] links;
    private @Nullable Object @Nullable [] zeros;
    private int slot = -1;

    RuntimeMethod(RuntimeType type, MethodDef definition, List<RuntimeType.Closed> typeArguments) {
        this.type = type;
        this.definition = definition;
        boolean isStatic = (definition.signature().flags() & SigCode.METHOD_STATIC) != 0;
        arguments = definition.signature().params().size() + (isStatic ? 0 : 1);
        this.typeArguments = List.copyOf(typeArguments);
        // The context of a frame that runs the method with its own type as R (VM-20). Other frames use their R.
        context = new Context(type.arguments(), this.typeArguments);
        returnsValue = !(definition.signature().returnType() instanceof TypeSig.Primitive primitive
                && primitive.code() == SigCode.VOID);
        // Each instantiation runs the native of its definition.
        nativeCode = (definition.flags() & Flags.METHOD_NATIVE) == 0 ? null : Natives.find(type.module().name(),
                Spelling.method(type.definition().qualifiedName(), definition.name(), definition.signature(),
                type.module().name(), false));
        MethodBody body = definition.body();
        maxStack = body == null ? 0 : body.maxStack();
        if (body == null) {
            code = null;
            offsets = new int[0];
            links = new Object[0];
            regions = new Region[0];
        } else {
            code = new Instruction[body.code().size()];
            for (int i = 0; i < code.length; i++) {
                code[i] = body.code().get(i);
            }
            offsets = new int[body.offsets().size()];
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = body.offsets().get(i);
            }
            links = new Object[code.length];
            regions = new Region[body.regions().size()];
            for (int i = 0; i < regions.length; i++) {
                regions[i] = body.regions().get(i);
            }
        }
        catchTypes = new RuntimeType[regions.length];
    }

    RuntimeType type() {
        return type;
    }

    MethodDef definition() {
        return definition;
    }

    boolean isStatic() {
        return (definition.flags() & Flags.METHOD_STATIC) != 0;
    }

    boolean isAbstract() {
        return (definition.flags() & Flags.METHOD_ABSTRACT) != 0;
    }

    /** Whether the method is a constructor or, when static, a static initializer (§3.1). */
    boolean isConstructor() {
        return (definition.flags() & Flags.METHOD_CONSTRUCTOR) != 0;
    }

    /** Whether the method starts or fills a vtable slot: a VIRTUAL or ABSTRACT instance method (Q97). */
    boolean hasSlot() {
        return !isStatic() && (definition.flags() & (Flags.METHOD_VIRTUAL | Flags.METHOD_ABSTRACT)) != 0;
    }

    /** The vtable slot that the method starts or fills, which its type sets when it links, or -1. */
    int slot() {
        return slot;
    }

    void setSlot(int slot) {
        this.slot = slot;
    }

    /**
     * Whether the method is the other one, or overrides it: an Override row of the method names the other
     * one, or a method that overrides it (Q97).
     */
    boolean overrides(Vm vm, RuntimeMethod other) {
        if (this == other) {
            return true;
        }
        for (MethodHandle overridden : definition.overrides()) {
            if (vm.method(type.module(), overridden, type.context()).overrides(vm, other)) {
                return true;
            }
        }
        return false;
    }

    int arguments() {
        return arguments;
    }

    boolean returnsValue() {
        return returnsValue;
    }

    /** The Java method of a native, which loading the type has checked (VM-08), or null. */
    Natives.@Nullable Native nativeCode() {
        return nativeCode;
    }

    int maxStack() {
        return maxStack;
    }

    /** The instructions, or null for a method without a body. */
    Instruction @Nullable [] code() {
        return code;
    }

    /** The code offset of the instruction with this index, which the reader keeps (Q117). */
    int offset(int pc) {
        return offsets[pc];
    }

    /**
     * Where the instruction at the code offset comes from, as a stack trace shows it (VM-21, Q117): the file and the
     * line of the DEBUG entry that holds the offset, such as m/App.rfl:12, or else the offset, such as offset 7; or
     * native for a native, which has no offset. An entry holds from its offset to that of the next (§6.1), and the
     * reader gives the entries by increasing offset.
     */
    String place(int offset) {
        if (offset < 0) {
            return "native";
        }
        String place = "offset " + offset;
        MethodBody body = definition.body();
        for (Line line : body.lines()) {
            if (offsets[line.at().index()] > offset) {
                break;
            }
            place = line.file().path() + ":" + line.number();
        }
        return place;
    }

    /**
     * The exception regions, in the order of BC-18, which the reader checks: innermost first, so the regions whose try
     * holds an instruction come in the order in which an exception there reaches them (Q115).
     */
    Region[] regions() {
        return regions;
    }

    /**
     * The type that the catch region with this index catches, which links when an exception first reaches it (VM-16).
     * The context is that of the frame, whose R is the same for every frame of the method (see Frame).
     */
    RuntimeType catchType(Vm vm, int index, Context context) {
        RuntimeType caught = catchTypes[index];
        if (caught == null) {
            caught = vm.type(type.module(), regions[index].type(), context);
            catchTypes[index] = caught;
        }
        return caught;
    }

    /**
     * The values of the locals at the start of the body, which each call copies: the zero value of each type
     * (BC-17, Q91), that of its backing type for an enum (Q107). VM0 finds them when the method first runs,
     * since the backing type of an enum may come from another module, and locals of structs stop it then. The
     * context is that of the frame that runs first (see Frame).
     */
    @Nullable Object[] zeros(Vm vm, Context context) {
        @Nullable Object[] values = zeros;
        if (values == null) {
            MethodBody body = definition.body();
            values = new Object[body == null ? 0 : body.locals().size()];
            for (int i = 0; i < values.length; i++) {
                TypeSig local = body.locals().get(i);
                int storage = vm.storage(type.module(), local, context);
                if (storage == Values.STRUCT) {
                    throw new Stop(name() + ": VM0 does not run locals of structs yet, such as "
                            + Spelling.name(local));
                }
                values[i] = Values.zero(storage);
            }
            zeros = values;
        }
        return values;
    }

    /**
     * The type arguments that VAR n names in the code of the method, and the method arguments that MVAR n
     * names (GEN-09, VM-17): the type arguments of the instantiation that the method belongs to, whose links
     * are its dictionary, for an instance method, the code of a constructor included. A static method has the
     * same context, since its type is its R (README §7.10). Its code reads the context of its frame (Frame).
     */
    Context context() {
        return context;
    }

    /** The closed type arguments of the method instantiation, which its frames keep in their context (Frame). */
    List<RuntimeType.Closed> typeArguments() {
        return typeArguments;
    }

    /** What each instruction has resolved, or null before its first execution. */
    @Nullable Object[] links() {
        return links;
    }

    /**
     * The name that messages give: the type, then the method after "::", with the method arguments in angle brackets,
     * such as m.Util::pick&lt;reflect.core.Int32&gt; (README §7.10).
     */
    String name() {
        return type.name() + "::" + RuntimeType.spell(definition.name(), typeArguments);
    }

    /** The method in the full form of a MethodRef, as messages about a call give it (Q69). */
    String signature() {
        return Spelling.method(type.name(), definition.name(), definition.signature(), type.module().name(), false);
    }

    /** The parameter types, each named type with its module, which an override keeps (MEM-02). */
    String parameters() {
        return Spelling.parameters(definition.signature(), type.module().name(), true);
    }
}
