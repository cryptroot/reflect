package reflect.stage0.bytecode;

import reflect.stage0.test.Test;

import static reflect.stage0.bytecode.TestModules.assemble;
import static reflect.stage0.bytecode.TestModules.unassemblable;
import static reflect.stage0.test.Assertions.assertEquals;

public final class AssembleTypeParamsTest {
    private static final String M = ".module m 0.0.0\n.requires reflect.core\n";

    @Test
    public static void typeParamsGiveTheRowsThatTheyState() throws Exception {
        // The module of GenericParamTableTest.generics: kinds come first after extends, then the bounds, and
        // the names of the type parameters of the type and of the method resolve in their signatures and bodies.
        String text = ".module a 0.0.0\n"
                + ".requires reflect.core\n"
                + ".class public a.Plain {\n"
                + "    .method public abstract void m() {\n"
                + "    }\n"
                + "}\n"
                + ".class public a.Pair<K, V extends reflect.core.String? & reflect.core.Object> {\n"
                + "    .field public K first\n"
                + "    .field public V second\n"
                + "    .method public static void make() {\n"
                + "        .locals (V)\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public abstract void set<X extends struct>(V v) {\n"
                + "    }\n"
                + "}\n"
                + ".class public a.Box<T extends class & reflect.core.Object> {\n"
                + "    .field public T item\n"
                + "    .method public abstract T get() {\n"
                + "    }\n"
                + "    .method public static void keep<U>(U u) {\n"
                + "        .locals (U, T)\n"
                + "        ret\n"
                + "    }\n"
                + "}\n";
        assertEquals(Leb128Test.hex(ModuleWriter.write(GenericParamTableTest.generics())), Leb128Test.hex(assemble(text)));
    }

    @Test
    public static void aNameMeansATypeParamOfTheMethodThenOfTheTypeThenAType() throws Exception {
        // The type T in the global namespace is hidden where a type parameter T is in scope, and brackets name it
        // there (BC-08, BC-03). A nested type has type parameters of its own only, and a bound may name a type
        // parameter that follows it. Outside the types, no type parameter is in scope.
        String text = M
                + ".class public T {\n"
                + "}\n"
                + ".class public a.Box<T> {\n"
                + "    .field public T x\n"
                + "    .field public [m]T y\n"
                + "    .method public abstract T get<U extends T, T>(T t, !0 u) {\n"
                + "    }\n"
                + "    .method public static void cast(reflect.core.Object o) {\n"
                + "        ldarg o\n"
                + "        castclass T\n"
                + "        pop\n"
                + "        ret\n"
                + "    }\n"
                + "    .class public Inner<E> {\n"
                + "        .field public T z\n"
                + "        .field public E w\n"
                + "    }\n"
                + "}\n"
                + ".class public a.Last<T> {\n"
                + "}\n"
                + ".typespec T[]\n";
        ModuleDef module = ModuleReader.read(assemble(text));
        TypeDef box = type(module, "a.Box");
        assertEquals("!0 T", describe(box.fields().get(0).type()) + " " + describe(box.fields().get(1).type()));
        MethodSig get = box.methods().get(0).signature();
        assertEquals("!!1 !!1 !0", describe(get.returnType()) + " " + describe(get.params().get(0)) + " "
                + describe(get.params().get(1)));
        assertEquals("!!1", box.methods().get(0).typeParams().get(0).bounds().get(0).qualifiedName());
        var cast = (Instruction.Type) box.methods().get(1).body().code().get(1);
        assertEquals("!0", cast.type().qualifiedName());
        assertEquals(3, module.typeSpecs().size());
        assertEquals("T[]", module.typeSpecs().get(2).qualifiedName());
        TypeDef inner = type(module, "a.Box/Inner");
        assertEquals("T !0", describe(inner.fields().get(0).type()) + " " + describe(inner.fields().get(1).type()));
    }

