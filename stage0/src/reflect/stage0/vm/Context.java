package reflect.stage0.vm;

import java.util.List;

/**
 * The type arguments that a type parameter names in code (GEN-09, VM-17, README §7.10): VAR n names the type
 * argument n of the receiver class R of the frame (VM-20), and MVAR n names the type argument n of the method. The
 * methods are those of the instantiation that the code runs, and empty for a method without type parameters.
 */
record Context(List<RuntimeType.Closed> types, List<RuntimeType.Closed> methods) {
}
