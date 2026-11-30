package reflect.stage0.bytecode;

/**
 * What the token of a call or newobj names: a Method row, a MemberRef with a METHOD signature (BC-04),
 * or a MethodSpec row, which names an instantiation of a GENERIC method (bytecode.md §3.1).
 */
public sealed interface MethodHandle extends Handle permits MethodDef, MemberRef, MethodSpec {
}
