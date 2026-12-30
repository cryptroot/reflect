package reflect.stage0.bytecode;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import reflect.stage0.test.Test;
import reflect.stage0.vm.ModuleData;
import reflect.stage0.vm.Vm;

import static reflect.stage0.bytecode.TestModules.blobOffset;
import static reflect.stage0.bytecode.TestModules.column;
import static reflect.stage0.bytecode.TestModules.columnOffset;
import static reflect.stage0.bytecode.TestModules.list;
import static reflect.stage0.bytecode.TestModules.patch;
import static reflect.stage0.bytecode.TestModules.patchByte;
import static reflect.stage0.bytecode.TestModules.rejected;
import static reflect.stage0.bytecode.TestModules.roundTrip;
import static reflect.stage0.bytecode.TestModules.section;
import static reflect.stage0.bytecode.TestModules.sectionOffset;
import static reflect.stage0.bytecode.TestModules.unwritable;
import static reflect.stage0.test.Assertions.assertEquals;
import static reflect.stage0.test.Assertions.assertThrows;
import static reflect.stage0.test.Assertions.assertTrue;

public final class MethodSpecTableTest {
    private static final TypeSig VOID = new TypeSig.Primitive(SigCode.VOID);
    private static final TypeSig INT = new TypeSig.Primitive(SigCode.I32);
    private static final TypeSig MVAR0 = new TypeSig.TypeVar(true, 0);
    private static final int METHOD_SPEC = TableId.METHOD_SPEC;

    @Test
    public static void theRoundTripKeepsTheMethodSpecRows() throws Exception {
        ModuleDef module = library();
        byte[] file = roundTrip(module);
        ModuleDef read = ModuleReader.read(file);
        assertEquals(4, read.methodSpecs().size());
        assertEquals("pick<reflect.core.Int32>", callee(read, "run"));
        assertEquals("pick<!!0>", callee(read, "runGeneric"));
        // The rows sort by the method token, then by the type arguments: pick first, then the MemberRef conv.
        assertEquals("pick<reflect.core.Int32>; pick<reflect.core.String>; pick<!!0>; reflect.core.Lib::conv<reflect.core.String>; ",
                names(read));
    }

    @Test
    public static void theWriterSortsTheMethodSpecRowsThatAreAddedOutOfOrder() throws Exception {
        // The MemberRef row is added first. The writer sorts the rows by method token, then by type arguments (BC-24).
        ModuleDef module = host();
        module.methodSpecs().add(new MethodSpec(conv(module), list(string(module))));
        module.methodSpecs().add(new MethodSpec(pick(module), list(string(module))));
        module.methodSpecs().add(new MethodSpec(pick(module), list(INT)));
        assertEquals("pick<reflect.core.Int32>; pick<reflect.core.String>; reflect.core.Lib::conv<reflect.core.String>; ",
                names(ModuleReader.read(roundTrip(module))));
    }

    @Test
    public static void theWriterAcceptsAMethodSpecOfAMemberOfAGenericType() throws Exception {
        // Nothing names the row, so the rule of bytecode.md §3.1 does not apply: the row is a Method row of a type with
        // type parameters.
        ModuleDef module = host();
        MethodSpec keep = new MethodSpec(box(module).methods().get(0), list(INT));
        module.methodSpecs().add(keep);
        roundTrip(module);
    }

    @Test
    public static void theWriterAcceptsTheDeepestTypeArgument() throws Exception {
        ModuleDef module = host();
        module.methodSpecs().add(new MethodSpec(util(module).methods().get(0), list(arrays(254))));
        roundTrip(module);
    }

