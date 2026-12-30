package reflect.stage0.bytecode;

import reflect.stage0.lib.Nullable;

/**
 * Encodes, decodes and checks the values of Constant rows (BC-11, bytecode.md §3.1), and states their rules once, for
 * the writer and the reader: a field has a Constant row exactly when it is const, and the row holds a value that fits
 * the field's type, in the encoding of §3.1. That type is a primitive, reflect.core.String or an enum, whose blob
 * states the code of its backing type, since a reader does not know the backing type of an enum of another module
 * (bytecode.md §3.1); class references and read-only arrays come with later stages.
 */
final class Constants {
    private static final String CORE = "reflect.core";

    private Constants() {
    }

    /** The first rule that the field breaks with its Constant, or null; the owner names the field. */
    static @Nullable String problem(FieldDef field, String owner, String module) {
        @Nullable Constant value = field.constant();
        if (value == null) {
            return (field.flags() & Flags.FIELD_CONST) != 0 ? owner + " is const, so it has a Constant row (bytecode.md §3.1)" : null;
        }
        String problem = rowProblem(field, owner, module);
        if (problem != null) {
            return problem;
        }
        problem = valueProblem(field.type(), value, module);
        return problem == null ? null : owner + ": " + problem;
    }

    /** The first rule that a Constant row of the field breaks whatever its value, or null. */
    static @Nullable String rowProblem(FieldDef field, String owner, String module) {
        if ((field.flags() & Flags.FIELD_CONST) == 0) {
            return owner + " has a Constant row, but is not const (bytecode.md §3.1)";
        }
        String problem = typeProblem(field.type(), module);
        return problem == null ? null : owner + ": " + problem;
    }

    /** The first rule that a value of a field of the type breaks, or null. */
    static @Nullable String valueProblem(TypeSig type, Constant value, String module) {
        String problem = typeProblem(type, module);
        if (problem != null) {
            return problem;
        }
        if (type instanceof TypeSig.Named named && named.valueType()) {
            return enumProblem(named, value);
        }
        boolean text = string(type, module);
        if (text ? !(value instanceof Constant.Text) : !(value instanceof Constant.Bits)) {
            return "the Constant of a " + Signatures.name(type) + " is " + (text ? "a string" : "a number")
                    + " (bytecode.md §3.1)";
        }
        return text || fits(((TypeSig.Primitive) type).code(), ((Constant.Bits) value).bits()) ? null
                : "the Constant does not fit " + Signatures.name(type) + " (bytecode.md §3.1)";
    }

    /** The blob of the value of a field of the type, which breaks no rule: a string holds the offset of its literal. */
    static byte[] encode(TypeSig type, Constant value, HeapWriter literals) {
        var out = new ByteSink();
        if (value instanceof Constant.Text text) {
            out.uleb(literals.literal(text.text()));
        } else if (value instanceof Constant.EnumValue enumValue) {
            out.u8(enumValue.backing());
            number(out, enumValue.backing(), enumValue.bits());
        } else {
            number(out, ((TypeSig.Primitive) type).code(), ((Constant.Bits) value).bits());
        }
        return out.toByteArray();
    }

    /**
     * Decodes the value of a field of the type from its blob, which it fills; a string reads its literal, and the
     * value of an enum the code of its backing type first (bytecode.md §3.1).
     */
    static Constant decode(ByteSource in, TypeSig type, HeapReader literals, String module) throws ModuleFormatException {
        int at = in.position();
        String problem = typeProblem(type, module);
        if (problem != null) {
            throw new ModuleFormatException(at, problem);
        }
        Constant value;
        if (string(type, module)) {
            value = new Constant.Text(literals.literal(in.uleb(), at));
        } else if (type instanceof TypeSig.Primitive primitive) {
            value = new Constant.Bits(number(in, primitive.code()));
        } else {
            int backing = in.u8();
            problem = backingProblem(backing);
            if (problem != null) {
                throw new ModuleFormatException(at, problem);
            }
            value = new Constant.EnumValue(backing, number(in, backing));
        }
        if (!in.atEnd()) {
            throw new ModuleFormatException(in.position(), "the Constant ends before its blob does (bytecode.md §3.1)");
        }
        return value;
    }

    // A number in the encoding of its primitive (§3.1): a signed integer as SLEB128, a float and a double as their
    // bits, and an unsigned integer, a char and a boolean, 0 or 1, as ULEB128, which gives a boolean one byte.
    private static void number(ByteSink out, int code, long bits) {
        switch (code) {
            case SigCode.I8, SigCode.I16, SigCode.I32, SigCode.I64 -> out.sleb(bits);
            case SigCode.F32 -> out.u32((int) bits);
            case SigCode.F64 -> out.u64(bits);
            default -> out.uleb64(bits);
        }
    }

