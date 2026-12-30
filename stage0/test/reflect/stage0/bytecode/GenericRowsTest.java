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

public final class GenericRowsTest {
    private static final TypeSig VOID = new TypeSig.Primitive(SigCode.VOID);
    private static final TypeSig INT = new TypeSig.Primitive(SigCode.I32);
    private static final String BOX = "a.Box has type parameters, so only an instantiation names it (bytecode.md §3.1)";
    private static final String FACE = "a.Face has type parameters, so only an instantiation names it"
            + " (bytecode.md §3.1)";
    private static final String MEMBER = " belongs to a type with type parameters, so only a MemberRef of an instantiation"
            + " names it (bytecode.md §3.1)";
    private static final String MAIN = "the main class a.Box has type parameters, but VM-12 runs main without type"
            + " arguments (bytecode.md §3.1)";
    // a.Box, a.Face and a.Plain are TypeDef rows 1 to 3; Box::count is Field row 1; Box::make, Box::v, Plain::m and
    // Plain::v are Method rows 1 to 4.
    private static final int BOX_ROW = (TableId.TYPE_DEF << 24) | 1;
    private static final int FACE_ROW = (TableId.TYPE_DEF << 24) | 2;
    private static final int COUNT_ROW = (TableId.FIELD << 24) | 1;
    private static final int MAKE_ROW = (TableId.METHOD << 24) | 1;
    private static final int V_ROW = (TableId.METHOD << 24) | 2;

    @Test
    public static void everyUseNamesAnInstantiation() throws Exception {
        roundTrip(new Uses().module);
    }

    @Test
    public static void theWriterRejectsTheRowOfAGenericTypeInAUse() {
        var uses = new Uses();
        uses.plain.setBase(uses.box);
        unwritable(uses.module, "the base type of a.Plain: " + BOX);
        uses = new Uses();
        uses.plain.interfaces().set(0, uses.face);
        unwritable(uses.module, "an interface of a.Plain: " + FACE);
        uses = new Uses();
        uses.plainM.typeParams().get(0).bounds().set(0, uses.face);
        unwritable(uses.module, "a bound of type parameter W of method a.Plain::m: " + FACE);
        uses = new Uses();
        uses.module.setMain(uses.box);
        unwritable(uses.module, MAIN);
        String owner = "method a.Plain::m: ";
        uses = new Uses();
        uses.body().code().set(0, new Instruction.Type(Opcode.CASTCLASS, uses.box));
        unwritable(uses.module, owner + "instruction 0: " + BOX);
        uses = new Uses();
        uses.body().code().set(3, new Instruction.Constrained(Opcode.CALL_CONSTRAINED, uses.box, uses.vOfInt));
        unwritable(uses.module, owner + "instruction 3: " + BOX);
        uses = new Uses();
        Region region = uses.body().regions().get(0);
        uses.body().regions().set(0, new Region(region.kind(), region.tryStart(), region.tryEnd(), region.handlerStart(),
                region.handlerEnd(), uses.box));
        unwritable(uses.module, owner + "region 0: " + BOX);
        uses = new Uses();
        uses.body().frames().get(0).slots().set(0, new Frame.VType(VerificationType.REF, uses.box));
        unwritable(uses.module, owner + "frame 0: " + BOX);
        uses = new Uses();
        uses.body().frames().get(0).stack().set(0, new Frame.VType(VerificationType.REF, uses.box));
        unwritable(uses.module, owner + "frame 0: " + BOX);
    }

    @Test
    public static void theWriterRejectsTheRowOfAMemberOfAGenericTypeInAUse() {
        String owner = "method a.Plain::m: ";
        var uses = new Uses();
        uses.body().code().set(1, new Instruction.Field(Opcode.LDSFLD, uses.count));
        unwritable(uses.module, owner + "instruction 1: field a.Box::count" + MEMBER);
        uses = new Uses();
        uses.body().code().set(2, new Instruction.Method(Opcode.CALL, uses.make));
        unwritable(uses.module, owner + "instruction 2: method a.Box::make" + MEMBER);
        uses = new Uses();
        uses.body().code().set(3, new Instruction.Constrained(Opcode.CALL_CONSTRAINED, uses.boxOfInt, uses.boxV));
        unwritable(uses.module, owner + "instruction 3: method a.Box::v" + MEMBER);
        uses = new Uses();
        uses.plainV.overrides().set(0, uses.boxV);
        unwritable(uses.module, "method a.Plain::v overrides method a.Box::v: method a.Box::v" + MEMBER);
    }