    @Test
    public static void typeParamsHaveTheDiagnosticsOfTheWriter() {
        unassemblable(M + ".class a.Box<T, T> {\n}", "3:17: RFA0301: type a.Box has two type parameters T"
                + " (bytecode.md §3.1)");
        unassemblable(M + ".class a.Box {\n.method public abstract void m<U, U>() {\n}\n}",
                "4:35: RFA0301: method a.Box::m has two type parameters U (bytecode.md §3.1)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Object & class> {\n}",
                "3:46: RFA0101: a type parameter has one kind, which comes before its bound types (GEN-01)");
        unassemblable(M + ".class a.Box<T extends class & struct> {\n}",
                "3:32: RFA0101: a type parameter has one kind, which comes before its bound types (GEN-01)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Object & reflect.core.Object> {\n}",
                "3:46: RFA0301: type parameter T of type a.Box has the bound reflect.core.Object twice (BC-24)");
        unassemblable(M + ".class a.Box<T extends a.Missing> {\n}", "3:24: RFA0202: no required module holds the namespace a of a.Missing;"
                + " name its module in brackets (BC-08)");
        unassemblable(M + ".class a.Box<T, 1> {\n}", "3:17: RFA0101: expected the name of a type parameter, found 1");
        unassemblable(M + ".class a.Box<T {\n}", "3:16: RFA0101: expected >, found {");
        unassemblable(M + ".class a.Box<T> {\n.field !1 x\n}", "4:8: RFA0301: VAR 1 names no type parameter of the type (BC-03)");
        // A bound of the type may name its type parameters, and one of a method those of the method too (bytecode.md
        // §3.1).
        unassemblable(M + ".class a.Box<T extends reflect.core.Comparable<U>> {\n}",
                "3:48: RFA0202: no required module holds the global namespace of U; name its module in brackets"
                + " (BC-08)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Comparable<!!0>> {\n}",
                "3:24: RFA0301: MVAR 0 names no type parameter of the method (BC-03)");
    }

    @Test
    public static void theRowsOfAGenericTypeAndItsMembersNameNoInstantiation() throws Exception {
        // Each use names an instantiation, and a member of one through a MemberRef (bytecode.md §3.1).
        String box = ".class public m.Box<T> {\n"
                + "    .field public static int count\n"
                + "    .method public static void make() {\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public virtual abstract void v() {\n"
                + "    }\n"
                + "}\n"
                + ".class public interface m.Face<F> {\n"
                + "}\n";
        String plain = ".class public abstract m.Plain<W extends m.Face<int>> extends m.Box<int> implements m.Face<int> {\n"
                + "    .method public static void m() {\n"
                + "    L0:\n"
                + "        ldnull\n"
                + "        castclass m.Box<int>\n"
                + "        pop\n"
                + "        ldsfld int m.Box<int>::count\n"
                + "        pop\n"
                + "        call static void m.Box<int>::make()\n"
                + "        leave L2\n"
                + "    L1:\n"
                + "        .stackmap () (ref m.Box<int>)\n"
                + "        pop\n"
                + "        leave L2\n"
                + "    L2:\n"
                + "        ret\n"
                + "        .try L0 L1 .catch m.Box<int> L1 L2\n"
                + "    }\n"
                + "    .method public virtual abstract void v() {\n"
                + "        .override void m.Box<int>::v()\n"
                + "    }\n"
                + "}\n";
        ModuleDef module = ModuleReader.read(assemble(M + ".main m.Main\n" + box + plain
                + ".class public m.Main {\n}\n"));
        assertEquals(3, module.memberRefs().size());
        String message = ": RFA0301: m.Box has type parameters, so only an instantiation names it (bytecode.md §3.1)";
        String member = " belongs to a type with type parameters, so only a MemberRef of an instantiation names it (bytecode.md §3.1)";
        unassemblable(M + box + plain.replace("extends m.Box<int>", "extends m.Box"), "13:63" + message);
        unassemblable(M + box + plain.replace("implements m.Face<int>", "implements m.Face"),
                "13:85: RFA0301: m.Face has type parameters, so only an instantiation names it (bytecode.md §3.1)");
        unassemblable(M + box + plain.replace("W extends m.Face<int>", "W extends m.Face"),
                "13:42: RFA0301: m.Face has type parameters, so only an instantiation names it (bytecode.md §3.1)");
        unassemblable(M + box + plain.replace("castclass m.Box<int>", "castclass m.Box"), "17:19" + message);
        unassemblable(M + box + plain.replace("(ref m.Box<int>)", "(ref m.Box)"), "24:27" + message);
        unassemblable(M + box + plain.replace(".catch m.Box<int>", ".catch m.Box"), "29:27" + message);
        unassemblable(M + box + plain.replace("int m.Box<int>::count", "int m.Box::count"),
                "19:20: RFA0301: field m.Box::count" + member);
        unassemblable(M + box + plain.replace("void m.Box<int>::make()", "void m.Box::make()"),
                "21:26: RFA0301: method m.Box::make" + member);
        unassemblable(M + box + plain.replace("void m.Box<int>::v()", "void m.Box::v()"),
                "32:24: RFA0301: method m.Box::v" + member);
        unassemblable(M + ".main m.Box\n" + box, "3:7: RFA0301: the main class m.Box has type parameters, but VM-12"
                + " runs main without type arguments (bytecode.md §3.1)");
    }

