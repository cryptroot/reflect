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
        // there (Q52, Q81). A nested type has type parameters of its own only, and a bound may name a type parameter
        // that follows it. Outside the types, no type parameter is in scope.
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
        unassemblable(M + ".class a.Box<T, T> {\n}", "3:17: RFA0301: type a.Box has two type parameters T (Q130)");
        unassemblable(M + ".class a.Box {\n.method public abstract void m<U, U>() {\n}\n}",
                "4:35: RFA0301: method a.Box::m has two type parameters U (Q130)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Object & class> {\n}",
                "3:46: RFA0101: a type parameter has one kind, which comes before its bound types (GEN-01)");
        unassemblable(M + ".class a.Box<T extends class & struct> {\n}",
                "3:32: RFA0101: a type parameter has one kind, which comes before its bound types (GEN-01)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Object & reflect.core.Object> {\n}",
                "3:46: RFA0301: type parameter T of type a.Box has the bound reflect.core.Object twice (BC-24)");
        unassemblable(M + ".class a.Box<T extends a.Missing> {\n}", "3:24: RFA0202: no required module holds the namespace a of a.Missing;"
                + " name its module in brackets (Q76)");
        unassemblable(M + ".class a.Box<T, 1> {\n}", "3:17: RFA0101: expected the name of a type parameter, found 1");
        unassemblable(M + ".class a.Box<T {\n}", "3:16: RFA0101: expected >, found {");
        unassemblable(M + ".class a.Box<T> {\n.field !1 x\n}", "4:8: RFA0301: VAR 1 names no type parameter of the type (BC-03)");
        // A bound of the type may name its type parameters, and one of a method those of the method too (Q120).
        unassemblable(M + ".class a.Box<T extends reflect.core.Comparable<U>> {\n}",
                "3:48: RFA0202: no required module holds the global namespace of U; name its module in brackets (Q76)");
        unassemblable(M + ".class a.Box<T extends reflect.core.Comparable<!!0>> {\n}",
                "3:24: RFA0301: MVAR 0 names no type parameter of the method (BC-03)");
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
