package reflect.stage0.bytecode;

import reflect.stage0.lib.ArrayList;
import reflect.stage0.lib.HashMap;
import reflect.stage0.lib.List;
import reflect.stage0.lib.Map;
import reflect.stage0.lib.Nullable;

/**
 * The disassembler rfld (development.md §3.2): prints the canonical .rfla text of a module (BC-25), which rfla
 * assembles back to the same bytes (BC-08). The text follows the order of the binary, one directive
 * per line, with four spaces of indentation per level and LF line ends.
 */
public final class Disassembler {
    /** The quoted words of §8.1; a type name or a module name that is one of them takes @ (BC-25). */
    static final String[] WORDS = {"transitive", "static", "to", "hex", "public", "protected", "private", "abstract",
        "final", "sealed", "unsealed", "interface", "struct", "ref", "record", "enum", "annotation", "extends",
        "implements", "const", "backing", "true", "false", "virtual", "native", "extern", "unsafe", "mutating",
        "precompile", "synthesized", "scoped", "this", "class", "i32", "i64", "f32", "f64", "null", "ptr", "uninit",
        "byref", "byref.readonly", "in", "out", "valuetype", "super", "void", "boolean", "byte", "ubyte", "short",
        "ushort", "char", "int", "uint", "long", "ulong", "float", "double", "inf", "bits", "e", "E"};
    // The words of the flags, one per bit from bit 0.
    private static final String[] REQUIRES_WORDS = {"transitive", "static"};
    private static final String[] TYPE_WORDS = {"public", "protected", "private", "abstract", "final", "sealed",
        "unsealed"};
    // The words of the TypeDef kinds, from CLASS, which has none.
    private static final String[] KIND_WORDS = {"", "interface ", "struct ", "ref struct ", "record ", "record struct ",
        "enum ", "annotation "};
    private static final String[] FIELD_WORDS = {"public", "protected", "private", "static", "final", "const", "backing"};
    // CONSTRUCTOR, bit 7, has no word: the name new or static gives it (§3.1).
    private static final String[] METHOD_WORDS = {"public", "protected", "private", "static", "virtual", "abstract",
        "final", "", "native", "extern", "unsafe", "mutating", "const", "precompile", "synthesized"};
    private static final String[] PARAM_WORDS = {"scoped", "this"};
    private static final String[] BYREF_WORDS = {"ref ", "in ", "out "};
    // The words of the verification types, in the order of their tags from I32 (BC-19).
    private static final String[] VERIFICATION_WORDS = {"i32", "i64", "f32", "f64", "null", "ref", "uninit", "byref",
        "byref.readonly", "ptr", "struct", "class"};
    private static final String INDENT = "    ";
    private static final String HEX = "0123456789ABCDEF";

    private final ModuleDef module;
    private final StringBuilder text = new StringBuilder();
    // The top-level types by qualified name, which the name alone means (BC-25).
    private final Map<String, TypeDef> types = new HashMap<>();
    private final Map<TypeRef, Boolean> namedTypes = new HashMap<>();
    private final Map<TypeSpec, Boolean> namedSpecs = new HashMap<>();
    private final Map<MemberRef, Boolean> namedMembers = new HashMap<>();
    private final Map<MethodSpec, Boolean> namedMethodSpecs = new HashMap<>();
    private final Map<FieldDef, TypeDef> fieldOwners = new HashMap<>();
    private final Map<MethodDef, TypeDef> methodOwners = new HashMap<>();
    // The type parameters of the type and of the method that the text prints, whose names hide types (BC-25).
    private List<GenericParamDef> typeScope = new ArrayList<>();
    private List<GenericParamDef> methodScope = new ArrayList<>();

    private Disassembler(ModuleDef module) {
        this.module = module;
    }

    /** The canonical text of the module file, as UTF-8 (BC-25). */
    public static byte[] disassemble(byte[] file) throws ModuleFormatException {
        return Utf8.encode(text(ModuleReader.read(file)));
    }

