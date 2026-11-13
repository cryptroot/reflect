package reflect.stage0.bytecode;

import reflect.stage0.test.Test;

import static reflect.stage0.bytecode.TestModules.assemble;
import static reflect.stage0.test.Assertions.assertEquals;
import static reflect.stage0.test.Assertions.assertThrows;

public final class DisassemblerTest {
    @Test
    public static void moduleDirectivesFollowTheOrderOfTheBinary() throws Exception {
        String text = ".module demo 0.1.2\n"
                + ".requires transitive static reflect.io\n"
                + ".requires reflect.core\n"
                + ".requires @static\n"
                + ".exports demo.zoo to demo.tests, demo.app\n"
                + ".opens demo.zoo\n"
                + ".exports demo\n"
                + ".unsafe\n"
                + ".section 0x80000007 hex \"01\"\n"
                + ".section 0x80000002 hex \"00fF\"\n"
                + ".main demo.zoo.Zoo\n"
                + ".class public final demo.zoo.Zoo {\n"
                + "}\n";
        // The Module row, the header flag, the ModuleRef and Export rows in row order, then the sections by ID.
        assertEquals(".module demo 0.1.2\n"
                + ".unsafe\n"
                + ".main demo.zoo.Zoo\n"
                + ".requires reflect.core\n"
                + ".requires transitive static reflect.io\n"
                + ".requires @static\n"
                + ".exports demo\n"
                + ".exports demo.zoo to demo.app\n"
                + ".exports demo.zoo to demo.tests\n"
                + ".opens demo.zoo\n"
                + "\n"
                + ".class public final demo.zoo.Zoo {\n"
                + "}\n"
                + "\n"
                + ".section 0x80000002 hex \"00FF\"\n"
                + ".section 0x80000007 hex \"01\"\n", roundTrip(text));
        assertEquals(".module m 4294967295.0.1\n", roundTrip(".module m 4294967295.0.1"));
    }

    @Test
    public static void typeNamesTakeBracketsWhereTheNameAloneMeansAnotherType() throws Exception {
        String text = ".module demo 1.0.0\n"
                + ".requires reflect.core\n"
                + ".requires other\n"
                + ".class public abstract demo.zoo.Animal extends reflect.core.Object implements reflect.core.Comparable,"
                + " demo.zoo.Named {\n"
                + "    .class public enum Kind : ubyte {\n"
                + "    }\n"
                + "    .class private ref struct @record {\n"
                + "    }\n"
                + "}\n"
                + ".class public interface demo.zoo.Named {\n"
                + "}\n"
                + ".class sealed protected abstract record struct demo.Pair {\n"
                + "}\n"
                + ".class annotation demo.Tag {\n"
                + "}\n"
                + ".class @int extends [other]Global {\n"
                + "}\n"
                + ".class @final {\n"
                + "}\n"
                + ".class reflect.core.Thing extends [reflect.core]reflect.core.Thing {\n"
                + "}\n"
                + ".class public reflect.core.Int32 {\n"
                + "}\n"
                + ".class demo.Box extends [reflect.core]reflect.core.Int32 {\n"
                + "}\n"
                + ".class demo.User extends [demo]reflect.core.Int32 {\n"
                + "}\n"
                + ".class demo.Nested extends [other]x.Y/Z {\n"
                + "}\n"
                + ".typeref [other]a.B/C\n"
                + ".typeref reflect.core.String\n";
        // Global and nested types sort first, by name; a TypeDef token comes before a TypeRef token. Brackets
        // stand where the prefix rule gives another module or none, where the module defines a type of the name,
        // and before the struct of a primitive, with the module's own name for its own struct (Q76, Q81). Without
        // its @, the global type final would read as a flag (Q82).
        assertEquals(".module demo 1.0.0\n"
                + ".requires other\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class @final {\n"
                + "}\n"
                + "\n"
                + ".class @int extends [other]Global {\n"
                + "}\n"
                + "\n"
                + ".class demo.Box extends [reflect.core]reflect.core.Int32 {\n"
                + "}\n"
                + "\n"
                + ".class demo.Nested extends [other]x.Y/Z {\n"
                + "}\n"
                + "\n"
                + ".class protected abstract sealed record struct demo.Pair {\n"
                + "}\n"
                + "\n"
                + ".class annotation demo.Tag {\n"
                + "}\n"
                + "\n"
                + ".class demo.User extends [demo]reflect.core.Int32 {\n"
                + "}\n"
                + "\n"
                + ".class public abstract demo.zoo.Animal extends reflect.core.Object implements demo.zoo.Named,"
                + " reflect.core.Comparable {\n"
                + "    .class public enum Kind : reflect.core.UInt8 {\n"
                + "    }\n"
                + "    .class private ref struct @record {\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public interface demo.zoo.Named {\n"
                + "}\n"
                + "\n"
                + ".class public reflect.core.Int32 {\n"
                + "}\n"
                + "\n"
                + ".class reflect.core.Thing extends [reflect.core]reflect.core.Thing {\n"
                + "}\n"
                + "\n"
                + ".typeref reflect.core.String\n"
                + ".typeref [other]a.B/C\n", roundTrip(text));
        // Without a type of its name in the module, the struct of a primitive still takes its brackets.
        String struct = ".module m 0.0.0\n.requires reflect.core\n\n.class a.B extends [reflect.core]reflect.core.Int32 {\n}\n";
        assertEquals(struct, roundTrip(struct));
    }