    private static long number(ByteSource in, int code) throws ModuleFormatException {
        return switch (code) {
            case SigCode.I8, SigCode.I16, SigCode.I32, SigCode.I64 -> in.sleb64();
            case SigCode.F32 -> in.u32() & 0xFFFFFFFFL;
            case SigCode.F64 -> in.u64();
            default -> in.uleb64();
        };
    }

    // Why no Constant holds a value of the type yet, or null: a Constant holds a primitive, a reflect.core.String or
    // an enum (bytecode.md §3.1). A reader knows the kind of a type of the module only, so a value type of another
    // module counts as an enum, which a VM checks when it links the field (bytecode.md §3.1).
    private static @Nullable String typeProblem(TypeSig type, String module) {
        boolean primitive = type instanceof TypeSig.Primitive p && p.code() >= SigCode.BOOLEAN && p.code() <= SigCode.F64;
        boolean enumeration = type instanceof TypeSig.Named named && named.valueType()
                && (named.type() instanceof TypeRef || named.type() instanceof TypeDef def && def.kind() == Flags.KIND_ENUM);
        return primitive || enumeration || string(type, module) ? null : "a Constant holds a primitive, a"
                + " reflect.core.String or an enum until later stages, not " + Signatures.name(type)
                + " (bytecode.md §3.1)";
    }

    // The first rule that the value of an enum breaks, or null (bytecode.md §3.1): a value with a backing type, I8 to
    // U64, which is that of the enum when the module defines it, and whose range holds the value.
    private static @Nullable String enumProblem(TypeSig.Named type, Constant value) {
        if (!(value instanceof Constant.EnumValue enumValue)) {
            return "the Constant of a " + Signatures.name(type) + " is a value of its backing type (bytecode.md §3.1)";
        }
        String problem = backingProblem(enumValue.backing());
        if (problem != null) {
            return problem;
        }
        String backing = Signatures.primitiveName(enumValue.backing());
        if (type.type() instanceof TypeDef definition && definition.backing() != enumValue.backing()) {
            return "the Constant states the backing type " + backing + ", but that of " + definition.qualifiedName()
                    + " is " + Signatures.primitiveName(definition.backing()) + " (bytecode.md §3.1)";
        }
        return fits(enumValue.backing(), enumValue.bits()) ? null : "the Constant does not fit " + backing
                + " (bytecode.md §3.1)";
    }

    // Why the Constant of an enum cannot state the code as its backing type, or null (DAT-05, bytecode.md §3.1).
    private static @Nullable String backingProblem(int code) {
        return ModuleWriter.integral(code) ? null : "the backing type of the Constant of an enum is one of I8, U8, I16,"
                + " U16, I32, U32, I64 and U64, not " + ModuleFormatException.hex(code) + " (bytecode.md §3.1)";
    }

    // Whether the type is the class reflect.core.String of the module reflect.core, by name.
    private static boolean string(TypeSig type, String module) {
        if (!(type instanceof TypeSig.Named named) || named.valueType()) {
            return false;
        }
        if (named.type() instanceof TypeRef ref) {
            return ref.scope() instanceof ModuleRef required && required.name().equals(CORE)
                    && ref.namespace().equals(CORE) && ref.name().equals("String");
        }
        // A nested type has namespace 0 (§3.1), so this namespace leaves it out.
        return named.type() instanceof TypeDef def && module.equals(CORE) && def.namespace().equals(CORE)
                && def.name().equals("String");
    }

    // Whether the value fits the primitive: a boolean is 0 or 1, an integer and a char lie in the range of their
    // type, and a float has 32 bits (§3.1).
    private static boolean fits(int code, long bits) {
        return switch (code) {
            case SigCode.BOOLEAN -> bits == 0 || bits == 1;
            case SigCode.I8 -> bits == (byte) bits;
            case SigCode.I16 -> bits == (short) bits;
            case SigCode.I32 -> bits == (int) bits;
            case SigCode.U8 -> (bits & ~0xFFL) == 0;
            case SigCode.U16, SigCode.CHAR -> (bits & ~0xFFFFL) == 0;
            case SigCode.U32, SigCode.F32 -> (bits & ~0xFFFFFFFFL) == 0;
            default -> true;
        };
    }
}