    /** The canonical text of a module that the reader gave, whose rows come in row order. */
    static String text(ModuleDef module) throws ModuleFormatException {
        var disassembler = new Disassembler(module);
        disassembler.collect();
        disassembler.print();
        return disassembler.text.toString();
    }

    // The TypeRef, TypeSpec, MemberRef and MethodSpec rows that a column, a signature, a TypeSpec row, an
    // instruction, a region, a stack map frame, an Override row or a MethodSpec row names; .typeref, .typespec,
    // .memberref and .methodspec declare the others (BC-25). A MethodSpec row names its method and its
    // type arguments, whether an instruction names the row or not.
    private void collect() {
        for (TypeDef type : module.types()) {
            if (type.enclosing() == null) {
                types.put(topName(type.namespace(), type.name()), type);
            }
            name(type.typeParams());
            name(type.base());
            for (TypeHandle implemented : type.interfaces()) {
                name(implemented);
            }
            for (FieldDef field : type.fields()) {
                fieldOwners.put(field, type);
                name(field.type());
            }
            for (MethodDef method : type.methods()) {
                methodOwners.put(method, type);
                name(method.typeParams());
                name(method.signature());
                for (MethodHandle overridden : method.overrides()) {
                    name(overridden);
                }
                MethodBody body = method.body();
                if (body != null) {
                    name(body);
                }
            }
        }
        for (TypeRef ref : module.typeRefs()) {
            if (ref.scope() instanceof TypeRef outer) {
                namedTypes.put(outer, true);
            }
        }
        for (TypeSpec spec : module.typeSpecs()) {
            name(spec.type());
        }
        for (MemberRef ref : module.memberRefs()) {
            name(ref.parent());
            if (ref.signature() instanceof FieldSig field) {
                name(field.type());
            } else {
                name((MethodSig) ref.signature());
            }
        }
        for (MethodSpec spec : module.methodSpecs()) {
            name(spec.method());
            for (TypeSig argument : spec.arguments()) {
                name(argument);
            }
        }
    }

    private void name(MethodBody body) {
        for (TypeSig local : body.locals()) {
            name(local);
        }
        for (Instruction instruction : body.code()) {
            if (instruction instanceof Instruction.Type type) {
                name(type.type());
            } else if (instruction instanceof Instruction.Field field) {
                name(field.field());
            } else if (instruction instanceof Instruction.Method method) {
                name(method.method());
            } else if (instruction instanceof Instruction.Constrained constrained) {
                name(constrained.type());
                name(constrained.method());
            }
        }
        for (Region region : body.regions()) {
            name(region.type());
        }
        for (Frame frame : body.frames()) {
            for (Frame.VType slot : frame.slots()) {
                name(slot.type());
            }
            for (Frame.VType value : frame.stack()) {
                name(value.type());
            }
        }
    }

    private void name(@Nullable Handle handle) {
        if (handle instanceof TypeRef ref) {
            namedTypes.put(ref, true);
        } else if (handle instanceof TypeSpec spec) {
            namedSpecs.put(spec, true);
        } else if (handle instanceof MemberRef ref) {
            namedMembers.put(ref, true);
        } else if (handle instanceof MethodSpec spec) {
            namedMethodSpecs.put(spec, true);
        }
    }

    private void name(List<GenericParamDef> params) {
        for (GenericParamDef param : params) {
            for (TypeHandle bound : param.bounds()) {
                name(bound);
            }
        }
    }

    private void name(MethodSig signature) {
        name(signature.returnType());
        for (TypeSig param : signature.params()) {
            name(param);
        }
    }

