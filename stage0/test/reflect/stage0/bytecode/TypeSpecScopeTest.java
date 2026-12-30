package reflect.stage0.bytecode;

import reflect.stage0.test.Test;

import static reflect.stage0.bytecode.TestModules.column;
import static reflect.stage0.bytecode.TestModules.columnOffset;
import static reflect.stage0.bytecode.TestModules.list;
import static reflect.stage0.bytecode.TestModules.patch;
import static reflect.stage0.bytecode.TestModules.patchByte;
import static reflect.stage0.bytecode.TestModules.rejected;
import static reflect.stage0.bytecode.TestModules.roundTrip;
import static reflect.stage0.bytecode.TestModules.sectionOffset;
import static reflect.stage0.bytecode.TestModules.unwritable;

public final class TypeSpecScopeTest {
    private static final TypeSig VOID = new TypeSig.Primitive(SigCode.VOID);
    private static final TypeSig INT = new TypeSig.Primitive(SigCode.I32);
    private static final TypeSig VAR0 = new TypeSig.TypeVar(false, 0);
    private static final TypeSig MVAR0 = new TypeSig.TypeVar(true, 0);
    private static final String VAR = "VAR 0 names no type parameter of the type (BC-03)";
    private static final String MVAR = "MVAR 0 names no type parameter of the method (BC-03)";

    @Test
    public static void aRowThatNothingNamesHasNoScope() throws Exception {
        var uses = new Uses();
        // .typespec !0, .typespec !!0 and .memberref void reflect.core.List<!0>::clear() serve every use (BC-03).
        uses.module.typeSpecs().add(new TypeSpec(new TypeSig.TypeVar(false, 5)));
        uses.module.typeSpecs().add(new TypeSpec(new TypeSig.TypeVar(true, 5)));
        uses.module.memberRefs().add(new MemberRef(uses.listOfVar, "clear", new MethodSig(0, 0, VOID, list())));
        roundTrip(uses.module);
    }

    @Test
    public static void theWriterChecksEachUseInTheScopeOfItsUser() {
        var uses = new Uses();
        uses.plain.setBase(uses.baseOfVar);
        unwritable(uses.module, "the base type of a.Plain: TypeSpec a.Base<!0>: " + VAR);
        uses = new Uses();
        uses.plain.interfaces().set(0, uses.faceOfVar);
        unwritable(uses.module, "an interface of a.Plain: TypeSpec a.Face<!0>: " + VAR);
        uses = new Uses();
        uses.plainM.typeParams().get(0).bounds().set(0, uses.faceOfVar);
        unwritable(uses.module, "a bound of type parameter W of method a.Plain::m: TypeSpec a.Face<!0>: " + VAR);
        uses = new Uses();
        uses.box.typeParams().get(0).bounds().set(0, uses.faceOfMvar);
        unwritable(uses.module, "a bound of type parameter T of type a.Box: TypeSpec a.Face<!!0>: " + MVAR);
        uses = new Uses();
        uses.plainV.overrides().set(0, uses.addOfVar);
        unwritable(uses.module, "method a.Plain::v overrides MemberRef reflect.core.List<!0>::add: TypeSpec"
                + " reflect.core.List<!0>: " + VAR);
    }

    @Test
    public static void theWriterChecksTheRowsOfABodyInTheScopeOfItsMethod() {
        String owner = "method a.Plain::m: ";
        var uses = new Uses();
        uses.plainM.body().code().set(0, new Instruction.Type(Opcode.CASTCLASS, uses.var0));
        unwritable(uses.module, owner + "instruction 0: TypeSpec !0: " + VAR);
        uses = new Uses();
        uses.plainM.body().code().set(1, new Instruction.Field(Opcode.LDSFLD, uses.countOfVar));
        unwritable(uses.module, owner + "instruction 1: TypeSpec reflect.core.List<!0>: " + VAR);
        uses = new Uses();
        uses.plainM.body().code().set(3, new Instruction.Method(Opcode.CALLVIRT, uses.addOfVar));
        unwritable(uses.module, owner + "instruction 3: TypeSpec reflect.core.List<!0>: " + VAR);
        uses = new Uses();
        uses.boxM.body().code().set(2, new Instruction.Constrained(Opcode.CALL_CONSTRAINED, uses.mvar0, uses.addOfVar));
        unwritable(uses.module, "method a.Box::m: instruction 2: TypeSpec !!0: " + MVAR);
        uses = new Uses();
        uses.boxM.body().code().set(2, new Instruction.Constrained(Opcode.CALL_CONSTRAINED, uses.var0, uses.compareOfMvar));
        unwritable(uses.module, "method a.Box::m: instruction 2: TypeSpec reflect.core.Comparable<!!0>: " + MVAR);
        uses = new Uses();
        Region region = uses.plainM.body().regions().get(0);
        uses.plainM.body().regions().set(0, new Region(region.kind(), region.tryStart(), region.tryEnd(),
                region.handlerStart(), region.handlerEnd(), uses.listOfVar));
        unwritable(uses.module, owner + "region 0: TypeSpec reflect.core.List<!0>: " + VAR);
        uses = new Uses();
        uses.plainM.body().frames().get(0).slots().set(0, new Frame.VType(VerificationType.REF, uses.var0));
        unwritable(uses.module, owner + "frame 0: TypeSpec !0: " + VAR);
        uses = new Uses();
        uses.plainM.body().frames().get(0).stack().set(0, new Frame.VType(VerificationType.REF, uses.var0));
        unwritable(uses.module, owner + "frame 0: TypeSpec !0: " + VAR);
    }