    @Test
    public static void membersAndSignaturesTakeTheirFullForm() throws Exception {
        String text = ".module demo 1.0.0\n"
                + ".requires reflect.core\n"
                + ".requires other\n"
                + ".memberref static void other.Log::write(reflect.core.Object?[]...)\n"
                + ".memberref reflect.core.String reflect.core.Object::toString()\n"
                + ".memberref !0 other.Box::value\n"
                + ".class public demo.Shape {\n"
                + "    .field public static final int count\n"
                + "    .field private reflect.core.String? name\n"
                + "    .field private valuetype other.Point[] points\n"
                + "    .field private demo.Pair pair\n"
                + "    .field private other.List<? extends reflect.core.Object, ?, ? super demo.Shape> list\n"
                + "    .field private (reflect.core.Object & other.Named) both\n"
                + "    .field private byte* bytes\n"
                + "    .field private ref long counter\n"
                + "    .field private static backing in double rate\n"
                + "    .method public void new(int sides) {\n"
                + "    }\n"
                + "    .method public abstract virtual reflect.core.Object area() {\n"
                + "    }\n"
                + "    .method private static native void static() {\n"
                + "    }\n"
                + "    .method public static extern int sum(this scoped demo.Shape shape, int, reflect.core.Object?[]... rest) {\n"
                + "    }\n"
                + "    .method public synthesized precompile const mutating unsafe native final void all(out long result) {\n"
                + "    }\n"
                + "}\n"
                + ".class public struct demo.Pair {\n"
                + "}\n";
        // Primitives by struct name, valuetype before every value type in a signature, flags in the order of their
        // bits, and the full form of each MemberRef that no instruction names (Q52, Q69, Q80).
        assertEquals(".module demo 1.0.0\n"
                + ".requires other\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public struct demo.Pair {\n"
                + "}\n"
                + "\n"
                + ".class public demo.Shape {\n"
                + "    .field public static final reflect.core.Int32 count\n"
                + "    .field private reflect.core.String? name\n"
                + "    .field private valuetype other.Point[] points\n"
                + "    .field private valuetype demo.Pair pair\n"
                + "    .field private other.List<? extends reflect.core.Object, ?, ? super demo.Shape> list\n"
                + "    .field private (reflect.core.Object & other.Named) both\n"
                + "    .field private reflect.core.Int8* bytes\n"
                + "    .field private ref reflect.core.Int64 counter\n"
                + "    .field private static backing in reflect.core.Float64 rate\n"
                + "    .method public void new(reflect.core.Int32 sides) {\n"
                + "        .maxstack 0\n"
                + "    }\n"
                + "    .method public virtual abstract reflect.core.Object area() {\n"
                + "    }\n"
                + "    .method private static native void static() {\n"
                + "    }\n"
                + "    .method public static extern reflect.core.Int32 sum(scoped this demo.Shape shape, reflect.core.Int32,"
                + " reflect.core.Object?[]... rest) {\n"
                + "    }\n"
                + "    .method public final native unsafe mutating const precompile synthesized void all(out reflect.core.Int64"
                + " result) {\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".memberref !0 other.Box::value\n"
                + ".memberref static void other.Log::write(reflect.core.Object?[]...)\n"
                + ".memberref reflect.core.String reflect.core.Object::toString()\n", roundTrip(text));
    }

