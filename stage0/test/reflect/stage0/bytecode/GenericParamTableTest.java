package reflect.stage0.bytecode;

import reflect.stage0.test.Test;

import static reflect.stage0.bytecode.TestModules.blobOffset;
import static reflect.stage0.bytecode.TestModules.column;
import static reflect.stage0.bytecode.TestModules.columnOffset;
import static reflect.stage0.bytecode.TestModules.list;
import static reflect.stage0.bytecode.TestModules.patch;
import static reflect.stage0.bytecode.TestModules.patchByte;
import static reflect.stage0.bytecode.TestModules.rejected;
import static reflect.stage0.bytecode.TestModules.roundTrip;
import static reflect.stage0.bytecode.TestModules.sectionOffset;
import static reflect.stage0.bytecode.TestModules.unwritable;
import static reflect.stage0.test.Assertions.assertEquals;
import static reflect.stage0.test.Assertions.assertTrue;

public final class GenericParamTableTest {
    private static final TypeSig VOID = new TypeSig.Primitive(SigCode.VOID);
    private static final TypeSig INT = new TypeSig.Primitive(SigCode.I32);
    private static final TypeSig VAR0 = new TypeSig.TypeVar(false, 0);
    private static final TypeSig VAR1 = new TypeSig.TypeVar(false, 1);
    private static final TypeSig MVAR0 = new TypeSig.TypeVar(true, 0);
    private static final TypeSig MVAR1 = new TypeSig.TypeVar(true, 1);
    private static final int PARAM = TableId.GENERIC_PARAM;
    private static final int CONSTRAINT = TableId.GENERIC_CONSTRAINT;

    @Test
    public static void typeParamsKeepTheRunsOfTheirOwners() throws Exception {
        byte[] file = roundTrip(generics());
        // a.Box, a.Pair and a.Plain are TypeDef rows 1 to 3, and Box::get, Box::keep, Pair::make, Pair::set and
        // Plain::m Method rows 1 to 5. The rows of the types come first: T of Box, K and V of Pair, then U of keep and
        // X of set.
        var rows = new StringBuilder();
        for (int row = 1; row <= 5; row++) {
            rows.append(Integer.toHexString(column(file, PARAM, row, 0))).append(' ').append(column(file, PARAM, row, 1))
                    .append(' ').append(column(file, PARAM, row, 3)).append("; ");
        }
        assertEquals("5000001 0 1; 5000002 0 0; 5000002 1 0; 9000002 0 0; 9000004 0 2; ", rows.toString());
        assertEquals("1 2 4", column(file, TableId.TYPE_DEF, 1, 9) + " " + column(file, TableId.TYPE_DEF, 2, 9) + " "
                + column(file, TableId.TYPE_DEF, 3, 9));
        assertEquals("4 4 5 5 6", column(file, TableId.METHOD, 1, 5) + " " + column(file, TableId.METHOD, 2, 5) + " "
                + column(file, TableId.METHOD, 3, 5) + " " + column(file, TableId.METHOD, 4, 5) + " "
                + column(file, TableId.METHOD, 5, 5));
        // reflect.core.Object and reflect.core.String are TypeRef rows 1 and 2, and reflect.core.String? TypeSpec row 1.
        var constraints = new StringBuilder();
        for (int row = 1; row <= 3; row++) {
            constraints.append(column(file, CONSTRAINT, row, 0)).append(' ')
                    .append(Integer.toHexString(column(file, CONSTRAINT, row, 1))).append("; ");
        }
        assertEquals("1 6000001; 3 6000001; 3 7000001; ", constraints.toString());
        ModuleDef read = ModuleReader.read(file);
        assertEquals("type a.Box<T class reflect.core.Object>; method a.Box::keep<U>;"
                + " type a.Pair<K, V reflect.core.Object reflect.core.String?>; method a.Pair::set<X struct>; ",
                typeParams(read));
        assertTrue(read.types().get(0).typeParams().get(0).bounds().get(0) == read.typeRefs().get(0));
        assertTrue(read.types().get(1).typeParams().get(1).bounds().get(1) == read.typeSpecs().get(0));
    }