    @Test
    public static void theReaderChecksEachUseInTheScopeOfItsUser() throws Exception {
        var uses = new Uses();
        byte[] file = roundTrip(uses.module);
        ModuleDef read = ModuleReader.read(file);
        // a.Base, a.Box, a.Face and a.Plain are TypeDef rows 1 to 4; U, T, F, X and W GenericParam rows 1 to 5.
        reject(file, TableId.TYPE_DEF, 4, 4, token(read, uses.baseOfVar), "TypeSpec a.Base<!0>: " + VAR);
        // The InterfaceImpl rows are a.Box a.Face<!0>, then a.Plain reflect.core.Comparable.
        reject(file, TableId.INTERFACE_IMPL, 2, 1, column(file, TableId.INTERFACE_IMPL, 1, 1),
                "TypeSpec a.Face<!0>: " + VAR);
        // The GenericConstraint rows are T a.Face<!0>, X a.Face<!0> and W a.Face<!!0>.
        reject(file, TableId.GENERIC_CONSTRAINT, 3, 1, column(file, TableId.GENERIC_CONSTRAINT, 1, 1),
                "TypeSpec a.Face<!0>: " + VAR);
        reject(file, TableId.GENERIC_CONSTRAINT, 1, 1, column(file, TableId.GENERIC_CONSTRAINT, 3, 1),
                "TypeSpec a.Face<!!0>: " + MVAR);
        // The Override rows are Box::v over List<!0>::add, then Plain::v over List<Object>::add.
        reject(file, TableId.OVERRIDE, 2, 2, column(file, TableId.OVERRIDE, 1, 2),
                "TypeSpec reflect.core.List<!0>: " + VAR);
    }

    @Test
    public static void theReaderChecksTheRowsOfABodyInTheScopeOfItsMethod() throws Exception {
        var uses = new Uses();
        byte[] file = roundTrip(uses.module);
        ModuleDef read = ModuleReader.read(file);
        // Box::m, Box::n, Box::v, Plain::m and Plain::v are Method rows 1 to 5; the body of Plain::m follows that of
        // Box::m.
        int body = sectionOffset(file, SectionId.CODE) + column(file, TableId.METHOD, 4, 3);
        // In Plain::m: castclass reflect.core.Object?, ldsfld of List<Object>::count, call.constrained !!0
        // Comparable<!!0>::compareTo, a catch of reflect.core.Object[] and a frame of reflect.core.Object?[] and
        // reflect.core.Object?.
        retarget(file, body, token(read, uses.objectQ), token(read, uses.var0), 1, "TypeSpec !0: " + VAR);
        retarget(file, body, token(read, uses.countOfObject), token(read, uses.countOfVar), 1,
                "TypeSpec reflect.core.List<!0>: " + VAR);
        retarget(file, body, token(read, uses.objectArray), token(read, uses.listOfVar), 1,
                "TypeSpec reflect.core.List<!0>: " + VAR);
        retarget(file, body, token(read, uses.objectQArray), token(read, uses.var0), 1, "TypeSpec !0: " + VAR);
        retarget(file, body, token(read, uses.objectQ), token(read, uses.var0), 2, "TypeSpec !0: " + VAR);
        // In Box::m, without type parameters of its own: call.constrained !0 List<!0>::add.
        int boxBody = sectionOffset(file, SectionId.CODE) + column(file, TableId.METHOD, 1, 3);
        retarget(file, boxBody, token(read, uses.var0), token(read, uses.mvar0), 2, "TypeSpec !!0: " + MVAR);
        retarget(file, boxBody, token(read, uses.addOfVar), token(read, uses.compareOfMvar), 1,
                "TypeSpec reflect.core.Comparable<!!0>: " + MVAR);
    }

