/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import gecko.core.control.calculators.ScriptBlockCalculator.ArrayAccessExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.ArrayAllocStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.ArrayKind;
import gecko.core.control.calculators.ScriptBlockCalculator.ArrayLiteralAssignmentStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.AssignmentStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.BinOp;
import gecko.core.control.calculators.ScriptBlockCalculator.BinaryOpExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.BreakStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.BuiltinOp;
import gecko.core.control.calculators.ScriptBlockCalculator.ContinueStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.ExecutionContext;
import gecko.core.control.calculators.ScriptBlockCalculator.Expr;
import gecko.core.control.calculators.ScriptBlockCalculator.ExpressionStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.ForStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.FunctionCallExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.IfStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.NoOpStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.NumberLiteral;
import gecko.core.control.calculators.ScriptBlockCalculator.PortAccessExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.PortAssignmentStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.ReturnStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.Statement;
import gecko.core.control.calculators.ScriptBlockCalculator.TernaryExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.UnaryOpExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.VarKind;
import gecko.core.control.calculators.ScriptBlockCalculator.VariableExpr;
import gecko.core.control.calculators.ScriptBlockCalculator.VoidCallStatement;
import gecko.core.control.calculators.ScriptBlockCalculator.WhileStatement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flat stack-based bytecode VM for {@link ScriptBlockCalculator} hot paths.
 *
 * <p>Compiles bound AST statements into parallel primitive arrays ({@code opcodes},
 * {@code operandA}, {@code operandB}, {@code constants}) and executes them on a
 * reusable primitive {@code double[]} operand stack with zero per-step allocation.
 * Any unsupported construct (user-defined function calls, {@code return} statements,
 * ungrouped {@code break}/{@code continue}, or custom AST nodes) causes
 * {@link #compile(List, int, int)} to return {@code null}, so the caller falls
 * back cleanly to the AST interpreter.</p>
 */
final class ScriptBytecodeVm {

    // Stack & constants
    private static final int OP_PUSH_CONST = 1;
    private static final int OP_POP = 2;
    private static final int OP_LOAD_TIME = 3;
    private static final int OP_LOAD_DT = 4;
    private static final int OP_LOAD_IN = 5;
    private static final int OP_LOAD_OUT = 6;
    private static final int OP_LOAD_VAR = 7;
    private static final int OP_LOAD_VAR_CONST = 8;
    private static final int OP_STORE_VAR = 9;
    private static final int OP_STORE_IN = 10;
    private static final int OP_STORE_OUT = 11;

    // Arrays
    private static final int OP_LOAD_ARR_IN = 12;
    private static final int OP_LOAD_ARR_OUT = 13;
    private static final int OP_LOAD_ARR = 14;
    private static final int OP_STORE_ARR_IN = 15;
    private static final int OP_STORE_ARR_OUT = 16;
    private static final int OP_STORE_ARR = 17;
    private static final int OP_ARR_LEN_IN = 18;
    private static final int OP_ARR_LEN_OUT = 19;
    private static final int OP_ARR_LEN = 20;
    private static final int OP_ALLOC_ARR = 21;
    private static final int OP_STORE_ARR_LIT = 22;

    // Unary & binary ops
    private static final int OP_NEG = 23;
    private static final int OP_NOT = 24;
    private static final int OP_ADD = 25;
    private static final int OP_SUB = 26;
    private static final int OP_MUL = 27;
    private static final int OP_DIV = 28;
    private static final int OP_MOD = 29;
    private static final int OP_POW = 30;
    private static final int OP_LT = 31;
    private static final int OP_LE = 32;
    private static final int OP_GT = 33;
    private static final int OP_GE = 34;
    private static final int OP_EQ = 35;
    private static final int OP_NE = 36;
    private static final int OP_AND = 37;
    private static final int OP_OR = 38;

    // Math builtins
    private static final int OP_SIN = 39;
    private static final int OP_COS = 40;
    private static final int OP_TAN = 41;
    private static final int OP_ASIN = 42;
    private static final int OP_ACOS = 43;
    private static final int OP_ATAN = 44;
    private static final int OP_ATAN2 = 45;
    private static final int OP_SINH = 46;
    private static final int OP_COSH = 47;
    private static final int OP_TANH = 48;
    private static final int OP_SQRT = 49;
    private static final int OP_CBRT = 50;
    private static final int OP_ABS = 51;
    private static final int OP_EXP = 52;
    private static final int OP_LOG = 53;
    private static final int OP_LOG10 = 54;
    private static final int OP_MIN = 55;
    private static final int OP_MAX = 56;
    private static final int OP_FLOOR = 57;
    private static final int OP_CEIL = 58;
    private static final int OP_ROUND = 59;
    private static final int OP_SIGNUM = 60;

    // Control flow
    private static final int OP_JMP = 61;
    private static final int OP_JZ = 62;
    private static final int OP_LOOP_RESET = 63;
    private static final int OP_LOOP_TICK = 64;

    // Fused common loop-step op
    private static final int OP_ADD_VAR_CONST = 65;

    private final int[] opcodes;
    private final int[] operandA;
    private final int[] operandB;
    private final double[] constants;
    private final int maxLoopIterations;
    private final int maxArraySize;

    // Reusable per-instance execution buffers (caller holds stateLock)
    private double[] stack;
    private final int[] loopCounters;

    private ScriptBytecodeVm(int[] opcodes, int[] operandA, int[] operandB, double[] constants,
                             int maxStackDepth, int loopCounterCount, int maxLoopIterations, int maxArraySize) {
        this.opcodes = opcodes;
        this.operandA = operandA;
        this.operandB = operandB;
        this.constants = constants;
        this.maxLoopIterations = maxLoopIterations;
        this.maxArraySize = maxArraySize;
        this.stack = new double[Math.max(8, maxStackDepth)];
        this.loopCounters = new int[loopCounterCount];
    }

    /**
     * Attempts to compile {@code statements} into a flat bytecode VM.
     *
     * @return compiled VM, or {@code null} if any construct requires the AST interpreter fallback
     */
    static ScriptBytecodeVm compile(List<Statement> statements, int maxLoopIterations, int maxArraySize) {
        if (statements == null) {
            return null;
        }
        Compiler compiler = new Compiler();
        if (!compiler.compileStatements(statements)) {
            return null;
        }
        return compiler.build(maxLoopIterations, maxArraySize);
    }

    int instructionCount() {
        return opcodes.length;
    }

    void execute(ExecutionContext ctx) {
        final int[] ops = this.opcodes;
        final int[] opA = this.operandA;
        final int[] opB = this.operandB;
        final double[] consts = this.constants;
        final double[] stack = this.stack;
        final int[] counters = this.loopCounters;
        final double[] inputs = ctx.inputs;
        final double[] outputs = ctx.outputs;
        final int inLen = inputs.length;
        final int outLen = outputs.length;
        final double[] varValues = ctx.varValues;
        final boolean[] varAssigned = ctx.varAssigned;
        final double[][] arrayValues = ctx.arrayValues;
        final boolean[] arrayDirty = ctx.arrayDirty;
        final int maxIter = this.maxLoopIterations;
        final int maxArr = this.maxArraySize;
        final int len = ops.length;

        int pc = 0;
        int sp = 0;
        while (pc < len) {
            final int op = ops[pc];
            final int a = opA[pc];
            final int curPc = pc++;
            switch (op) {
                case OP_PUSH_CONST -> stack[sp++] = consts[a];
                case OP_POP -> sp--;
                case OP_LOAD_TIME -> stack[sp++] = ctx.time;
                case OP_LOAD_DT -> stack[sp++] = ctx.dt;
                case OP_LOAD_IN -> stack[sp++] = (a >= 0 && a < inLen) ? inputs[a] : 0.0;
                case OP_LOAD_OUT -> stack[sp++] = (a >= 0 && a < outLen) ? outputs[a] : 0.0;
                case OP_LOAD_VAR -> stack[sp++] = varAssigned[a] ? varValues[a] : 0.0;
                case OP_LOAD_VAR_CONST -> stack[sp++] = varAssigned[a] ? varValues[a] : consts[opB[curPc]];
                case OP_STORE_VAR -> {
                    varValues[a] = stack[--sp];
                    varAssigned[a] = true;
                }
                case OP_STORE_IN -> {
                    double v = stack[--sp];
                    if (a >= 0 && a < inLen) {
                        inputs[a] = v;
                    }
                }
                case OP_STORE_OUT -> {
                    double v = stack[--sp];
                    if (a >= 0 && a < outLen) {
                        outputs[a] = v;
                    }
                }
                case OP_LOAD_ARR_IN -> {
                    int idx = (int) Math.round(stack[sp - 1]);
                    stack[sp - 1] = (idx >= 0 && idx < inLen) ? inputs[idx] : 0.0;
                }
                case OP_LOAD_ARR_OUT -> {
                    int idx = (int) Math.round(stack[sp - 1]);
                    stack[sp - 1] = (idx >= 0 && idx < outLen) ? outputs[idx] : 0.0;
                }
                case OP_LOAD_ARR -> {
                    int idx = (int) Math.round(stack[sp - 1]);
                    double[] arr = arrayValues[a];
                    stack[sp - 1] = (arr != null && idx >= 0 && idx < arr.length) ? arr[idx] : 0.0;
                }
                case OP_STORE_ARR_IN -> {
                    int idx = (int) Math.round(stack[--sp]);
                    double val = stack[--sp];
                    if (idx >= 0 && idx < inLen) {
                        inputs[idx] = val;
                    }
                }
                case OP_STORE_ARR_OUT -> {
                    int idx = (int) Math.round(stack[--sp]);
                    double val = stack[--sp];
                    if (idx >= 0 && idx < outLen) {
                        outputs[idx] = val;
                    }
                }
                case OP_STORE_ARR -> {
                    int idx = (int) Math.round(stack[--sp]);
                    double val = stack[--sp];
                    double[] arr = arrayValues[a];
                    if (arr != null && idx >= 0 && idx < arr.length) {
                        arr[idx] = val;
                        arrayDirty[a] = true;
                    } else {
                        ctx.setArraySlotElement(a, idx, val);
                    }
                }
                case OP_ARR_LEN_IN -> stack[sp++] = inLen;
                case OP_ARR_LEN_OUT -> stack[sp++] = outLen;
                case OP_ARR_LEN -> {
                    double[] arr = arrayValues[a];
                    stack[sp++] = arr != null ? arr.length : 0.0;
                }
                case OP_ALLOC_ARR -> {
                    int size = (int) Math.round(stack[--sp]);
                    size = Math.max(0, Math.min(size, maxArr));
                    arrayValues[a] = new double[size];
                    arrayDirty[a] = true;
                }
                case OP_STORE_ARR_LIT -> {
                    int b = opB[curPc];
                    double[] vals = new double[b];
                    for (int i = b - 1; i >= 0; i--) {
                        vals[i] = stack[--sp];
                    }
                    arrayValues[a] = vals;
                    arrayDirty[a] = true;
                }
                case OP_NEG -> stack[sp - 1] = -stack[sp - 1];
                case OP_NOT -> stack[sp - 1] = stack[sp - 1] == 0.0 ? 1.0 : 0.0;
                case OP_ADD -> {
                    double r = stack[--sp];
                    stack[sp - 1] += r;
                }
                case OP_SUB -> {
                    double r = stack[--sp];
                    stack[sp - 1] -= r;
                }
                case OP_MUL -> {
                    double r = stack[--sp];
                    stack[sp - 1] *= r;
                }
                case OP_DIV -> {
                    double r = stack[--sp];
                    if (r != 0.0) {
                        stack[sp - 1] /= r;
                    } else {
                        ctx.warnDivideByZero();
                        stack[sp - 1] = 0.0;
                    }
                }
                case OP_MOD -> {
                    double r = stack[--sp];
                    if (r != 0.0) {
                        stack[sp - 1] %= r;
                    } else {
                        ctx.warnDivideByZero();
                        stack[sp - 1] = 0.0;
                    }
                }
                case OP_POW -> {
                    double r = stack[--sp];
                    stack[sp - 1] = Math.pow(stack[sp - 1], r);
                }
                case OP_LT -> {
                    double r = stack[--sp];
                    stack[sp - 1] = stack[sp - 1] < r ? 1.0 : 0.0;
                }
                case OP_LE -> {
                    double r = stack[--sp];
                    stack[sp - 1] = stack[sp - 1] <= r ? 1.0 : 0.0;
                }
                case OP_GT -> {
                    double r = stack[--sp];
                    stack[sp - 1] = stack[sp - 1] > r ? 1.0 : 0.0;
                }
                case OP_GE -> {
                    double r = stack[--sp];
                    stack[sp - 1] = stack[sp - 1] >= r ? 1.0 : 0.0;
                }
                case OP_EQ -> {
                    double r = stack[--sp];
                    stack[sp - 1] = Math.abs(stack[sp - 1] - r) < 1e-12 ? 1.0 : 0.0;
                }
                case OP_NE -> {
                    double r = stack[--sp];
                    stack[sp - 1] = Math.abs(stack[sp - 1] - r) >= 1e-12 ? 1.0 : 0.0;
                }
                case OP_AND -> {
                    double r = stack[--sp];
                    stack[sp - 1] = (stack[sp - 1] != 0.0 && r != 0.0) ? 1.0 : 0.0;
                }
                case OP_OR -> {
                    double r = stack[--sp];
                    stack[sp - 1] = (stack[sp - 1] != 0.0 || r != 0.0) ? 1.0 : 0.0;
                }
                case OP_SIN -> stack[sp - 1] = Math.sin(stack[sp - 1]);
                case OP_COS -> stack[sp - 1] = Math.cos(stack[sp - 1]);
                case OP_TAN -> stack[sp - 1] = Math.tan(stack[sp - 1]);
                case OP_ASIN -> stack[sp - 1] = Math.asin(stack[sp - 1]);
                case OP_ACOS -> stack[sp - 1] = Math.acos(stack[sp - 1]);
                case OP_ATAN -> stack[sp - 1] = Math.atan(stack[sp - 1]);
                case OP_ATAN2 -> {
                    double a1 = stack[--sp];
                    stack[sp - 1] = Math.atan2(stack[sp - 1], a1);
                }
                case OP_SINH -> stack[sp - 1] = Math.sinh(stack[sp - 1]);
                case OP_COSH -> stack[sp - 1] = Math.cosh(stack[sp - 1]);
                case OP_TANH -> stack[sp - 1] = Math.tanh(stack[sp - 1]);
                case OP_SQRT -> stack[sp - 1] = Math.sqrt(stack[sp - 1]);
                case OP_CBRT -> stack[sp - 1] = Math.cbrt(stack[sp - 1]);
                case OP_ABS -> stack[sp - 1] = Math.abs(stack[sp - 1]);
                case OP_EXP -> stack[sp - 1] = Math.exp(stack[sp - 1]);
                case OP_LOG -> stack[sp - 1] = Math.log(stack[sp - 1]);
                case OP_LOG10 -> stack[sp - 1] = Math.log10(stack[sp - 1]);
                case OP_MIN -> {
                    double a1 = stack[--sp];
                    stack[sp - 1] = Math.min(stack[sp - 1], a1);
                }
                case OP_MAX -> {
                    double a1 = stack[--sp];
                    stack[sp - 1] = Math.max(stack[sp - 1], a1);
                }
                case OP_FLOOR -> stack[sp - 1] = Math.floor(stack[sp - 1]);
                case OP_CEIL -> stack[sp - 1] = Math.ceil(stack[sp - 1]);
                case OP_ROUND -> stack[sp - 1] = Math.round(stack[sp - 1]);
                case OP_SIGNUM -> stack[sp - 1] = Math.signum(stack[sp - 1]);
                case OP_JMP -> pc = a;
                case OP_JZ -> {
                    if (stack[--sp] == 0.0) {
                        pc = a;
                    }
                }
                case OP_LOOP_RESET -> counters[a] = 0;
                case OP_LOOP_TICK -> {
                    if (++counters[a] > maxIter) {
                        ctx.warnLoopCap();
                        pc = opB[curPc];
                    }
                }
                case OP_ADD_VAR_CONST -> {
                    double cur = varAssigned[a] ? varValues[a] : 0.0;
                    varValues[a] = cur + consts[opB[curPc]];
                    varAssigned[a] = true;
                }
                default -> throw new IllegalStateException("Unknown script bytecode opcode: " + op);
            }
        }
    }

    private static final class LoopFrame {
        final List<Integer> breakPatches = new ArrayList<>();
        final List<Integer> continuePatches = new ArrayList<>();
    }

    private static final class Compiler {
        private int[] ops = new int[32];
        private int[] opA = new int[32];
        private int[] opB = new int[32];
        private int size = 0;

        private final List<Double> constList = new ArrayList<>();
        private final Map<Long, Integer> constIndex = new HashMap<>();

        private final Deque<LoopFrame> loops = new ArrayDeque<>();
        private int loopCounterCount = 0;
        private int stackDepth = 0;
        private int maxStackDepth = 0;
        private int maxJumpTarget = -1;

        private int emit(int op, int a, int b, int stackDelta) {
            if (size == ops.length) {
                int newCap = ops.length * 2;
                ops = Arrays.copyOf(ops, newCap);
                opA = Arrays.copyOf(opA, newCap);
                opB = Arrays.copyOf(opB, newCap);
            }
            int pc = size++;
            ops[pc] = op;
            opA[pc] = a;
            opB[pc] = b;
            stackDepth += stackDelta;
            if (stackDepth > maxStackDepth) {
                maxStackDepth = stackDepth;
            }
            return pc;
        }

        private void patchA(int pc, int target) {
            opA[pc] = target;
            if (target > maxJumpTarget) {
                maxJumpTarget = target;
            }
        }

        private void patchB(int pc, int target) {
            opB[pc] = target;
            if (target > maxJumpTarget) {
                maxJumpTarget = target;
            }
        }

        private int internConst(double value) {
            // Key on raw IEEE-754 bits so +0.0 and -0.0 stay distinct
            long key = Double.doubleToRawLongBits(value);
            Integer existing = constIndex.get(key);
            if (existing != null) {
                return existing;
            }
            int idx = constList.size();
            constList.add(value);
            constIndex.put(key, idx);
            return idx;
        }

        private boolean compileStatements(List<Statement> stmts) {
            if (stmts == null) {
                return true;
            }
            for (Statement stmt : stmts) {
                if (!compileStatement(stmt)) {
                    return false;
                }
            }
            return true;
        }

        private boolean compileStatement(Statement stmt) {
            if (stmt == null || stmt instanceof NoOpStatement) {
                return true;
            }
            if (stmt instanceof AssignmentStatement a) {
                if (!compileExpr(a.valueExpr)) {
                    return false;
                }
                if (a.indexExpr != null) {
                    if (!compileExpr(a.indexExpr)) {
                        return false;
                    }
                    if (a.isOutputArray) {
                        emit(OP_STORE_ARR_OUT, 0, 0, -2);
                    } else if (a.isInputArray) {
                        emit(OP_STORE_ARR_IN, 0, 0, -2);
                    } else if (a.arraySlot >= 0) {
                        emit(OP_STORE_ARR, a.arraySlot, 0, -2);
                    } else {
                        return false;
                    }
                } else {
                    if (a.isOutputArray) {
                        emit(OP_STORE_OUT, 0, 0, -1);
                    } else if (a.varSlot >= 0) {
                        if (size >= 3
                                && maxJumpTarget <= size - 3
                                && ops[size - 3] == OP_LOAD_VAR && opA[size - 3] == a.varSlot
                                && ops[size - 2] == OP_PUSH_CONST
                                && ops[size - 1] == OP_ADD) {
                            int constIdx = opA[size - 2];
                            ops[size - 3] = OP_ADD_VAR_CONST;
                            opB[size - 3] = constIdx;
                            size -= 2;
                            stackDepth -= 1;
                        } else {
                            emit(OP_STORE_VAR, a.varSlot, 0, -1);
                        }
                    } else {
                        return false;
                    }
                }
                return true;
            }
            if (stmt instanceof PortAssignmentStatement pa) {
                if (!compileExpr(pa.valueExpr)) {
                    return false;
                }
                if (pa.portIndex < 0) {
                    emit(OP_POP, 0, 0, -1);
                } else if (pa.isOutput) {
                    emit(OP_STORE_OUT, pa.portIndex, 0, -1);
                } else {
                    emit(OP_STORE_IN, pa.portIndex, 0, -1);
                }
                return true;
            }
            if (stmt instanceof IfStatement ifs) {
                if (!compileExpr(ifs.condition)) {
                    return false;
                }
                int jzPc = emit(OP_JZ, 0, 0, -1);
                if (!compileStatements(ifs.thenBranch)) {
                    return false;
                }
                if (ifs.elseBranch != null && !ifs.elseBranch.isEmpty()) {
                    int jmpEnd = emit(OP_JMP, 0, 0, 0);
                    patchA(jzPc, size);
                    if (!compileStatements(ifs.elseBranch)) {
                        return false;
                    }
                    patchA(jmpEnd, size);
                } else {
                    patchA(jzPc, size);
                }
                return true;
            }
            if (stmt instanceof ForStatement fs) {
                if (fs.init != null && !compileStatement(fs.init)) {
                    return false;
                }
                int counterSlot = loopCounterCount++;
                emit(OP_LOOP_RESET, counterSlot, 0, 0);
                int startPc = size;
                int jzExit = -1;
                if (fs.condition != null) {
                    if (!compileExpr(fs.condition)) {
                        return false;
                    }
                    jzExit = emit(OP_JZ, 0, 0, -1);
                }
                int tickPc = emit(OP_LOOP_TICK, counterSlot, 0, 0);
                LoopFrame frame = new LoopFrame();
                loops.push(frame);
                boolean bodyOk = compileStatements(fs.body);
                loops.pop();
                if (!bodyOk) {
                    return false;
                }
                int continueTarget = size;
                if (fs.update != null && !compileStatement(fs.update)) {
                    return false;
                }
                emit(OP_JMP, startPc, 0, 0);
                int endPc = size;
                if (jzExit >= 0) {
                    patchA(jzExit, endPc);
                }
                patchB(tickPc, endPc);
                for (int bp : frame.breakPatches) {
                    patchA(bp, endPc);
                }
                for (int cp : frame.continuePatches) {
                    patchA(cp, continueTarget);
                }
                return true;
            }
            if (stmt instanceof WhileStatement ws) {
                int counterSlot = loopCounterCount++;
                emit(OP_LOOP_RESET, counterSlot, 0, 0);
                int startPc = size;
                if (!compileExpr(ws.condition)) {
                    return false;
                }
                int jzExit = emit(OP_JZ, 0, 0, -1);
                int tickPc = emit(OP_LOOP_TICK, counterSlot, 0, 0);
                LoopFrame frame = new LoopFrame();
                loops.push(frame);
                boolean bodyOk = compileStatements(ws.body);
                loops.pop();
                if (!bodyOk) {
                    return false;
                }
                emit(OP_JMP, startPc, 0, 0);
                int endPc = size;
                patchA(jzExit, endPc);
                patchB(tickPc, endPc);
                for (int bp : frame.breakPatches) {
                    patchA(bp, endPc);
                }
                for (int cp : frame.continuePatches) {
                    patchA(cp, startPc);
                }
                return true;
            }
            if (stmt instanceof BreakStatement) {
                LoopFrame frame = loops.peek();
                if (frame == null) {
                    return false;
                }
                frame.breakPatches.add(emit(OP_JMP, 0, 0, 0));
                return true;
            }
            if (stmt instanceof ContinueStatement) {
                LoopFrame frame = loops.peek();
                if (frame == null) {
                    return false;
                }
                frame.continuePatches.add(emit(OP_JMP, 0, 0, 0));
                return true;
            }
            if (stmt instanceof ArrayLiteralAssignmentStatement al) {
                if (al.arraySlot < 0) {
                    return false;
                }
                int count = al.elements.size();
                for (int i = 0; i < count; i++) {
                    if (!compileExpr(al.elements.get(i))) {
                        return false;
                    }
                }
                emit(OP_STORE_ARR_LIT, al.arraySlot, count, -count);
                return true;
            }
            if (stmt instanceof ArrayAllocStatement aa) {
                if (aa.arraySlot < 0 || !compileExpr(aa.sizeExpr)) {
                    return false;
                }
                emit(OP_ALLOC_ARR, aa.arraySlot, 0, -1);
                return true;
            }
            if (stmt instanceof VoidCallStatement vc) {
                if (!compileExpr(vc.expr)) {
                    return false;
                }
                emit(OP_POP, 0, 0, -1);
                return true;
            }
            if (stmt instanceof ExpressionStatement es) {
                if (!compileExpr(es.expr)) {
                    return false;
                }
                emit(OP_STORE_OUT, 0, 0, -1);
                return true;
            }
            if (stmt instanceof ReturnStatement) {
                return false;
            }
            return false;
        }

        private boolean compileExpr(Expr expr) {
            if (expr == null) {
                return false;
            }
            if (expr instanceof NumberLiteral nl) {
                emit(OP_PUSH_CONST, internConst(nl.val), 0, 1);
                return true;
            }
            if (expr instanceof VariableExpr ve) {
                return switch (ve.kind) {
                    case TIME -> {
                        emit(OP_LOAD_TIME, 0, 0, 1);
                        yield true;
                    }
                    case DT -> {
                        emit(OP_LOAD_DT, 0, 0, 1);
                        yield true;
                    }
                    case INPUT_ALIAS -> {
                        emit(OP_LOAD_IN, ve.slotOrIndex, 0, 1);
                        yield true;
                    }
                    case USER_SLOT -> {
                        if (ve.slotOrIndex < 0) {
                            yield false;
                        }
                        if (Double.doubleToRawLongBits(ve.unsetFallback) == 0L) {
                            emit(OP_LOAD_VAR, ve.slotOrIndex, 0, 1);
                        } else {
                            emit(OP_LOAD_VAR_CONST, ve.slotOrIndex, internConst(ve.unsetFallback), 1);
                        }
                        yield true;
                    }
                };
            }
            if (expr instanceof PortAccessExpr pa) {
                if (pa.portIndex < 0) {
                    emit(OP_PUSH_CONST, internConst(0.0), 0, 1);
                } else if (pa.isInput) {
                    emit(OP_LOAD_IN, pa.portIndex, 0, 1);
                } else {
                    emit(OP_LOAD_OUT, pa.portIndex, 0, 1);
                }
                return true;
            }
            if (expr instanceof ArrayAccessExpr aa) {
                if (!compileExpr(aa.indexExpr)) {
                    return false;
                }
                return switch (aa.arrayKind) {
                    case INPUT_ARRAY -> {
                        emit(OP_LOAD_ARR_IN, 0, 0, 0);
                        yield true;
                    }
                    case OUTPUT_ARRAY -> {
                        emit(OP_LOAD_ARR_OUT, 0, 0, 0);
                        yield true;
                    }
                    case USER_ARRAY -> {
                        if (aa.arraySlot < 0) {
                            yield false;
                        }
                        emit(OP_LOAD_ARR, aa.arraySlot, 0, 0);
                        yield true;
                    }
                };
            }
            if (expr instanceof UnaryOpExpr u) {
                if (!compileExpr(u.operand)) {
                    return false;
                }
                if (u.op == '-') {
                    emit(OP_NEG, 0, 0, 0);
                } else {
                    emit(OP_NOT, 0, 0, 0);
                }
                return true;
            }
            if (expr instanceof BinaryOpExpr b) {
                // Both operands are always evaluated to match AST semantics (including side effects)
                if (!compileExpr(b.left) || !compileExpr(b.right)) {
                    return false;
                }
                int op = switch (b.op) {
                    case ADD -> OP_ADD;
                    case SUB -> OP_SUB;
                    case MUL -> OP_MUL;
                    case DIV -> OP_DIV;
                    case MOD -> OP_MOD;
                    case POW -> OP_POW;
                    case LT -> OP_LT;
                    case LE -> OP_LE;
                    case GT -> OP_GT;
                    case GE -> OP_GE;
                    case EQ -> OP_EQ;
                    case NE -> OP_NE;
                    case AND -> OP_AND;
                    case OR -> OP_OR;
                };
                emit(op, 0, 0, -1);
                return true;
            }
            if (expr instanceof TernaryExpr t) {
                if (!compileExpr(t.condition)) {
                    return false;
                }
                int jzElse = emit(OP_JZ, 0, 0, -1);
                int depthBeforeBranches = stackDepth;
                if (!compileExpr(t.thenExpr)) {
                    return false;
                }
                int jmpEnd = emit(OP_JMP, 0, 0, 0);
                // Reset simulated depth for else branch (mutually exclusive path)
                stackDepth = depthBeforeBranches;
                patchA(jzElse, size);
                if (!compileExpr(t.elseExpr)) {
                    return false;
                }
                patchA(jmpEnd, size);
                return true;
            }
            if (expr instanceof FunctionCallExpr fc) {
                if (fc.op == BuiltinOp.USER_FN) {
                    return false;
                }
                if (fc.op == BuiltinOp.ARRLEN) {
                    return switch (fc.arrLenKind) {
                        case INPUT_ARRAY -> {
                            emit(OP_ARR_LEN_IN, 0, 0, 1);
                            yield true;
                        }
                        case OUTPUT_ARRAY -> {
                            emit(OP_ARR_LEN_OUT, 0, 0, 1);
                            yield true;
                        }
                        case USER_ARRAY -> {
                            if (fc.arrLenSlot < 0) {
                                yield false;
                            }
                            emit(OP_ARR_LEN, fc.arrLenSlot, 0, 1);
                            yield true;
                        }
                    };
                }
                if (fc.args.size() > 2) {
                    return false;
                }
                if (isTwoArgBuiltin(fc.op)) {
                    if (!compileArgOrZero(fc.args, 0) || !compileArgOrZero(fc.args, 1)) {
                        return false;
                    }
                    int op = switch (fc.op) {
                        case ATAN2 -> OP_ATAN2;
                        case POW -> OP_POW;
                        case MIN -> OP_MIN;
                        case MAX -> OP_MAX;
                        default -> -1;
                    };
                    if (op < 0) {
                        return false;
                    }
                    emit(op, 0, 0, -1);
                    return true;
                }
                if (!compileArgOrZero(fc.args, 0)) {
                    return false;
                }
                int op = switch (fc.op) {
                    case SIN -> OP_SIN;
                    case COS -> OP_COS;
                    case TAN -> OP_TAN;
                    case ASIN -> OP_ASIN;
                    case ACOS -> OP_ACOS;
                    case ATAN -> OP_ATAN;
                    case SINH -> OP_SINH;
                    case COSH -> OP_COSH;
                    case TANH -> OP_TANH;
                    case SQRT -> OP_SQRT;
                    case CBRT -> OP_CBRT;
                    case ABS -> OP_ABS;
                    case EXP -> OP_EXP;
                    case LOG -> OP_LOG;
                    case LOG10 -> OP_LOG10;
                    case FLOOR -> OP_FLOOR;
                    case CEIL -> OP_CEIL;
                    case ROUND -> OP_ROUND;
                    case SIGNUM -> OP_SIGNUM;
                    default -> -1;
                };
                if (op < 0) {
                    return false;
                }
                emit(op, 0, 0, 0);
                return true;
            }
            return false;
        }

        private boolean compileArgOrZero(List<Expr> args, int index) {
            if (index < args.size()) {
                return compileExpr(args.get(index));
            }
            emit(OP_PUSH_CONST, internConst(0.0), 0, 1);
            return true;
        }

        private static boolean isTwoArgBuiltin(BuiltinOp op) {
            return op == BuiltinOp.ATAN2 || op == BuiltinOp.POW || op == BuiltinOp.MIN || op == BuiltinOp.MAX;
        }

        private ScriptBytecodeVm build(int maxLoopIterations, int maxArraySize) {
            double[] consts = new double[constList.size()];
            for (int i = 0; i < consts.length; i++) {
                consts[i] = constList.get(i);
            }
            return new ScriptBytecodeVm(
                    Arrays.copyOf(ops, size),
                    Arrays.copyOf(opA, size),
                    Arrays.copyOf(opB, size),
                    consts,
                    maxStackDepth,
                    loopCounterCount,
                    maxLoopIterations,
                    maxArraySize);
        }
    }
}