    @Test
    public static void theWriterRejectsInvalidTypeParams() throws Exception {
        unwritable(box(new GenericParamDef("T", 3)), "type parameter T of type a.Box has the undefined kind 3 (BC-20)");
        unwritable(box(new GenericParamDef("", Flags.GENERIC_NONE)),
                "the GenericParam name is \"\", not an identifier (BC-11)");
        unwritable(box(new GenericParamDef("a.T", Flags.GENERIC_NONE)),
                "the GenericParam name is \"a.T\", not an identifier (BC-11)");
        unwritable(box(new GenericParamDef("T", Flags.GENERIC_NONE), new GenericParamDef("T", Flags.GENERIC_CLASS)),
                "type a.Box has two type parameters T (bytecode.md §3.1)");
        var t = new GenericParamDef("T", Flags.GENERIC_NONE);
        unwritable(box(t, t), "type parameter T of type a.Box belongs to two owners or appears twice");
        ModuleDef methodTwice = box();
        method(methodTwice, new GenericParamDef("U", 0), new GenericParamDef("U", 0));
        unwritable(methodTwice, "method a.Box::m has two type parameters U (bytecode.md §3.1)");
        ModuleDef shared = box(t);
        method(shared, t);
        unwritable(shared, "type parameter T of method a.Box::m belongs to two owners or appears twice");
        // A type parameter of a method may share the name of one of its type (bytecode.md §3.1).
        ModuleDef hidden = box(new GenericParamDef("T", Flags.GENERIC_NONE));
        method(hidden, new GenericParamDef("T", Flags.GENERIC_NONE));
        roundTrip(hidden);
    }

    @Test
    public static void theWriterChecksTheBounds() throws Exception {
        var core = new ModuleRef("reflect.core", 0);
        var object = new TypeRef(core, "reflect.core", "Object");
        var t = new GenericParamDef("T", Flags.GENERIC_NONE);
        t.bounds().add(object);
        unwritable(box(t), "a bound of type parameter T of type a.Box is reflect.core.Object, which the module does"
                + " not list");
        ModuleDef twice = box(t);
        twice.requires().add(core);
        twice.typeRefs().add(object);
        t.bounds().add(object);
        unwritable(twice, "type parameter T of type a.Box has the bound reflect.core.Object twice (BC-24)");
    }

    @Test
    public static void signaturesNameTheTypeParamsInScope() throws Exception {
        unwritable(boxField(VAR1), "field a.Box::f: VAR 1 names no type parameter of the type (BC-03)");
        roundTrip(boxField(VAR0));
        unwritable(boxMethod(new MethodSig(0, 0, VAR1, list()), 0),
                "method a.Box::m: VAR 1 names no type parameter of the type (BC-03)");
        roundTrip(boxMethod(new MethodSig(0, 0, VAR0, list()), 0));
        unwritable(boxMethod(new MethodSig(SigCode.METHOD_GENERIC, 1, MVAR1, list()), 1),
                "method a.Box::m: MVAR 1 names no type parameter of the method (BC-03)");
        unwritable(boxMethod(new MethodSig(SigCode.METHOD_GENERIC, 2, VOID, list()), 1),
                "method a.Box::m: the signature has 2 type parameters, but the method has 1 GenericParam rows (BC-24)");
        unwritable(boxMethod(new MethodSig(0, 0, VOID, list()), 1),
                "method a.Box::m: the signature has 0 type parameters, but the method has 1 GenericParam rows (BC-24)");
        roundTrip(boxMethod(new MethodSig(SigCode.METHOD_GENERIC, 2, MVAR1, list()), 2));
        // The locals of a body see the type parameters of its type and its method.
        unwritable(boxBody(new MethodSig(SigCode.METHOD_STATIC, 0, VOID, list()), 0, MVAR0),
                "method a.Box::m: locals: MVAR 0 names no type parameter of the method (BC-03)");
        unwritable(boxBody(new MethodSig(SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list()), 1, VAR1),
                "method a.Box::m: locals: VAR 1 names no type parameter of the type (BC-03)");
        roundTrip(boxBody(new MethodSig(SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1, VOID, list()), 1, MVAR0, VAR0));
    }