    @Test
    public static void theReaderRejectsTheRowOfAGenericTypeInAUse() throws Exception {
        byte[] file = roundTrip(new Uses().module);
        reject(file, TableId.TYPE_DEF, 3, 4, BOX_ROW, BOX);
        // One InterfaceImpl row, a.Plain a.Face<int>, and one GenericConstraint row, W a.Face<!!0>.
        reject(file, TableId.INTERFACE_IMPL, 1, 1, FACE_ROW, FACE);
        reject(file, TableId.GENERIC_CONSTRAINT, 1, 1, FACE_ROW, FACE);
        reject(file, TableId.MODULE, 1, 5, 1, MAIN);
        // In the body of Plain::m, a.Box<int> is the type of castclass, the first token of call.constrained, the type
        // of the catch and the type of the slot and of the value of the frame; the reader reports an instruction at
        // its opcode, and the token of a region or a frame at the token.
        ModuleDef read = ModuleReader.read(file);
        int boxOfInt = token(read, "a.Box<reflect.core.Int32>");
        retarget(file, boxOfInt, BOX_ROW, 1, 1, BOX);
        retarget(file, boxOfInt, BOX_ROW, 2, 1, BOX);
        retarget(file, boxOfInt, BOX_ROW, 3, 0, BOX);
        retarget(file, boxOfInt, BOX_ROW, 4, 0, BOX);
        retarget(file, boxOfInt, BOX_ROW, 5, 0, BOX);
    }

    @Test
    public static void theReaderRejectsTheRowOfAMemberOfAGenericTypeInAUse() throws Exception {
        byte[] file = roundTrip(new Uses().module);
        ModuleDef read = ModuleReader.read(file);
        retarget(file, token(read, "count"), COUNT_ROW, 1, 1, "field a.Box::count" + MEMBER);
        retarget(file, token(read, "make"), MAKE_ROW, 1, 1, "method a.Box::make" + MEMBER);
        // The second token of call.constrained follows the opcode and the four bytes of the first.
        retarget(file, token(read, "v"), V_ROW, 1, 5, "method a.Box::v" + MEMBER);
        // One Override row: Plain::v over a.Box<int>::v.
        reject(file, TableId.OVERRIDE, 1, 2, V_ROW, "method a.Box::v" + MEMBER);
    }

    @Test
    public static void theWriterFindsTheMemberOfAnInstantiationInItsType() {
        // The MemberRef rows of a.Box<int> name a.Box::count, a.Box::make and a.Box::v with their signatures
        // (bytecode.md §3.1).
        String owner = "MemberRef a.Box<reflect.core.Int32>::";
        var uses = new Uses();
        uses.memberRef("itme", new FieldSig(INT));
        unwritable(uses.module, owner + "itme: the module defines no field a.Box::itme of this type"
                + " (bytecode.md §3.1)");
        uses = new Uses();
        uses.memberRef("count", new FieldSig(new TypeSig.TypeVar(false, 0)));
        unwritable(uses.module, owner + "count: the module defines no field a.Box::count of this type"
                + " (bytecode.md §3.1)");
        uses = new Uses();
        uses.memberRef("make", new MethodSig(0, 0, VOID, list()));
        unwritable(uses.module, owner + "make: the module defines no method a.Box::make with this signature"
                + " (bytecode.md §3.1)");
        uses = new Uses();
        uses.memberRef("count", new MethodSig(SigCode.METHOD_STATIC, 0, INT, list()));
        unwritable(uses.module, owner + "count: the module defines no method a.Box::count with this signature"
                + " (bytecode.md §3.1)");
    }

    @Test
    public static void theReaderFindsTheMemberOfAnInstantiationInItsType() throws Exception {
        byte[] file = roundTrip(new Uses().module);
        // The MemberRef rows are count, make and v of a.Box<int>; the name of a.Box, TypeDef row 1, keeps them sorted.
        reject(file, TableId.MEMBER_REF, 1, 1, column(file, TableId.TYPE_DEF, 1, 0),
                "the module defines no field a.Box::Box of this type (bytecode.md §3.1)");
        rejected(patch(file, TableId.MEMBER_REF, 2, 2, column(file, TableId.MEMBER_REF, 3, 2)),
                columnOffset(file, TableId.MEMBER_REF, 2, 1), "the module defines no method a.Box::make with this signature"
                + " (bytecode.md §3.1)");
    }

    /**
     * The module a: the class a.Box<T> with a static field count, a static method make and an abstract method v,
     * the interface a.Face<F>, and the abstract class a.Plain, the main class, which extends a.Box<int> and implements
     * a.Face<int>. Plain::m<W extends a.Face<!!0>> is static, with one local, and Plain::v overrides a.Box<int>::v.
     */
    private static final class Uses {
        final ModuleDef module = new ModuleDef("a", 0, 0, 0);
        final TypeDef box = new TypeDef("a", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        final TypeDef face = new TypeDef("a", "Face", Flags.KIND_INTERFACE, Flags.PUBLIC, 0, null);
        final TypeDef plain = new TypeDef("a", "Plain", Flags.KIND_CLASS, Flags.PUBLIC | Flags.TYPE_ABSTRACT, 0, null);
        final TypeSpec boxOfInt;
        final FieldDef count = new FieldDef(Flags.PUBLIC | Flags.FIELD_STATIC, "count", INT);
        final MethodDef make = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "make",
                new MethodSig(SigCode.METHOD_STATIC, 0, VOID, list()));
        final MethodDef boxV = virtual();
        final MemberRef vOfInt;
        final MethodDef plainM;
        final MethodDef plainV = virtual();