    @Test
    public static void aMemberOfAnInstantiationHasTheSignatureThatItDeclares() throws Exception {
        // The short form finds the member of an instantiation of a type of the module, and gives its MemberRef the
        // signature that the member declares, as the full form states it; .memberref declares one that nothing
        // names (bytecode.md §3.1).
        String box = ".class public m.Box<T> {\n"
                + "    .field public static int count\n"
                + "    .method public static void make() {\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public virtual abstract void v() {\n"
                + "    }\n"
                + "}\n"
                + ".class public interface m.Face<F> {\n"
                + "}\n";
        String plain = ".class public abstract m.Plain extends m.Box<int> {\n"
                + "    .method public static void m() {\n"
                + "        ldsfld m.Box<int>::count\n"
                + "        pop\n"
                + "        call m.Box<int>::make()\n"
                + "        ret\n"
                + "    }\n"
                + "    .method public virtual abstract void v() {\n"
                + "        .override m.Box<int>::v()\n"
                + "    }\n"
                + "}\n"
                + ".memberref int m.Box<reflect.core.String>::count\n";
        String full = plain.replace("ldsfld m.Box", "ldsfld int m.Box").replace("call m.Box", "call static void m.Box")
                .replace(".override m.Box", ".override void m.Box");
        byte[] file = assemble(M + box + plain);
        assertEquals(Leb128Test.hex(assemble(M + box + full)), Leb128Test.hex(file));
        var described = new StringBuilder();
        for (MemberRef ref : ModuleReader.read(file).memberRefs()) {
            described.append(ref.parent().qualifiedName()).append("::").append(ref.name()).append(ref.signature()
                    instanceof MethodSig method ? " " + method.flags() + " " + method.params().size() : "").append("; ");
        }
        assertEquals("m.Box<reflect.core.Int32>::count; m.Box<reflect.core.Int32>::make 1 0; m.Box<reflect.core.Int32>::v 0 0; "
                + "m.Box<reflect.core.String>::count; ", described.toString());
        String field = ": RFA0205: the module defines no field m.Box::";
        String method = ": RFA0205: the module defines no method m.Box::";
        unassemblable(M + box + plain.replace("::count\n        pop", "::itme\n        pop"), "15:28" + field + "itme");
        unassemblable(M + box + plain.replace("ldsfld m.Box", "ldsfld long m.Box"), "15:33" + field + "count of this type");
        unassemblable(M + box + plain.replace("make()", "make(int)"), "17:26" + method + "make with these parameter types");
        unassemblable(M + box + plain.replace("call m.Box", "call void m.Box"), "17:31" + method + "make with this signature");
        unassemblable(M + box + plain.replace(".override m.Box", ".override int m.Box"), "21:35" + method
                + "v with this signature");
        unassemblable(M + box + plain.replace(".memberref int", ".memberref long"), "24:45" + field + "count of this type");
        unassemblable(M + box + plain.replace("int m.Box<reflect.core.String>::count", "static void"
                + " m.Box<reflect.core.String>::v()"), "24:52" + method + "v with this signature");
    }

