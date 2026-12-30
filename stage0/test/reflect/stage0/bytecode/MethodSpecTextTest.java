package reflect.stage0.bytecode;

import reflect.stage0.test.Test;

import static reflect.stage0.bytecode.TestModules.assemble;
import static reflect.stage0.bytecode.TestModules.unassemblable;
import static reflect.stage0.test.Assertions.assertEquals;
import static reflect.stage0.test.Assertions.assertTrue;

// The text of GENERIC methods (BC-08, bytecode.md §3.1): a count of type parameters names the method itself, type
// arguments name an instantiation, and .methodspec declares an instantiation that no instruction names.
public final class MethodSpecTextTest {
    private static final TypeSig INT = new TypeSig.Primitive(SigCode.I32);

    @Test
    public static void aCountNamesTheGenericMemberRef() throws Exception {
        // The count <1> in a .memberref names the GENERIC method itself, so its row has one type parameter, and
        // !!0 names that type parameter.
        ModuleDef module = ModuleReader.read(assemble(".module m 0.0.0\n.requires reflect.core\n.class a.A {\n}\n"
                + ".memberref static !!0 reflect.core.Lib::conv<1>(!!0)\n"));
        assertEquals(1, module.memberRefs().size());
        assertEquals(1, ((MethodSig) module.memberRefs().get(0).signature()).typeParams());
        assertEquals(0, module.methodSpecs().size());
    }

    @Test
    public static void anInstructionNamesAnInstantiationByItsTypeArguments() throws Exception {
        // The type arguments <int> of a call give a MethodSpec row, whose method is the GENERIC pick.
        ModuleDef module = ModuleReader.read(assemble(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n"
                + ".method public static void run() {\n"
                + "ldc.i4 0\ncall static !!0 a.Util::pick<int>(!!0)\npop\nret\n}\n}\n"));
        assertEquals(1, module.methodSpecs().size());
        MethodSpec spec = module.methodSpecs().get(0);
        assertEquals(INT, spec.arguments().get(0));
        assertEquals("pick", ((MethodDef) spec.method()).name());
    }

