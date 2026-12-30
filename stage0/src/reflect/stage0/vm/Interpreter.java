package reflect.stage0.vm;

import java.util.ArrayDeque;
import java.util.Arrays;

import reflect.stage0.bytecode.Constant;
import reflect.stage0.bytecode.Flags;
import reflect.stage0.bytecode.Instruction;
import reflect.stage0.bytecode.Label;
import reflect.stage0.bytecode.MethodHandle;
import reflect.stage0.bytecode.MethodSpec;
import reflect.stage0.bytecode.Opcode;
import reflect.stage0.bytecode.Region;
import reflect.stage0.bytecode.SigCode;
import reflect.stage0.bytecode.TypeHandle;
import reflect.stage0.bytecode.TypeSig;
import reflect.stage0.bytecode.TypeSpec;
import reflect.stage0.lib.List;
import reflect.stage0.lib.Nullable;

/**
 * The interpreter of VM0 (BOOT-04): one Java call per Reflect call, and a switch over the opcodes
 * of the stack bytecode. Locals and the operand stack hold Java values: Integer for i32, Long for
 * i64, Float for f32, Double for f64, and an Instance, an ArrayInstance, a Box, a String or null for
 * a reference.
 */
final class Interpreter {
    // The canonical NaN of each format (NUM-04, MA-01): the positive quiet NaN with payload 0. Java's
    // arithmetic gives other NaNs, such as 0xFFF8000000000000 for 0.0 / 0.0 on x86-64 (VM-39).
    private static final float NAN32 = Float.intBitsToFloat(0x7FC00000);
    private static final double NAN64 = Double.longBitsToDouble(0x7FF8000000000000L);

    private Interpreter() {
    }

    /**
     * Runs a method on its arguments, this first unless it is static; the result, or null for void. Each run, of a native
     * too, is a frame of VM0, and a call that would make more than the stack holds throws StackOverflowError (VM-20).
     * VM0 raises the exception of a fault of a native in the native's frame, which its trace shows (VM-21).
     */
    static @Nullable Object invoke(Vm vm, RuntimeMethod method, Object[] arguments) {
        // The receiver class R of the frame is the type of the method, which the call names (VM-20).
        Frame frame = vm.enter(method, method.type());
        try {
            Natives.Native code = method.nativeCode();
            if (code != null) {
                try {
                    return code.call(vm, arguments);
                } catch (Fault fault) {
                    throw new Thrown(vm.raise(fault));
                }
            }
            Instruction[] instructions = method.code();
            if (instructions == null) {
                if (method.isAbstract()) {
                    // An AbstractMemberError (VM-31).
                    throw new Fault(Fault.ABSTRACT_MEMBER_ERROR, "a call reaches the abstract method "
                            + method.signature());
                }
                throw new Stop("VM0 does not run " + method.name() + ", which has no body and no native");
            }
            return execute(vm, method, frame, instructions, arguments);
        } finally {
            vm.leave(frame);
        }
    }

    /**
     * The method that a call of the target runs on the receiver (VM-04, BC-06): for a method of a class,
     * the method in the target's slot of the receiver's run-time type, and for a method of an interface,
     * the implementation that the interface table of that type gives; the target itself when it has no
     * slot. An abstract method there is an AbstractMemberError (VM-31).
     */
    static RuntimeMethod dispatch(Vm vm, RuntimeMethod target, Object receiver) {
        if (!target.hasSlot()) {
            return target;
        }
        // A call on a box runs the method of reflect.core.Object that it names, and an interface call stops VM0
        // (VM-33). The own methods of a value type, such as compareTo of Int32, run only through call.constrained
        // (BC-16).
        if (receiver instanceof Box box) {
            if (target.type().isInterface()) {
                throw new Stop("VM0 does not run interface calls on boxes yet, such as " + target.signature() + " on a "
                        + box.type().name());
            }
            return target;
        }
        RuntimeType type = vm.typeOf(receiver);
        RuntimeMethod found = target.type().isInterface() ? type.implementation(vm, target)
                : type.implementation(target);
        if (found.isAbstract()) {
            throw new Fault(Fault.ABSTRACT_MEMBER_ERROR, type.name() + " does not implement " + found.signature());
        }
        return found;
    }

