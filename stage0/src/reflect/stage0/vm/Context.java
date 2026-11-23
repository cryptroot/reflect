package reflect.stage0.vm;

import java.util.List;

import reflect.stage0.lib.Nullable;

/**
 * The type arguments that a type parameter names in code (GEN-09, VM-17, README §7.10): VAR n names the type
 * argument n of the types, and MVAR n names the type argument n of the methods. The types are null in static code,
 * where VM0 does not run VAR yet. The methods are those of the instantiation that the code runs, and empty for a
 * method without type parameters.
 */
record Context(@Nullable List<RuntimeType.Closed> types, List<RuntimeType.Closed> methods) {
}