    @Test
    public static void aRepeatedMethodSpecHasOneRow() throws Exception {
        // Each instantiation has one MethodSpec row (BC-24), so the second line of the same instantiation adds none.
        ModuleDef module = ModuleReader.read(assemble(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n}\n"
                + ".methodspec static !!0 a.Util::pick<int>(!!0)\n"
                + ".methodspec static !!0 a.Util::pick<int>(!!0)\n"));
        assertEquals(1, module.methodSpecs().size());
    }

    @Test
    public static void anOverrideWithTypeArgumentsIsRefused() {
        // An .override names its method by the count of type parameters, as a .memberref does (bytecode.md §3.1).
        unassemblable(".module m 0.0.0\n.requires other\n.class a.A {\n.method public void m() {\n"
                + ".override other.X::speak<int>()\n}\n}\n",
                "5:25: RFA0101: a .memberref or an .override names a method by the count of its type parameters, as in"
                + " <1> (bytecode.md §8.1)");
    }

    @Test
    public static void aMethodSpecWithoutTypeArgumentsIsRefused() {
        // A .methodspec gives the type arguments of a GENERIC method, so a method with none is refused at the token
        // after the name, where < must stand.
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static void plain() {\n}\n}\n"
                + ".methodspec static void a.Util::plain()\n",
                "7:38: RFA0101: .methodspec gives the type arguments of a GENERIC method, as in <int>"
                + " (bytecode.md §8.1)");
    }

    @Test
    public static void aMethodSpecWithACountIsRefused() {
        // A .methodspec gives type arguments, not a count of type parameters, so the count is refused at its <.
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n}\n"
                + ".methodspec static !!0 a.Util::pick<1>(!!0)\n",
                "7:36: RFA0101: an instruction and a .methodspec give type arguments, not a count of type parameters"
                + " (bytecode.md §8.1)");
    }

    @Test
    public static void aByRefTypeArgumentIsRefusedAtItsToken() {
        // BYREF is not a type argument (BC-03), so the instruction is refused at the ref that starts the type.
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n"
                + ".method public static void run() {\n"
                + "ldc.i4 0\ncall static !!0 a.Util::pick<ref int>(!!0)\npop\nret\n}\n}\n",
                "8:30: RFA0301: BYREF stands only as a type that a signature lists, never as a type argument (BC-03)");
    }

    @Test
    public static void aTypeArgumentOutsideTheMethodIsRefusedAtItsToken() {
        // !!1 names a second type parameter of a method that has one, so the instruction is refused at its token.
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n"
                + ".method public static void again<U>(U first) {\n"
                + "ldarg first\ncall static !!0 a.Util::pick<!!1>(!!0)\npop\nret\n}\n}\n",
                "8:30: RFA0301: MVAR 1 names no type parameter of the method (BC-03)");
    }

    @Test
    public static void aTypeArgumentOutsideTheTypeIsRefusedAtItsToken() {
        // !0 names a type parameter of the type, and a.Util has none, so the instruction is refused at its token.
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n"
                + ".method public static void run() {\n"
                + "ldc.i4 0\ncall static !!0 a.Util::pick<!0>(!!0)\npop\nret\n}\n}\n",
                "8:30: RFA0301: VAR 0 names no type parameter of the type (BC-03)");
    }

    @Test
    public static void theShortFormComparesTheCountOfTypeParameters() throws Exception {
        // pick<int>(int) names the GENERIC pick, not the plain pick(int) that has the same parameter types (bytecode.md
        // §3.1).
        ModuleDef module = ModuleReader.read(assemble(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static void pick(int a) {\n}\n"
                + ".method public static void pick<U>(int a) {\n}\n"
                + ".method public static void run() {\n"
                + "ldc.i4 0\ncall a.Util::pick<int>(int)\nret\n}\n}\n"));
        assertEquals(1, module.methodSpecs().size());
        assertEquals(1, ((MethodDef) module.methodSpecs().get(0).method()).signature().typeParams());
    }

    @Test
    public static void aCountOfZeroIsOutsideItsRange() {
        // A count of type parameters is from 1 to 2^31 - 1, so that the count is an Int (bytecode.md §3.1).
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.memberref static void reflect.core.Lib::conv<0>()\n",
                "3:47: RFA0103: 0 is outside the range of the count of type parameters, from 1 to 2147483647");
    }

    @Test
    public static void anInstructionNamedMethodSpecIsStatedInTheInstruction() throws Exception {
        // A MethodSpec that an instruction names is stated in the instruction, so no .methodspec line stands (BC-25).
        byte[] file = assemble(".module m 0.0.0\n.requires reflect.core\n.class a.Util {\n"
                + ".method public static U pick<U>(U first) {\n}\n"
                + ".method public static void run() {\n"
                + "ldc.i4 0\ncall static !!0 a.Util::pick<int>(!!0)\npop\nret\n}\n}\n");
        String canonical = Disassembler.text(ModuleReader.read(file));
        assertTrue(canonical.contains("call static !!0 a.Util::pick<reflect.core.Int32>(!!0)\n"));
        assertTrue(!canonical.contains(".methodspec"));
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
    }

    @Test
    public static void aMethodSpecNamesItsMemberRefAndItsTypeRef() throws Exception {
        // The only use of the MemberRef of reflect.core.Lib and of the TypeRef of reflect.core.String is one
        // .methodspec. The .methodspec names both, so the canonical text states neither as a .memberref or a .typeref.
        byte[] file = assemble(".module m 0.0.0\n.requires reflect.core\n"
                + ".methodspec static !!0 reflect.core.Lib::conv<reflect.core.String>(!!0)\n");
        String canonical = Disassembler.text(ModuleReader.read(file));
        assertEquals(".module m 0.0.0\n.requires reflect.core\n\n"
                + ".methodspec static !!0 reflect.core.Lib::conv<reflect.core.String>(!!0)\n", canonical);
        assertEquals(Leb128Test.hex(file), Leb128Test.hex(assemble(canonical)));
    }

    @Test
    public static void aReferenceToATypeParameterNeedsACount() {
        // !!0 names a type parameter of the method, and a .memberref without a count declares none (BC-03, bytecode.md
        // §3.1).
        unassemblable(".module m 0.0.0\n.requires reflect.core\n.memberref static !!0 reflect.core.Lib::conv(!!0)\n",
                "3:19: RFA0301: MVAR 0 names no type parameter of the method (BC-03)");
    }
}