    /**
     * The module a, whose rows name type parameters, each where its scope holds them: a.Base<U>, the interface
     * a.Face<F>, a.Box<T extends a.Face<!0>> extends a.Base<!0> implements a.Face<!0>, and a.Plain implements
     * reflect.core.Comparable. Box::m and Plain::m<W extends a.Face<!!0>> are static, with one local, Box::n<X extends
     * a.Face<!0>> is abstract, and Box::v and Plain::v are abstract and virtual; reflect.core.List and
     * reflect.core.Comparable stand for generic types of another module.
     */
    private static final class Uses {
        final ModuleDef module = new ModuleDef("a", 0, 0, 0);
        final TypeRef object;
        final TypeRef listType;
        final TypeRef comparable;
        final TypeDef base = new TypeDef("a", "Base", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        final TypeDef face = new TypeDef("a", "Face", Flags.KIND_INTERFACE, Flags.PUBLIC, 0, null);
        final TypeDef box = new TypeDef("a", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        final TypeDef plain = new TypeDef("a", "Plain", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        final TypeSpec var0;
        final TypeSpec mvar0;
        final TypeSpec baseOfVar;
        final TypeSpec faceOfVar;
        final TypeSpec faceOfMvar;
        final TypeSpec listOfVar;
        final TypeSpec listOfObject;
        final TypeSpec comparableOfMvar;
        final TypeSpec objectQ;
        final TypeSpec objectArray;
        final TypeSpec objectQArray;
        final MemberRef countOfVar;
        final MemberRef countOfObject;
        final MemberRef addOfVar;
        final MemberRef addOfObject;
        final MemberRef compareOfMvar;
        final MethodDef boxM;
        final MethodDef boxV;
        final MethodDef plainM;
        final MethodDef plainV;

        Uses() {
            var core = new ModuleRef("reflect.core", 0);
            module.requires().add(core);
            object = typeRef(core, "Object");
            listType = typeRef(core, "List");
            comparable = typeRef(core, "Comparable");
            TypeSig objectType = new TypeSig.Named(false, object);
            var0 = spec(VAR0);
            mvar0 = spec(MVAR0);
            baseOfVar = spec(instance(base, VAR0));
            faceOfVar = spec(instance(face, VAR0));
            faceOfMvar = spec(instance(face, MVAR0));
            listOfVar = spec(instance(listType, VAR0));
            listOfObject = spec(instance(listType, objectType));
            comparableOfMvar = spec(instance(comparable, MVAR0));
            objectQ = spec(new TypeSig.NullableRef(objectType));
            objectArray = spec(new TypeSig.ArrayOf(objectType));
            objectQArray = spec(new TypeSig.ArrayOf(new TypeSig.NullableRef(objectType)));
            countOfVar = memberRef(listOfVar, "count", new FieldSig(INT));
            countOfObject = memberRef(listOfObject, "count", new FieldSig(INT));
            addOfVar = memberRef(listOfVar, "add", new MethodSig(0, 0, VOID, list()));
            addOfObject = memberRef(listOfObject, "add", new MethodSig(0, 0, VOID, list()));
            compareOfMvar = memberRef(comparableOfMvar, "compareTo", new MethodSig(0, 0, INT, list(VAR0)));
            base.typeParams().add(new GenericParamDef("U", Flags.GENERIC_NONE));
            face.typeParams().add(new GenericParamDef("F", Flags.GENERIC_NONE));
            var t = new GenericParamDef("T", Flags.GENERIC_NONE);
            t.bounds().add(faceOfVar);
            box.typeParams().add(t);
            box.setBase(baseOfVar);
            box.interfaces().add(faceOfVar);
            plain.interfaces().add(comparable);
            boxM = staticMethod(box, new MethodSig(SigCode.METHOD_STATIC, 0, VOID, list()), var0, countOfVar, var0, addOfVar,
                    listOfVar, var0, var0);
            var n = new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "n", new MethodSig(SigCode.METHOD_GENERIC, 1, VOID,
                    list()));
            var x = new GenericParamDef("X", Flags.GENERIC_NONE);
            x.bounds().add(faceOfVar);
            n.typeParams().add(x);
            box.methods().add(n);
            boxV = virtual(box, addOfVar);
            plainM = staticMethod(plain, new MethodSig(SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list()),
                    objectQ, countOfObject, mvar0, compareOfMvar, objectArray, objectQArray, objectQ);
            var w = new GenericParamDef("W", Flags.GENERIC_NONE);
            w.bounds().add(faceOfMvar);
            plainM.typeParams().add(w);
            plainV = virtual(plain, addOfObject);
            for (TypeDef type : new TypeDef[] {plain, face, box, base}) {
                module.types().add(type);
            }
        }

        private TypeRef typeRef(ModuleRef core, String name) {
            var ref = new TypeRef(core, "reflect.core", name);
            module.typeRefs().add(ref);
            return ref;
        }

        private TypeSpec spec(TypeSig type) {
            var spec = new TypeSpec(type);
            module.typeSpecs().add(spec);
            return spec;
        }

        private static TypeSig instance(TypeHandle type, TypeSig argument) {
            return new TypeSig.GenericInst(new TypeSig.Named(false, type), list(argument));
        }

        private MemberRef memberRef(TypeSpec parent, String name, MemberSig signature) {
            var ref = new MemberRef(parent, name, signature);
            module.memberRefs().add(ref);
            return ref;
        }

        // A static method with one local and the body: castclass, ldsfld, call.constrained of the type and the method,
        // nop and ret, a catch of the try over the first three, with its handler from nop to the end, and a frame at
        // the handler with a slot and a value of the stack.
        private static MethodDef staticMethod(TypeDef type, MethodSig signature, TypeHandle cast, FieldHandle field,
                TypeHandle constrained, MethodHandle bound, TypeHandle caught, TypeHandle slot, TypeHandle value) {
            var body = new MethodBody(1);
            body.locals().add(INT);
            body.code().add(new Instruction.Type(Opcode.CASTCLASS, cast));
            body.code().add(new Instruction.Field(Opcode.LDSFLD, field));
            body.code().add(new Instruction.Constrained(Opcode.CALL_CONSTRAINED, constrained, bound));
            body.code().add(new Instruction.Plain(Opcode.NOP));
            body.code().add(new Instruction.Plain(Opcode.RET));
            Label[] labels = new Label[4];
            int[] at = {0, 3, 3, 5};
            for (int i = 0; i < 4; i++) {
                labels[i] = new Label();
                labels[i].mark(body, at[i]);
            }
            body.regions().add(new Region(Flags.REGION_CATCH, labels[0], labels[1], labels[2], labels[3], caught));
            var frameAt = new Label();
            frameAt.mark(body, 3);
            body.frames().add(new Frame(frameAt, list(new Frame.VType(VerificationType.REF, slot)),
                    list(new Frame.VType(VerificationType.REF, value))));
            var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "m", signature);
            method.setBody(body);
            type.methods().add(method);
            return method;
        }

        private static MethodDef virtual(TypeDef type, MethodHandle overridden) {
            var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_VIRTUAL | Flags.METHOD_ABSTRACT, "v",
                    new MethodSig(0, 0, VOID, list()));
            method.overrides().add(overridden);
            type.methods().add(method);
            return method;
        }
    }

