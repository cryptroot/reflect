package reflect.stage0.vm;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import reflect.stage0.bytecode.FieldDef;
import reflect.stage0.bytecode.FieldHandle;
import reflect.stage0.bytecode.FieldSig;
import reflect.stage0.bytecode.Flags;
import reflect.stage0.bytecode.MemberRef;
import reflect.stage0.bytecode.MethodDef;
import reflect.stage0.bytecode.MethodHandle;
import reflect.stage0.bytecode.MethodSig;
import reflect.stage0.bytecode.MethodSpec;
import reflect.stage0.bytecode.ModuleRef;
import reflect.stage0.bytecode.Opcode;
import reflect.stage0.bytecode.SigCode;
import reflect.stage0.bytecode.TypeDef;
import reflect.stage0.bytecode.TypeHandle;
import reflect.stage0.bytecode.TypeRef;
import reflect.stage0.bytecode.TypeSig;
import reflect.stage0.bytecode.TypeSpec;
import reflect.stage0.lib.Nullable;

/**
 * VM0 (BOOT-04, README §7.6): one run of a module. It reads the module graph (VM-12), finds the
 * main class and its main method, and runs it. Types load at their first use (VM-13), and an
 * instruction resolves what it names at its first execution (VM-16). VM0 writes the console and its
 * messages as UTF-8 bytes.
 */
public final class Vm {
    /**
     * How a run ends: its exit code, the type of an uncaught exception or null, and the count of each opcode
     * that it started, keyed by number (README §7.6).
     */
    public record Result(int exitCode, @Nullable String uncaught, Map<Integer, Long> counts) {
    }

    // The stack of the thread that runs main (Q93). In the build image a call of VM0 takes about 180 to 310
    // bytes of it, so 256 MiB holds at least 860,000 calls, and the JVM's default of 1 MiB about 2,000
    // (sketchpad D.6).
    private static final long STACK_SIZE = 256L << 20;
    // The most frames that the stack of VM0 holds, natives included, as the limit on the VM stack of VM-20 (Q118): a
    // call that would make more throws StackOverflowError at the call, so an overflow occurs at the same depth on every
    // run. At the 310 bytes of a call that D.6 measured, 200,000 frames take about 60 MiB of the stack of main, which
    // leaves room for frames four times as large, and for the exception, which VM0 makes past the limit.
    private static final int FRAMES = 200_000;
    // The most frames that a stack trace records, as HotSpot's default MaxJavaStackTraceDepth (Q117).
    private static final int TRACE = 1024;

    private static final String CORE = "reflect.core";
    private static final String TO_STRING = "reflect.core.String reflect.core.Object::toString()";

    private final PrintStream out;
    private final PrintStream err;
    private final Map<Instantiation, RuntimeType> types = new HashMap<>();
    private final Map<RuntimeType.Closed, RuntimeType> arrays = new HashMap<>();
    private final Map<RuntimeType.Closed, Instance> classes = new HashMap<>();
    private final Map<String, String> literals = new HashMap<>();
    // One slot for each one-byte opcode, then one for each two-byte opcode.
    private final long[] counts = new long[0x200];
    private @Nullable Modules modules;
    private @Nullable RuntimeMethod toString;
    // How many exceptions VM0 is making (Q112), and whether a JVM OutOfMemoryError has passed every frame (Q118).
    private int making;
    private boolean exhausted;
    // The frames on the stack of VM0, natives included (Q118), and the top one, from which a trace starts (Q117).
    private int frames;
    private @Nullable Frame top;