        Uses() {
            module.requires().add(new ModuleRef("reflect.core", 0));
            box.typeParams().add(new GenericParamDef("T", Flags.GENERIC_NONE));
            face.typeParams().add(new GenericParamDef("F", Flags.GENERIC_NONE));
            boxOfInt = spec(instance(box, INT));
            TypeSpec faceOfInt = spec(instance(face, INT));
            TypeSpec faceOfMvar = spec(instance(face, new TypeSig.TypeVar(true, 0)));
            MemberRef countOfInt = memberRef("count", new FieldSig(INT));
            MemberRef makeOfInt = memberRef("make", make.signature());
            vOfInt = memberRef("v", boxV.signature());
            box.fields().add(count);
            var makeBody = new MethodBody(0);
            makeBody.code().add(new Instruction.Plain(Opcode.RET));
            make.setBody(makeBody);
            box.methods().add(make);
            box.methods().add(boxV);
            plain.setBase(boxOfInt);
            plain.interfaces().add(faceOfInt);
            plainM = staticMethod(countOfInt, makeOfInt);
            var w = new GenericParamDef("W", Flags.GENERIC_NONE);
            w.bounds().add(faceOfMvar);
            plainM.typeParams().add(w);
            plain.methods().add(plainM);
            plainV.overrides().add(vOfInt);
            plain.methods().add(plainV);
            for (TypeDef type : new TypeDef[] {plain, face, box}) {
                module.types().add(type);
            }
            module.setMain(plain);
        }

        MethodBody body() {
            MethodBody body = plainM.body();
            if (body == null) {
                throw new AssertionError("a.Plain::m has a body");
            }
            return body;
        }

        private TypeSpec spec(TypeSig type) {
            var spec = new TypeSpec(type);
            module.typeSpecs().add(spec);
            return spec;
        }

        private static TypeSig instance(TypeDef type, TypeSig argument) {
            return new TypeSig.GenericInst(new TypeSig.Named(false, type), list(argument));
        }

        private MemberRef memberRef(String name, MemberSig signature) {
            var ref = new MemberRef(boxOfInt, name, signature);
            module.memberRefs().add(ref);
            return ref;
        }

        private static MethodDef virtual() {
            return new MethodDef(Flags.PUBLIC | Flags.METHOD_VIRTUAL | Flags.METHOD_ABSTRACT, "v",
                    new MethodSig(0, 0, VOID, list()));
        }

        // The body castclass a.Box<int>, ldsfld of count, call of make, call.constrained a.Box<int> a.Box<int>::v, nop
        // and ret, a catch of a.Box<int> over the first four with its handler from nop to the end, and a frame at the
        // handler with a slot and a value of a.Box<int>.
        private MethodDef staticMethod(FieldHandle field, MethodHandle called) {
            var body = new MethodBody(1);
            body.locals().add(INT);
            body.code().add(new Instruction.Type(Opcode.CASTCLASS, boxOfInt));
            body.code().add(new Instruction.Field(Opcode.LDSFLD, field));
            body.code().add(new Instruction.Method(Opcode.CALL, called));
            body.code().add(new Instruction.Constrained(Opcode.CALL_CONSTRAINED, boxOfInt, vOfInt));
            body.code().add(new Instruction.Plain(Opcode.NOP));
            body.code().add(new Instruction.Plain(Opcode.RET));
            Label[] labels = new Label[4];
            int[] at = {0, 4, 4, 6};
            for (int i = 0; i < 4; i++) {
                labels[i] = new Label();
                labels[i].mark(body, at[i]);
            }
            body.regions().add(new Region(Flags.REGION_CATCH, labels[0], labels[1], labels[2], labels[3], boxOfInt));
            var frameAt = new Label();
            frameAt.mark(body, 4);
            body.frames().add(new Frame(frameAt, list(new Frame.VType(VerificationType.REF, boxOfInt)),
                    list(new Frame.VType(VerificationType.REF, boxOfInt))));
            var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "m",
                    new MethodSig(SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list()));
            method.setBody(body);
            return method;
        }
    }

    // The token of the TypeSpec row of this type, or of the MemberRef row of this name, in the written module.
    private static int token(ModuleDef read, String name) {
        for (int i = 0; i < read.typeSpecs().size(); i++) {
            if (read.typeSpecs().get(i).qualifiedName().equals(name)) {
                return (TableId.TYPE_SPEC << 24) | (i + 1);
            }
        }
        for (int i = 0; i < read.memberRefs().size(); i++) {
            if (read.memberRefs().get(i).name().equals(name)) {
                return (TableId.MEMBER_REF << 24) | (i + 1);
            }
        }
        throw new AssertionError("the module has no row " + name);
    }

    // Replaces the nth token of the body of Plain::m that equals from with to, which has a ULEB128 of the same
    // size, and expects the reader to reject the file this many bytes before the token.
    private static void retarget(byte[] file, int from, int to, int n, int before, String message) throws Exception {
        byte[] old = uleb(from);
        byte[] replacement = uleb(to);
        if (old.length != replacement.length) {
            throw new AssertionError("the tokens have ULEB128s of different sizes");
        }
        int at = sectionOffset(file, SectionId.CODE) + column(file, TableId.METHOD, 3, 3);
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
        rejected(patched, at - before, message);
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