    private static @Nullable Object execute(Vm vm, RuntimeMethod method, Frame frame, Instruction[] code,
            Object[] arguments) {
        Object[] links = method.links();
        Object[] locals = method.zeros(vm, frame.context()).clone();
        Object[] stack = new Object[method.maxStack()];
        // The object that a constructor runs on, which starg cannot change (BC-23).
        @Nullable Object self = arguments.length > 0 ? arguments[0] : null;
        // The handlers that run, the innermost first (VM-06), from the start of the first one.
        @Nullable ArrayDeque<Running> running = null;
        // Where the search for an exception starts: at the first region, for the instruction at pc; or, when endfinally
        // resumes it, at the region after its finally, for the instruction where the exception occurred (VM-06).
        int from = 0;
        int at = -1;
        int sp = 0;
        int pc = 0;
        while (true) {
            try {
                if (pc == code.length) {
                    throw new Stop(method.name() + ": the code ends without ret");
                }
                Instruction instruction = code[pc];
                frame.at(pc);
                vm.count(instruction.opcode());
                // A pointer to an argument or a local is no value of a fixed-count instruction that pops it (BC-16).
                for (int i = 1; i <= Opcode.pops(instruction.opcode()) && i <= sp; i++) {
                    noPointer(stack[sp - i], method, pc, instruction);
                }
                switch (instruction.opcode()) {
                    case Opcode.NOP -> {
                    }
                    case Opcode.LDNULL -> stack[sp++] = null;
                    case Opcode.LDC_I4 -> stack[sp++] = ((Instruction.Value32) instruction).value();
                    case Opcode.LDC_I8 -> stack[sp++] = ((Instruction.Value64) instruction).value();
                    case Opcode.LDC_R4 -> stack[sp++] = Float.intBitsToFloat(((Instruction.Value32) instruction).value());
                    case Opcode.LDC_R8 -> stack[sp++] = Double.longBitsToDouble(((Instruction.Value64) instruction).value());
                    case Opcode.LDSTR -> {
                        if (links[pc] == null) {
                            links[pc] = vm.literal(((Instruction.Literal) instruction).text());
                        }
                        stack[sp++] = links[pc];
                    }
                    // ldtype pushes the class object of the type that it names, linked at its first execution (VM-16),
                    // which initializes no class (BC-15, VM-34).
                    case Opcode.LDTYPE -> {
                        if (links[pc] == null) {
                            links[pc] = vm.classObject(vm.closed(method.type().module(),
                                    ((Instruction.Type) instruction).type(), frame.context()), "ldtype");
                        }
                        stack[sp++] = links[pc];
                    }
                    // ldconst reads the Constant row of a const field, which is no active use of its class (VM-07).
                    case Opcode.LDCONST -> {
                        if (links[pc] == null) {
                            links[pc] = constant(vm, method, frame.context(), instruction);
                        }
                        stack[sp++] = links[pc];
                    }
                    case Opcode.DUP -> {
                        stack[sp] = stack[sp - 1];
                        sp++;
                    }
                    case Opcode.POP -> stack[--sp] = null;
                    case Opcode.LDARG -> stack[sp++] = arguments[((Instruction.Index) instruction).index()];
                    case Opcode.STARG -> arguments[((Instruction.Index) instruction).index()] = stack[--sp];
                    case Opcode.LDLOC -> stack[sp++] = locals[((Instruction.Index) instruction).index()];
                    case Opcode.STLOC -> locals[((Instruction.Index) instruction).index()] = stack[--sp];
                    // ldarga and ldloca make a pointer to a slot of the frame, which call.constrained takes (BC-04,
                    // BC-16).
                    case Opcode.LDARGA -> stack[sp++] = new Pointer(arguments, ((Instruction.Index) instruction).index());
                    case Opcode.LDLOCA -> stack[sp++] = new Pointer(locals, ((Instruction.Index) instruction).index());
                    case Opcode.ADD_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) + b;
                    }
                    case Opcode.SUB_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) - b;
                    }
                    case Opcode.MUL_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) * b;
                    }
                    case Opcode.DIV_I32 -> {
                        int b = divisor(i32(stack[--sp]));
                        stack[sp - 1] = i32(stack[sp - 1]) / b;
                    }
                    case Opcode.REM_I32 -> {
                        int b = divisor(i32(stack[--sp]));
                        stack[sp - 1] = i32(stack[sp - 1]) % b;
                    }
                    case Opcode.NEG_I32 -> stack[sp - 1] = -i32(stack[sp - 1]);
                    case Opcode.AND_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) & b;
                    }
                    case Opcode.OR_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) | b;
                    }
                    case Opcode.XOR_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) ^ b;
                    }
                    case Opcode.NOT_I32 -> stack[sp - 1] = ~i32(stack[sp - 1]);
                    // Java masks the count of a shift to its low 5 bits, as BC-04 does.
                    case Opcode.SHL_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) << b;
                    }
                    case Opcode.SHR_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) >> b;
                    }
                    case Opcode.SHR_UN_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) >>> b;
                    }
                    case Opcode.ADD_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) + b;
                    }
                    case Opcode.SUB_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) - b;
                    }
                    case Opcode.MUL_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) * b;
                    }
                    case Opcode.DIV_I64 -> {
                        long b = divisor(i64(stack[--sp]));
                        stack[sp - 1] = i64(stack[sp - 1]) / b;
                    }
                    case Opcode.REM_I64 -> {
                        long b = divisor(i64(stack[--sp]));
                        stack[sp - 1] = i64(stack[sp - 1]) % b;
                    }
                    case Opcode.NEG_I64 -> stack[sp - 1] = -i64(stack[sp - 1]);
                    case Opcode.AND_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) & b;
                    }
                    case Opcode.OR_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) | b;
                    }
                    case Opcode.XOR_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) ^ b;
                    }
                    case Opcode.NOT_I64 -> stack[sp - 1] = ~i64(stack[sp - 1]);
                    // The count of a 64-bit shift is an i32 (BC-04), which Java masks to its low 6 bits.
                    case Opcode.SHL_I64 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) << b;
                    }
                    case Opcode.SHR_I64 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) >> b;
                    }
                    case Opcode.SHR_UN_I64 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) >>> b;
                    }
                    // Java's float and double arithmetic is IEEE 754 with round to nearest (NUM-04), and its
                    // remainder truncates the quotient, as BC-04 asks. A NaN result is the canonical NaN
                    // (MA-01, NUM-04), and neg changes only the sign bit.
                    case Opcode.ADD_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = canonical(f32(stack[sp - 1]) + b);
                    }
                    case Opcode.SUB_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = canonical(f32(stack[sp - 1]) - b);
                    }
                    case Opcode.MUL_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = canonical(f32(stack[sp - 1]) * b);
                    }
                    case Opcode.DIV_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = canonical(f32(stack[sp - 1]) / b);
                    }
                    case Opcode.REM_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = canonical(f32(stack[sp - 1]) % b);
                    }
                    case Opcode.NEG_F32 -> stack[sp - 1] = Float.intBitsToFloat(Float.floatToRawIntBits(f32(stack[sp - 1]))
                            ^ 0x80000000);
                    case Opcode.ADD_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = canonical(f64(stack[sp - 1]) + b);
                    }
                    case Opcode.SUB_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = canonical(f64(stack[sp - 1]) - b);
                    }
                    case Opcode.MUL_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = canonical(f64(stack[sp - 1]) * b);
                    }
                    case Opcode.DIV_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = canonical(f64(stack[sp - 1]) / b);
                    }
                    case Opcode.REM_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = canonical(f64(stack[sp - 1]) % b);
                    }
                    case Opcode.NEG_F64 -> stack[sp - 1] = Double.longBitsToDouble(Double.doubleToRawLongBits(
                            f64(stack[sp - 1])) ^ 0x8000000000000000L);
                    // A comparison pushes the i32 1 or 0. Java compares floats per IEEE 754, so a NaN is
                    // unordered, and 0.0 equals -0.0 (NUM-04).
                    case Opcode.CEQ_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) == b ? 1 : 0;
                    }
                    case Opcode.CEQ_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) == b ? 1 : 0;
                    }
                    case Opcode.CEQ_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = f32(stack[sp - 1]) == b ? 1 : 0;
                    }
                    case Opcode.CEQ_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = f64(stack[sp - 1]) == b ? 1 : 0;
                    }
                    case Opcode.CLT_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) < b ? 1 : 0;
                    }
                    case Opcode.CLT_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) < b ? 1 : 0;
                    }
                    case Opcode.CLT_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = f32(stack[sp - 1]) < b ? 1 : 0;
                    }
                    case Opcode.CLT_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = f64(stack[sp - 1]) < b ? 1 : 0;
                    }
                    case Opcode.CLE_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) <= b ? 1 : 0;
                    }
                    case Opcode.CLE_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) <= b ? 1 : 0;
                    }
                    case Opcode.CLE_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = f32(stack[sp - 1]) <= b ? 1 : 0;
                    }
                    case Opcode.CLE_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = f64(stack[sp - 1]) <= b ? 1 : 0;
                    }
                    case Opcode.CGT_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) > b ? 1 : 0;
                    }
                    case Opcode.CGT_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) > b ? 1 : 0;
                    }
                    case Opcode.CGT_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = f32(stack[sp - 1]) > b ? 1 : 0;
                    }
                    case Opcode.CGT_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = f64(stack[sp - 1]) > b ? 1 : 0;
                    }
                    case Opcode.CGE_I32 -> {
                        int b = i32(stack[--sp]);
                        stack[sp - 1] = i32(stack[sp - 1]) >= b ? 1 : 0;
                    }
                    case Opcode.CGE_I64 -> {
                        long b = i64(stack[--sp]);
                        stack[sp - 1] = i64(stack[sp - 1]) >= b ? 1 : 0;
                    }
                    case Opcode.CGE_F32 -> {
                        float b = f32(stack[--sp]);
                        stack[sp - 1] = f32(stack[sp - 1]) >= b ? 1 : 0;
                    }
                    case Opcode.CGE_F64 -> {
                        double b = f64(stack[--sp]);
                        stack[sp - 1] = f64(stack[sp - 1]) >= b ? 1 : 0;
                    }
                    // ceq.ref compares identity (OPR-04), and two boxes by class and contents (DAT-09, VM-33).
                    case Opcode.CEQ_REF -> {
                        Object b = reference(stack[--sp], method, pc);
                        stack[sp - 1] = same(reference(stack[sp - 1], method, pc), b) ? 1 : 0;
                    }
                    // Java's casts give the conversions of BC-04: integers wrap, an integer becomes the nearest
                    // float, and a float becomes an integer by truncation, saturated, with NaN as 0 (NUM-03).
                    // Between f32 and f64, a NaN becomes the canonical NaN (MA-01, NUM-04).
                    case Opcode.CONV_I32_I8 -> stack[sp - 1] = (int) (byte) i32(stack[sp - 1]);
                    case Opcode.CONV_I32_I16 -> stack[sp - 1] = (int) (short) i32(stack[sp - 1]);
                    case Opcode.CONV_I32_U16 -> stack[sp - 1] = (int) (char) i32(stack[sp - 1]);
                    case Opcode.CONV_I32_I64 -> stack[sp - 1] = (long) i32(stack[sp - 1]);
                    case Opcode.CONV_I32_F32 -> stack[sp - 1] = (float) i32(stack[sp - 1]);
                    case Opcode.CONV_I32_F64 -> stack[sp - 1] = (double) i32(stack[sp - 1]);
                    case Opcode.CONV_I64_I32 -> stack[sp - 1] = (int) i64(stack[sp - 1]);
                    case Opcode.CONV_I64_F32 -> stack[sp - 1] = (float) i64(stack[sp - 1]);
                    case Opcode.CONV_I64_F64 -> stack[sp - 1] = (double) i64(stack[sp - 1]);
                    case Opcode.CONV_F32_I32 -> stack[sp - 1] = (int) f32(stack[sp - 1]);
                    case Opcode.CONV_F32_I64 -> stack[sp - 1] = (long) f32(stack[sp - 1]);
                    case Opcode.CONV_F32_F64 -> stack[sp - 1] = canonical((double) f32(stack[sp - 1]));
                    case Opcode.CONV_F64_I32 -> stack[sp - 1] = (int) f64(stack[sp - 1]);
                    case Opcode.CONV_F64_I64 -> stack[sp - 1] = (long) f64(stack[sp - 1]);
                    case Opcode.CONV_F64_F32 -> stack[sp - 1] = canonical((float) f64(stack[sp - 1]));
                    // A branch goes to the instruction that its label marks; the others go on (BC-04).
                    case Opcode.BR -> {
                        pc = target(instruction);
                        continue;
                    }
                    case Opcode.BRTRUE, Opcode.BRFALSE -> {
                        if ((i32(stack[--sp]) != 0) == (instruction.opcode() == Opcode.BRTRUE)) {
                            pc = target(instruction);
                            continue;
                        }
                    }
                    case Opcode.BRNULL, Opcode.BRNONNULL -> {
                        if ((reference(stack[--sp], method, pc) == null) == (instruction.opcode() == Opcode.BRNULL)) {
                            pc = target(instruction);
                            continue;
                        }
                    }
                    case Opcode.BEQ_I32, Opcode.BEQ_I64, Opcode.BEQ_F32, Opcode.BEQ_F64, Opcode.BNE_I32, Opcode.BNE_I64,
                            Opcode.BNE_F32, Opcode.BNE_F64, Opcode.BLT_I32, Opcode.BLT_I64, Opcode.BLT_F32, Opcode.BLT_F64,
                            Opcode.BLE_I32, Opcode.BLE_I64, Opcode.BLE_F32, Opcode.BLE_F64, Opcode.BGT_I32, Opcode.BGT_I64,
                            Opcode.BGT_F32, Opcode.BGT_F64, Opcode.BGE_I32, Opcode.BGE_I64, Opcode.BGE_F32, Opcode.BGE_F64 -> {
                        Object b = stack[--sp];
                        if (taken(instruction.opcode(), stack[--sp], b)) {
                            pc = target(instruction);
                            continue;
                        }
                    }
                    // switch goes to the target of its value, or on when the value has none (BC-04).
                    case Opcode.SWITCH -> {
                        int value = i32(stack[--sp]);
                        List<Label> targets = ((Instruction.Switch) instruction).targets();
                        if (value >= 0 && value < targets.size()) {
                            pc = targets.get(value).index();
                            continue;
                        }
                    }
                    case Opcode.CALL -> {
                        if (links[pc] == null) {
                            RuntimeMethod named = vm.method(method.type().module(),
                                    ((Instruction.Method) instruction).method(), frame.context());
                            links[pc] = chained(method, instantiated(method, pc, instruction, named), instruction);
                        }
                        RuntimeMethod callee = (RuntimeMethod) links[pc];
                        sp -= callee.arguments();
                        Object[] values = Arrays.copyOfRange(stack, sp, sp + callee.arguments());
                        for (Object value : values) {
                            noPointer(value, method, pc, instruction);
                        }
                        if (callee.isStatic()) {
                            // A static call is an active use of its class (VM-07).
                            callee.type().initialize(vm);
                        } else {
                            // A call of an instance method checks its receiver, as the JVM's invokespecial does
                            // (BC-14).
                            receiver(vm, values[0], callee.type(), "call " + callee.signature(), method, pc);
                            onSelf(callee, values[0], self, instruction);
                        }
                        Object result = invoke(vm, callee, values);
                        if (callee.returnsValue()) {
                            stack[sp++] = result;
                        }
                    }
                    // callvirt checks its receiver, then calls the method in the slot or the interface table of the
                    // receiver's run-time type, or the method that it names when that has no slot (BC-06, VM-04).
                    case Opcode.CALLVIRT -> {
                        if (links[pc] == null) {
                            RuntimeMethod named = virtual(vm, method, frame.context(),
                                    ((Instruction.Method) instruction).method());
                            links[pc] = chained(method, instantiated(method, pc, instruction, named), instruction);
                        }
                        RuntimeMethod target = (RuntimeMethod) links[pc];
                        sp -= target.arguments();
                        Object[] values = Arrays.copyOfRange(stack, sp, sp + target.arguments());
                        for (Object value : values) {
                            noPointer(value, method, pc, instruction);
                        }
                        receiver(vm, values[0], target.type(), "callvirt " + target.signature(), method, pc);
                        onSelf(target, values[0], self, instruction);
                        Object result = invoke(vm, dispatch(vm, target, values[0]), values);
                        if (target.returnsValue()) {
                            stack[sp++] = result;
                        }
                    }
                    // call.constrained calls a member of T on the value that its receiver points to, without a box (BC-16,
                    // BC-16): as callvirt on a reference, by the own method of a value type, or else as callvirt on a
                    // box.
                    case Opcode.CALL_CONSTRAINED -> {
                        if (links[pc] == null) {
                            links[pc] = constrained(vm, method, frame.context(), pc, instruction);
                        }
                        Constrained call = (Constrained) links[pc];
                        RuntimeMethod target = call.target();
                        sp -= target.arguments();
                        Object[] values = Arrays.copyOfRange(stack, sp, sp + target.arguments());
                        for (int i = 1; i < values.length; i++) {
                            noPointer(values[i], method, pc, instruction);
                        }
                        if (!(values[0] instanceof Pointer pointer)) {
                            throw new Stop(where(method, pc) + ": the code is invalid: call.constrained takes a reference"
                                    + " to an argument or a local as its receiver");
                        }
                        Object value = pointer.value();
                        RuntimeMethod callee;
                        if (call.storage() == 0) {
                            receiver(vm, value, call.type(), "call.constrained " + target.signature(), method, pc);
                            values[0] = value;
                            callee = dispatch(vm, target, value);
                        } else if (call.own() != null) {
                            values[0] = value;
                            callee = call.own();
                        } else {
                            Box box = new Box(call.type(), Values.narrow(call.storage(), value));
                            receiver(vm, box, target.type(), "call.constrained " + target.signature(), method, pc);
                            values[0] = box;
                            callee = dispatch(vm, target, box);
                        }
                        onSelf(target, values[0], self, instruction);
                        Object result = invoke(vm, callee, values);
                        if (target.returnsValue()) {
                            stack[sp++] = result;
                        }
                    }
                    // newobj initializes the constructor's class (VM-07), makes an object of it with every field at
                    // zero, and runs the constructor on it, after the parameters (BC-04). An object of a Throwable records
                    // the frames from this one outward (EXC-06, VM-21).
                    case Opcode.NEWOBJ -> {
                        if (links[pc] == null) {
                            links[pc] = constructor(vm, method, frame.context(), pc,
                                    ((Instruction.Method) instruction).method());
                        }
                        RuntimeMethod constructor = (RuntimeMethod) links[pc];
                        Object[] values = new Object[constructor.arguments()];
                        sp -= values.length - 1;
                        System.arraycopy(stack, sp, values, 1, values.length - 1);
                        for (Object value : values) {
                            noPointer(value, method, pc, instruction);
                        }
                        constructor.type().initialize(vm);
                        Instance object = constructor.type().allocate();
                        if (constructor.type().isThrowable()) {
                            object.setTrace(vm.trace());
                        }
                        values[0] = object;
                        invoke(vm, constructor, values);
                        stack[sp++] = object;
                    }
                    case Opcode.LDFLD -> {
                        RuntimeField field = field(vm, method, frame.context(), pc, instruction, false);
                        Instance object = (Instance) receiver(vm, stack[sp - 1], field.owner(), "ldfld " + field.name(),
                                method, pc);
                        stack[sp - 1] = object.fields()[field.slot()];
                    }
                    case Opcode.STFLD -> {
                        RuntimeField field = field(vm, method, frame.context(), pc, instruction, false);
                        Object value = stack[--sp];
                        Instance object = (Instance) receiver(vm, stack[--sp], field.owner(), "stfld " + field.name(),
                                method, pc);
                        // A final field takes a store only on the constructor's this (BC-23).
                        if (field.isFinal() && object != self) {
                            throw new Fault(Fault.TYPE_LOAD_ERROR, "stfld " + field.name() + " stores to a final field"
                                    + " of an object other than the constructor's this (BC-23)");
                        }
                        object.fields()[field.slot()] = field.stored(value);
                    }
                    // An access to a static field is an active use of its class (VM-07).
                    case Opcode.LDSFLD -> {
                        RuntimeField field = field(vm, method, frame.context(), pc, instruction, true);
                        field.owner().initialize(vm);
                        stack[sp++] = field.owner().statics()[field.slot()];
                    }
                    case Opcode.STSFLD -> {
                        RuntimeField field = field(vm, method, frame.context(), pc, instruction, true);
                        field.owner().initialize(vm);
                        field.owner().statics()[field.slot()] = field.stored(stack[--sp]);
                    }
                    // instanceof is false for null, even against a nullable type (NUL-05).
                    case Opcode.INSTANCEOF -> {
                        Tested tested = tested(vm, method, frame.context(), pc, instruction);
                        Object value = reference(stack[sp - 1], method, pc);
                        stack[sp - 1] = value != null && instance(vm, value, tested) ? 1 : 0;
                    }
                    // castclass passes null to a nullable type, and an instance of the type, and throws otherwise
                    // (NUL-05, BC-14).
                    case Opcode.CASTCLASS -> {
                        Tested tested = tested(vm, method, frame.context(), pc, instruction);
                        cast(vm, reference(stack[sp - 1], method, pc), tested);
                    }
                    // getclass pushes the class object of the run-time type of an object, that of its value type for a box,
                    // and throws NullPointerException for null (BC-14, BC-15, VM-34).
                    case Opcode.GETCLASS -> {
                        Object value = reference(stack[sp - 1], method, pc);
                        if (value == null) {
                            throw new Fault(Fault.NULL_POINTER_EXCEPTION, "getclass: the object is null");
                        }
                        stack[sp - 1] = vm.classObject(vm.typeOf(value), "getclass");
                    }
                    // box makes a box of the value type that it names, which keeps the value as a field of the type does
                    // (VM-33).
                    case Opcode.BOX -> stack[sp - 1] = box(vm, method, frame.context(), pc, instruction, stack[sp - 1]);
                    case Opcode.UNBOX -> stack[sp - 1] = unbox(vm, method, frame.context(), pc, instruction,
                            reference(stack[sp - 1], method, pc));
                    // newarr makes an array of the element type that it names, each element at its zero value (VM-32).
                    // It links that type first, as the JVM's anewarray resolves its class, then a negative length
                    // throws NegativeArraySizeException (BC-14).
                    case Opcode.NEWARR -> {
                        if (links[pc] == null) {
                            links[pc] = vm.array(vm.element(method.type().module(), ((Instruction.Type) instruction).type(),
                                    frame.context()));
                        }
                        int length = i32(stack[sp - 1]);
                        if (length < 0) {
                            throw new Fault(Fault.NEGATIVE_ARRAY_SIZE_EXCEPTION, "newarr: the length " + length
                                    + " is negative");
                        }
                        stack[sp - 1] = ((RuntimeType) links[pc]).allocate(length);
                    }
                    case Opcode.LDLEN -> stack[sp - 1] = array(vm, stack[sp - 1], instruction, method, pc).length();
                    // An element instruction names the storage kind of the elements (BC-04, VM-32), and a load widens a
                    // small element by its suffix.
                    case Opcode.LDELEM_I8, Opcode.LDELEM_U8 -> {
                        int index = i32(stack[--sp]);
                        byte value = elements(vm, stack[sp - 1], byte[].class, index, instruction, method, pc)[index];
                        stack[sp - 1] = instruction.opcode() == Opcode.LDELEM_I8 ? value : value & 0xFF;
                    }
                    case Opcode.LDELEM_I16, Opcode.LDELEM_U16 -> {
                        int index = i32(stack[--sp]);
                        short value = elements(vm, stack[sp - 1], short[].class, index, instruction, method, pc)[index];
                        stack[sp - 1] = instruction.opcode() == Opcode.LDELEM_I16 ? value : value & 0xFFFF;
                    }
                    case Opcode.LDELEM_I32 -> {
                        int index = i32(stack[--sp]);
                        stack[sp - 1] = elements(vm, stack[sp - 1], int[].class, index, instruction, method, pc)[index];
                    }
                    case Opcode.LDELEM_I64 -> {
                        int index = i32(stack[--sp]);
                        stack[sp - 1] = elements(vm, stack[sp - 1], long[].class, index, instruction, method, pc)[index];
                    }
                    case Opcode.LDELEM_F32 -> {
                        int index = i32(stack[--sp]);
                        stack[sp - 1] = elements(vm, stack[sp - 1], float[].class, index, instruction, method, pc)[index];
                    }
                    case Opcode.LDELEM_F64 -> {
                        int index = i32(stack[--sp]);
                        stack[sp - 1] = elements(vm, stack[sp - 1], double[].class, index, instruction, method, pc)[index];
                    }
                    case Opcode.LDELEM_REF -> {
                        int index = i32(stack[--sp]);
                        stack[sp - 1] = elements(vm, stack[sp - 1], Object[].class, index, instruction, method, pc)[index];
                    }
                    // A store keeps the low 8 or 16 bits of an i32 in a small element, as a field does (BC-04).
                    case Opcode.STELEM_I8 -> {
                        int value = i32(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], byte[].class, index, instruction, method, pc)[index] = (byte) value;
                    }
                    case Opcode.STELEM_I16 -> {
                        int value = i32(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], short[].class, index, instruction, method, pc)[index] = (short) value;
                    }
                    case Opcode.STELEM_I32 -> {
                        int value = i32(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], int[].class, index, instruction, method, pc)[index] = value;
                    }
                    case Opcode.STELEM_I64 -> {
                        long value = i64(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], long[].class, index, instruction, method, pc)[index] = value;
                    }
                    case Opcode.STELEM_F32 -> {
                        float value = f32(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], float[].class, index, instruction, method, pc)[index] = value;
                    }
                    case Opcode.STELEM_F64 -> {
                        double value = f64(stack[--sp]);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], double[].class, index, instruction, method, pc)[index] = value;
                    }
                    // A reference store checks no element type, since arrays are invariant (BC-14, NUL-07).
                    case Opcode.STELEM_REF -> {
                        Object value = reference(stack[--sp], method, pc);
                        int index = i32(stack[--sp]);
                        elements(vm, stack[--sp], Object[].class, index, instruction, method, pc)[index] = value;
                    }
                    // An element instruction with a token names the element type, which may be a type parameter
                    // (BC-04). Its storage kind gives the Java array and the widening or narrowing of the element
                    // (BC-04, VM-32).
                    case Opcode.LDELEM -> {
                        RuntimeType.Closed element = element(vm, method, frame.context(), pc, instruction);
                        int index = i32(stack[--sp]);
                        Object array = elements(vm, stack[sp - 1], element.kind(), index, instruction, method, pc);
                        stack[sp - 1] = load(element.storage(), java.lang.reflect.Array.get(array, index));
                    }
                    case Opcode.STELEM -> {
                        RuntimeType.Closed element = element(vm, method, frame.context(), pc, instruction);
                        Object value = element.storage() == 0 ? reference(stack[--sp], method, pc) : stack[--sp];
                        int index = i32(stack[--sp]);
                        Object array = elements(vm, stack[--sp], element.kind(), index, instruction, method, pc);
                        java.lang.reflect.Array.set(array, index, store(element.storage(), value));
                    }
                    // ret stands outside every try and handler (BC-18).
                    case Opcode.RET -> {
                        for (Region region : method.regions()) {
                            if (holds(region.tryStart(), region.tryEnd(), pc)
                                    || holds(region.handlerStart(), region.handlerEnd(), pc)) {
                                throw new Stop(where(method, pc) + ": the code is invalid: ret stands in a try or a"
                                        + " handler");
                            }
                        }
                        if (!method.returnsValue()) {
                            return null;
                        }
                        noPointer(stack[sp - 1], method, pc, instruction);
                        return stack[--sp];
                    }
                    // leave empties the stack, ends each catch handler that holds it but not its target, runs innermost
                    // first the finally handler of each region whose try holds it but not its target, and then goes to
                    // the target. A leave out of a running finally handler is code that a verifier would reject (BC-04,
                    // VM-06).
                    case Opcode.LEAVE -> {
                        int target = target(instruction);
                        while (running != null && !running.isEmpty() && running.peek().holds(pc)
                                && !running.peek().holds(target)) {
                            if (running.peek().region().kind() == Flags.REGION_FINALLY) {
                                throw new Stop(where(method, pc) + ": the code is invalid: leave leaves a running"
                                        + " finally handler");
                            }
                            running.pop();
                        }
                        Arrays.fill(stack, null);
                        sp = 0;
                        int index = passed(method, pc, target, 0);
                        if (index < 0) {
                            pc = target;
                        } else {
                            Region region = method.regions()[index];
                            running = start(running, new Running(region, index, null, pc, target));
                            pc = region.handlerStart().index();
                        }
                        continue;
                    }
                    // endfinally empties the stack and resumes the leave or the exception that started its finally
                    // handler (BC-04, VM-06): it runs the next finally handler of the leave or goes to its target, or
                    // resumes the search at the next region.
                    case Opcode.ENDFINALLY -> {
                        Running handler = innermost(running, pc);
                        if (handler == null || handler.region().kind() != Flags.REGION_FINALLY) {
                            throw new Stop(where(method, pc) + ": the code is invalid: endfinally stands outside a"
                                    + " running finally handler");
                        }
                        while (running.pop() != handler) {
                            // The handlers above it hold no instruction of it, and end with it.
                        }
                        Arrays.fill(stack, null);
                        sp = 0;
                        Instance exception = handler.exception();
                        if (exception != null) {
                            from = handler.index() + 1;
                            at = handler.at();
                            throw new Thrown(exception);
                        }
                        int index = passed(method, handler.at(), handler.target(), handler.index() + 1);
                        if (index < 0) {
                            pc = handler.target();
                        } else {
                            Region region = method.regions()[index];
                            running = start(running, new Running(region, index, null, handler.at(), handler.target()));
                            pc = region.handlerStart().index();
                        }
                        continue;
                    }
                    // throw throws the Throwable on the stack, and NullPointerException for null (BC-04, BC-14, VM-06).
                    // A value that is no Throwable is code that a verifier would reject (BC-07).
                    case Opcode.THROW -> {
                        Object value = reference(stack[--sp], method, pc);
                        if (value == null) {
                            throw new Fault(Fault.NULL_POINTER_EXCEPTION, "throw: the exception is null");
                        }
                        if (!(value instanceof Instance exception) || !vm.isThrowable(exception)) {
                            throw new Stop(where(method, pc) + ": the code is invalid: throw takes a"
                                    + " reflect.core.Throwable, not a " + vm.typeOf(value).name());
                        }
                        throw new Thrown(exception);
                    }
                    // rethrow throws again the exception of the innermost catch handler that holds it (BC-04, VM-06).
                    case Opcode.RETHROW -> {
                        Running handler = innermost(running, pc);
                        if (handler == null || handler.region().kind() != Flags.REGION_CATCH) {
                            throw new Stop(where(method, pc) + ": the code is invalid: rethrow stands outside a catch"
                                    + " handler that caught an exception");
                        }
                        throw new Thrown(handler.exception());
                    }
                    default -> throw new Stop(where(method, pc) + ": " + unsupported(instruction.opcode()));
                }
                pc++;
            } catch (Thrown | Fault | OutOfMemoryError problem) {
                // The search (BC-18, VM-06): the first region whose try holds the instruction where the exception
                // occurs, and that is a finally or a catch of a supertype of the exception's run-time type. Without
                // one, the exception leaves the frame, and the caller searches from its call. VM0 raises a fault or an
                // OutOfMemoryError of the JVM as an exception of its own at the instruction (VM-31, VM-20).
                int origin = at < 0 ? pc : at;
                Found found = search(vm, method, frame.context(), exception(vm, problem, code[pc]), origin, from);
                from = 0;
                at = -1;
                Instance exception = found.exception();
                if (found.index() < 0) {
                    throw new Thrown(exception);
                }
                Region region = method.regions()[found.index()];
                boolean caught = region.kind() == Flags.REGION_CATCH;
                if (caught && stack.length == 0) {
                    throw new Stop(where(method, pc) + ": the code is invalid: maxStack 0 leaves no room for the"
                            + " exception of a catch handler");
                }
                // A catch handler starts with the exception alone on the stack, and a finally handler with an empty
                // stack (VM-06).
                running = start(running, new Running(region, found.index(), exception, origin, -1));
                Arrays.fill(stack, null);
                sp = 0;
                if (caught) {
                    stack[sp++] = exception;
                }
                pc = region.handlerStart().index();
            } catch (ClassCastException | IndexOutOfBoundsException | NullPointerException e) {
                // Code that a verifier would reject (BC-07), such as a value of the wrong type or a stack deeper
                // than maxStack: VM0 has none, so it meets such code only when it runs it.
                throw new Stop(where(method, pc) + ": the code is invalid: " + e);
            }
        }
    }

    // The exception of what an instruction throws: the Throwable of Reflect that it carries, or the exception that VM0
    // raises for a fault (VM-31) or for an OutOfMemoryError of the JVM (VM-20).
    private static Instance exception(Vm vm, Throwable problem, Instruction instruction) {
        return switch (problem) {
            case Thrown thrown -> thrown.exception();
            case Fault fault -> vm.raise(fault);
            default -> vm.outOfMemory((OutOfMemoryError) problem, Opcode.mnemonic(instruction.opcode()));
        };
    }

    // The first region of the method from the index from, in the order of BC-18, whose try holds the instruction at pc
    // and that is a finally or a catch of a supertype of the run-time type of the exception, with the exception that
    // reaches it; or the index -1, with the exception that leaves the frame (VM-06). The type of a catch links when an
    // exception first reaches its region (VM-16): a failure is a TypeLoadError that replaces the exception, and the
    // search goes on at the next region.
    private static Found search(Vm vm, RuntimeMethod method, Context context, Instance exception, int pc, int from) {
        Region[] regions = method.regions();
        Instance current = exception;
        for (int i = from; i < regions.length; i++) {
            Region region = regions[i];
            if (!holds(region.tryStart(), region.tryEnd(), pc)) {
                continue;
            }
            try {
                if (region.kind() == Flags.REGION_FINALLY || current.type().isSubtypeOf(method.catchType(vm, i, context))) {
                    return new Found(i, current);
                }
            } catch (Fault fault) {
                current = vm.raise(fault);
            }
        }
        return new Found(-1, current);
    }

    // The index of the first finally region of the method from the index from, in the order of BC-18, whose try holds the
    // leave at pc but not its target, or -1: the next finally handler that the leave runs (VM-06).
    private static int passed(RuntimeMethod method, int pc, int target, int from) {
        Region[] regions = method.regions();
        for (int i = from; i < regions.length; i++) {
            Region region = regions[i];
            if (region.kind() == Flags.REGION_FINALLY && holds(region.tryStart(), region.tryEnd(), pc)
                    && !holds(region.tryStart(), region.tryEnd(), target)) {
                return i;
            }
        }
        return -1;
    }

    // Whether the instructions from the label start to the label end hold the instruction at pc.
    private static boolean holds(Label start, Label end, int pc) {
        return start.index() <= pc && pc < end.index();
    }

    // Starts a handler: the running handlers that do not hold its start end, since control leaves them, and an
    // exception in a handler replaces what the handler runs for (VM-06).
    private static ArrayDeque<Running> start(@Nullable ArrayDeque<Running> running, Running handler) {
        ArrayDeque<Running> handlers = running == null ? new ArrayDeque<>() : running;
        while (!handlers.isEmpty() && !handlers.peek().holds(handler.region().handlerStart().index())) {
            handlers.pop();
        }
        handlers.push(handler);
        return handlers;
    }

    // The innermost running handler that holds the instruction at pc, or null.
    private static @Nullable Running innermost(@Nullable ArrayDeque<Running> running, int pc) {
        if (running != null) {
            for (Running handler : running) {
                if (handler.holds(pc)) {
                    return handler;
                }
            }
        }
        return null;
    }

    // Whether a fused branch goes to its target for the values a and b. Floats compare per IEEE 754, so
    // bne is the one that a NaN takes (NUM-04).
    private static boolean taken(int opcode, Object a, Object b) {
        return switch (opcode) {
            case Opcode.BEQ_I32 -> i32(a) == i32(b);
            case Opcode.BEQ_I64 -> i64(a) == i64(b);
            case Opcode.BEQ_F32 -> f32(a) == f32(b);
            case Opcode.BEQ_F64 -> f64(a) == f64(b);
            case Opcode.BNE_I32 -> i32(a) != i32(b);
            case Opcode.BNE_I64 -> i64(a) != i64(b);
            case Opcode.BNE_F32 -> f32(a) != f32(b);
            case Opcode.BNE_F64 -> f64(a) != f64(b);
            case Opcode.BLT_I32 -> i32(a) < i32(b);
            case Opcode.BLT_I64 -> i64(a) < i64(b);
            case Opcode.BLT_F32 -> f32(a) < f32(b);
            case Opcode.BLT_F64 -> f64(a) < f64(b);
            case Opcode.BLE_I32 -> i32(a) <= i32(b);
            case Opcode.BLE_I64 -> i64(a) <= i64(b);
            case Opcode.BLE_F32 -> f32(a) <= f32(b);
            case Opcode.BLE_F64 -> f64(a) <= f64(b);
            case Opcode.BGT_I32 -> i32(a) > i32(b);
            case Opcode.BGT_I64 -> i64(a) > i64(b);
            case Opcode.BGT_F32 -> f32(a) > f32(b);
            case Opcode.BGT_F64 -> f64(a) > f64(b);
            case Opcode.BGE_I32 -> i32(a) >= i32(b);
            case Opcode.BGE_I64 -> i64(a) >= i64(b);
            case Opcode.BGE_F32 -> f32(a) >= f32(b);
            default -> f64(a) >= f64(b);
        };
    }

    private static int target(Instruction instruction) {
        return ((Instruction.Branch) instruction).target().index();
    }

    // A reference of the stack: null, an object or a string. A number there is code that a verifier would
    // reject (BC-07), which VM0 meets only when it runs it (VM-29).
    private static @Nullable Object reference(@Nullable Object value, RuntimeMethod method, int pc) {
        if (value instanceof Number) {
            throw new Stop(where(method, pc) + ": the code is invalid: a number stands where a reference does");
        }
        return value;
    }

    // The type that instanceof or castclass names, linked at its first execution (VM-16): a class, an interface, an
    // instantiation (GEN-02) or an array type, or its nullable form, which a TypeSpec holds (NUL-01, bytecode.md §3.1,
    // VM-32), and for instanceof a value type of a box, a primitive, whose boxes have its struct as their run-time
    // type, or an enum (VM-33). castclass of a value type is a link error, since unbox is the cast to a value type
    // (TYP-03, VM-16); type tests of structs and of the other types of TypeSpec rows wait for their stages. An
    // instantiation with a wildcard among its type arguments is a pattern that each run-time type is tested against
    // (GEN-04, VM-36).
    private static Tested tested(Vm vm, RuntimeMethod method, Context context, int pc, Instruction instruction) {
        Object[] links = method.links();
        if (links[pc] == null) {
            RuntimeModule module = method.type().module();
            TypeHandle handle = ((Instruction.Type) instruction).type();
            TypeSig spec = handle instanceof TypeSpec row ? row.type() : null;
            boolean nullable = spec instanceof TypeSig.NullableRef;
            String mnemonic = Opcode.mnemonic(instruction.opcode());
            RuntimeType type = null;
            RuntimeType.Pattern pattern = null;
            if (parameter(spec) != null) {
                // A type parameter, or its nullable form, names the type argument of the context (BC-04). The nullable
                // form of a value type stops in closed.
                RuntimeType.Closed closed = vm.closed(module, spec, context);
                type = boxType(vm, closed, mnemonic + " " + Spelling.name(spec));
                nullable = closed.nullable();
            } else {
                if (spec instanceof TypeSig.NullableRef wrapped) {
                    spec = wrapped.type();
                }
                if (spec instanceof TypeSig.GenericInst generic && Vm.wildcards(generic)) {
                    pattern = vm.pattern(module, generic, context);
                } else {
                    type = spec instanceof TypeSig.Primitive primitive ? vm.struct(primitive.code(), mnemonic + " "
                            + Spelling.type(primitive, module.name(), false))
                            : spec instanceof TypeSig.ArrayOf array ? vm.array(vm.element(module, array.element(), context))
                            : spec instanceof TypeSig.Named named ? vm.type(module, named.type())
                            : spec instanceof TypeSig.GenericInst instance ? vm.instance(module, instance, context)
                            : vm.type(module, handle);
                }
            }
            String name = pattern == null ? type.name() : pattern.name();
            boolean valueType = pattern == null ? type.isValueType() : pattern.valueType();
            if (valueType && instruction.opcode() == Opcode.CASTCLASS) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, "castclass names " + name + ", which is a value type, to"
                        + " which unbox casts (TYP-03, VM-33)");
            }
            if (valueType && (pattern != null || type.backing() == 0 && Vm.primitive(type) == 0)) {
                throw new Stop(where(method, pc) + ": VM0 does not run type tests of structs yet, such as " + name);
            }
            links[pc] = new Tested(type, pattern, nullable);
        }
        return (Tested) links[pc];
    }

    // Whether a value that is not null is an instance of the type: its run-time type is the type or a subtype
    // of it (TYP-02). A box is an instance of its value type, of the interfaces that the value type implements and
    // of reflect.core.Object, though no value type is a subtype of it (VM-33).
    // A pattern of a generic type with wildcards admits a run-time type that has an instantiation of it, whose type
    // arguments admit the wildcards (TYP-02, VM-36).
    private static boolean instance(Vm vm, Object value, Tested tested) {
        RuntimeType runtime = vm.typeOf(value);
        if (tested.pattern() != null) {
            return tested.pattern().admits(runtime);
        }
        return runtime.isSubtypeOf(tested.type()) || value instanceof Box && Vm.isObject(tested.type());
    }

    // Checks a cast of a reference to a type (NUL-05, BC-14): null passes only to a nullable type, and any other value
    // must be an instance of the type.
    private static void cast(Vm vm, @Nullable Object value, Tested tested) {
        if (value == null && !tested.nullable()) {
            throw new Fault(Fault.NULL_POINTER_EXCEPTION, "null cannot be cast to " + tested.name());
        }
        if (value != null && !instance(vm, value, tested)) {
            throw new Fault(Fault.CLASS_CAST_EXCEPTION, vm.typeOf(value).name() + " cannot be cast to " + tested.name());
        }
    }

    // The run-time type of the boxes of a closed type (VM-33, BC-04): the struct of a primitive (TYP-03), or the type
    // of an enum. user names the instruction in a message.
    private static RuntimeType boxType(Vm vm, RuntimeType.Closed closed, String user) {
        return closed.type() != null ? closed.type() : vm.struct(closed.storage(), user);
    }

    // The type parameter that a box or unbox token names (BC-04), or null for a token of another kind.
    private static @Nullable TypeSig parameter(Instruction instruction) {
        TypeHandle handle = ((Instruction.Type) instruction).type();
        return handle instanceof TypeSpec spec ? parameter(spec.type()) : null;
    }

    // The type parameter, or its nullable form (BC-03, BC-04), that a type names, or null for any other type.
    private static @Nullable TypeSig parameter(@Nullable TypeSig type) {
        boolean nullable = type instanceof TypeSig.NullableRef wrapped && wrapped.type() instanceof TypeSig.TypeVar;
        return type instanceof TypeSig.TypeVar || nullable ? type : null;
    }

    // box makes a box of the value type that it names (VM-33). A type parameter names its type argument in the context,
    // and a reference stays as it is, as box of a reference type does in CIL (BC-04).
    private static Object box(Vm vm, RuntimeMethod method, Context context, int pc, Instruction instruction,
            @Nullable Object value) {
        TypeSig signature = parameter(instruction);
        if (signature == null) {
            Boxed boxed = boxed(vm, method, pc, instruction);
            return new Box(boxed.type(), Values.narrow(boxed.storage(), value));
        }
        RuntimeType.Closed closed = vm.closed(method.type().module(), signature, context);
        if (closed.storage() == 0) {
            return value;
        }
        if (closed.storage() == Values.STRUCT) {
            throw new Stop(where(method, pc) + ": VM0 does not run boxes of structs yet, such as " + closed.name());
        }
        return new Box(boxType(vm, closed, "box " + Spelling.name(signature)), Values.narrow(closed.storage(), value));
    }

    // unbox copies the value out of a box of exactly the value type that it names (DAT-09, TYP-03, VM-33). A type
    // parameter that names a reference casts the value to it, as unbox of a reference type does in CIL (BC-04). Its
    // nullable form also passes null (NUL-05).
    private static Object unbox(Vm vm, RuntimeMethod method, Context context, int pc, Instruction instruction,
            @Nullable Object value) {
        TypeSig signature = parameter(instruction);
        if (signature == null) {
            return unboxed(vm, value, boxed(vm, method, pc, instruction).type());
        }
        RuntimeType.Closed closed = vm.closed(method.type().module(), signature, context);
        if (closed.storage() == 0) {
            cast(vm, value, new Tested(closed.type(), null, closed.nullable()));
            return value;
        }
        if (closed.storage() == Values.STRUCT) {
            throw new Stop(where(method, pc) + ": VM0 does not run boxes of structs yet, such as " + closed.name());
        }
        return unboxed(vm, value, boxType(vm, closed, "unbox " + Spelling.name(signature)));
    }

    // The value that a box of exactly the value type holds: null is a NullPointerException, and a reference that is no box
    // of the type is a ClassCastException (DAT-09, VM-33).
    private static Object unboxed(Vm vm, @Nullable Object value, RuntimeType type) {
        if (value == null) {
            throw new Fault(Fault.NULL_POINTER_EXCEPTION, "null cannot be cast to " + type.name());
        }
        if (!(value instanceof Box box) || box.type() != type) {
            throw new Fault(Fault.CLASS_CAST_EXCEPTION, vm.typeOf(value).name() + " cannot be cast to " + type.name());
        }
        return box.value();
    }

    // The element type that an element instruction with a token names (VM-32, BC-04), linked at its first execution
    // (VM-16).
    private static RuntimeType.Closed element(Vm vm, RuntimeMethod method, Context context, int pc,
            Instruction instruction) {
        Object[] links = method.links();
        if (links[pc] == null) {
            links[pc] = vm.element(method.type().module(), ((Instruction.Type) instruction).type(), context);
        }
        return (RuntimeType.Closed) links[pc];
    }

    // The stack value of an element of a storage kind: a small element widens as ldelem.i8 and ldelem.u8 widen it
    // (BC-04).
    private static Object load(int storage, Object element) {
        return switch (storage) {
            case SigCode.I8, SigCode.U8, SigCode.BOOLEAN, SigCode.I16, SigCode.U16, SigCode.CHAR ->
                    Values.narrow(storage, ((Number) element).intValue());
            default -> element;
        };
    }

    // The element of a storage kind that a stack value stores: a small element keeps the low 8 or 16 bits of the i32, as
    // stelem.i8 and stelem.i16 keep them (BC-04).
    private static @Nullable Object store(int storage, @Nullable Object value) {
        return switch (storage) {
            case SigCode.I8, SigCode.U8, SigCode.BOOLEAN -> (byte) (int) (Integer) value;
            case SigCode.I16, SigCode.U16, SigCode.CHAR -> (short) (int) (Integer) value;
            default -> value;
        };
    }

    // Whether ceq.ref finds two references equal: the same object, or two boxes of one run-time type whose values have
    // the same bits, so a NaN with a payload differs from the canonical NaN and 0.0 from -0.0 (DAT-09, MA-01, VM-33).
    private static boolean same(@Nullable Object a, @Nullable Object b) {
        return a == b || a instanceof Box x && b instanceof Box y && x.type() == y.type()
                && Values.bits(x.value()) == Values.bits(y.value());
    }

    // The value type that box or unbox names, linked at its first execution (VM-16), with the storage of its values: a
    // primitive, whose boxes have its struct of reflect.core as their run-time type (TYP-03), that struct, or an enum
    // (VM-33). Another type is a link error (VM-16), and other structs wait for v0.4.
    private static Boxed boxed(Vm vm, RuntimeMethod method, int pc, Instruction instruction) {
        Object[] links = method.links();
        if (links[pc] == null) {
            String mnemonic = Opcode.mnemonic(instruction.opcode());
            RuntimeModule module = method.type().module();
            TypeHandle handle = ((Instruction.Type) instruction).type();
            if (handle instanceof TypeSpec spec) {
                if (!(spec.type() instanceof TypeSig.Primitive primitive)) {
                    boolean struct = spec.type() instanceof TypeSig.GenericInst instance && instance.type().valueType();
                    throw unboxable(mnemonic, spec.qualifiedName(), struct, method, pc);
                }
                String user = mnemonic + " " + Spelling.type(primitive, module.name(), false);
                links[pc] = new Boxed(vm.struct(primitive.code(), user), primitive.code());
            } else {
                RuntimeType type = vm.type(module, handle);
                int storage = type.backing() != 0 ? type.backing() : Vm.primitive(type);
                if (storage == 0) {
                    throw unboxable(mnemonic, type.name(), type.isValueType(), method, pc);
                }
                links[pc] = new Boxed(type, storage);
            }
        }
        return (Boxed) links[pc];
    }

    // Why box or unbox cannot name a type: a struct, which VM0 does not run before v0.4, or a type that is not a value
    // type, which is a link error (VM-16, VM-33).
    private static RuntimeException unboxable(String mnemonic, String name, boolean struct, RuntimeMethod method,
            int pc) {
        return struct ? new Stop(where(method, pc) + ": VM0 does not run boxes of structs yet, such as " + name)
                : new Fault(Fault.TYPE_LOAD_ERROR, mnemonic + " names " + name + ", which is not a value type (VM-33)");
    }

    // The array of an array instruction. null is a NullPointerException (BC-14); a value that is no array is code
    // that a verifier would reject (VM-29).
    private static ArrayInstance array(Vm vm, @Nullable Object value, Instruction instruction, RuntimeMethod method,
            int pc) {
        String mnemonic = Opcode.mnemonic(instruction.opcode());
        if (value == null) {
            throw new Fault(Fault.NULL_POINTER_EXCEPTION, mnemonic + ": the array is null");
        }
        if (value instanceof ArrayInstance array) {
            return array;
        }
        RuntimeType type = vm.typeOf(value);
        throw new Stop(where(method, pc) + ": the code is invalid: " + mnemonic + " takes an array, not "
                + (type == null ? "a number" : "a " + type.name()));
    }

    // The elements of the array of an element instruction, in the Java array of the storage kind that it names
    // (BC-04, VM-32); an array of another kind is code that a verifier would reject (VM-29). The index is checked
    // after the array, as the JVM checks it: one outside the array is an IndexOutOfBoundsException (BC-14).
    private static <T> T elements(Vm vm, @Nullable Object value, Class<T> kind, int index, Instruction instruction,
            RuntimeMethod method, int pc) {
        ArrayInstance array = array(vm, value, instruction, method, pc);
        if (!kind.isInstance(array.elements())) {
            throw new Stop(where(method, pc) + ": the code is invalid: " + Opcode.mnemonic(instruction.opcode())
                    + " does not take a " + array.type().name());
        }
        if (index < 0 || index >= array.length()) {
            throw new Fault(Fault.INDEX_OUT_OF_BOUNDS_EXCEPTION, Opcode.mnemonic(instruction.opcode()) + ": index "
                    + index + " out of bounds for length " + array.length());
        }
        return kind.cast(array.elements());
    }

    // The receiver of an instruction that names a member of the owner. null is a NullPointerException
    // (BC-14); a value that is no instance of the owner is code that a verifier would reject (VM-29). A box
    // is the receiver of the methods of reflect.core.Object (VM-33).
    private static Object receiver(Vm vm, @Nullable Object value, RuntimeType owner, String what, RuntimeMethod method,
            int pc) {
        if (value == null) {
            throw new Fault(Fault.NULL_POINTER_EXCEPTION, what + ": the receiver is null");
        }
        RuntimeType type = vm.typeOf(value);
        if (type == null || !type.isSubtypeOf(owner) && !(value instanceof Box && Vm.isObject(owner))) {
            throw new Stop(where(method, pc) + ": the code is invalid: the receiver of " + what + " is not a "
                    + owner.name());
        }
        return value;
    }

    // The field that a field instruction names, linked at its first execution (VM-16): a static field that is not
    // const for ldsfld and stsfld, and an instance field for ldfld and stfld; another one there is a link error
    // (VM-07, VM-16).
    private static RuntimeField field(Vm vm, RuntimeMethod method, Context context, int pc, Instruction instruction,
            boolean statics) {
        Object[] links = method.links();
        if (links[pc] == null) {
            RuntimeField field = vm.field(method.type().module(), ((Instruction.Field) instruction).field(),
                    context);
            if (field.isStatic() != statics) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, Opcode.mnemonic(instruction.opcode()) + " names the "
                        + (statics ? "instance" : "static") + " field " + field.name());
            }
            if (field.definition().constant() != null) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, Opcode.mnemonic(instruction.opcode()) + " names the const field "
                        + field.name());
            }
            // Only a constructor of the declaring type stores to a final instance field, and only its static
            // initializer to a static final one (BC-23).
            boolean store = instruction.opcode() == Opcode.STFLD || instruction.opcode() == Opcode.STSFLD;
            if (store && field.isFinal() && (method.type() != field.owner() || !method.isConstructor()
                    || method.isStatic() != statics)) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, Opcode.mnemonic(instruction.opcode()) + " " + field.name()
                        + " stores to a final field outside the " + (statics ? "static initializer" : "constructors")
                        + " of " + field.owner().name() + " (BC-23)");
            }
            links[pc] = field;
        }
        return (RuntimeField) links[pc];
    }

    // The value that an ldconst pushes, linked at its first execution (VM-16): the Constant of a const field as the
    // stack holds its type (BC-04, VM-07), a float with every bit (NUM-04), a string as its interned literal, and the
    // value of an enum as its backing integer. The backing type that the Constant states is that of the enum, which a
    // reader checks for an enum of the field's module and VM0 for one of another module (bytecode.md §3.1). Another
    // field, or another backing type, is a link error (VM-16).
    private static Object constant(Vm vm, RuntimeMethod method, Context context, Instruction instruction) {
        RuntimeField field = vm.field(method.type().module(), ((Instruction.Field) instruction).field(),
                context);
        Constant value = field.definition().constant();
        if (value == null) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "ldconst names " + field.name() + ", which is not const");
        }
        if (value instanceof Constant.Text text) {
            return vm.literal(text.text());
        }
        if (value instanceof Constant.EnumValue enumValue) {
            if (enumValue.backing() != field.storage()) {
                throw new Fault(Fault.TYPE_LOAD_ERROR, "ldconst names " + field.name() + ", whose Constant states the"
                        + " backing type " + Spelling.struct(enumValue.backing()) + ", but that of "
                        + Spelling.name(field.definition().type()) + " is " + Spelling.struct(field.storage()) + " (bytecode.md §3.1)");
            }
            if (field.storage() == SigCode.I64 || field.storage() == SigCode.U64) {
                return enumValue.bits();
            }
            return (int) enumValue.bits();
        }
        long bits = ((Constant.Bits) value).bits();
        return switch (((TypeSig.Primitive) field.definition().type()).code()) {
            case SigCode.I64, SigCode.U64 -> bits;
            case SigCode.F32 -> Float.intBitsToFloat((int) bits);
            case SigCode.F64 -> Double.longBitsToDouble(bits);
            default -> (int) bits;
        };
    }

    // A call of a class constructor, linked at its first execution (VM-16), stands only in a constructor of the
    // class or of a subclass, which runs it on its own this; newobj runs one on a new object (BC-23).
    private static RuntimeMethod chained(RuntimeMethod method, RuntimeMethod callee, Instruction instruction) {
        if (callee.isConstructor() && !callee.isStatic() && (!method.isConstructor() || method.isStatic()
                || !method.type().isSubtypeOf(callee.type()))) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, Opcode.mnemonic(instruction.opcode()) + " " + callee.signature()
                    + " runs a constructor outside the constructors of " + callee.type().name() + " and its subclasses"
                    + " (BC-23)");
        }
        return callee;
    }

    // The receiver of a constructor that a call runs is the caller's own this (BC-23).
    private static void onSelf(RuntimeMethod callee, Object receiver, @Nullable Object self, Instruction instruction) {
        if (callee.isConstructor() && receiver != self) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, Opcode.mnemonic(instruction.opcode()) + " " + callee.signature()
                    + " runs a constructor on an object other than the constructor's this (BC-23)");
        }
    }

    // A call, callvirt or call.constrained that names a MethodSpec runs the instantiation that its link names (VM-35).
    // VM0 does not run an instantiation of a virtual or abstract method yet, since its dispatch waits for GEN-07. The
    // check runs at the first execution, as the link does.
    private static RuntimeMethod instantiated(RuntimeMethod method, int pc, Instruction instruction,
            RuntimeMethod callee) {
        @Nullable MethodHandle named = instruction instanceof Instruction.Method call ? call.method()
                : instruction instanceof Instruction.Constrained constrained ? constrained.method() : null;
        if (callee.hasSlot() && named instanceof MethodSpec) {
            throw new Stop(where(method, pc) + ": VM0 does not run generic virtual methods yet, such as "
                    + callee.name());
        }
        return callee;
    }

    // The method that a callvirt names, linked at its first execution (VM-16): an instance method, or else a
    // link error (VM-16).
    private static RuntimeMethod virtual(Vm vm, RuntimeMethod method, Context context, MethodHandle handle) {
        RuntimeMethod target = vm.method(method.type().module(), handle, context);
        if (target.isStatic()) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "callvirt names " + target.signature() + ", which is static");
        }
        return target;
    }

    // The call.constrained that an instruction names, linked at its first execution (VM-16, BC-16): the type T of the
    // token, its values' storage (0 for a reference), the method that it names, which is chained and instantiated as
    // a callvirt's is, and for a value type the own method of T that the method names. A static method is a link error,
    // as callvirt makes it (VM-16). A struct stops VM0, and Int32 and the other primitive structs keep the storage of
    // their primitive.
    private static Constrained constrained(Vm vm, RuntimeMethod method, Context context, int pc, Instruction instruction) {
        RuntimeModule module = method.type().module();
        RuntimeType.Closed closed = vm.closed(module, ((Instruction.Constrained) instruction).type(), context);
        RuntimeType type = boxType(vm, closed, "call.constrained");
        int storage = Vm.primitive(type) != 0 ? Vm.primitive(type) : closed.storage();
        RuntimeMethod target = vm.method(module, ((Instruction.Constrained) instruction).method(), context);
        if (target.isStatic()) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "call.constrained names " + target.signature() + ", which is static");
        }
        if (storage == Values.STRUCT) {
            throw new Stop(where(method, pc) + ": VM0 does not run call.constrained on structs yet, such as " + type.name());
        }
        RuntimeMethod own = storage == 0 ? null : type.ownMethod(vm, target);
        RuntimeMethod callee = chained(method, instantiated(method, pc, instruction, target), instruction);
        return new Constrained(callee, type, storage, own);
    }

    // A pointer to an argument or a local is a reference for call.constrained only (BC-16). Any other instruction that
    // takes one stops VM0 before it runs, so that the pointer is never stored, passed or returned.
    private static void noPointer(@Nullable Object value, RuntimeMethod method, int pc, Instruction instruction) {
        if (value instanceof Pointer) {
            throw new Stop(where(method, pc) + ": VM0 does not run " + Opcode.mnemonic(instruction.opcode())
                    + " with a reference to an argument or a local; only the receiver of call.constrained takes one");
        }
    }

    // The constructor that a newobj names, linked at its first execution (VM-16): a constructor of a class
    // that is not abstract, or else a link error (VM-16). Value types arrive in v0.0.7.
    private static RuntimeMethod constructor(Vm vm, RuntimeMethod method, Context context, int pc, MethodHandle handle) {
        RuntimeMethod constructor = vm.method(method.type().module(), handle, context);
        if ((constructor.definition().flags() & Flags.METHOD_CONSTRUCTOR) == 0 || constructor.isStatic()) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "newobj names " + constructor.signature()
                    + ", which is not a constructor");
        }
        RuntimeType type = constructor.type();
        if (type.isValueType()) {
            throw new Stop(where(method, pc) + ": VM0 does not run value types yet, such as " + type.name());
        }
        if (type.isInterface()) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "newobj names a constructor of the interface " + type.name());
        }
        if ((type.definition().flags() & Flags.TYPE_ABSTRACT) != 0) {
            throw new Fault(Fault.TYPE_LOAD_ERROR, "newobj names a constructor of the abstract class " + type.name());
        }
        return constructor;
    }

    // An i32 of the stack; boolean, byte, short and char values are i32 values there too (BC-04).
    private static int i32(Object value) {
        return (Integer) value;
    }

    private static long i64(Object value) {
        return (Long) value;
    }

    // An integer division or remainder by zero throws ArithmeticException (BC-04, EXC-05).
    private static int divisor(int value) {
        if (value == 0) {
            throw new Fault(Fault.ARITHMETIC_EXCEPTION, "division by zero");
        }
        return value;
    }

    private static long divisor(long value) {
        if (value == 0) {
            throw new Fault(Fault.ARITHMETIC_EXCEPTION, "division by zero");
        }
        return value;
    }

    private static float canonical(float value) {
        return value != value ? NAN32 : value;
    }

    private static double canonical(double value) {
        return value != value ? NAN64 : value;
    }

    private static float f32(Object value) {
        return (Float) value;
    }

    private static double f64(Object value) {
        return (Double) value;
    }

    // The place of an instruction in messages: the method, then its index from 0.
    private static String where(RuntimeMethod method, int pc) {
        return method.name() + ": instruction " + pc;
    }

    private static String unsupported(int opcode) {
        return Opcode.isR0(opcode) ? "VM0 does not run " + Opcode.mnemonic(opcode) + " yet"
                : "VM0 runs the instructions of R0 only, and " + Opcode.mnemonic(opcode) + " is not one";
    }

    // The type that a type test names: a run-time type, or the pattern of a generic type with wildcards (VM-36), and
    // whether the test names its nullable form (NUL-01).
    private record Tested(@Nullable RuntimeType type, RuntimeType.@Nullable Pattern pattern, boolean nullable) {
        // The type as GEN-12 spells it, with the wildcards of a pattern.
        String name() {
            return (pattern == null ? type.name() : pattern.name()) + (nullable ? "?" : "");
        }
    }

    // A reference to a slot of the frame, the argument or the local at the index, which ldarga and ldloca make (BC-16).
    // It is no value of the stack, of a field or of a return: only call.constrained takes it as its receiver.
    private record Pointer(Object[] slots, int index) {
        // The value of the slot.
        Object value() {
            return slots[index];
        }
    }

    // A call.constrained, linked at its first execution (VM-16, BC-16): the method that it calls, the type T of its
    // receiver as a box or a reference, the storage of T's values (0 for a reference), and for a value type the own
    // method of T that names the method, or null.
    private record Constrained(RuntimeMethod target, RuntimeType type, int storage, @Nullable RuntimeMethod own) {
    }

    // The value type that box or unbox names, and the storage of its values that Vm.storage gives.
    private record Boxed(RuntimeType type, int storage) {
    }

    // What the search finds: the index of a region, or -1, and the exception, which a TypeLoadError may replace.
    private record Found(int index, Instance exception) {
    }

    // A handler that runs (VM-06): its region, by index too, and what it runs for. A catch handler holds the
    // exception that it caught at the instruction at, which rethrow throws again. A finally handler runs for an exception
    // that occurred at that instruction, whose search its endfinally resumes at the next region, or for the leave there,
    // whose endfinally runs the next finally handler of the leave or goes to its target.
    private record Running(Region region, int index, @Nullable Instance exception, int at, int target) {
        // Whether the handler holds the instruction at pc.
        boolean holds(int pc) {
            return Interpreter.holds(region.handlerStart(), region.handlerEnd(), pc);
        }
    }
}