    @Test
    public static void theWriterRejectsTheMethodOfAMethodSpec() throws Exception {
        ModuleDef nested = host();
        var inner = new MethodSpec(util(nested).methods().get(0), list(INT));
        unwritable(withSpec(nested, new MethodSpec(inner, list(INT))),
                "MethodSpec a MethodSpec<reflect.core.Int32> names a MethodSpec,"
                + " which is not a Method or MemberRef row (BC-11)");
        ModuleDef field = host();
        unwritable(withSpec(field, new MethodSpec(field(field), list(INT))),
                "MethodSpec reflect.core.Lib::f<reflect.core.Int32> names a"
                + " MemberRef of a field, which is not a method (BC-11)");
        ModuleDef plain = host();
        unwritable(withSpec(plain, new MethodSpec(util(plain).methods().get(1), list(INT))),
                "MethodSpec plain<reflect.core.Int32> instantiates a method that is not"
                + " GENERIC (bytecode.md §3.1)");
        ModuleDef none = host();
        unwritable(withSpec(none, new MethodSpec(pick(none), list())),
                "MethodSpec pick<> gives 0 type arguments, but the method has 1 type parameters (bytecode.md §3.1)");
        ModuleDef two = host();
        unwritable(withSpec(two, new MethodSpec(pick(two), list(INT, INT))),
                "MethodSpec pick<reflect.core.Int32, reflect.core.Int32> gives 2 type arguments, but the method has"
                + " 1 type parameters (bytecode.md §3.1)");
        ModuleDef byRef = host();
        unwritable(withSpec(byRef, new MethodSpec(pick(byRef), list(new TypeSig.ByRef(SigCode.BYREF_REF, INT)))),
                "MethodSpec pick<ref reflect.core.Int32>: BYREF stands only as a type that a signature lists, never as"
                + " a type argument (BC-03)");
        ModuleDef nestedRef = host();
        unwritable(withSpec(nestedRef, new MethodSpec(pick(nestedRef), list(new TypeSig.ArrayOf(
                new TypeSig.ByRef(SigCode.BYREF_REF, INT))))),
                "MethodSpec pick<ref reflect.core.Int32[]>: BYREF stands only as a type that a signature lists, never"
                + " inside another type (BC-03)");
        ModuleDef deep = host();
        unwritable(withSpec(deep, new MethodSpec(pick(deep), list(arrays(255)))),
                "MethodSpec pick<reflect.core.Int32" + "[]".repeat(255) + ">: the signature nests types deeper than 255"
                + " (BC-21)");
    }