    private void name(@Nullable TypeSig type) {
        if (type instanceof TypeSig.Named named) {
            name(named.type());
        } else if (type instanceof TypeSig.GenericInst generic) {
            name(generic.type());
            for (TypeSig argument : generic.arguments()) {
                name(argument);
            }
        } else if (type instanceof TypeSig.NullableRef nullable) {
            name(nullable.type());
        } else if (type instanceof TypeSig.ArrayOf array) {
            name(array.element());
        } else if (type instanceof TypeSig.PointerTo pointer) {
            name(pointer.element());
        } else if (type instanceof TypeSig.ByRef byRef) {
            name(byRef.type());
        } else if (type instanceof TypeSig.Wildcard wildcard) {
            name(wildcard.bound());
        } else if (type instanceof TypeSig.Intersection intersection) {
            for (TypeSig component : intersection.components()) {
                name(component);
            }
        }
    }

    // The module directives, the classes, then the directives after them, each part in the order of
    // the binary: the header, the tables by ID, the sections by ID.
    private void print() {
        line(0, ".module " + escape(module.name()) + " " + unsigned(module.major()) + "." + unsigned(module.minor()) + "."
                + unsigned(module.patch()));
        if (module.unsafe()) {
            line(0, ".unsafe");
        }
        TypeDef main = module.main();
        if (main != null) {
            line(0, ".main " + qualified(main));
        }
        for (ModuleRef ref : module.requires()) {
            line(0, ".requires " + words(ref.flags(), REQUIRES_WORDS) + escape(ref.name()));
        }
        for (Export export : module.exports()) {
            line(0, (export.kind() == Flags.OPENS ? ".opens " : ".exports ") + export.namespace()
                    + (export.target().isEmpty() ? "" : " to " + escape(export.target())));
        }
        for (TypeDef type : module.types()) {
            if (type.enclosing() == null) {
                text.append('\n');
                type(type, 0);
            }
        }
        var trailing = new ArrayList<String>();
        for (TypeRef ref : module.typeRefs()) {
            if (!namedTypes.containsKey(ref)) {
                trailing.add(".typeref " + typeName(ref));
            }
        }
        for (TypeSpec spec : module.typeSpecs()) {
            if (!namedSpecs.containsKey(spec)) {
                trailing.add(".typespec " + type(spec.type()));
            }
        }
        for (MemberRef ref : module.memberRefs()) {
            if (!namedMembers.containsKey(ref)) {
                trailing.add(".memberref " + (ref.signature() instanceof FieldSig ? fieldRef(ref) : methodRef(ref)));
            }
        }
        for (MethodSpec spec : module.methodSpecs()) {
            if (!namedMethodSpecs.containsKey(spec)) {
                trailing.add(".methodspec " + methodRef(spec));
            }
        }
        for (SourceFile file : sourceFiles()) {
            trailing.add(".source " + string(file.path()) + " hex \"" + hex(file.hash()) + "\"");
        }
        for (Section section : module.ancillary()) {
            trailing.add(".section " + ModuleFormatException.hex(section.id() & 0xFFFFFFFFL) + " hex \""
                    + hex(section.content()) + "\"");
        }
        if (!trailing.isEmpty()) {
            text.append('\n');
            for (String directive : trailing) {
                line(0, directive);
            }
        }
    }

    // A .class with its kind, flags, type parameters, backing type, base type and interfaces; its nested types
    // follow its members. A nested type names only itself (BC-08), and has type parameters of its own.
    private void type(TypeDef type, int depth) {
        typeScope = type.typeParams();
        var head = new StringBuilder(".class ").append(words(type.flags(), TYPE_WORDS)).append(KIND_WORDS[type.kind()])
                .append(type.enclosing() == null ? qualified(type) : escape(type.name())).append(typeParams(typeScope));
        if (type.kind() == Flags.KIND_ENUM) {
            head.append(" : ").append(Signatures.primitiveName(type.backing()));
        }
        TypeHandle base = type.base();
        if (base != null) {
            head.append(" extends ").append(typeName(base));
        }
        for (int i = 0; i < type.interfaces().size(); i++) {
            head.append(i == 0 ? " implements " : ", ").append(typeName(type.interfaces().get(i)));
        }
        line(depth, head.append(" {").toString());
        for (FieldDef field : type.fields()) {
            Constant value = field.constant();
            line(depth + 1, ".field " + words(field.flags(), FIELD_WORDS) + type(field.type()) + " " + field.name()
                    + (value == null ? "" : " = " + constant(field.type(), value)));
        }
        for (MethodDef method : type.methods()) {
            method(method, depth + 1);
        }
        for (TypeDef nested : module.types()) {
            if (nested.enclosing() == type) {
                type(nested, depth + 1);
            }
        }
        typeScope = new ArrayList<>();
        line(depth, "}");
    }