    @Test
    public static void aGenericTypeOfTheModuleTakesOneArgumentPerTypeParam() throws Exception {
        ModuleDef module = box(new GenericParamDef("T", 0));
        TypeDef box = module.types().get(0);
        var named = new TypeSig.Named(false, box);
        box.fields().add(new FieldDef(0, "f", new TypeSig.GenericInst(named, list(INT, INT))));
        unwritable(module, "field a.Box::f: GENERICINST gives a.Box 2 type arguments, but it has 1 type parameters (BC-03)");
        box.fields().set(0, new FieldDef(0, "f", named));
        unwritable(module, "field a.Box::f: a.Box has type parameters, so only GENERICINST names it (BC-03)");
        box.fields().set(0, new FieldDef(0, "f", new TypeSig.GenericInst(named, list(VAR0))));
        roundTrip(module);
        module.typeSpecs().add(new TypeSpec(new TypeSig.GenericInst(named, list(INT, INT))));
        unwritable(module, "TypeSpec a.Box<reflect.core.Int32, reflect.core.Int32>: GENERICINST gives a.Box 2 type"
                + " arguments, but it has 1 type parameters (BC-03)");
        module.typeSpecs().set(0, new TypeSpec(new TypeSig.GenericInst(named, list(INT))));
        roundTrip(module);
    }

    @Test
    public static void theReaderRejectsInvalidGenericParamRows() throws Exception {
        byte[] file = ModuleWriter.write(generics());
        reject(file, PARAM, 1, 0, 0x05000002, "the GenericParam row is in the run of type a.Box, so its owner is"
                + " 0x5000001 (BC-11)");
        reject(file, PARAM, 4, 0, 0x09000001, "the GenericParam row is in the run of method a.Box::keep, so its owner"
                + " is 0x9000002 (BC-11)");
        reject(file, PARAM, 3, 1, 0, "the GenericParam row is type parameter 1 of type a.Pair, so its index is 1 (BC-11)");
        reject(file, PARAM, 5, 3, 3, "GenericParam kind 0x3 is not defined (BC-20)");
        reject(file, PARAM, 3, 2, column(file, PARAM, 2, 2), "type a.Pair has two type parameters K"
                + " (bytecode.md §3.1)");
        reject(file, PARAM, 1, 2, 0, "the GenericParam name is \"\", not an identifier (BC-11)");
        // The runs of the methods follow those of the types: with the run of a.Plain at row 3, V is in it.
        reject(file, TableId.TYPE_DEF, 3, 9, 3, "the GenericParam row is in the run of type a.Plain, so its owner is"
                + " 0x5000003 (BC-11)", columnOffset(file, PARAM, 3, 0));
        reject(file, TableId.METHOD, 1, 5, 7, "the run of GenericParam rows starts at row 7, outside rows 4 to 6 (BC-11)");
        // U in the run of Box::get, whose signature has no type parameters.
        rejected(patch(patch(file, PARAM, 4, 0, 0x09000001), TableId.METHOD, 2, 5, 5),
                columnOffset(file, TableId.METHOD, 1, 5),
                "the signature has 0 type parameters, but the method has 1 GenericParam rows (BC-24)");
    }