    Vm(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    /**
     * Runs the main module with the modules of the source: the main class is mainClass, a qualified name
     * of GEN-12, or else that of the module (.main). main runs on a new thread with a stack of 256 MiB
     * (Q93). The run exits with the result of int main, the argument of Runtime.exit, or 0; an uncaught
     * exception and a fault exit with 1, and a Stop with 2 (Q89).
     */
    public static Result run(ModuleData main, ModuleSource source, @Nullable String mainClass, List<String> args,
            PrintStream out, PrintStream err) {
        var vm = new Vm(out, err);
        try {
            return CompletableFuture.supplyAsync(() -> vm.start(main, source, mainClass, args),
                    task -> Thread.ofPlatform().name("vm0 main").stackSize(STACK_SIZE).start(task)).join();
        } catch (CompletionException e) {
            // start gives each run a result, so only an error such as OutOfMemoryError ends the thread without
            // one. It reaches the caller as it did when main ran on the caller's thread.
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }

    private Result start(ModuleData main, ModuleSource source, @Nullable String mainClass, List<String> args) {
        try {
            Instance uncaught;
            try {
                Modules graph = resolve(main, source);
                RuntimeMethod entry = entry(graph.main(), mainClass);
                // main receives its arguments as a reflect.core.String[] (Q111).
                ArrayInstance strings = array(new RuntimeType.Closed(0, core("String", "main"), false))
                        .allocate(args.size());
                for (int i = 0; i < args.size(); i++) {
                    ((Object[]) strings.elements())[i] = args.get(i);
                }
                // The call of main is a static call, an active use of the main class (VM-07).
                entry.type().initialize(this);
                Object value = Interpreter.invoke(this, entry, new Object[] {strings});
                return result(value == null ? 0 : (Integer) value, null);
            } catch (Thrown e) {
                uncaught = e.exception();
            } catch (Fault e) {
                // A fault outside every frame, such as a main class that does not load, is raised there (Q112).
                uncaught = raise(e);
            }
            // An exception that leaves main ends the run with exit code 1 (Q89). VM0 reads its fields, so no Reflect
            // code runs after it leaves main (Q117).
            report(stackTrace(uncaught));
            return result(1, uncaught.type().name());
        } catch (Exit e) {
            return result(e.code(), null);
        } catch (Stop e) {
            report("vm0: " + e.getMessage());
            return result(2, null);
        } catch (StackOverflowError e) {
            // The JVM's StackOverflowError, which the limit of frames keeps out of reach of calls, stays the fault of Q94
            // (Q118), as in VM0's own code, which recurses over a cycle of base types (sketchpad A.2 item 27). The JVM
            // has unwound the stack to here, so the report has room.
            report(Fault.STACK_OVERFLOW_ERROR + ": the calls fill the " + (STACK_SIZE >> 20) + " MiB stack of VM0");
            return result(1, Fault.STACK_OVERFLOW_ERROR);
        } catch (RuntimeException e) {
            report("vm0: VM0 failed: " + e);
            return result(2, null);
        } finally {
            out.flush();
            err.flush();
        }
    }

    /** Reads the modules of the run (VM-12), whose reflect.core gives the base of a class with base 0 (Q96). */
    Modules resolve(ModuleData main, ModuleSource source) {
        Modules graph = Modules.load(main, source);
        modules = graph;
        return graph;
    }

    private Result result(int exitCode, @Nullable String uncaught) {
        var executed = new TreeMap<Integer, Long>();
        for (int slot = 0; slot < counts.length; slot++) {
            if (counts[slot] != 0) {
                executed.put(slot < 0x100 ? slot : (Opcode.PREFIX << 8) | (slot & 0xFF), counts[slot]);
            }
        }
        return new Result(exitCode, uncaught, executed);
    }

    // The main method (ex §2.4): the one public static main(reflect.core.String[]) of the main class that
    // returns void or int.
    private RuntimeMethod entry(RuntimeModule module, @Nullable String mainClass) {
        TypeDef type = mainClass == null ? module.definition().main() : module.type(mainClass);
        if (type == null) {
            throw new Stop(mainClass == null ? "the module " + module.name() + " names no main class; name one with"
                    + " .main or --main" : "the module " + module.name() + " defines no type " + mainClass);
        }
        if (!type.typeParams().isEmpty()) {
            throw new Stop("the main class " + type.qualifiedName() + " has type parameters, but VM-12 runs main without"
                    + " type arguments (Q132)");
        }
        String wanted = type.qualifiedName() + "::main([reflect.core]reflect.core.String[])";
        MethodDef found = null;
        for (MethodDef method : type.methods()) {
            String spelling = Spelling.method(type.qualifiedName(), method.name(), method.signature(), module.name(),
                    true);
            if ((method.flags() & Flags.PUBLIC) != 0 && (spelling.equals("static void " + wanted)
                    || spelling.equals("static int " + wanted))) {
                if (found != null) {
                    throw new Stop(type.qualifiedName() + " has two main methods, which return void and int");
                }
                found = method;
            }
        }
        if (found == null) {
            throw new Stop(type.qualifiedName() + " has no public static main(reflect.core.String[]) that returns void"
                    + " or int");
        }
        return type(module, type).method(found);
    }

    /** The run-time type of a type of the module that has no type parameters. */
    RuntimeType type(RuntimeModule module, TypeDef definition) {
        return type(module, definition, List.of());
    }

    /**
     * The run-time type of a type of the module with these type arguments, one per type parameter, which loads at its
     * first use, after its base class, and then builds its vtable (VM-13). Each instantiation is a run-time type of its
     * own, with its own statics and initialization (GEN-02, VM-03, VM-07). A type whose load fails is not kept, so each
     * later use loads it again and fails again, as each later resolution fails on the JVM (JVMS §5.4.3); nor is a
     * subtype that its checks load.
     */
    RuntimeType type(RuntimeModule module, TypeDef definition, List<RuntimeType.Closed> arguments) {
        var key = new Instantiation(definition, arguments);
        RuntimeType type = types.get(key);
        if (type == null) {
            String problem = arity(definition, arguments.size(), RuntimeType.name(definition, arguments));
            if (problem != null) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, problem);
            }
            load(module, definition);
            type = new RuntimeType(this, module, definition, arguments, base(module, definition, arguments));
            types.put(key, type);
            try {
                type.link(this);
            } catch (Fault e) {
                RuntimeType failed = type;
                types.values().removeIf(loaded -> loaded.isSubtypeOf(failed));
                throw e;
            }
        }
        return type;
    }