    @Test
    public static void theWriterRejectsRepeatedAndUnlistedMethodSpecs() throws Exception {
        ModuleDef twice = host();
        var spec = new MethodSpec(pick(twice), list(INT));
        twice.methodSpecs().add(spec);
        twice.methodSpecs().add(spec);
        unwritable(twice, "the module lists the MethodSpec pick<reflect.core.Int32> twice");
        ModuleDef keys = host();
        keys.methodSpecs().add(new MethodSpec(pick(keys), list(INT)));
        keys.methodSpecs().add(new MethodSpec(pick(keys), list(INT)));
        unwritable(keys, "two MethodSpec rows have the key of pick<reflect.core.Int32> (BC-24)");
        ModuleDef ghost = host();
        var missing = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "ghost", new MethodSig(
                SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list(MVAR0)));
        missing.typeParams().add(new GenericParamDef("U", Flags.GENERIC_NONE));
        missing.params().add(new ParamDef(0, "p0"));
        unwritable(withSpec(ghost, new MethodSpec(missing, list(INT))),
                "MethodSpec ghost<reflect.core.Int32> names the method ghost, which the module does not list");
    }

    @Test
    public static void theWriterRejectsCallsThatNameAGenericMethodDirectly() throws Exception {
        ModuleDef direct = host();
        util(direct).methods().add(caller("run", 0, pick(direct)));
        unwritable(direct, "method a.Util::run: instruction 0: call names the GENERIC method pick, which an instruction"
                + " names only through a MethodSpec (bytecode.md §8.1)");
        ModuleDef ref = host();
        util(ref).methods().add(caller("run", 0, conv(ref)));
        unwritable(ref, "method a.Util::run: instruction 0: call names the GENERIC method reflect.core.Lib::conv, which"
                + " an instruction names only through a MethodSpec (bytecode.md §8.1)");
    }

    @Test
    public static void theWriterRejectsAUseOfAMemberOfAGenericType() throws Exception {
        ModuleDef module = host();
        MethodSpec keep = new MethodSpec(box(module).methods().get(0), list(INT));
        module.methodSpecs().add(keep);
        util(module).methods().add(caller("run", 0, keep));
        unwritable(module, "method a.Util::run: instruction 0: method a.Box::keep belongs to a type with type parameters,"
                + " so only a MemberRef of an instantiation names it (bytecode.md §3.1)");
    }

    @Test
    public static void theWriterChecksTheTypeArgumentsAtTheUse() throws Exception {
        ModuleDef module = host();
        MethodSpec pickVar = new MethodSpec(pick(module), list(MVAR0));
        module.methodSpecs().add(pickVar);
        util(module).methods().add(caller("run", 0, pickVar));
        unwritable(module, "method a.Util::run: instruction 0: MethodSpec pick<!!0>: MVAR 0 names no type parameter of"
                + " the method (BC-03)");
    }

    @Test
    public static void theWriterRejectsAnOverrideOfAMethodSpec() throws Exception {
        ModuleDef module = host();
        MethodSpec spec = new MethodSpec(pick(module), list(INT));
        module.methodSpecs().add(spec);
        var speak = virtualSpeak();
        speak.overrides().add(spec);
        var dog = new TypeDef("a", "Dog", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        dog.methods().add(speak);
        module.types().add(dog);
        unwritable(module, "method a.Dog::speak overrides MethodSpec pick<reflect.core.Int32>, which is not a Method"
                + " or MemberRef row (BC-11)");
    }

    @Test
    public static void theVmRunsAGenericMethodThroughItsMethodSpec() throws Exception {
        var module = new ModuleDef("m", 0, 0, 0);
        var core = new ModuleRef("reflect.core", 0);
        module.requires().add(core);
        module.typeRefs().add(new TypeRef(core, "reflect.core", "String"));
        TypeSig string = new TypeSig.Named(false, module.typeRefs().get(0));
        var app = new TypeDef("m", "App", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        // pick has no parameters, so the call pushes nothing for it, and its body is a bare RET.
        app.methods().add(generic("pick"));
        MethodSpec spec = new MethodSpec(app.methods().get(0), list(INT));
        module.methodSpecs().add(spec);
        // main(reflect.core.String[]), which calls pick<int> through its MethodSpec.
        var main = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "main", new MethodSig(SigCode.METHOD_STATIC, 0,
                VOID, list(new TypeSig.ArrayOf(string))));
        main.params().add(new ParamDef(0, "args"));
        var code = new MethodBody(0);
        code.code().add(new Instruction.Method(Opcode.CALL, spec));
        code.code().add(new Instruction.Plain(Opcode.RET));
        main.setBody(code);
        app.methods().add(main);
        module.types().add(app);
        module.setMain(app);
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        byte[] coreFile = Assembler.assemble(Files.readString(Path.of("tests/bytecode/lib/reflect.core.rfla"))
                .getBytes(StandardCharsets.UTF_8));
        Vm.Result result = Vm.run(new ModuleData("m.rflc", roundTrip(module)),
                name -> name.equals("reflect.core") ? new ModuleData("tests/bytecode/lib/reflect.core.rfla", coreFile)
                        : null,
                null, List.of(),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        assertEquals(0, result.exitCode());
        assertEquals("", out.toString(StandardCharsets.UTF_8));
        assertEquals("", err.toString(StandardCharsets.UTF_8));
    }

    @Test
    public static void theDisassemblerStatesAMethodSpecWithItsTypeArguments() throws Exception {
        // A MethodSpec that no instruction names is a trailing row, so its line stands at the end of the text (BC-25).
        ModuleDef module = base();
        var util = new TypeDef("a", "Util", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        util.methods().add(generic("pick", MVAR0));
        module.types().add(util);
        module.methodSpecs().add(new MethodSpec(util.methods().get(0), list(INT)));
        byte[] file = roundTrip(module);
        String text = new String(Disassembler.disassemble(file), StandardCharsets.UTF_8);
        assertTrue(text.endsWith("\n.methodspec static void a.Util::pick<reflect.core.Int32>(!!0)\n"));
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(TestModules.assemble(text)));
    }

    // The module of the host, with the rows of four MethodSpecs and two callers: run calls pick<int>, and runGeneric,
    // which has one type parameter, calls pick<!!0>. The rows of conv and pick name the same method for the reader.
    static ModuleDef library() {
        ModuleDef module = host();
        MethodDef pick = pick(module);
        MethodSpec pickInt = new MethodSpec(pick, list(INT));
        MethodSpec pickString = new MethodSpec(pick, list(string(module)));
        MethodSpec pickVar = new MethodSpec(pick, list(MVAR0));
        MethodSpec convString = new MethodSpec(conv(module), list(string(module)));
        module.methodSpecs().add(pickInt);
        module.methodSpecs().add(pickString);
        module.methodSpecs().add(pickVar);
        module.methodSpecs().add(convString);
        util(module).methods().add(caller("run", 0, pickInt));
        util(module).methods().add(caller("runGeneric", 1, pickVar));
        return module;
    }

    // a.Util with the GENERIC static pick<U>, the static plain, and a.Box<T> with the GENERIC static keep<U>, and the
    // MemberRefs reflect.core.Lib::conv<U> and reflect.core.Lib::f, a field. Each type is listed once.
    static ModuleDef host() {
        ModuleDef module = base();
        var util = new TypeDef("a", "Util", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        util.methods().add(generic("pick", MVAR0));
        util.methods().add(plain("plain"));
        module.types().add(util);
        var box = new TypeDef("a", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        box.typeParams().add(new GenericParamDef("T", Flags.GENERIC_NONE));
        box.methods().add(generic("keep", MVAR0));
        module.types().add(box);
        module.memberRefs().add(new MemberRef(module.typeRefs().get(1), "conv", new MethodSig(
                SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list(MVAR0))));
        module.memberRefs().add(new MemberRef(module.typeRefs().get(1), "f", new FieldSig(INT)));
        return module;
    }

    // The module requires reflect.core, and its TypeRefs are reflect.core.String (row 0) and reflect.core.Lib (row 1).
    static ModuleDef base() {
        ModuleDef module = new ModuleDef("a", 0, 0, 0);
        var core = new ModuleRef("reflect.core", 0);
        module.requires().add(core);
        module.typeRefs().add(new TypeRef(core, "reflect.core", "String"));
        module.typeRefs().add(new TypeRef(core, "reflect.core", "Lib"));
        return module;
    }

    private static TypeSig string(ModuleDef module) {
        return new TypeSig.Named(false, module.typeRefs().get(0));
    }

    private static TypeDef util(ModuleDef module) {
        return module.types().get(0);
    }

    private static TypeDef box(ModuleDef module) {
        return module.types().get(1);
    }

    private static MethodDef pick(ModuleDef module) {
        return util(module).methods().get(0);
    }

    private static MemberRef conv(ModuleDef module) {
        return module.memberRefs().get(0);
    }

    private static MemberRef field(ModuleDef module) {
        return module.memberRefs().get(1);
    }

    // A static GENERIC method with one type parameter U, the given parameters and an empty body.
    static MethodDef generic(String name, TypeSig... params) {
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, name, new MethodSig(SigCode.METHOD_STATIC
                | SigCode.METHOD_GENERIC, 1, VOID, list(params)));
        method.typeParams().add(new GenericParamDef("U", Flags.GENERIC_NONE));
        for (int i = 0; i < params.length; i++) {
            method.params().add(new ParamDef(0, "p" + i));
        }
        method.setBody(body());
        return method;
    }

    static MethodDef plain(String name) {
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, name, new MethodSig(SigCode.METHOD_STATIC, 0,
                VOID, list()));
        method.setBody(body());
        return method;
    }

    // A static method that calls the callee and returns; with one type parameter U when typeParams is 1.
    static MethodDef caller(String name, int typeParams, MethodHandle callee) {
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, name, new MethodSig(SigCode.METHOD_STATIC
                | (typeParams == 0 ? 0 : SigCode.METHOD_GENERIC), typeParams, VOID, list()));
        for (int i = 0; i < typeParams; i++) {
            method.typeParams().add(new GenericParamDef("U", Flags.GENERIC_NONE));
        }
        var body = new MethodBody(0);
        body.code().add(new Instruction.Method(Opcode.CALL, callee));
        body.code().add(new Instruction.Plain(Opcode.RET));
        method.setBody(body);
        return method;
    }

    private static MethodBody body() {
        var body = new MethodBody(0);
        body.code().add(new Instruction.Plain(Opcode.RET));
        return body;
    }

    // The module with the MethodSpec listed.
    private static ModuleDef withSpec(ModuleDef module, MethodSpec spec) {
        module.methodSpecs().add(spec);
        return module;
    }

    // A type argument: int, or a chain of this many arrays of int, so that the leaf is at depth n + 1.
    private static TypeSig arrays(int n) {
        TypeSig type = INT;
        for (int i = 0; i < n; i++) {
            type = new TypeSig.ArrayOf(type);
        }
        return type;
    }

    // The callee of the first instruction of a method of a.Util, as the name of its MethodSpec.
    private static String callee(ModuleDef read, String method) {
        for (MethodDef def : type(read, "a.Util").methods()) {
            if (def.name().equals(method)) {
                return ((MethodSpec) ((Instruction.Method) def.body().code().get(0)).method()).qualifiedName();
            }
        }
        throw new AssertionError("no method " + method);
    }

    private static TypeDef type(ModuleDef module, String qualifiedName) {
        for (TypeDef type : module.types()) {
            if (type.qualifiedName().equals(qualifiedName)) {
                return type;
            }
        }
        throw new AssertionError("no type " + qualifiedName);
    }

    // The names of the MethodSpec rows of the module, in row order, with a semicolon after each.
    private static String names(ModuleDef read) {
        var text = new StringBuilder();
        for (MethodSpec spec : read.methodSpecs()) {
            text.append(spec.qualifiedName()).append("; ");
        }
        return text.toString();
    }

    @Test
    public static void theReaderRejectsAMethodSpecWithAnInvalidMethodToken() throws Exception {
        byte[] file = roundTrip(single());
        int at = columnOffset(file, METHOD_SPEC, 1, 0);
        rejected(patch(file, METHOD_SPEC, 1, 0, 0x10000001), at,
                "token 0x10000001 does not name a Method or MemberRef row");
        rejected(patch(file, METHOD_SPEC, 1, 0, 0x05000001), at,
                "token 0x5000001 does not name a Method or MemberRef row");
        rejected(patch(file, METHOD_SPEC, 1, 0, 0x09000064), at,
                "token 0x9000064 names row 100 of table 0x9, which does not exist");
        rejected(patch(file, METHOD_SPEC, 1, 0, 0), at, "token 0x0 does not name a Method or MemberRef row");
    }

    @Test
    public static void theReaderRejectsAMethodSpecOfAFieldOrOfANonGenericMethod() throws Exception {
        byte[] file = roundTrip(single());
        int at = blobOffset(file, METHOD_SPEC, 1, 1);
        rejected(patch(file, METHOD_SPEC, 1, 0, memberRefToken(file, "f")), at,
                "MethodSpec reflect.core.Lib::f<reflect.core.Int32> names a MemberRef of a field,"
                + " which is not a method (BC-11)");
        rejected(patch(file, METHOD_SPEC, 1, 0, methodToken(file, "a.Util", "plain")), at,
                "MethodSpec plain<reflect.core.Int32> instantiates a method that is not GENERIC (bytecode.md §3.1)");
    }

    @Test
    public static void theReaderChecksTheTypeArgumentsOfAMethodSpec() throws Exception {
        byte[] file = roundTrip(single());
        rejectedBlob(file, "MethodSpec pick<> gives 0 type arguments, but the method has 1 type parameters"
                + " (bytecode.md §3.1)",
                SigCode.INSTANTIATION, 0x00);
        rejectedBlob(file, "MethodSpec pick<reflect.core.Int32, reflect.core.Int32> gives 2 type arguments, but the"
                + " method has 1 type parameters"
                + " (bytecode.md §3.1)", SigCode.INSTANTIATION, 0x02, SigCode.I32, SigCode.I32);
        rejectedBlob(file, "MethodSpec pick<ref reflect.core.Int32>: BYREF stands only as a type that a signature"
                + " lists, never as a type argument (BC-03)", SigCode.INSTANTIATION, 0x01, SigCode.BYREF,
                SigCode.BYREF_REF, SigCode.I32);
        rejectedBlob(file, "MethodSpec pick<ref reflect.core.Int32[]>: BYREF stands only as a type that a signature"
                + " lists, never inside another type (BC-03)", SigCode.INSTANTIATION, 0x01, SigCode.ARRAY,
                SigCode.BYREF, SigCode.BYREF_REF, SigCode.I32);
        // The blob has 255 ARRAY codes, so the leaf I32 is at depth 256. The leaf starts at blob byte 257.
        int[] deep = new int[258];
        deep[0] = SigCode.INSTANTIATION;
        deep[1] = 0x01;
        Arrays.fill(deep, 2, 257, SigCode.ARRAY);
        deep[257] = SigCode.I32;
        byte[] changed = withBlob(file, deep);
        rejected(changed, blobOffset(changed, METHOD_SPEC, 1, 1) + 257,
                "the signature nests types deeper than 255 (BC-21)");
        rejectedBlob(file, "a MethodSpec blob starts with INSTANTIATION (BC-03)", SigCode.I32, 0x01, SigCode.I32);
    }

    @Test
    public static void theReaderChecksTheOrderOfTheMethodSpecRows() throws Exception {
        byte[] file = roundTrip(library());
        // Row 2 names keep, which sorts before pick, the method of row 1.
        rejected(patch(file, METHOD_SPEC, 2, 0, methodToken(file, "a.Box", "keep")), columnOffset(file, METHOD_SPEC, 2, 0),
                "the MethodSpec rows are not sorted by method and type arguments (BC-24)");
        rejected(patch(file, METHOD_SPEC, 2, 1, column(file, METHOD_SPEC, 1, 1)), columnOffset(file, METHOD_SPEC, 2, 0),
                "two MethodSpec rows have equal keys (BC-24)");
    }

    @Test
    public static void theReaderRejectsAUseOfAMemberOfAGenericType() throws Exception {
        byte[] file = roundTrip(library());
        // Row 1 names keep, a Method row of Box<T>. The CALL in run names row 1.
        rejected(patch(file, METHOD_SPEC, 1, 0, methodToken(file, "a.Box", "keep")), callOffset(file, 0x10000001),
                "method a.Box::keep belongs to a type with type parameters, so only a MemberRef of an instantiation"
                + " names it (bytecode.md §3.1)");
    }

    @Test
    public static void theReaderChecksTheTypeArgumentsAtTheUse() throws Exception {
        byte[] file = roundTrip(library());
        // The CALL in run names row 1, pick<int>. Row 3 is pick<!!0>, which has no type parameter in run.
        rejected(retarget(file, 0x10000001, 0x10000003), callOffset(file, 0x10000001),
                "MethodSpec pick<!!0>: MVAR 0 names no type parameter of the method (BC-03)");
    }

    @Test
    public static void theReaderRejectsACallThatNamesAGenericMethodDirectly() throws Exception {
        ModuleDef module = host();
        util(module).methods().add(caller("run", 0, util(module).methods().get(1)));
        byte[] file = roundTrip(module);
        int plain = methodToken(file, "a.Util", "plain");
        rejected(retarget(file, plain, methodToken(file, "a.Util", "pick")), callOffset(file, plain),
                "call names the GENERIC method pick, which an instruction names only through a MethodSpec"
                + " (bytecode.md §8.1)");
        rejected(retarget(file, plain, memberRefToken(file, "conv")), callOffset(file, plain),
                "call names the GENERIC method reflect.core.Lib::conv, which an instruction names only through a"
                + " MethodSpec (bytecode.md §8.1)");
    }

    @Test
    public static void theReaderRejectsAnOverrideOfAMethodSpec() throws Exception {
        ModuleDef module = base();
        var animal = new TypeDef("a", "Animal", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        var speak = virtualSpeak();
        animal.methods().add(speak);
        var dog = new TypeDef("a", "Dog", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        var dogSpeak = virtualSpeak();
        dogSpeak.overrides().add(speak);
        dog.methods().add(dogSpeak);
        module.types().add(animal);
        module.types().add(dog);
        byte[] file = roundTrip(module);
        rejected(patch(file, TableId.OVERRIDE, 1, 2, 0x10000001), columnOffset(file, TableId.OVERRIDE, 1, 2),
                "token 0x10000001 does not name a Method or MemberRef row");
    }

    // host() with one MethodSpec, pick<int>. Its blob is the last entry of BLOBS, which withBlob replaces.
    private static ModuleDef single() {
        ModuleDef module = host();
        module.methodSpecs().add(new MethodSpec(pick(module), list(INT)));
        return module;
    }

    private static MethodDef virtualSpeak() {
        var speak = new MethodDef(Flags.PUBLIC | Flags.METHOD_VIRTUAL, "speak", new MethodSig(0, 0, VOID, list()));
        speak.setBody(body());
        return speak;
    }

    // Replaces the last entry of BLOBS, which is the blob of row 1 in single(), by one entry with the given bytes.
    private static byte[] withBlob(byte[] file, int... content) throws Exception {
        byte[] blobs = section(file, SectionId.BLOBS);
        int start = column(file, METHOD_SPEC, 1, 1);
        if (start + 1 + blobs[start] != blobs.length) {
            throw new AssertionError("the blob of row 1 is not the last entry of BLOBS");
        }
        var entry = new ByteSink();
        entry.uleb(content.length);
        for (int value : content) {
            entry.u8(value);
        }
        byte[] added = entry.toByteArray();
        byte[] kept = Arrays.copyOf(blobs, start + added.length);
        System.arraycopy(added, 0, kept, start, added.length);
        ModuleFile read = ModuleFile.read(file);
        var sections = new reflect.stage0.lib.ArrayList<Section>();
        for (int i = 0; i < read.sectionCount(); i++) {
            int id = read.sectionId(i);
            sections.add(new Section(id, id == SectionId.BLOBS ? kept : read.content(i)));
        }
        return ModuleFile.write(read.flags(), sections);
    }

    private static void rejectedBlob(byte[] file, String message, int... content) throws Exception {
        byte[] changed = withBlob(file, content);
        rejected(changed, blobOffset(changed, METHOD_SPEC, 1, 1), message);
    }

    // The token of the Method row of the named method. Method rows follow the order of the types and their methods.
    private static int methodToken(byte[] file, String type, String method) throws ModuleFormatException {
        int row = 0;
        for (TypeDef def : ModuleReader.read(file).types()) {
            for (MethodDef candidate : def.methods()) {
                row++;
                if (def.qualifiedName().equals(type) && candidate.name().equals(method)) {
                    return (TableId.METHOD << 24) | row;
                }
            }
        }
        throw new AssertionError("no method " + type + "::" + method);
    }

    private static int memberRefToken(byte[] file, String name) throws ModuleFormatException {
        var refs = ModuleReader.read(file).memberRefs();
        for (int i = 0; i < refs.size(); i++) {
            if (refs.get(i).name().equals(name)) {
                return (TableId.MEMBER_REF << 24) | (i + 1);
            }
        }
        throw new AssertionError("no MemberRef " + name);
    }

    private static byte[] call(int callee) {
        var sink = new ByteSink();
        sink.u8(Opcode.CALL);
        sink.uleb(callee);
        return sink.toByteArray();
    }

    // The file offset of the CALL of the callee, in the CODE section.
    private static int callOffset(byte[] file, int callee) throws ModuleFormatException {
        byte[] pattern = call(callee);
        int start = sectionOffset(file, SectionId.CODE);
        int end = start + section(file, SectionId.CODE).length;
        for (int at = start; at + pattern.length <= end; at++) {
            if (Arrays.equals(Arrays.copyOfRange(file, at, at + pattern.length), pattern)) {
                return at;
            }
        }
        throw new AssertionError("no CALL of " + Integer.toHexString(callee));
    }

    // Changes the callee of the CALL from the token from to the token to. The two tokens take the same bytes.
    private static byte[] retarget(byte[] file, int from, int to) throws Exception {
        byte[] before = call(from);
        byte[] after = call(to);
        assertEquals(before.length, after.length);
        int at = callOffset(file, from);
        byte[] changed = file;
        for (int i = 1; i < after.length; i++) {
            changed = patchByte(changed, at + i, after[i] & 0xFF);
        }
        return changed;
    }
}
