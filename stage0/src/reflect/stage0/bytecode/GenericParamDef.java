package reflect.stage0.bytecode;

import reflect.stage0.lib.ArrayList;
import reflect.stage0.lib.List;

/**
 * A GenericParam row: a type parameter of the type or the method that lists it, with its name, its
 * kind and its bounds, one GenericConstraint row each (BC-11). VAR and MVAR name it by its position
 * among the type parameters of its owner (BC-03).
 */
public final class GenericParamDef {
    private final String name;
    private final int kind;
    private final List<TypeHandle> bounds = new ArrayList<>();

    /** kind is NONE, CLASS or STRUCT of the GenericParam kinds (§3.1). */
    public GenericParamDef(String name, int kind) {
        this.name = name;
        this.kind = kind;
    }

    public String name() {
        return name;
    }

    public int kind() {
        return kind;
    }

    /**
     * The bounds of the type parameter, one GenericConstraint row each, in any order; the writer sorts the
     * rows, and the reader gives them in row order.
     */
    public List<TypeHandle> bounds() {
        return bounds;
    }
}