    // The token of a TypeSpec or MemberRef row of the written module, which the reader gives in row order.
    private static int token(ModuleDef read, Handle written) {
        if (written instanceof TypeSpec spec) {
            for (int i = 0; i < read.typeSpecs().size(); i++) {
                if (read.typeSpecs().get(i).qualifiedName().equals(spec.qualifiedName())) {
                    return (TableId.TYPE_SPEC << 24) | (i + 1);
                }
            }
        }
        var ref = (MemberRef) written;
        for (int i = 0; i < read.memberRefs().size(); i++) {
            MemberRef other = read.memberRefs().get(i);
            if (other.parent().qualifiedName().equals(ref.parent().qualifiedName()) && other.name().equals(ref.name())) {
                return (TableId.MEMBER_REF << 24) | (i + 1);
            }
        }
        throw new AssertionError("the module has no row of the handle");
    }

    // Replaces the nth token of the body that equals from with to, which has a ULEB128 of the same size, and
    // expects the reader to reject the file at it.
    private static void retarget(byte[] file, int body, int from, int to, int n, String message) throws Exception {
        byte[] old = uleb(from);
        byte[] replacement = uleb(to);
        int at = body;
        for (int found = 0; found < n; at++) {
            boolean equal = true;
            for (int i = 0; i < old.length && equal; i++) {
                equal = file[at + i] == old[i];
            }
            found += equal ? 1 : 0;
        }
        at--;
        byte[] patched = file;
        for (int i = 0; i < replacement.length; i++) {
            patched = patchByte(patched, at + i, replacement[i] & 0xFF);
        }
        rejected(patched, instructionOrToken(file, at), message);
    }

    // The reader reports a token of an instruction at the instruction, whose opcode is the byte before a token, and
    // the token of a region or a frame at the token; the tests patch only these.
    private static int instructionOrToken(byte[] file, int at) {
        int opcode = file[at - 1] & 0xFF;
        if (opcode == Opcode.CASTCLASS || opcode == Opcode.LDSFLD || opcode == Opcode.CALL_CONSTRAINED) {
            return at - 1;
        }
        // The second token of call.constrained follows the first, whose four bytes follow the opcode.
        return (file[at - 5] & 0xFF) == Opcode.CALL_CONSTRAINED ? at - 5 : at;
    }

    private static byte[] uleb(int value) {
        var sink = new ByteSink();
        sink.uleb(value);
        return sink.toByteArray();
    }

    private static void reject(byte[] file, int table, int row, int column, int value, String message) throws Exception {
        rejected(patch(file, table, row, column, value), columnOffset(file, table, row, column), message);
    }
}