    // Why the type arguments do not fit the type parameters of the definition, or null (BC-03): the reader checks those
    // of a type of the module, and VM0 those of another module, whose row of a generic type names no instantiation
    // (Q120). The given count is that of the arguments, and spelled is their name, as GEN-12 spells it.
    private static @Nullable String arity(TypeDef definition, int given, String spelled) {
        int count = definition.typeParams().size();
        if (given == count) {
            return null;
        }
        String name = definition.qualifiedName();
        if (given == 0) {
            return name + " has type parameters, so only an instantiation names it (Q120)";
        }
        return count == 0 ? spelled + " instantiates " + name + ", which has no type parameters (BC-03)"
                : spelled + " gives " + name + " " + given + " type arguments, but it has " + count
                + " type parameters (BC-03)";
    }

    // The base class (Q96): the type that the base names, or reflect.core.Object for a class or a class
    // record with base 0. reflect.core.Object, an interface, an annotation type and a value type have none.
    // The base is a class that is not final and not a record; the reader checks a base of the module, and
    // the load one of another module. The base of an instantiation names its type arguments as VAR (BC-03).
    private @Nullable RuntimeType base(RuntimeModule module, TypeDef definition, List<RuntimeType.Closed> arguments) {
        TypeHandle handle = definition.base();
        boolean isClass = definition.kind() == Flags.KIND_CLASS || definition.kind() == Flags.KIND_RECORD;
        boolean isObject = module.name().equals(CORE) && definition.qualifiedName().equals(CORE + ".Object");
        RuntimeType base = handle != null ? type(module, handle, new Context(arguments, List.of()))
                : isClass && !isObject ? core("Object", definition.qualifiedName()) : null;
        if (base != null) {
            int kind = base.definition().kind();
            String what = kind == Flags.KIND_RECORD ? "a record" : kind != Flags.KIND_CLASS ? "not a class"
                    : (base.definition().flags() & Flags.TYPE_FINAL) != 0 ? "final" : null;
            if (what != null) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, definition.qualifiedName() + " extends " + base.name()
                        + ", which is " + what + " (Q96)");
            }
        }
        return base;
    }

    // A type of the module reflect.core, which a base of 0 names without a TypeRef (Q96).
    private RuntimeType core(String name, String user) {
        @Nullable Modules graph = modules;
        @Nullable RuntimeModule core = graph == null ? null : graph.named(CORE);
        @Nullable TypeDef definition = core == null ? null : core.type(CORE + "." + name);
        if (core == null || definition == null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, user + " needs " + CORE + "." + name + ", which the module graph"
                    + " does not hold");
        }
        return type(core, definition);
    }

    // A class of reflect.core that VM0 needs to throw exceptions (Q112), as it needs reflect.core.Object: without it, VM0
    // cannot run the module.
    private RuntimeType needed(String name, String user) {
        @Nullable Modules graph = modules;
        @Nullable RuntimeModule core = graph == null ? null : graph.named(CORE);
        if (core == null || core.type(CORE + "." + name) == null) {
            throw new Stop(user + " needs " + CORE + "." + name + ", which the module graph does not hold");
        }
        return core(name, user);
    }

    /** Whether an object is a reflect.core.Throwable, which throw takes (BC-04, Q116). */
    boolean isThrowable(Instance object) {
        return object.type().isSubtypeOf(needed("Throwable", "throw"));
    }

    /** Whether an exception is a reflect.core.Error, which reaches the first use of a failed class unchanged (Q102). */
    boolean isError(Instance exception) {
        return exception.type().isSubtypeOf(needed("Error", "a static initializer"));
    }

    /**
     * The text of an exception, as Throwable.toString gives it: the qualified name of its run-time type, then ": " and
     * its message when that is not null (Q112). VM0 reads the field, so no Reflect code runs (Q117).
     */
    String describe(Instance exception) {
        @Nullable Object message = exception.fields()[throwableField("reflect.core.String?", "message").slot()];
        return exception.type().name() + (message == null ? "" : ": " + message);
    }

    /**
     * The report of an uncaught exception, as Java prints it (MOD-09, Q117): its text, then a line for each frame of its
     * trace, then each cause after "Caused by: " in the same form. A cause that the report holds already ends it, as
     * Java marks a circular reference. VM0 reads the fields, so no Reflect code runs.
     */
    String stackTrace(Instance exception) {
        var text = new StringBuilder(describe(exception));
        var reported = new ArrayList<Instance>();
        Instance current = exception;
        while (true) {
            reported.add(current);
            for (Frame.Site site : current.trace()) {
                text.append("\n\tat ").append(site.method().name()).append('(').append(site.method().place(site.offset()))
                        .append(')');
            }
            if (!(current.fields()[throwableField("reflect.core.Throwable?", "cause").slot()] instanceof Instance cause)) {
                return text.toString();
            }
            if (reported.contains(cause)) {
                return text.append("\nCaused by: [CIRCULAR REFERENCE: ").append(describe(cause)).append(']').toString();
            }
            text.append("\nCaused by: ").append(describe(cause));
            current = cause;
        }
    }

    /**
     * The exception that VM0 raises for a fault (Q112): a new object of the class that the fault names, of
     * reflect.core or reflect.io, made with the constructor new(String?) and the message of the fault. VM0 needs these
     * classes and constructors as it needs reflect.core.Object, so without one, or when making the exception fails,
     * VM0 cannot run the module.
     */
    Instance raise(Fault fault) {
        if (making > 0) {
            // A fault in the constructor of an exception that VM0 makes passes to that making, which stops VM0.
            throw fault;
        }
        return make(fault.type(), fault.getMessage(), null);
    }

    /**
     * The ExceptionInInitializerError of a use of a class whose initialization has failed with this cause (VM-07, Q119):
     * VM0 makes it as it makes its other exceptions, but with the constructor new(String?, Throwable?), the text of the
     * cause as its message, as Java's Throwable(Throwable) gives it, and the cause (Q112).
     */
    Instance initializerError(Instance cause) {
        return make(Fault.EXCEPTION_IN_INITIALIZER_ERROR, describe(cause), cause);
    }

    // A new object of the class of this name, made with new(String?) and the message, or with a cause, with
    // new(String?, Throwable?), the message and the cause.
    private Instance make(String type, String message, @Nullable Instance cause) {
        String cannot = type + ": " + message + ", and VM0 cannot make the exception: ";
        @Nullable Modules graph = modules;
        @Nullable RuntimeModule module = graph == null ? null : graph.named(type.substring(0, type.lastIndexOf('.')));
        @Nullable TypeDef definition = module == null ? null : module.type(type);
        if (module == null || definition == null) {
            throw new Stop(cannot + "the module graph does not hold " + type);
        }
        String parameters = cause == null ? "reflect.core.String?" : "reflect.core.String?, reflect.core.Throwable?";
        making++;
        try {
            RuntimeType exception = type(module, definition);
            String wanted = "void " + type + "::new(" + parameters + ")";
            for (MethodDef method : definition.methods()) {
                RuntimeMethod constructor = exception.method(method);
                if (constructor.isConstructor() && !constructor.isStatic() && constructor.signature().equals(wanted)) {
                    exception.initialize(this);
                    Instance object = exception.allocate();
                    // VM0 records the frames at the instruction that raises the exception (Q117).
                    object.setTrace(trace());
                    Interpreter.invoke(this, constructor, cause == null ? new Object[] {object, message}
                            : new Object[] {object, message, cause});
                    return object;
                }
            }
            throw new Stop(cannot + type + " has no constructor new(" + parameters + ")");
        } catch (Fault e) {
            throw new Stop(cannot + e.type() + ": " + e.getMessage());
        } catch (Thrown e) {
            throw new Stop(cannot + describe(e.exception()));
        } finally {
            making--;
        }
    }

    /**
     * The exception that VM0 raises for an OutOfMemoryError of the JVM in an instruction (Q118): the Reflect
     * OutOfMemoryError, made as VM0 makes its other exceptions. One that occurs while VM0 makes an exception, or that it
     * cannot make, reaches the caller of run, past every frame.
     */
    Instance outOfMemory(OutOfMemoryError error, String mnemonic) {
        if (making > 0 || exhausted) {
            exhausted = true;
            throw error;
        }
        try {
            return raise(new Fault(Fault.OUT_OF_MEMORY_ERROR, mnemonic + ": the memory of VM0 is exhausted"));
        } catch (OutOfMemoryError again) {
            exhausted = true;
            throw again;
        }
    }

    // An instance field of reflect.core.Throwable that VM0 reads (Q112, Q117), which it needs as it needs the class.
    private RuntimeField throwableField(String type, String name) {
        RuntimeType throwable = needed("Throwable", "an exception");
        String wanted = type + " " + throwable.name() + "::" + name;
        for (FieldDef definition : throwable.definition().fields()) {
            RuntimeField field = throwable.field(definition);
            if (!field.isStatic() && field.name().equals(wanted)) {
                return field;
            }
        }
        throw new Stop("the module " + CORE + " defines no field " + wanted + ", which VM0 reads");
    }

    /**
     * The run-time type of a value on the stack: the type of an Instance, an array or a box, reflect.core.String for a
     * string, or null for any other value.
     */
    @Nullable RuntimeType typeOf(@Nullable Object value) {
        if (value instanceof String) {
            return core("String", "a string");
        }
        if (value instanceof ArrayInstance array) {
            return array.type();
        }
        if (value instanceof Box box) {
            return box.type();
        }
        return value instanceof Instance object ? object.type() : null;
    }

    /**
     * The run-time type of the boxes of a primitive: its struct of reflect.core (NUM-01, TYP-03), which VM0 needs as it
     * needs reflect.core.Object (Q107).
     */
    RuntimeType struct(int code, String user) {
        return core(Spelling.struct(code).substring(CORE.length() + 1), user);
    }

    /** The primitive whose struct of reflect.core the type is (NUM-01), or 0. */
    static int primitive(RuntimeType type) {
        if (type.module().name().equals(CORE) && type.isValueType()) {
            for (int code = SigCode.BOOLEAN; code <= SigCode.F64; code++) {
                if (type.name().equals(Spelling.struct(code))) {
                    return code;
                }
            }
        }
        return 0;
    }

    /** Whether the type is reflect.core.Object, of which a box is an instance, though no value type is a subtype (Q108). */
    static boolean isObject(RuntimeType type) {
        return type.module().name().equals(CORE) && type.name().equals(CORE + ".Object");
    }

    /**
     * The run-time type of the arrays of an element type (VM-03, Q106): one per element type, its nullability
     * included, which extends reflect.core.Array.
     */
    RuntimeType array(RuntimeType.Closed element) {
        RuntimeType type = arrays.get(element);
        if (type == null) {
            type = new RuntimeType(core("Array", element.name() + "[]"), element);
            arrays.put(element, type);
        }
        return type;
    }

    /**
     * The class object of a closed type (BC-15, Q123): an object of reflect.core.Class<T> whose type argument is the
     * type, made at its first use, so each type has one. T? has one of its own, a primitive shares the one of its struct
     * (NUM-01), and VM0 needs reflect.core.Class as it needs reflect.core.Object.
     */
    Instance classObject(RuntimeType.Closed type, String user) {
        RuntimeType named = type.type();
        int code = named == null ? 0 : primitive(named);
        RuntimeType.Closed key = code == 0 ? type : new RuntimeType.Closed(code, null, false);
        Instance object = classes.get(key);
        if (object == null) {
            @Nullable Modules graph = modules;
            @Nullable RuntimeModule core = graph == null ? null : graph.named(CORE);
            @Nullable TypeDef definition = core == null ? null : core.type(CORE + ".Class");
            if (core == null || definition == null) {
                throw new Stop(user + " needs " + CORE + ".Class, which the module graph does not hold");
            }
            object = type(core, definition, List.of(key)).allocate();
            classes.put(key, object);
        }
        return object;
    }

    /** The class object of a run-time type, such as that of an object, or the value type of a box (Q123). */
    Instance classObject(RuntimeType type, String user) {
        return classObject(closed(type), user);
    }

    /**
     * The element type that the token of a newarr of the module names (Q106): a primitive, a class, an interface, an
     * enum, an instantiation or an array type, or the nullable form of a class, an interface, an instantiation or an
     * array type (NUL-01).
     */
    RuntimeType.Closed element(RuntimeModule from, TypeHandle handle, @Nullable Context context) {
        return element(closed(from, handle, context));
    }

    /**
     * The closed type that a type token of the module names in code, a TypeDef, TypeRef or TypeSpec row (BC-04), in the
     * context that closed takes.
     */
    RuntimeType.Closed closed(RuntimeModule from, TypeHandle handle, @Nullable Context context) {
        return handle instanceof TypeSpec spec ? closed(from, spec.type(), context) : closed(type(from, handle));
    }

    /** The element type of arrays of a type that a signature of the module holds (Q106), in the context. */
    RuntimeType.Closed element(RuntimeModule from, TypeSig type, @Nullable Context context) {
        return element(closed(from, type, context));
    }

    // The element type of arrays of a closed type; the arrays of an enum take the storage kind of its backing type
    // (Q106, Q107), and arrays of structs wait for v0.4.
    private static RuntimeType.Closed element(RuntimeType.Closed type) {
        if (type.storage() == Values.STRUCT) {
            throw new Stop("VM0 does not run arrays of structs yet, such as " + type.name());
        }
        return type;
    }

    /**
     * The closed type that a signature of the module holds, where VAR n names the type argument n of the context (BC-03):
     * the type arguments of the receiver class R of the frame that reads it (Frame.context). A type token with no type
     * parameter, such as a TypeDef, takes no context (type(from, handle)). Pointers, references, wildcards and
     * intersections wait for their stages.
     */
    RuntimeType.Closed closed(RuntimeModule from, TypeSig type, @Nullable Context context) {
        return switch (type) {
            case TypeSig.Primitive primitive -> new RuntimeType.Closed(primitive.code(), null, false);
            case TypeSig.Named named -> closed(type(from, named.type(), context));
            case TypeSig.GenericInst instance -> closed(instance(from, instance, context));
            case TypeSig.TypeVar variable -> argument(variable, context);
            case TypeSig.NullableRef nullable -> nullable(closed(from, nullable.type(), context));
            case TypeSig.ArrayOf array -> new RuntimeType.Closed(0, array(element(closed(from, array.element(), context))),
                    false);
            default -> throw new Stop("VM0 does not run " + Spelling.name(type) + " yet");
        };
    }

    // The closed type of a run-time type, with the storage kind of its values: that of the backing type of an enum
    // (Q107), Values.STRUCT for a struct, and 0 for a reference.
    private static RuntimeType.Closed closed(RuntimeType type) {
        int storage = !type.isValueType() ? 0 : type.backing() != 0 ? type.backing() : Values.STRUCT;
        return new RuntimeType.Closed(storage, type, false);
    }

    // The type argument that VAR n or MVAR n names in the context (BC-03, README §7.10): VAR n names the type argument n
    // of R, and MVAR n the method argument n. MVAR needs a method argument in the context, which an open generic virtual
    // method lacks. The null context stays a guard for a type token with no type parameter (type(from, handle)).
    private static RuntimeType.Closed argument(TypeSig.TypeVar variable, @Nullable Context context) {
        if (context == null) {
            throw new Stop("VM0 does not run " + Spelling.name(variable) + " without a type context yet");
        }
        if (variable.method()) {
            if (variable.index() >= context.methods().size()) {
                throw new Stop("VM0 does not run type parameters of a method without type arguments yet, such as "
                        + Spelling.name(variable));
            }
            return context.methods().get(variable.index());
        }
        return context.types().get(variable.index());
    }

    // The nullable form of a closed type (NUL-01), which a nullable type is already. The nullable form of a value type,
    // which a type argument gives to T?, waits for the nullable wrapper.
    private static RuntimeType.Closed nullable(RuntimeType.Closed type) {
        RuntimeType named = type.type();
        if (named == null || named.isValueType()) {
            throw new Stop("VM0 does not run the nullable form of a value type yet, such as " + type.name() + "?");
        }
        return new RuntimeType.Closed(0, named, true);
    }

    /**
     * How a field or a local of a type that a signature of the module holds keeps its values (BC-04, Q107): the
     * signature code of a primitive, or of the backing type of an enum (DAT-05), 0 for a reference, or Values.STRUCT
     * for a struct, which VM0 does not run before v0.4. VM0 reads the TypeDef row of an enum without loading it,
     * since an enum lists fields of its own type. VAR n keeps the values of the type argument n of the context, as
     * closed gives it.
     */
    int storage(RuntimeModule from, TypeSig type, @Nullable Context context) {
        if (type instanceof TypeSig.TypeVar variable) {
            return argument(variable, context).storage();
        }
        if (type instanceof TypeSig.NullableRef nullable && nullable.type() instanceof TypeSig.TypeVar variable) {
            return nullable(argument(variable, context)).storage();
        }
        if (type instanceof TypeSig.Primitive primitive) {
            return primitive.code();
        }
        if (type instanceof TypeSig.GenericInst instance && instance.type().valueType()) {
            return Values.STRUCT;
        }
        if (!(type instanceof TypeSig.Named named) || !named.valueType()) {
            return 0;
        }
        TypeDef definition = named.type() instanceof TypeRef ref ? definition(definer(from, ref), ref)
                : (TypeDef) named.type();
        return definition.kind() == Flags.KIND_ENUM ? definition.backing() : Values.STRUCT;
    }

    /** The text of an object: what the toString() in the slot of its run-time type gives (Q103). */
    @Nullable Object text(Object value) {
        RuntimeMethod method = toString;
        if (method == null) {
            RuntimeType object = core("Object", "String.valueOf");
            for (MethodDef definition : object.definition().methods()) {
                if (object.method(definition).signature().equals(TO_STRING)) {
                    method = object.method(definition);
                }
            }
            if (method == null) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + CORE + " defines no method " + TO_STRING);
            }
            toString = method;
        }
        return Interpreter.invoke(this, Interpreter.dispatch(this, method, value), new Object[] {value});
    }

    /**
     * The run-time field that a field token of the module names: a Field row, or a MemberRef (Q69), whose parent names
     * VAR n as the type argument n of the context: a field of the instantiation, by the type that its definition holds
     * (Q120).
     */
    RuntimeField field(RuntimeModule from, FieldHandle handle, @Nullable Context context) {
        if (handle instanceof FieldDef definition) {
            return type(from, from.owner(definition)).field(definition);
        }
        MemberRef ref = (MemberRef) handle;
        RuntimeType parent = type(from, ref.parent(), context);
        TypeSig type = ((FieldSig) ref.signature()).type();
        String wanted = Spelling.type(type, from.name(), true);
        for (FieldDef definition : parent.definition().fields()) {
            if (definition.name().equals(ref.name())
                    && Spelling.type(definition.type(), parent.module().name(), true).equals(wanted)) {
                return parent.field(definition);
            }
        }
        throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + parent.module().name() + " defines no field "
                + Spelling.field(parent.name(), ref.name(), type, from.name(), false));
    }

    /** The run-time type that a type token or a signature of the module names, where no type parameter stands. */
    RuntimeType type(RuntimeModule from, TypeHandle handle) {
        return type(from, handle, null);
    }

    /**
     * The run-time type that a type token or a signature of the module names, where VAR n names the type argument n of
     * the context, which closed takes: a class, an interface or a value type, or an instantiation (GEN-02). Until their
     * stages, VM0 runs the other TypeSpec rows only as the nullable forms and the array types that type tests and newarr
     * name (Q99, Q106).
     */
    RuntimeType type(RuntimeModule from, TypeHandle handle, @Nullable Context context) {
        if (handle instanceof TypeDef definition) {
            return type(from, definition);
        }
        if (handle instanceof TypeSpec spec) {
            if (spec.type() instanceof TypeSig.GenericInst instance) {
                return instance(from, instance, context);
            }
            throw new Stop("VM0 does not run the type " + spec.qualifiedName() + " yet");
        }
        TypeRef ref = (TypeRef) handle;
        RuntimeModule module = definer(from, ref);
        return type(module, definition(module, ref));
    }

    /**
     * The run-time type of an instantiation that a signature of the module holds (GEN-02): the generic type with the
     * closed type of each type argument, in the context that closed takes.
     */
    RuntimeType instance(RuntimeModule from, TypeSig.GenericInst instance, @Nullable Context context) {
        var arguments = new ArrayList<RuntimeType.Closed>();
        for (TypeSig argument : instance.arguments()) {
            arguments.add(closed(from, argument, context));
        }
        TypeHandle generic = instance.type().type();
        if (generic instanceof TypeRef ref) {
            RuntimeModule module = definer(from, ref);
            return type(module, definition(module, ref), arguments);
        }
        return type(from, (TypeDef) generic, arguments);
    }

    /**
     * The pattern that a type test names, for an instantiation with a wildcard among its type arguments (GEN-04, Q125). The
     * generic type loads as a type does, but no instantiation is made: each argument closes in the context of the test, and
     * so does the bound of a wildcard, so VAR n names the type argument n of R (BC-03).
     */
    RuntimeType.Pattern pattern(RuntimeModule from, TypeSig.GenericInst instance, @Nullable Context context) {
        RuntimeModule module = from;
        TypeDef definition;
        if (instance.type().type() instanceof TypeRef ref) {
            module = definer(from, ref);
            definition = definition(module, ref);
        } else {
            definition = (TypeDef) instance.type().type();
        }
        var arguments = new ArrayList<RuntimeType.Argument>();
        for (TypeSig argument : instance.arguments()) {
            arguments.add(typeArgument(from, argument, context));
        }
        var pattern = new RuntimeType.Pattern(definition, arguments);
        String problem = arity(definition, arguments.size(), pattern.name());
        if (problem != null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, problem);
        }
        load(module, definition);
        return pattern;
    }

    // Whether an instantiation has a wildcard among its type arguments, which a type test names as a pattern (Q125).
    static boolean wildcards(TypeSig.GenericInst instance) {
        for (TypeSig argument : instance.arguments()) {
            if (argument instanceof TypeSig.Wildcard) {
                return true;
            }
        }
        return false;
    }

    // A type argument of a pattern: a wildcard with its closed bound, or else the exact closed type of the argument.
    private RuntimeType.Argument typeArgument(RuntimeModule from, TypeSig argument, @Nullable Context context) {
        if (argument instanceof TypeSig.Wildcard wildcard) {
            RuntimeType.Closed bound = wildcard.bound() == null ? null : closed(from, wildcard.bound(), context);
            return new RuntimeType.Argument(wildcard.kind(), bound);
        }
        return new RuntimeType.Argument(RuntimeType.Argument.EXACT, closed(from, argument, context));
    }

    // The module that defines the type of a TypeRef row of the module: one that the module requires (MOD-03).
    private static RuntimeModule definer(RuntimeModule from, TypeRef ref) {
        TypeRef top = ref;
        while (top.scope() instanceof TypeRef outer) {
            top = outer;
        }
        ModuleRef scope = (ModuleRef) top.scope();
        RuntimeModule module = from.required(scope);
        if (module == null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + scope.name() + " of " + ref.qualifiedName()
                    + " is absent, which " + from.name() + " requires static");
        }
        return module;
    }

    // The TypeDef row of the type that a TypeRef row names, in the module that defines it.
    private static TypeDef definition(RuntimeModule module, TypeRef ref) {
        TypeDef definition = module.type(ref.qualifiedName());
        if (definition == null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + module.name() + " defines no type "
                    + ref.qualifiedName());
        }
        return definition;
    }

    /**
     * The run-time method that a method token of the module names, where the parent of a MemberRef names VAR n as the
     * type argument n of the context: a method of the instantiation, by the signature that its definition holds (Q120).
     * A MethodSpec names one instantiation of a generic method (Q121): its arguments close in the context, where VAR n
     * and MVAR n name the arguments of the caller, and the run-time method of that instantiation is returned.
     */
    RuntimeMethod method(RuntimeModule from, MethodHandle handle, @Nullable Context context) {
        if (handle instanceof MethodSpec spec) {
            var arguments = new ArrayList<RuntimeType.Closed>();
            for (TypeSig argument : spec.arguments()) {
                arguments.add(closed(from, argument, context));
            }
            return method(from, spec.method(), context, arguments);
        }
        return method(from, handle, context, List.of());
    }

    private RuntimeMethod method(RuntimeModule from, MethodHandle handle, @Nullable Context context,
            List<RuntimeType.Closed> arguments) {
        if (handle instanceof MethodDef definition) {
            return type(from, from.owner(definition)).method(definition, arguments);
        }
        MemberRef ref = (MemberRef) handle;
        RuntimeType parent = type(from, ref.parent(), context);
        MethodSig signature = (MethodSig) ref.signature();
        String wanted = Spelling.method(parent.name(), ref.name(), signature, from.name(), true);
        for (MethodDef definition : parent.definition().methods()) {
            if (Spelling.method(parent.name(), definition.name(), definition.signature(), parent.module().name(), true)
                    .equals(wanted)) {
                return parent.method(definition, arguments);
            }
        }
        throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + parent.module().name() + " defines no method "
                + Spelling.method(parent.name(), ref.name(), signature, from.name(), false));
    }

    /** The interned string of a literal (NUM-05). */
    String literal(String text) {
        return literals.computeIfAbsent(text, key -> key);
    }

    /**
     * Enters the frame of a method or a native that a call runs, with the receiver class R that the call passes
     * (VM-20, Q105, Q118). A call that would make more than FRAMES frames throws StackOverflowError at the call, but
     * VM0 makes its exceptions past the limit, where the stack has room for them.
     */
    Frame enter(RuntimeMethod method, RuntimeType receiver) {
        if (frames >= FRAMES && making == 0) {
            throw new Fault(Fault.STACK_OVERFLOW_ERROR, "the calls fill the " + FRAMES + " frames of the stack of VM0");
        }
        frames++;
        top = new Frame(method, receiver, top);
        return top;
    }

    /** Leaves the frame that enter entered. */
    void leave(Frame frame) {
        frames--;
        top = frame.caller();
    }

    /**
     * The stack trace of an exception that the top frame makes (EXC-06, VM-21, Q117): the frames from the top outward,
     * at most TRACE, each with the code offset of its current instruction.
     */
    Frame.Site[] trace() {
        var sites = new Frame.Site[Math.min(frames, TRACE)];
        @Nullable Frame frame = top;
        for (int i = 0; i < sites.length; i++) {
            sites[i] = frame.site();
            frame = frame.caller();
        }
        return sites;
    }

    /** Counts an instruction that the run starts to execute (README §7.6). */
    void count(int opcode) {
        counts[opcode < 0x100 ? opcode : 0x100 | (opcode & 0xFF)]++;
    }

    /** Writes bytes to standard output (1) or standard error (2), in the order of the calls. */
    void write(int fd, byte[] bytes) {
        out.flush();
        PrintStream stream = fd == 1 ? out : err;
        stream.writeBytes(bytes);
        stream.flush();
    }

    // The key of a run-time type: its definition and its type arguments, none for a type without type parameters, so two
    // instantiations that differ in the nullability of an argument are two run-time types (GEN-02, VM-03).
    private record Instantiation(TypeDef definition, List<RuntimeType.Closed> arguments) {
    }

    // Loading checks a type (VM-13): each native belongs to a trusted module and has a Java method (LIB-03,
    // VM-08).
    private static void load(RuntimeModule module, TypeDef definition) {
        for (MethodDef method : definition.methods()) {
            if ((method.flags() & Flags.METHOD_NATIVE) != 0) {
                String signature = Spelling.method(definition.qualifiedName(), method.name(), method.signature(),
                        module.name(), false);
                if (!Natives.trusted(module.name())) {
                    throw new Fault(Fault.TYPE_LOAD_ERROR, "the module " + module.name() + " declares the native "
                            + signature + ", but only trusted modules declare natives (LIB-03)");
                }
                if (Natives.find(module.name(), signature) == null) {
                    throw new Fault(Fault.TYPE_LOAD_ERROR, "VM0 has no native " + signature + " (VM-08)");
                }
            }
        }
    }

    private void report(String message) {
        write(2, (message + "\n").getBytes(StandardCharsets.UTF_8));
    }
}