    @Test
    public static void aGenericMemberRefHasNoTextBeforeMethodSpec() {
        var module = new ModuleDef("m", 0, 0, 0);
        var core = new ModuleRef("reflect.core", 0);
        var list = new TypeRef(core, "reflect.core", "List");
        module.requires().add(core);
        module.typeRefs().add(list);
        module.memberRefs().add(new MemberRef(list, "get", new MethodSig(SigCode.METHOD_STATIC | SigCode.METHOD_GENERIC, 1,
                new TypeSig.TypeVar(true, 0), TestModules.list())));
        var error = assertThrows(ModuleFormatException.class, () -> Disassembler.text(module));
        assertEquals("the MemberRef reflect.core.List::get is GENERIC, which a MethodRef cannot state before the MethodSpec"
                + " table arrives in v0.0.9", error.getMessage());
    }

    @Test
    public static void typeParamsHaveNoTextBeforeRflaReadsThem() {
        var module = new ModuleDef("m", 0, 0, 0);
        var box = new TypeDef("m", "Box", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        module.types().add(box);
        box.typeParams().add(new GenericParamDef("T", Flags.GENERIC_NONE));
        var error = assertThrows(ModuleFormatException.class, () -> Disassembler.text(module));
        assertEquals("type m.Box has type parameters, which .rfla cannot state before rfla reads type parameters in"
                + " v0.0.9", error.getMessage());
        var plain = new TypeDef("m", "Plain", Flags.KIND_CLASS, Flags.PUBLIC, 0, null);
        var method = new MethodDef(Flags.PUBLIC | Flags.METHOD_ABSTRACT, "m", new MethodSig(SigCode.METHOD_GENERIC, 1,
                new TypeSig.Primitive(SigCode.VOID), TestModules.list()));
        method.typeParams().add(new GenericParamDef("U", Flags.GENERIC_NONE));
        plain.methods().add(method);
        module.types().set(0, plain);
        error = assertThrows(ModuleFormatException.class, () -> Disassembler.text(module));
        assertEquals("method m.Plain::m has type parameters, which .rfla cannot state before rfla reads type parameters"
                + " in v0.0.9", error.getMessage());
    }

    @Test
    public static void operandsTakeTheFormThatTheBinaryHolds() throws Exception {
        String text = ".module demo 1.0.0\n"
                + ".requires reflect.core\n"
                + ".requires other\n"
                + ".class public struct demo.S {\n"
                + "    .method public int hash() {\n"
                + "        ldc.i4 7\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + ".class public demo.A {\n"
                + "    .field private int count\n"
                + "    .method public void new() {\n"
                + "        ldarg 0\n"
                + "        ldc.i4 0\n"
                + "        call demo.A::reset(int)\n"
                + "        pop\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public int reset(int value) {\n"
                + "        .locals (long total, demo.S self, double)\n"
                + "        ldarg value\n"
                + "        conv.i32.i64\n"
                + "        stloc total\n"
                + "        ldc.i4 -2147483648\n"
                + "        ldc.i8 9223372036854775807\n"
                + "        ldc.r4 0.1\n"
                + "        ldc.r4 -inf\n"
                + "        ldc.r4 bits 0x7fc00001\n"
                + "        ldc.r4 -0.0\n"
                + "        ldc.r8 -2.5e-3\n"
                + "        ldc.r8 1e300\n"
                + "        ldc.r8 bits 0xFFF8000000000000\n"
                + "        ldstr \"a\\tb\\\"\\\\\u00E9\\uD800\\u0000\\r\\n~\"\n"
                + "        ldarg 0\n"
                + "        ldfld demo.A::count\n"
                + "        ldsfld reflect.core.String other.Names::first\n"
                + "        stsfld reflect.core.String other.Names::first\n"
                + "        ldtype demo.A\n"
                + "        castclass reflect.core.String\n"
                + "        ldloca self\n"
                + "        call.constrained demo.S demo.S::hash()\n"
                + "        syscall 1 2\n"
                + "        newobj void demo.A::new()\n"
                + "        callvirt reflect.core.String reflect.core.Object::toString()\n"
                + "        call static void other.Log::write(reflect.core.Object?[]...)\n"
                + "        ret\n"
                + "    }\n"
                + "}\n";
        // Arguments and locals by number, signed integers, the shortest decimal of a float or the bits of a NaN,
        // escapes outside printable ASCII, and every reference in its full form, with .maxstack in each body.
        assertEquals(".module demo 1.0.0\n"
                + ".requires other\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public demo.A {\n"
                + "    .field private reflect.core.Int32 count\n"
                + "    .method public void new() {\n"
                + "        .maxstack 2\n"
                + "        ldarg 0\n"
                + "        ldc.i4 0\n"
                + "        call reflect.core.Int32 demo.A::reset(reflect.core.Int32)\n"
                + "        pop\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public reflect.core.Int32 reset(reflect.core.Int32 value) {\n"
                + "        .maxstack 13\n"
                + "        .locals (reflect.core.Int64 total, valuetype demo.S self, reflect.core.Float64)\n"
                + "        ldarg 1\n"
                + "        conv.i32.i64\n"
                + "        stloc 0\n"
                + "        ldc.i4 -2147483648\n"
                + "        ldc.i8 9223372036854775807\n"
                + "        ldc.r4 0.1\n"
                + "        ldc.r4 -inf\n"
                + "        ldc.r4 bits 0x7FC00001\n"
                + "        ldc.r4 -0.0\n"
                + "        ldc.r8 -0.0025\n"
                + "        ldc.r8 1.0E300\n"
                + "        ldc.r8 bits 0xFFF8000000000000\n"
                + "        ldstr \"a\\tb\\\"\\\\\\u00E9\\uD800\\0\\r\\n~\"\n"
                + "        ldarg 0\n"
                + "        ldfld reflect.core.Int32 demo.A::count\n"
                + "        ldsfld reflect.core.String other.Names::first\n"
                + "        stsfld reflect.core.String other.Names::first\n"
                + "        ldtype demo.A\n"
                + "        castclass reflect.core.String\n"
                + "        ldloca 1\n"
                + "        call.constrained demo.S reflect.core.Int32 demo.S::hash()\n"
                + "        syscall 1 2\n"
                + "        newobj void demo.A::new()\n"
                + "        callvirt reflect.core.String reflect.core.Object::toString()\n"
                + "        call static void other.Log::write(reflect.core.Object?[]...)\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public struct demo.S {\n"
                + "    .method public reflect.core.Int32 hash() {\n"
                + "        .maxstack 1\n"
                + "        ldc.i4 7\n"
                + "        ret\n"
                + "    }\n"
                + "}\n", roundTrip(text));
    }

    @Test
    public static void bodiesTakeLabelsLinesFramesAndRegions() throws Exception {
        String text = ".module demo 1.0.0\n"
                + ".requires reflect.core\n"
                + ".source \"src/A.rfl\" hex \"" + "11".repeat(32) + "\"\n"
                + ".source \"src/B.rfl\" hex \"" + "22".repeat(32) + "\"\n"
                + ".class demo.B {\n"
                + "    .method public static void loop(int n) {\n"
                + "    TOP:\n"
                + "        .line \"src/B.rfl\" 1\n"
                + "        ldarg n\n"
                + "        brfalse END\n"
                + "        ldarg 0\n"
                + "        switch (TOP, END, MID)\n"
                + "    MID: br TOP\n"
                + "    END: .line 2\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public static int run(int x) {\n"
                + "        .try T0 T1 .catch reflect.core.Exception H0 H1\n"
                + "        .line \"src/A.rfl\" 3\n"
                + "    T0: ldarg x\n"
                + "        pop\n"
                + "        leave END\n"
                + "    T1:\n"
                + "    H0: pop\n"
                + "        .line \"src/B.rfl\" 9\n"
                + "        leave END\n"
                + "    H1:\n"
                + "    END:\n"
                + "        .stackmap (i32) ()\n"
                + "        .line \"src/A.rfl\" 4\n"
                + "        ldc.i4 0\n"
                + "        ret\n"
                + "    F0: endfinally\n"
                + "    F1:\n"
                + "        .try T0 H1 .finally F0 F1\n"
                + "    }\n"
                + "    .method public static void frames(long a, demo.B b) {\n"
                + "        .maxstack 5\n"
                + "        .locals (float, double, demo.S, int*)\n"
                + "        br NEXT\n"
                + "    NEXT:\n"
                + "        .stackmap (i64, ref demo.B, f32, f64, struct demo.S, ptr)"
                + " (null, uninit demo.B, byref [reflect.core]reflect.core.Int32, byref.readonly demo.S, class demo.B)\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + ".class public struct demo.S {\n"
                + "}\n";
        // Labels number the branch targets and region bounds in code order; the label of a region's end may
        // stand after the last instruction. A .line names its file when the method changes to it, and the
        // .source directives follow the order of first use. The regions follow the code in the order of BC-18.
        assertEquals(".module demo 1.0.0\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class demo.B {\n"
                + "    .method public static void loop(reflect.core.Int32 n) {\n"
                + "        .maxstack 1\n"
                + "    L0:\n"
                + "        .line \"src/B.rfl\" 1\n"
                + "        ldarg 0\n"
                + "        brfalse L2\n"
                + "        ldarg 0\n"
                + "        switch (L0, L2, L1)\n"
                + "    L1:\n"
                + "        br L0\n"
                + "    L2:\n"
                + "        .line 2\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public static reflect.core.Int32 run(reflect.core.Int32 x) {\n"
                + "        .maxstack 1\n"
                + "    L0:\n"
                + "        .line \"src/A.rfl\" 3\n"
                + "        ldarg 0\n"
                + "        pop\n"
                + "        leave L2\n"
                + "    L1:\n"
                + "        pop\n"
                + "        .line \"src/B.rfl\" 9\n"
                + "        leave L2\n"
                + "    L2:\n"
                + "        .line \"src/A.rfl\" 4\n"
                + "        .stackmap (i32) ()\n"
                + "        ldc.i4 0\n"
                + "        ret\n"
                + "    L3:\n"
                + "        endfinally\n"
                + "    L4:\n"
                + "        .try L0 L1 .catch reflect.core.Exception L1 L2\n"
                + "        .try L0 L2 .finally L3 L4\n"
                + "    }\n"
                + "    .method public static void frames(reflect.core.Int64 a, demo.B b) {\n"
                + "        .maxstack 5\n"
                + "        .locals (reflect.core.Float32, reflect.core.Float64, valuetype demo.S, reflect.core.Int32*)\n"
                + "        br L0\n"
                + "    L0:\n"
                + "        .stackmap (i64, ref demo.B, f32, f64, struct demo.S, ptr)"
                + " (null, uninit demo.B, byref [reflect.core]reflect.core.Int32, byref.readonly demo.S, class demo.B)\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public struct demo.S {\n"
                + "}\n"
                + "\n"
                + ".source \"src/B.rfl\" hex \"" + "22".repeat(32) + "\"\n"
                + ".source \"src/A.rfl\" hex \"" + "11".repeat(32) + "\"\n", roundTrip(text));
    }

    @Test
    public static void overridesComeFirstInTheBracesOfTheirMethodInRowOrder() throws Exception {
        byte[] file = ModuleWriter.write(OverrideTableTest.animals());
        String canonical = Disassembler.text(ModuleReader.read(file));
        // Dog::speak overrides Animal::speak, Method row 2, before Pet::speak, row 6. The Override row of
        // Animal::toString names Object::toString, so no .memberref declares it (Q80, Q97).
        assertEquals(".module a 0.0.0\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public abstract a.Animal {\n"
                + "    .method public virtual abstract reflect.core.String toString() {\n"
                + "        .override reflect.core.String reflect.core.Object::toString()\n"
                + "    }\n"
                + "    .method public virtual void speak() {\n"
                + "        .maxstack 0\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public a.Dog extends a.Animal implements a.Pet {\n"
                + "    .method public virtual void play() {\n"
                + "        .override void a.Pet::play()\n"
                + "        .maxstack 0\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public virtual void speak() {\n"
                + "        .override void a.Animal::speak()\n"
                + "        .override void a.Pet::speak()\n"
                + "        .maxstack 0\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public interface a.Loud {\n"
                + "    .method public abstract void speak() {\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class public interface a.Pet implements a.Loud {\n"
                + "    .method public abstract void speak() {\n"
                + "        .override void a.Loud::speak()\n"
                + "    }\n"
                + "    .method public abstract void play() {\n"
                + "    }\n"
                + "}\n", canonical);
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
    }

    @Test
    public static void typeSpecsTakeTheTextOfTheirTypesAndTypeSpecDeclaresTheOthers() throws Exception {
        byte[] file = ModuleWriter.write(TypeSpecTableTest.specs());
        String canonical = Disassembler.text(ModuleReader.read(file));
        // Nothing names TypeSpec rows 2 and 6, long and int[], so .typespec declares them in row order, after
        // the .typeref lines and before the .memberref lines (Q99). The TypeRef row of ArrayList needs no
        // .typeref, since TypeSpec rows name it.
        assertEquals(".module a 0.0.0\n"
                + ".requires reflect.collections\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public a.Ints extends reflect.collections.ArrayList<reflect.core.Int32>"
                + " implements reflect.collections.Iterable<reflect.core.Int32> {\n"
                + "    .method public static void f() {\n"
                + "        .maxstack 1\n"
                + "        .locals (reflect.core.Object)\n"
                + "        ldc.i4 1\n"
                + "        newarr reflect.core.Int32\n"
                + "        castclass reflect.core.Object?\n"
                + "        stloc 0\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".typespec reflect.core.Int64\n"
                + ".typespec reflect.core.Int32[]\n"
                + ".memberref reflect.core.Int32 reflect.core.Object::hashCode()\n"
                + ".memberref reflect.core.Boolean reflect.collections.ArrayList<reflect.core.Int32>::add(!0)\n", canonical);
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
        // Only a stack map frame names reflect.core.Object?, and a value type in a TypeSpec takes valuetype, as
        // in a signature.
        String text = ".module m 0.0.0\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class a.A {\n"
                + "    .method static void f(reflect.core.Object? x) {\n"
                + "        .maxstack 1\n"
                + "        ldarg 0\n"
                + "        brnull L0\n"
                + "        ldarg 0\n"
                + "        castclass valuetype a.P[]\n"
                + "        pop\n"
                + "    L0:\n"
                + "        .stackmap (ref reflect.core.Object?) ()\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".class struct a.P {\n"
                + "}\n";
        assertEquals(text, roundTrip(text));
    }

    @Test
    public static void constantsTakeTheFormsOfTheirTypes() throws Exception {
        byte[] file = ModuleWriter.write(ConstantTableTest.constants());
        String canonical = Disassembler.text(ModuleReader.read(file));
        // A signed type takes a signed decimal, an unsigned type and a char an unsigned one, and a float and a
        // string the forms of their operands (Q98).
        assertEquals(".module a 0.0.0\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public a.K {\n"
                + "    .field public static const reflect.core.Boolean z = true\n"
                + "    .field public static const reflect.core.Int8 b = -128\n"
                + "    .field public static const reflect.core.UInt8 ub = 255\n"
                + "    .field public static const reflect.core.Int16 s = 32767\n"
                + "    .field public static const reflect.core.UInt16 us = 65535\n"
                + "    .field public static const reflect.core.Char c = 9786\n"
                + "    .field public static const reflect.core.Int32 i = -2147483648\n"
                + "    .field public static const reflect.core.UInt32 ui = 4294967295\n"
                + "    .field public static const reflect.core.Int64 l = -9223372036854775808\n"
                + "    .field public static const reflect.core.UInt64 ul = 18446744073709551615\n"
                + "    .field public static const reflect.core.Float32 f = -1.5\n"
                + "    .field public static const reflect.core.Float64 d = -0.0\n"
                + "    .field public static const reflect.core.String text = \"b\"\n"
                + "    .field public static reflect.core.Int32 n\n"
                + "    .method static void f() {\n"
                + "        .maxstack 2\n"
                + "        ldstr \"a\"\n"
                + "        ldstr \"b\"\n"
                + "        pop\n"
                + "        pop\n"
                + "        ret\n"
                + "    }\n"
                + "}\n"
                + "\n"
                + ".typeref reflect.core.Object\n", canonical);
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
        String text = ".module m 0.0.0\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class a.A {\n"
                + "    .field static const reflect.core.Boolean no = false\n"
                + "    .field static const reflect.core.Int8 small = 127\n"
                + "    .field static const reflect.core.Float32 nan = bits 0x7FC00001\n"
                + "    .field static const reflect.core.Float64 low = -inf\n"
                + "    .field static const reflect.core.Float64 tiny = 4.9E-324\n"
                + "    .field static const reflect.core.String escaped = \"\\u00E9\\\"\\\\\\n\"\n"
                + "}\n";
        assertEquals(text, roundTrip(text));
    }

    @Test
    public static void theConstantOfAnEnumStatesItsBackingType() throws Exception {
        byte[] file = ModuleWriter.write(ConstantTableTest.enums());
        String canonical = Disassembler.text(ModuleReader.read(file));
        // The backing type that the Constant states comes before its value, by its struct, for every enum (Q109).
        assertEquals(".module a 0.0.0\n"
                + ".requires other\n"
                + ".requires reflect.core\n"
                + "\n"
                + ".class public enum a.E : reflect.core.Int16 {\n"
                + "    .field public static const valuetype a.E A = reflect.core.Int16 1\n"
                + "}\n"
                + "\n"
                + ".class public a.K {\n"
                + "    .field public static const valuetype a.E e = reflect.core.Int16 -32768\n"
                + "    .field public static const valuetype other.F f = reflect.core.UInt64 18446744073709551615\n"
                + "    .field public static const valuetype other.G g = reflect.core.UInt8 255\n"
                + "}\n"
                + "\n"
                + ".typeref reflect.core.String\n", canonical);
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
    }

    // The canonical text of the module that the text gives, which assembles to the same bytes (BC-08).
    static String roundTrip(String text) throws Exception {
        byte[] module = assemble(text);
        String canonical = Disassembler.text(ModuleReader.read(module));
        assertEquals(Leb128Test.hex(module), Leb128Test.hex(assemble(canonical)));
        return canonical;
    }
}