    // TypeParams of §8.1 in row order: each name, which stands where the grammar takes no word and so needs no @
    // (BC-25), then after extends the word of its kind and its bounds in row order, joined by & (BC-25).
    private String typeParams(List<GenericParamDef> params) {
        if (params.isEmpty()) {
            return "";
        }
        var text = new StringBuilder("<");
        for (int i = 0; i < params.size(); i++) {
            GenericParamDef param = params.get(i);
            text.append(i == 0 ? "" : ", ").append(param.name());
            String joint = " extends ";
            if (param.kind() != Flags.GENERIC_NONE) {
                text.append(joint).append(param.kind() == Flags.GENERIC_CLASS ? "class" : "struct");
                joint = " & ";
            }
            for (TypeHandle bound : param.bounds()) {
                text.append(joint).append(typeName(bound));
                joint = " & ";
            }
        }
        return text.append('>').toString();
    }

    // A .method with its flags, return type, name and parameters; ... after the type of the last
    // parameter of a variadic method (MEM-10). Its .override lines come first in its braces, in row
    // order (BC-25).
    private void method(MethodDef method, int depth) {
        MethodSig signature = method.signature();
        methodScope = method.typeParams();
        var head = new StringBuilder(".method ").append(words(method.flags(), METHOD_WORDS))
                .append(type(signature.returnType())).append(' ').append(method.name()).append(typeParams(methodScope))
                .append('(');
        List<TypeSig> types = signature.params();
        for (int i = 0; i < types.size(); i++) {
            ParamDef param = method.params().get(i);
            head.append(i == 0 ? "" : ", ").append(words(param.flags(), PARAM_WORDS)).append(type(types.get(i)))
                    .append(variadic(signature, i) ? "..." : "").append(param.name().isEmpty() ? "" : " " + param.name());
        }
        line(depth, head.append(") {").toString());
        for (MethodHandle overridden : method.overrides()) {
            line(depth + 1, ".override " + methodRef(overridden));
        }
        MethodBody body = method.body();
        if (body != null) {
            body(body, depth + 1);
        }
        methodScope = new ArrayList<>();
        line(depth, "}");
    }

    // The source files that line entries name, in the order of DEBUG: by first use, methods in row order.
    private List<SourceFile> sourceFiles() {
        var files = new ArrayList<SourceFile>();
        Map<String, Boolean> paths = new HashMap<>();
        for (TypeDef type : module.types()) {
            for (MethodDef method : type.methods()) {
                MethodBody body = method.body();
                if (body == null) {
                    continue;
                }
                for (Line entry : body.lines()) {
                    if (!paths.containsKey(entry.file().path())) {
                        paths.put(entry.file().path(), true);
                        files.add(entry.file());
                    }
                }
            }
        }
        return files;
    }

