/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ScriptBlockCalculator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptBytecodeVmTest {

    private static void assertBitParity(String label,
                                        int numInputs,
                                        int numOutputs,
                                        String source,
                                        String initCode,
                                        String varsCode,
                                        double[][] inputSteps,
                                        double dt) {
        ScriptBlockCalculator vm = new ScriptBlockCalculator(numInputs, numOutputs, source, initCode, varsCode);
        ScriptBlockCalculator ast = new ScriptBlockCalculator(numInputs, numOutputs, source, initCode, varsCode);
        assertTrue(vm.isCompiled(), label + " VM compile error: " + vm.getCompileError());
        assertTrue(ast.isCompiled(), label + " AST compile error: " + ast.getCompileError());
        assertTrue(vm.isBytecodeCompiled(), label + " expected bytecode VM compilation");
        ast.setBytecodeVmEnabled(false);

        double[][] vmIn = new double[numInputs][1];
        double[][] astIn = new double[numInputs][1];
        for (int i = 0; i < numInputs; i++) {
            vm._inputSignal[i] = vmIn[i];
            ast._inputSignal[i] = astIn[i];
        }

        vm.initializeAtSimulationStart(dt);
        ast.initializeAtSimulationStart(dt);

        for (int step = 0; step < inputSteps.length; step++) {
            double t = step * dt;
            for (int i = 0; i < numInputs; i++) {
                vmIn[i][0] = inputSteps[step][i];
                astIn[i][0] = inputSteps[step][i];
            }
            vm.setSimulationTime(t);
            vm.calculateYOUT(dt);
            ast.setSimulationTime(t);
            ast.calculateYOUT(dt);

            for (int o = 0; o < numOutputs; o++) {
                double expected = ast._outputSignal[o][0];
                double actual = vm._outputSignal[o][0];
                final int sIdx = step;
                final int outIdx = o;
                assertEquals(
                        Double.doubleToRawLongBits(expected),
                        Double.doubleToRawLongBits(actual),
                        () -> label + " step=" + sIdx + " out[" + outIdx + "] mismatch: ast=" + expected + " vm=" + actual);
            }
            assertEquals(ast.hasWarnedDivideByZero(), vm.hasWarnedDivideByZero(),
                    label + " step=" + step + " divide-by-zero warning flag mismatch");
        }

        Map<String, Double> astVars = ast.snapshot().variables();
        Map<String, Double> vmVars = vm.snapshot().variables();
        assertEquals(astVars.keySet(), vmVars.keySet(), label + " persisted variable key set mismatch");
        for (String key : astVars.keySet()) {
            double expected = astVars.get(key);
            double actual = vmVars.get(key);
            assertEquals(
                    Double.doubleToRawLongBits(expected),
                    Double.doubleToRawLongBits(actual),
                    () -> label + " var '" + key + "' mismatch: ast=" + expected + " vm=" + actual);
        }
    }

    @Test
    void arithmeticComparisonsAndUnaryBitParity() {
        String code = """
                double a = u1 + u2 * 3.5 - (u1 ^ 2);
                double b = (a % 3.0) / (u2 + 1.25);
                double c = -b + !u2;
                double d = (u1 < u2) + (u1 <= u2) * 2 + (u1 > u2) * 4 + (u1 >= u2) * 8;
                double e = (u1 == u2) + (u1 != u2) * 2;
                double f = (u1 != 0 && u2 != 0) + (u1 != 0 || u2 != 0) * 2;
                yOUT[0] = a;
                yOUT[1] = b;
                yOUT[2] = c;
                yOUT[3] = d;
                yOUT[4] = e;
                yOUT[5] = f;
                """;
        double[][] inputs = {
                {2.0, 3.0},
                {3.0, 3.0},
                {0.0, 0.0},
                {-1.5, 0.5},
                {1.0, 1.0 + 1e-13},
                {10.0, -2.5}
        };
        assertBitParity("arith", 2, 6, code, "", "", inputs, 1e-5);
    }

    @Test
    void trigAndMathBuiltinsBitParity() {
        String code = """
                double x = u1;
                double y = u2;
                yOUT[0] = sin(x) + cos(x) + tan(x * 0.25);
                yOUT[1] = asin(max(-1.0, min(1.0, x * 0.2))) + acos(max(-1.0, min(1.0, y * 0.2)));
                yOUT[2] = atan(x) + atan2(y, x);
                yOUT[3] = sinh(x * 0.1) + cosh(y * 0.1) + tanh(x);
                yOUT[4] = sqrt(abs(x)) + cbrt(y) + exp(min(y, 5.0));
                yOUT[5] = log(abs(x) + 1.0) + log10(abs(y) + 1.0) + pow(abs(x) + 1.0, 1.5);
                yOUT[6] = floor(x) + ceil(y) + round(x * 1.7) + signum(y) + PI + E;
                """;
        double[][] inputs = {
                {0.5, 1.2},
                {-2.3, 0.0},
                {4.1, -3.7},
                {0.0, -0.0}
        };
        assertBitParity("math", 2, 7, code, "", "", inputs, 1e-6);
    }

    @Test
    void piControllerWithSaturationAndTernaryBitParity() {
        String vars = """
                double kp = 1.8;
                double ki = 45.0;
                double integ = 0.0;
                double uMax = 12.0;
                """;
        String code = """
                double err = u1 - u2;
                double nextInteg = integ + err * ki * dt;
                double raw = kp * err + nextInteg;
                double outSat = raw > uMax ? uMax : (raw < -uMax ? -uMax : raw);
                if (raw == outSat) {
                    integ = nextInteg;
                } else {
                    integ = nextInteg > uMax ? uMax : (nextInteg < -uMax ? -uMax : nextInteg);
                }
                yOUT[0] = outSat;
                yOUT[1] = integ;
                yOUT[2] = t;
                """;
        double[][] inputs = new double[200][2];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i][0] = i < 100 ? 10.0 : -5.0;
            inputs[i][1] = Math.sin(i * 0.05) * 4.0;
        }
        assertBitParity("pi", 2, 3, code, "", vars, inputs, 1e-4);
    }

    @Test
    void loopsBreakContinueAndCapBitParity() {
        String code = """
                double sum = 0.0;
                for (int i = 0; i < 20; i++) {
                    if (i % 3 == 0) {
                        continue;
                    }
                    if (i > u1) {
                        break;
                    }
                    sum += i;
                }
                int j = 0;
                double acc = 0.0;
                while (j < 10) {
                    j++;
                    if (j == 4) {
                        continue;
                    }
                    if (j > 8) {
                        break;
                    }
                    acc += j * 2.0;
                }
                yOUT[0] = sum;
                yOUT[1] = acc;
                """;
        double[][] inputs = {{5.0}, {12.0}, {25.0}, {0.0}};
        assertBitParity("loops", 1, 2, code, "", "", inputs, 1e-5);

        // Verify 10,000 iteration safety cap matches AST exactly
        String capCode = "int k = 0; while (true) { k++; } yOUT[0] = k;";
        assertBitParity("loopCap", 0, 1, capCode, "", "", new double[][]{{}}, 1e-5);
    }

    @Test
    void arraysLiteralAllocBoundsAndDirtyPersistenceBitParity() {
        String vars = """
                double[] buf = new double[4];
                double[] pair = { 1.0, 2.0 };
                int idx = 0;
                """;
        String code = """
                buf[idx] = u1;
                idx = (idx + 1) % buf.length;
                double sum = 0.0;
                for (int i = 0; i < buf.length; i++) {
                    sum += buf[i];
                }
                pair = { pair[1] + u1, pair[0] - u1 };
                double oobRead = buf[-1] + buf[99];
                if (u1 > 5.0) {
                    buf[6] = u1 * 2.0;
                }
                yOUT[0] = sum;
                yOUT[1] = pair[0];
                yOUT[2] = pair[1];
                yOUT[3] = oobRead;
                yOUT[4] = buf.length;
                """;
        double[][] inputs = {{1.0}, {2.0}, {3.0}, {6.0}, {0.5}};
        assertBitParity("arrays", 1, 5, code, "", vars, inputs, 1e-5);
    }

    @Test
    void divideByZeroNanAndInfBitParity() {
        String code = """
                double d1 = u1 / u2;
                double d2 = u1 % u2;
                double cmp = (d1 < 1.0) + (d1 > 1.0) * 2 + (d1 == d1) * 4 + (d1 != d1) * 8;
                double branch = d1 ? 11.0 : 22.0;
                yOUT[0] = d1;
                yOUT[1] = d2;
                yOUT[2] = cmp;
                yOUT[3] = branch;
                """;
        double[][] inputs = {
                {1.0, 0.0},
                {1.0, -0.0},
                {0.0, 0.0},
                {Double.NaN, 2.0},
                {Double.POSITIVE_INFINITY, 2.0},
                {1.0, Double.POSITIVE_INFINITY},
                {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}
        };
        assertBitParity("divNanInf", 2, 4, code, "", "", inputs, 1e-5);

        // Eager RHS evaluation in && must still trigger divide-by-zero warning
        String eagerCode = "yOUT[0] = (0 && (1 / u1));";
        assertBitParity("eagerAnd", 1, 1, eagerCode, "", "", new double[][]{{0.0}}, 1e-5);
    }

    @Test
    void formulaModeAndNamedPortsBitParity() {
        assertBitParity("formula", 2, 1, "sin(u1) * u2 + 3.0", "", "", new double[][]{{0.5, 2.0}, {-1.0, 4.0}}, 1e-5);

        String code = "out.y = in.a * 2.0 + in.b;";
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("a", false), new ControlBlockConfig.PinConfig("b", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(new ControlBlockConfig.TaskConfig(
                        "t1", "PERIODIC", 10_000.0, 0.0, 0, "", "RISING", 0.5, "", "VALLEY", 0.0, 1, "", 0, code)),
                0, "", false);
        ScriptBlockCalculator vm = new ScriptBlockCalculator(2, 1, "", "", "", cfg, null, null);
        ScriptBlockCalculator ast = new ScriptBlockCalculator(2, 1, "", "", "", cfg, null, null);
        assertTrue(vm.isCompiled(), vm.getCompileError());
        assertTrue(vm.isBytecodeCompiled(), "multi-task script should compile to bytecode VM");
        ast.setBytecodeVmEnabled(false);

        double[][] inVm = {{3.0}, {4.0}};
        double[][] inAst = {{3.0}, {4.0}};
        vm._inputSignal[0] = inVm[0];
        vm._inputSignal[1] = inVm[1];
        ast._inputSignal[0] = inAst[0];
        ast._inputSignal[1] = inAst[1];
        vm.initializeAtSimulationStart(1e-4);
        ast.initializeAtSimulationStart(1e-4);

        for (int step = 0; step < 5; step++) {
            double t = step * 1e-4;
            inVm[0][0] = step + 1.0;
            inAst[0][0] = step + 1.0;
            vm.setSimulationTime(t);
            vm.calculateYOUT(1e-4);
            ast.setSimulationTime(t);
            ast.calculateYOUT(1e-4);
            assertEquals(Double.doubleToRawLongBits(ast._outputSignal[0][0]),
                    Double.doubleToRawLongBits(vm._outputSignal[0][0]));
        }
    }

    @Test
    void fallsBackCleanlyForUserFunctionsAndDebugHook() {
        String vars = "double helper(double x) { return x * 3.0 + 1.0; }";
        String code = "yOUT[0] = helper(u1);";
        ScriptBlockCalculator fnCalc = new ScriptBlockCalculator(1, 1, code, "", vars);
        assertTrue(fnCalc.isCompiled(), fnCalc.getCompileError());
        assertFalse(fnCalc.isBytecodeCompiled(), "user-defined function call must fall back to AST interpreter");
        fnCalc._inputSignal[0] = new double[]{4.0};
        fnCalc.initializeAtSimulationStart(1e-6);
        fnCalc.calculateYOUT(1e-6);
        assertEquals(13.0, fnCalc._outputSignal[0][0], 1e-12);

        // With debug hook attached, line stepping still executes every line
        String stepCode = """
                double a = u1 + 1.0;
                double b = a * 2.0;
                yOUT[0] = b;
                """;
        ScriptBlockCalculator dbgCalc = new ScriptBlockCalculator(1, 1, stepCode);
        assertTrue(dbgCalc.isBytecodeCompiled());
        List<Integer> lines = new ArrayList<>();
        dbgCalc.setDebugHook((ctx, line) -> lines.add(line));
        dbgCalc._inputSignal[0] = new double[]{5.0};
        dbgCalc.calculateYOUT(1e-6);
        assertEquals(12.0, dbgCalc._outputSignal[0][0], 1e-12);
        assertEquals(List.of(1, 2, 3), lines);
    }

    @Test
    void benchmarkPiTrigArray100kSteps() {
        String vars = """
                double kp = 1.5;
                double ki = 30.0;
                double integ = 0.0;
                double[] hist = new double[8];
                int hIdx = 0;
                """;
        String code = """
                double ref = sin(2.0 * PI * 50.0 * t);
                double err = ref - u1;
                integ = integ + err * ki * dt;
                double ctrl = kp * err + integ;
                hist[hIdx] = ctrl;
                hIdx = (hIdx + 1) % hist.length;
                double avg = 0.0;
                for (int i = 0; i < hist.length; i++) {
                    avg += hist[i];
                }
                avg = avg / hist.length;
                yOUT[0] = avg > 10.0 ? 10.0 : (avg < -10.0 ? -10.0 : avg);
                yOUT[1] = cos(ref) * avg;
                """;

        final int warmupSteps = 20_000;
        final int benchSteps = 100_000;
        final double dt = 1e-5;

        ScriptBlockCalculator vm = new ScriptBlockCalculator(1, 2, code, "", vars);
        ScriptBlockCalculator ast = new ScriptBlockCalculator(1, 2, code, "", vars);
        assertTrue(vm.isBytecodeCompiled());
        ast.setBytecodeVmEnabled(false);

        double[] vmIn = {0.25};
        double[] astIn = {0.25};
        vm._inputSignal[0] = vmIn;
        ast._inputSignal[0] = astIn;

        // Warmup
        vm.initializeAtSimulationStart(dt);
        ast.initializeAtSimulationStart(dt);
        for (int i = 0; i < warmupSteps; i++) {
            double t = i * dt;
            vm.setSimulationTime(t);
            vm.calculateYOUT(dt);
            ast.setSimulationTime(t);
            ast.calculateYOUT(dt);
        }

        // Measure AST interpreter
        ast.initializeAtSimulationStart(dt);
        long t0Ast = System.nanoTime();
        for (int i = 0; i < benchSteps; i++) {
            ast.setSimulationTime(i * dt);
            ast.calculateYOUT(dt);
        }
        long astNanos = System.nanoTime() - t0Ast;

        // Measure Bytecode VM
        vm.initializeAtSimulationStart(dt);
        long t0Vm = System.nanoTime();
        for (int i = 0; i < benchSteps; i++) {
            vm.setSimulationTime(i * dt);
            vm.calculateYOUT(dt);
        }
        long vmNanos = System.nanoTime() - t0Vm;

        // Final outputs must still match bit-for-bit after 100k steps
        assertEquals(Double.doubleToRawLongBits(ast._outputSignal[0][0]),
                Double.doubleToRawLongBits(vm._outputSignal[0][0]));
        assertEquals(Double.doubleToRawLongBits(ast._outputSignal[1][0]),
                Double.doubleToRawLongBits(vm._outputSignal[1][0]));

        double astMs = astNanos / 1e6;
        double vmMs = vmNanos / 1e6;
        double speedup = (double) astNanos / (double) vmNanos;
        System.out.printf("ScriptBytecodeVm 100k-step PI+trig+array benchmark: AST=%.2f ms, VM=%.2f ms, speedup=%.2fx%n",
                astMs, vmMs, speedup);
    }

    @Test
    void ternaryLhsPeepholeDoesNotCorruptJumpTargets() {
        String code = """
                var cond = in0;
                var z = in1;
                var x = 0;
                for (var i = 0; i < 20; i = i + 1) {
                    x = (cond > 0 ? z : x) + 1;
                }
                out0 = x;
                """;
        ScriptBlockCalculator vm = new ScriptBlockCalculator(2, 1, code);
        ScriptBlockCalculator ast = new ScriptBlockCalculator(2, 1, code);
        ast.setBytecodeVmEnabled(false);
        assertTrue(vm.isBytecodeCompiled());

        double[][] cases = {
                {1.0, 5.0},  // cond true: every iteration yields 6.0 (must not leak z onto stack)
                {0.0, 5.0},  // cond false: increments 0 -> 20
        };
        for (double[] inp : cases) {
            vm.initializeAtSimulationStart(1e-6);
            ast.initializeAtSimulationStart(1e-6);
            vm._inputSignal[0] = new double[]{inp[0]};
            vm._inputSignal[1] = new double[]{inp[1]};
            ast._inputSignal[0] = new double[]{inp[0]};
            ast._inputSignal[1] = new double[]{inp[1]};
            vm.calculateYOUT(1e-6);
            ast.calculateYOUT(1e-6);
            assertEquals(Double.doubleToRawLongBits(ast._outputSignal[0][0]),
                    Double.doubleToRawLongBits(vm._outputSignal[0][0]),
                    "Mismatch for cond=" + inp[0]);
        }
    }
}