    @Test
    public static void theReaderRejectsInvalidGenericConstraintRows() throws Exception {
        byte[] file = ModuleWriter.write(generics());
        // The rows are T reflect.core.Object, V reflect.core.Object and V reflect.core.String?.
        reject(file, CONSTRAINT, 3, 1, 0x06000001, "two GenericConstraint rows have equal keys (BC-24)",
                columnOffset(file, CONSTRAINT, 3, 0));
        reject(file, CONSTRAINT, 3, 1, 0x05000001, "the GenericConstraint rows are not sorted by parameter and bound"
                + " (BC-24)", columnOffset(file, CONSTRAINT, 3, 0));
        reject(file, CONSTRAINT, 3, 0, 1, "the GenericConstraint rows are not sorted by parameter and bound (BC-24)");
        reject(file, CONSTRAINT, 1, 0, 0, "row 0 of table 0xB does not exist");
        reject(file, CONSTRAINT, 1, 0, 6, "row 6 of table 0xB does not exist");
        reject(file, CONSTRAINT, 1, 1, 0x08000001, "token 0x8000001 does not name a TypeDef, TypeRef or TypeSpec row");
        reject(file, CONSTRAINT, 1, 1, 0x07000002, "token 0x7000002 names row 2 of table 0x7, which does not exist");
    }

    @Test
    public static void theReaderChecksTheTypeParamsInScope() throws Exception {
        byte[] file = ModuleWriter.write(generics());
        // Box::item is 20 13 00, Pair::second 20 13 01, and Box::keep 21 03 01 01 01 14 00. A heap holds each
        // entry once, so a patch gives a blob that the heap does not hold.
        int item = blobOffset(file, TableId.FIELD, 1, 2);
        rejected(patchByte(file, item + 2, 0x02), item, "VAR 2 names no type parameter of the type (BC-03)");
        int second = blobOffset(file, TableId.FIELD, 3, 2);
        rejected(patchByte(file, second + 2, 0x02), second, "VAR 2 names no type parameter of the type (BC-03)");
        int keep = blobOffset(file, TableId.METHOD, 2, 2);
        rejected(patchByte(file, keep + 6, 0x01), keep, "MVAR 1 names no type parameter of the method (BC-03)");
        // The locals of keep are 22 02 14 00 13 00.
        int locals = find(file, sectionOffset(file, SectionId.BLOBS), 0x22, 0x02, 0x14, 0x00, 0x13, 0x00);
        rejected(patchByte(file, locals + 3, 0x01), locals, "MVAR 1 names no type parameter of the method (BC-03)");
        rejected(patchByte(file, locals + 5, 0x01), locals, "VAR 1 names no type parameter of the type (BC-03)");
        // The reader knows the type parameters of a.A<T> when it reads the signature of its field.
        assertEquals(VAR0, ModuleReader.read(fieldFile(0x20, 0x13, 0x00)).types().get(0).fields().get(0).type());
        fieldRejected("GENERICINST gives a.A 2 type arguments, but it has 1 type parameters (BC-03)",
                0x20, 0x12, 0x10, 0x81, 0x80, 0x80, 0x28, 0x02, 0x08, 0x08);
        fieldRejected("a.A has type parameters, so only GENERICINST names it (BC-03)", 0x20, 0x10, 0x81, 0x80, 0x80, 0x28);
    }