    // A body: .maxstack, .locals with the names that DEBUG holds, then before each instruction its label,
    // its line entry and its stack map frame, a label at the end of the code, and the regions in the
    // order of BC-18. A .line names its file when the file changes.
    private void body(MethodBody body, int depth) {
        line(depth, ".maxstack " + unsigned(body.maxStack()));
        List<TypeSig> locals = body.locals();
        if (!locals.isEmpty()) {
            var names = new String[locals.size()];
            for (LocalName local : body.localNames()) {
                names[local.index()] = local.name();
            }
            var text = new StringBuilder(".locals (");
            for (int i = 0; i < locals.size(); i++) {
                text.append(i == 0 ? "" : ", ").append(type(locals.get(i))).append(names[i] == null ? "" : " " + names[i]);
            }
            line(depth, text.append(')').toString());
        }
        List<Instruction> code = body.code();
        int[] labels = labels(body);
        var lines = new Line[code.size()];
        for (Line entry : body.lines()) {
            lines[entry.at().index()] = entry;
        }
        var frames = new Frame[code.size()];
        for (Frame frame : body.frames()) {
            frames[frame.at().index()] = frame;
        }
        String path = "";
        for (int i = 0; i <= code.size(); i++) {
            if (labels[i] >= 0) {
                line(depth - 1, "L" + labels[i] + ":");
            }
            if (i == code.size()) {
                break;
            }
            Line entry = lines[i];
            if (entry != null) {
                String file = entry.file().path();
                line(depth, ".line " + (file.equals(path) ? "" : string(file) + " ") + unsigned(entry.number()));
                path = file;
            }
            Frame frame = frames[i];
            if (frame != null) {
                line(depth, ".stackmap " + verificationTypes(frame.slots()) + " " + verificationTypes(frame.stack()));
            }
            line(depth, instruction(code.get(i), labels));
        }
        for (Region region : body.regions()) {
            TypeHandle caught = region.type();
            line(depth, ".try L" + labels[region.tryStart().index()] + " L" + labels[region.tryEnd().index()]
                    + (caught == null ? " .finally" : " .catch " + typeName(caught)) + " L"
                    + labels[region.handlerStart().index()] + " L" + labels[region.handlerEnd().index()]);
        }
    }

    // The label of each place of the code, the end included, numbered in code order: the targets of
    // branches and switches and the bounds of regions; -1 where none stands.
    private static int[] labels(MethodBody body) {
        List<Instruction> code = body.code();
        var marked = new boolean[code.size() + 1];
        for (Instruction instruction : code) {
            if (instruction instanceof Instruction.Branch branch) {
                marked[branch.target().index()] = true;
            } else if (instruction instanceof Instruction.Switch choice) {
                for (Label target : choice.targets()) {
                    marked[target.index()] = true;
                }
            }
        }
        for (Region region : body.regions()) {
            marked[region.tryStart().index()] = true;
            marked[region.tryEnd().index()] = true;
            marked[region.handlerStart().index()] = true;
            marked[region.handlerEnd().index()] = true;
        }
        var labels = new int[marked.length];
        int next = 0;
        for (int i = 0; i < marked.length; i++) {
            labels[i] = marked[i] ? next++ : -1;
        }
        return labels;
    }

    // A mnemonic, then the operands of its operand kind (§5.1) as the binary holds them.
    private String instruction(Instruction instruction, int[] labels) {
        String mnemonic = Opcode.mnemonic(instruction.opcode());
        int kind = Opcode.operands(instruction.opcode());
        if (instruction instanceof Instruction.Value32 value) {
            return mnemonic + " " + (kind == Opcode.OPERAND_I4 ? String.valueOf(value.value()) : real32(value.value()));
        }
        if (instruction instanceof Instruction.Value64 value) {
            return mnemonic + " " + (kind == Opcode.OPERAND_I8 ? String.valueOf(value.value()) : real64(value.value()));
        }
        if (instruction instanceof Instruction.Literal literal) {
            return mnemonic + " " + string(literal.text());
        }
        if (instruction instanceof Instruction.Index index) {
            return mnemonic + " " + unsigned(index.index());
        }
        if (instruction instanceof Instruction.Indexes indexes) {
            return mnemonic + " " + unsigned(indexes.first()) + " " + unsigned(indexes.second());
        }
        if (instruction instanceof Instruction.Type type) {
            return mnemonic + " " + typeName(type.type());
        }
        if (instruction instanceof Instruction.Field field) {
            return mnemonic + " " + fieldRef(field.field());
        }
        if (instruction instanceof Instruction.Method method) {
            return mnemonic + " " + methodRef(method.method());
        }
        if (instruction instanceof Instruction.Constrained constrained) {
            return mnemonic + " " + typeName(constrained.type()) + " " + methodRef(constrained.method());
        }
        if (instruction instanceof Instruction.Branch branch) {
            return mnemonic + " L" + labels[branch.target().index()];
        }
        if (instruction instanceof Instruction.Switch choice) {
            var text = new StringBuilder(mnemonic).append(" (");
            for (int i = 0; i < choice.targets().size(); i++) {
                text.append(i == 0 ? "L" : ", L").append(labels[choice.targets().get(i).index()]);
            }
            return text.append(')').toString();
        }
        return mnemonic;
    }