    @Test
    public static void aReferenceNamesTheTypeParamsOfItsSignatureByNumber() throws Exception {
        // The signature of a reference is the one that the member declares: in m.Pair<A, B>, !0 of m.Box<B>::item is
        // the T of m.Box, and B would be !1, so a name of a type parameter in scope is an error there; the type that
        // holds the member keeps the names, and T, which names no type parameter of m.Pair, is the type T (bytecode.md
        // §8.1).
        String text = M
                + ".class public T {\n"
                + "}\n"
                + ".class public m.Box<T> {\n"
                + "    .field public !0 item\n"
                + "    .field public [m]T plain\n"
                + "    .method public abstract void set(!0 value) {\n"
                + "    }\n"
                + "    .method public abstract !0 get() {\n"
                + "    }\n"
                + "}\n"
                + ".class public m.Pair<A, B> {\n"
                + "    .field public m.Box<B> second\n"
                + "    .method public B getSecond() {\n"
                + "        ldarg 0\n"
                + "        ldfld m.Box<!1> m.Pair<A, B>::second\n"
                + "        dup\n"
                + "        ldfld T m.Box<B>::plain\n"
                + "        pop\n"
                + "        dup\n"
                + "        call !0 m.Box<B>::get()\n"
                + "        pop\n"
                + "        ldfld !0 m.Box<B>::item\n"
                + "        ret\n"
                + "    }\n"
                + "}\n";
        var described = new StringBuilder();
        for (MemberRef ref : ModuleReader.read(assemble(text)).memberRefs()) {
            TypeSig type = ref.signature() instanceof FieldSig field ? field.type() : ((MethodSig) ref.signature()).returnType();
            described.append(ref.parent().qualifiedName()).append("::").append(ref.name()).append(' ')
                    .append(Signatures.name(type)).append("; ");
        }
        assertEquals("m.Box<!1>::get !0; m.Box<!1>::item !0; m.Box<!1>::plain T; m.Pair<!0, !1>::second m.Box<!1>; ",
                described.toString());
        String message = ": RFA0301: a reference states the signature that the member declares, so it names type"
                + " parameters by number (bytecode.md §8.1)";
        unassemblable(text.replace("ldfld !0 m.Box<B>::item", "ldfld B m.Box<B>::item"), "24:15" + message);
        unassemblable(text.replace("ldfld m.Box<!1> m.Pair", "ldfld m.Box<B> m.Pair"), "17:21" + message);
        unassemblable(text.replace("call !0 m.Box<B>::get()", "call B m.Box<B>::get()"), "22:14" + message);
        unassemblable(text.replace("call !0 m.Box<B>::get()", "call m.Box<B>::set(B)"), "22:28" + message);
    }

    private static TypeDef type(ModuleDef module, String name) {
        for (TypeDef type : module.types()) {
            if (type.qualifiedName().equals(name)) {
                return type;
            }
        }
        throw new AssertionError("the module defines no type " + name);
    }

    // The .rfla spelling of a type parameter or a type by name.
    private static String describe(TypeSig type) {
        if (type instanceof TypeSig.TypeVar variable) {
            return (variable.method() ? "!!" : "!") + variable.index();
        }
        return ((TypeSig.Named) type).type().qualifiedName();
    }
}