    // a.Box<T extends class & reflect.core.Object>, with the field !0 item, the abstract method !0 get() and the
    // static method keep<U>(!!0 u), whose locals are !!0 and !0; a.Pair<K, V extends reflect.core.String? &
    // reflect.core.Object>, with the fields !0 first and !1 second, the static method make(), whose local is !1, and
    // the abstract method set<X extends struct>(!1 v); and a.Plain with the abstract method m(). The types, the
    // TypeRefs and the bounds come out of order.
    static ModuleDef generics() {
        var module = new ModuleDef("a", 0, 0, 0);
        var core = new ModuleRef("reflect.core", 0);
        module.requires().add(core);
        var object = new TypeRef(core, "reflect.core", "Object");
        var string = new TypeRef(core, "reflect.core", "String");
        module.typeRefs().add(string);
        module.typeRefs().add(object);
        var nullableString = new TypeSpec(new TypeSig.NullableRef(new TypeSig.Named(false, string)));
        module.typeSpecs().add(nullableString);
        var box = new TypeDef("a", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        var pair = new TypeDef("a", "Pair", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        var plain = new TypeDef("a", "Plain", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        box.typeParams().add(param("T", Flags.GENERIC_CLASS, object));
        pair.typeParams().add(param("K", Flags.GENERIC_NONE));
        pair.typeParams().add(param("V", Flags.GENERIC_NONE, nullableString, object));
        box.fields().add(new FieldDef(Flags.PUBLIC, "item", VAR0));
        box.methods().add(new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "get", new MethodSig(0, 0, VAR0, list())));
        var keep = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "keep", new MethodSig(SigCode.METHOD_STATIC
                | SigCode.METHOD_GENERIC, 1, VOID, list(MVAR0)));
        keep.params().add(new ParamDef(0, "u"));
        keep.typeParams().add(param("U", Flags.GENERIC_NONE));
        keep.setBody(body(MVAR0, VAR0));
        box.methods().add(keep);
        pair.fields().add(new FieldDef(Flags.PUBLIC, "first", VAR0));
        pair.fields().add(new FieldDef(Flags.PUBLIC, "second", VAR1));
        var make = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "make", new MethodSig(SigCode.METHOD_STATIC, 0, VOID,
                list()));
        make.setBody(body(VAR1));
        pair.methods().add(make);
        var set = new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "set", new MethodSig(SigCode.METHOD_GENERIC, 1, VOID,
                list(VAR1)));
        set.params().add(new ParamDef(0, "v"));
        set.typeParams().add(param("X", Flags.GENERIC_STRUCT));
        pair.methods().add(set);
        plain.methods().add(new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "m", new MethodSig(0, 0, VOID, list())));
        module.types().add(plain);
        module.types().add(pair);
        module.types().add(box);
        return module;
    }

    private static GenericParamDef param(String name, int kind, TypeHandle... bounds) {
        var param = new GenericParamDef(name, kind);
        for (TypeHandle bound : bounds) {
            param.bounds().add(bound);
        }
        return param;
    }

    // A body of ret with these locals.
    private static MethodBody body(TypeSig... locals) {
        var body = new MethodBody(0);
        for (TypeSig local : locals) {
            body.locals().add(local);
        }
        body.code().add(new Instruction.Plain(Opcode.RET));
        return body;
    }

    // The module a with the class a.Box of these type parameters.
    private static ModuleDef box(GenericParamDef... params) {
        var module = new ModuleDef("a", 0, 0, 0);
        var box = new TypeDef("a", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        for (GenericParamDef param : params) {
            box.typeParams().add(param);
        }
        module.types().add(box);
        return module;
    }

    // An abstract method void m() of a.Box with these type parameters, added to the module.
    private static MethodDef method(ModuleDef module, GenericParamDef... params) {
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "m", new MethodSig(params.length == 0 ? 0
                : SigCode.METHOD_GENERIC, params.length, VOID, list()));
        for (GenericParamDef param : params) {
            method.typeParams().add(param);
        }
        module.types().get(0).methods().add(method);
        return method;
    }

    // a.Box<T> with the field f of this type.
    private static ModuleDef boxField(TypeSig type) {
        ModuleDef module = box(new GenericParamDef("T", Flags.GENERIC_NONE));
        module.types().get(0).fields().add(new FieldDef(0, "f", type));
        return module;
    }

    // a.Box<T> with the abstract method m of this signature and this many type parameters, U0 and up.
    private static ModuleDef boxMethod(MethodSig signature, int typeParams) {
        ModuleDef module = box(new GenericParamDef("T", Flags.GENERIC_NONE));
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "m", signature);
        for (int i = 0; i < typeParams; i++) {
            method.typeParams().add(new GenericParamDef("U" + i, Flags.GENERIC_NONE));
        }
        module.types().get(0).methods().add(method);
        return module;
    }

    // a.Box<T> with the static method m of this signature, this many type parameters and a body with these locals.
    private static ModuleDef boxBody(MethodSig signature, int typeParams, TypeSig... locals) {
        ModuleDef module = box(new GenericParamDef("T", Flags.GENERIC_NONE));
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_STATIC, "m", signature);
        for (int i = 0; i < typeParams; i++) {
            method.typeParams().add(new GenericParamDef("U" + i, Flags.GENERIC_NONE));
        }
        method.setBody(body(locals));
        module.types().get(0).methods().add(method);
        return module;
    }

    // A module m whose type a.A<T> has the field f with this signature.
    private static byte[] fieldFile(int... signature) throws ModuleFormatException {
        var idents = new HeapWriter(SectionId.IDENTS);
        int module = idents.ident("m");
        int type = idents.ident("A");
        int namespace = idents.ident("a");
        int field = idents.ident("f");
        int param = idents.ident("T");
        var blobs = new ByteSink();
        blobs.u8(0);
        blobs.uleb(signature.length);
        for (int b : signature) {
            blobs.u8(b);
        }
        byte[] tables = new TestModules.Tables()
                .rows(TableId.MODULE, module, 0, 0, 0, 0, 0)
                .rows(TableId.TYPE_DEF, type, namespace, Flags.KIND_CLASS, 0, 0, 0, 0, 1, 1, 1)
                .rows(TableId.FIELD, 0, field, 1)
                .rows(PARAM, 0x05000001, 0, param, Flags.GENERIC_NONE)
                .bytes();
        return TestModules.file(idents.toByteArray(), tables, new Section(SectionId.BLOBS, blobs.toByteArray()));
    }

    // Expects the reader to reject the field signature of fieldFile at its first byte.
    private static void fieldRejected(String message, int... signature) throws ModuleFormatException {
        byte[] file = fieldFile(signature);
        rejected(file, sectionOffset(file, SectionId.BLOBS) + 1 + Leb128.sizeUnsigned(signature.length), message);
    }

    // The file offset of the first run of these bytes from the offset.
    private static int find(byte[] file, int from, int... bytes) {
        for (int at = from; at + bytes.length <= file.length; at++) {
            boolean equal = true;
            for (int i = 0; i < bytes.length && equal; i++) {
                equal = (file[at + i] & 0xFF) == bytes[i];
            }
            if (equal) {
                return at;
            }
        }
        throw new AssertionError("the file does not hold the bytes");
    }

    // Each owner of type parameters with its type parameters, each with its kind and its bounds in row order.
    private static String typeParams(ModuleDef module) {
        var text = new StringBuilder();
        for (TypeDef type : module.types()) {
            describe(text, "type " + type.qualifiedName(), type.typeParams());
            for (MethodDef method : type.methods()) {
                describe(text, "method " + type.qualifiedName() + "::" + method.name(), method.typeParams());
            }
        }
        return text.toString();
    }

    private static void describe(StringBuilder text, String owner, reflect.stage0.lib.List<GenericParamDef> params) {
        if (params.isEmpty()) {
            return;
        }
        String[] kinds = {"", " class", " struct"};
        text.append(owner).append('<');
        for (int i = 0; i < params.size(); i++) {
            GenericParamDef param = params.get(i);
            text.append(i == 0 ? "" : ", ").append(param.name()).append(kinds[param.kind()]);
            for (TypeHandle bound : param.bounds()) {
                text.append(' ').append(bound.qualifiedName());
            }
        }
        text.append(">; ");
    }

    private static void reject(byte[] file, int table, int row, int column, int value, String message) throws Exception {
        reject(file, table, row, column, value, message, columnOffset(file, table, row, column));
    }

    private static void reject(byte[] file, int table, int row, int column, int value, String message, int at)
            throws Exception {
        rejected(patch(file, table, row, column, value), at, message);
    }
}