    // VTypes of §8.1 in parentheses: a word per tag, and the type that a tag with a token names.
    private String verificationTypes(List<Frame.VType> types) {
        var text = new StringBuilder("(");
        for (int i = 0; i < types.size(); i++) {
            Frame.VType type = types.get(i);
            TypeHandle named = type.type();
            text.append(i == 0 ? "" : ", ").append(VERIFICATION_WORDS[type.tag() - VerificationType.I32])
                    .append(named == null ? "" : " " + typeName(named));
        }
        return text.append(')').toString();
    }

    // Constant of §8.1 (BC-25): true or false, a signed decimal for a signed type, an unsigned one for an unsigned type
    // and a char, a float as an operand, a string with its escapes, and for an enum the backing type that the row
    // states, by its struct as a signature spells it, before its number (BC-25).
    private static String constant(TypeSig type, Constant value) {
        if (value instanceof Constant.Text text) {
            return string(text.text());
        }
        if (value instanceof Constant.EnumValue enumValue) {
            return Signatures.primitiveName(enumValue.backing()) + " " + number(enumValue.backing(), enumValue.bits());
        }
        return number(((TypeSig.Primitive) type).code(), ((Constant.Bits) value).bits());
    }

    private static String number(int code, long bits) {
        return switch (code) {
            case SigCode.BOOLEAN -> bits == 0 ? "false" : "true";
            case SigCode.I8, SigCode.I16, SigCode.I32, SigCode.I64 -> String.valueOf(bits);
            case SigCode.F32 -> real32((int) bits);
            case SigCode.F64 -> real64(bits);
            default -> Long.toUnsignedString(bits);
        };
    }

    // Real of §8.1: the shortest decimal that reads back to the same float, an infinity, or the bits of a NaN.
    private static String real32(int bits) {
        float value = Float.intBitsToFloat(bits);
        if (Float.isNaN(value)) {
            return "bits " + ModuleFormatException.hex(bits & 0xFFFFFFFFL);
        }
        return Float.isInfinite(value) ? (value > 0 ? "inf" : "-inf") : Float.toString(value);
    }

    private static String real64(long bits) {
        double value = Double.longBitsToDouble(bits);
        if (Double.isNaN(value)) {
            return "bits " + ModuleFormatException.hex(bits);
        }
        return Double.isInfinite(value) ? (value > 0 ? "inf" : "-inf") : Double.toString(value);
    }

