package reflect.stage0.bytecode;

import reflect.stage0.lib.List;

/**
 * A MethodSpec row: a GENERIC method of a Method or MemberRef row, with the type arguments of one
 * instantiation (BC-11, bytecode.md §3.1). An instruction names a GENERIC method only through a MethodSpec row
 * (bytecode.md §8.1).
 */
public final class MethodSpec implements MethodHandle {
    private final MethodHandle method;
    private final List<TypeSig> arguments;

    /** The method is a Method row or a MemberRef row; the arguments are in the order of the type parameters. */
    public MethodSpec(MethodHandle method, List<TypeSig> arguments) {
        this.method = method;
        this.arguments = arguments;
    }

    public MethodHandle method() {
        return method;
    }

    public List<TypeSig> arguments() {
        return arguments;
    }

    /** The name of the method and its type arguments, such as max&lt;int&gt;, for a message. */
    public String qualifiedName() {
        String name = method instanceof MemberRef ref ? ref.parent().qualifiedName() + "::" + ref.name()
                : method instanceof MethodDef def ? def.name() : "a MethodSpec";
        return name + "<" + Signatures.names(arguments, ", ") + ">";
    }
}