    // String of §8.1: printable ASCII as it is, and an escape for each other code unit, with four hexadecimal
    // digits where §8.1 has no shorter one.
    private static String string(String value) {
        var text = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                text.append('\\').append(c);
            } else if (c == '\n') {
                text.append("\\n");
            } else if (c == '\t') {
                text.append("\\t");
            } else if (c == '\r') {
                text.append("\\r");
            } else if (c == 0) {
                text.append("\\0");
            } else if (c >= 0x20 && c < 0x7F) {
                text.append(c);
            } else {
                text.append("\\u").append(HEX.charAt((c >> 12) & 0xF)).append(HEX.charAt((c >> 8) & 0xF))
                        .append(HEX.charAt((c >> 4) & 0xF)).append(HEX.charAt(c & 0xF));
            }
        }
        return text.append('"').toString();
    }

    // FieldRef of §8.1 in its full form (BC-25): the type of the field, then the type that holds it.
    private String fieldRef(FieldHandle field) {
        if (field instanceof FieldDef def) {
            return type(def.type()) + " " + typeName(fieldOwners.get(def)) + "::" + def.name();
        }
        var ref = (MemberRef) field;
        return type(((FieldSig) ref.signature()).type()) + " " + typeName(ref.parent()) + "::" + ref.name();
    }

    // MethodRef of §8.1 in its full form (BC-25): static, the return type, the type that holds the method and
    // its name. A GENERIC method has its count of type parameters, and a MethodSpec has its type arguments
    // in its place (BC-25). Then come the parameter types.
    private String methodRef(MethodHandle method) {
        MethodHandle declared = method instanceof MethodSpec spec ? spec.method() : method;
        TypeHandle holder;
        String name;
        MethodSig signature;
        if (declared instanceof MethodDef def) {
            holder = methodOwners.get(def);
            name = def.name();
            signature = def.signature();
        } else {
            var ref = (MemberRef) declared;
            holder = ref.parent();
            name = ref.name();
            signature = (MethodSig) ref.signature();
        }
        var text = new StringBuilder((signature.flags() & SigCode.METHOD_STATIC) != 0 ? "static " : "")
                .append(type(signature.returnType())).append(' ').append(typeName(holder)).append("::").append(name);
        if (method instanceof MethodSpec spec) {
            for (int i = 0; i < spec.arguments().size(); i++) {
                text.append(i == 0 ? "<" : ", ").append(type(spec.arguments().get(i)));
            }
            text.append('>');
        } else if (signature.typeParams() > 0) {
            text.append('<').append(unsigned(signature.typeParams())).append('>');
        }
        text.append('(');
        for (int i = 0; i < signature.params().size(); i++) {
            text.append(i == 0 ? "" : ", ").append(type(signature.params().get(i))).append(variadic(signature, i) ? "..." : "");
        }
        return text.append(')').toString();
    }

    private static boolean variadic(MethodSig signature, int param) {
        return (signature.flags() & SigCode.METHOD_VARIADIC) != 0 && param == signature.params().size() - 1;
    }

    // A type as a signature holds it (BC-03): a primitive by its struct (BC-25), and valuetype before a value
    // type, the module's own too (BC-25).
    private String type(TypeSig type) {
        if (type instanceof TypeSig.Primitive primitive) {
            return primitive.code() == SigCode.VOID ? "void" : Signatures.primitiveName(primitive.code());
        }
        if (type instanceof TypeSig.Named named) {
            return (named.valueType() ? "valuetype " : "") + typeName(named.type());
        }
        if (type instanceof TypeSig.GenericInst generic) {
            var text = new StringBuilder(type(generic.type()));
            for (int i = 0; i < generic.arguments().size(); i++) {
                text.append(i == 0 ? "<" : ", ").append(type(generic.arguments().get(i)));
            }
            return text.append('>').toString();
        }
        if (type instanceof TypeSig.TypeVar variable) {
            return (variable.method() ? "!!" : "!") + unsigned(variable.index());
        }
        if (type instanceof TypeSig.NullableRef nullable) {
            return type(nullable.type()) + "?";
        }
        if (type instanceof TypeSig.ArrayOf array) {
            return type(array.element()) + "[]";
        }
        if (type instanceof TypeSig.PointerTo pointer) {
            return type(pointer.element()) + "*";
        }
        if (type instanceof TypeSig.ByRef byRef) {
            return BYREF_WORDS[byRef.kind()] + type(byRef.type());
        }
        if (type instanceof TypeSig.Wildcard wildcard) {
            TypeSig bound = wildcard.bound();
            return bound == null ? "?" : (wildcard.kind() == SigCode.WILDCARD_EXTENDS ? "? extends " : "? super ")
                    + type(bound);
        }
        var text = new StringBuilder("(");
        List<TypeSig> components = ((TypeSig.Intersection) type).components();
        for (int i = 0; i < components.size(); i++) {
            text.append(i == 0 ? "" : " & ").append(type(components.get(i)));
        }
        return text.append(')').toString();
    }

    // A type as a token names it: a TypeDef or TypeRef row by its name, with the module in brackets where the
    // name alone means another type, the primitive or a type parameter in scope (BC-25), and a TypeSpec
    // row by its type as a signature spells it, valuetype included (BC-25). A TypeRef in the global namespace
    // has brackets always, since no module holds that namespace.
    private String typeName(TypeHandle type) {
        if (type instanceof TypeSpec spec) {
            return type(spec.type());
        }
        if (type instanceof TypeDef def) {
            boolean top = def.enclosing() == null;
            boolean struct = top && Signatures.primitiveCode(def.namespace(), def.name()) != 0;
            boolean hidden = top && def.namespace().isEmpty() && (named(methodScope, def.name())
                    || named(typeScope, def.name()));
            return (struct || hidden ? "[" + escape(module.name()) + "]" : "") + qualified(def);
        }
        var ref = (TypeRef) type;
        TypeRef top = ref;
        while (top.scope() instanceof TypeRef outer) {
            top = outer;
        }
        var required = (ModuleRef) top.scope();
        @Nullable ModuleRef prefix = prefixModule(top.namespace());
        boolean plain = prefix != null && prefix.name().equals(required.name())
                && !types.containsKey(topName(top.namespace(), top.name()))
                && !(ref == top && Signatures.primitiveCode(ref.namespace(), ref.name()) != 0);
        return (plain ? "" : "[" + escape(required.name()) + "]") + qualified(ref);
    }

    // The spelling of GEN-12, with @ before the name of a top-level type that is a word (BC-25).
    private static String qualified(TypeHandle type) {
        if (type instanceof TypeDef def) {
            TypeDef outer = def.enclosing();
            return outer != null ? qualified(outer) + "/" + def.name() : escape(topName(def.namespace(), def.name()));
        }
        var ref = (TypeRef) type;
        return ref.scope() instanceof TypeRef outer ? qualified(outer) + "/" + ref.name()
                : escape(topName(ref.namespace(), ref.name()));
    }

    private static boolean named(List<GenericParamDef> params, String name) {
        for (GenericParamDef param : params) {
            if (param.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static String topName(String namespace, String name) {
        return namespace.isEmpty() ? name : namespace + "." + name;
    }

    // The required module whose name is the namespace or its longest prefix at a dot (BC-25).
    private @Nullable ModuleRef prefixModule(String namespace) {
        @Nullable ModuleRef best = null;
        for (ModuleRef ref : module.requires()) {
            String candidate = ref.name();
            boolean prefix = namespace.equals(candidate) || namespace.startsWith(candidate + ".");
            if (prefix && (best == null || candidate.length() > best.name().length())) {
                best = ref;
            }
        }
        return best;
    }

    // The name, with @ before it when it is a word of the grammar (BC-25).
    private static String escape(String name) {
        for (String word : WORDS) {
            if (word.equals(name)) {
                return "@" + name;
            }
        }
        return name;
    }

    // The words of the flags that are set, each followed by a space, in the order of their bits.
    private static String words(int flags, String[] words) {
        var text = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            if ((flags & (1 << i)) != 0 && !words[i].isEmpty()) {
                text.append(words[i]).append(' ');
            }
        }
        return text.toString();
    }

    private static String unsigned(int value) {
        return String.valueOf(value & 0xFFFFFFFFL);
    }

    // Pairs of uppercase hexadecimal digits.
    private static String hex(byte[] bytes) {
        var text = new StringBuilder();
        for (byte b : bytes) {
            text.append(HEX.charAt((b >> 4) & 0xF)).append(HEX.charAt(b & 0xF));
        }
        return text.toString();
    }

    private void line(int depth, String content) {
        for (int i = 0; i < depth; i++) {
            text.append(INDENT);
        }
        text.append(content).append('\n');
    }
}
