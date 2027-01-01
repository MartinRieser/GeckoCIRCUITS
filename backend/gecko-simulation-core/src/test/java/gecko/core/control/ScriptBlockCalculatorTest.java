/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under 
 *  the terms of the GNU General Public License as published by the Free Software 
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.ConstantCalculator;
import gecko.core.control.calculators.ScriptBlockCalculator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScriptBlockCalculatorTest {

    @Test
    void testBasicFormulaSingleExpression() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "u1 * 2 + 5");
        calc.setInputSignal(0, new ConstantCalculator(10), 0);

        calc.calculateYOUT(1e-6);
        assertEquals(25.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testTrigonometryAndMathFunctions() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(2, 2, """
            yOUT[0] = sin(xIN[0]) * 10;
            yOUT[1] = sqrt(abs(xIN[1]));
            """);
        calc.setInputSignal(0, new ConstantCalculator(Math.PI / 2), 0);
        calc.setInputSignal(1, new ConstantCalculator(-16.0), 0);

        calc.calculateYOUT(1e-6);
        assertEquals(10.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(4.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void testTimeDependentSignal() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "sin(2 * PI * 50 * t)");
        AbstractControlCalculatable.setTime(0.005); // 1/4 of 50 Hz period (T = 0.02s) -> sin(pi/2) = 1.0

        calc.calculateYOUT(1e-6);
        assertEquals(1.0, calc._outputSignal[0][0], 1e-9);
    }

    @Test
    void testConditionalsAndTernary() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 2, """
            if (u1 > 0) {
                yOUT[0] = 1.0;
            } else {
                yOUT[0] = -1.0;
            }
            yOUT[1] = u1 >= 5 ? 100 : 0;
            """);

        // Test with u1 = 10
        calc.setInputSignal(0, new ConstantCalculator(10.0), 0);
        calc.calculateYOUT(1e-6);
        assertEquals(1.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(100.0, calc._outputSignal[1][0], 1e-12);

        // Test with u1 = -5
        calc._inputSignal[0][0] = -5.0;
        calc.calculateYOUT(1e-6);
        assertEquals(-1.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(0.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void testStateVariablesAcrossSteps() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, """
            counter = counter + u1;
            yOUT[0] = counter;
            """, "counter = 0;", "");

        calc.setInputSignal(0, new ConstantCalculator(2.5), 0);
        calc.initializeAtSimulationStart(1e-6);

        calc.calculateYOUT(1e-6);
        assertEquals(2.5, calc._outputSignal[0][0], 1e-12);

        calc.calculateYOUT(1e-6);
        assertEquals(5.0, calc._outputSignal[0][0], 1e-12);

        calc.calculateYOUT(1e-6);
        assertEquals(7.5, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testStateVariablesWithReservedLikeNamesPersist() throws Exception {
        // "integral" starts with "in", "ySum" starts with "y" - user variables must
        // keep their state across steps despite the reserved-name exclusions
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, """
            integral = integral + u1 * dt;
            ySum = ySum + integral;
            yOUT[0] = integral;
            """, "integral = 0;\nySum = 0;", "");

        calc.setInputSignal(0, new ConstantCalculator(1000.0), 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);
        assertEquals(1e-3, calc._outputSignal[0][0], 1e-15);
        calc.calculateYOUT(1e-6);
        assertEquals(2e-3, calc._outputSignal[0][0], 1e-15);
    }

    @Test
    void testInputAliasesStayInputs() throws Exception {
        // "u1" resolves to input 1 even if a script assigns to it
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, """
            u1 = 5;
            yOUT[0] = u1;
            """);
        calc.setInputSignal(0, new ConstantCalculator(1000.0), 0);
        calc.calculateYOUT(1e-6);
        assertEquals(1000.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testInputAliasUppercaseAndOutOfRangeFallback() throws Exception {
        ScriptBlockCalculator upper = new ScriptBlockCalculator(2, 1, "yOUT[0] = U2;");
        upper.setInputSignal(1, new ConstantCalculator(7.5), 0);
        upper.calculateYOUT(1e-6);
        assertTrue(upper.isCompiled(), "compile error: " + upper.getCompileError());
        assertEquals(7.5, upper._outputSignal[0][0], 1e-12);

        ScriptBlockCalculator outOfRange = new ScriptBlockCalculator(1, 1, """
            u9 = 5;
            yOUT[0] = u9;
            """);
        outOfRange.setInputSignal(0, new ConstantCalculator(1000.0), 0);
        outOfRange.calculateYOUT(1e-6);
        assertTrue(outOfRange.isCompiled(), "compile error: " + outOfRange.getCompileError());
        assertEquals(5.0, outOfRange._outputSignal[0][0], 1e-12);
    }

    @Test
    void testInputAliasRequiresAsciiDigits() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, """
            u\u0661 = 4;
            yOUT[0] = u\u0661;
            """);
        calc.setInputSignal(0, new ConstantCalculator(1000.0), 0);
        calc.calculateYOUT(1e-6);
        assertTrue(calc.isCompiled(), "compile error: " + calc.getCompileError());
        assertEquals(4.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testHugeNumericSuffixFallsBackToUserVariable() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, """
            u99999999999 = 3;
            yOUT[0] = u99999999999;
            """);
        calc.setInputSignal(0, new ConstantCalculator(1000.0), 0);
        calc.calculateYOUT(1e-6);
        assertTrue(calc.isCompiled(), "compile error: " + calc.getCompileError());
        assertEquals(3.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testArrayDeclarationDoesNotKillScript() throws Exception {
        // Classic Java blocks declare scratch arrays; the declaration must not
        // break compilation of the rest of the script
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, """
            double buf[] = new double[4];
            yOUT[0] = 42;
            """);
        calc.calculateYOUT(1e-6);
        assertTrue(calc.isCompiled(), "compile error: " + calc.getCompileError());
        assertEquals(42.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testDeclarationListDoesNotClobberOutput() throws Exception {
        // `double a, b;` leaves stray `a; b;` statements after normalization;
        // they must not overwrite outputs in a multi-statement script
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, """
            double alpha, beta;
            alpha = 7;
            yOUT[0] = alpha;
            """);
        calc.calculateYOUT(1e-6);
        assertEquals(7.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testCompileFailureIsReportedNotSilentlyZeroed() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = ;");
        assertFalse(calc.isCompiled());
        assertNotNull(calc.getCompileError());
        // no exception thrown, output stays at its initial value
        calc.calculateYOUT(1e-6);
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testUnknownFunctionFailsCompilation() throws Exception {
        // Typo'd or unknown function names must fail compilation rather than silently yielding 0
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = sinus(0.5);");
        assertFalse(calc.isCompiled(), "unknown functions must fail compilation");
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().contains("sinus"),
                "compile error should name the unknown function, got: " + calc.getCompileError());
        calc.calculateYOUT(1e-6);
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testDivideByZeroWarnsOncePerRun() throws Exception {
        // documented deviation: division by zero yields 0 and warns (rate-limited
        // to once per simulation run, since a control script runs every step)
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "yOUT[0] = 10 / u1;");
        calc.setInputSignal(0, new ConstantCalculator(0.0), 0);

        calc.calculateYOUT(1e-6);
        assertTrue(calc.hasWarnedDivideByZero(), "divide by zero must raise the warning flag");
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);

        // further occurrences stay silent - the flag remains set, no new log
        calc.calculateYOUT(1e-6);
        assertTrue(calc.hasWarnedDivideByZero());

        // modulo by zero warns the same way
        ScriptBlockCalculator mod = new ScriptBlockCalculator(0, 1, "yOUT[0] = 5 % 0;");
        mod.calculateYOUT(1e-6);
        assertTrue(mod.hasWarnedDivideByZero());

        // a fresh simulation run resets the flag so the warning is repeated
        ScriptBlockCalculator reset = new ScriptBlockCalculator(1, 1,
                "yOUT[0] = 1 / u1;", "", "");
        reset.setInputSignal(0, new ConstantCalculator(0.0), 0);
        reset.initializeAtSimulationStart(1e-6);
        assertFalse(reset.hasWarnedDivideByZero(), "flag must be clean after init");
        reset.calculateYOUT(1e-6);
        assertTrue(reset.hasWarnedDivideByZero());
    }

    @Test
    void testDivisionWithoutZeroDoesNotWarn() throws Exception {
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "yOUT[0] = 10 / u1;");
        calc.setInputSignal(0, new ConstantCalculator(4.0), 0);
        calc.calculateYOUT(1e-6);
        assertFalse(calc.hasWarnedDivideByZero());
        assertEquals(2.5, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void testClassicDemoJavaBlockExactSnippet() throws Exception {
        // Exact code snippet from demo_JAVA_Block.ipes
        String classicSnippet = """
            yOUT[0]= xIN[0];
            yOUT[1]= xIN[0]*xIN[1];
            yOUT[2]= Math.sqrt(Math.abs(xIN[0]));
            yOUT[3]= Math.sqrt(Math.abs(xIN[1]));
            yOUT[4]= yOUT[1] +yOUT[2] +yOUT[3];

            return yOUT;
            """;

        ScriptBlockCalculator calc = new ScriptBlockCalculator(2, 5, classicSnippet);
        calc.setInputSignal(0, new ConstantCalculator(4.0), 0);
        calc.setInputSignal(1, new ConstantCalculator(9.0), 0);

        calc.calculateYOUT(1e-6);
        assertEquals(4.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(36.0, calc._outputSignal[1][0], 1e-12);
        assertEquals(2.0, calc._outputSignal[2][0], 1e-12);
        assertEquals(3.0, calc._outputSignal[3][0], 1e-12);
        assertEquals(41.0, calc._outputSignal[4][0], 1e-12); // 36 + 2 + 3 = 41
    }

    @Test
    void testClassicPmsmFrameTransformExactSnippet() throws Exception {
        // Exact snippet from JavaBlockPMSM.ipes
        String pmsmSnippet = """
            double alpha, beta, d, q, theta;

            d=xIN[0];
            q=xIN[1];
            theta=xIN[2];

            alpha= d*Math.cos(theta) - q*Math.sin(theta);
            beta = d*Math.sin(theta) + q*Math.cos(theta);

            yOUT[0]=alpha;
            yOUT[1]=beta;
            return yOUT;
            """;

        ScriptBlockCalculator calc = new ScriptBlockCalculator(3, 2, pmsmSnippet);
        calc.setInputSignal(0, new ConstantCalculator(10.0), 0); // d = 10
        calc.setInputSignal(1, new ConstantCalculator(5.0), 0);  // q = 5
        calc.setInputSignal(2, new ConstantCalculator(0.0), 0);  // theta = 0

        calc.calculateYOUT(1e-6);
        // At theta = 0: alpha = 10*1 - 5*0 = 10; beta = 10*0 + 5*1 = 5
        assertEquals(10.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(5.0, calc._outputSignal[1][0], 1e-12);

        // At theta = pi/2: alpha = 10*0 - 5*1 = -5; beta = 10*1 + 5*0 = 10
        calc._inputSignal[2][0] = Math.PI / 2;
        calc.calculateYOUT(1e-6);
        assertEquals(-5.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(10.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void userVariableNamedEDoesNotGetClobberedByEulerConstant() throws Exception {
        String code = """
                double e = xIN[0] - xIN[1];
                double pi = 2.0 * e;
                yOUT[0] = e;
                yOUT[1] = Math.E;
                yOUT[2] = pi;
                yOUT[3] = Math.PI;
                return yOUT;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(2, 4, code);
        calc.setInputSignal(0, new ConstantCalculator(10.0), 0);
        calc.setInputSignal(1, new ConstantCalculator(3.0), 0);
        calc.calculateYOUT(1e-6);
        assertEquals(7.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(Math.E, calc._outputSignal[1][0], 1e-12);
        assertEquals(14.0, calc._outputSignal[2][0], 1e-12);
        assertEquals(Math.PI, calc._outputSignal[3][0], 1e-12);
    }

    @Test
    void booleanLiteralsNormalizeToNumericValues() throws Exception {
        String code = """
                boolean initialized = false;
                if (!initialized) {
                    initialized = true;
                }
                yOUT[0] = initialized ? 1.0 : 0.0;
                yOUT[1] = false;
                yOUT[2] = true;
                return yOUT;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 3, code);
        calc.calculateYOUT(1e-6);
        assertEquals(1.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(0.0, calc._outputSignal[1][0], 1e-12);
        assertEquals(1.0, calc._outputSignal[2][0], 1e-12);
    }

    @Test
    void forLoopWithArrayLiteralDrivesMultiPhaseOutputs() throws Exception {
        String code = """
                double[] refs = { 0.8, -0.2, 0.5 };
                double tri = 0.0;
                for (int i = 0; i < refs.length; i++) {
                    double s1 = (refs[i] > tri) ? 1.0 : 0.0;
                    yOUT[2 * i] = s1;
                    yOUT[2 * i + 1] = 1.0 - s1;
                }
                return yOUT;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 6, code);
        assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
        calc.calculateYOUT(1e-6);
        assertEquals(1.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(0.0, calc._outputSignal[1][0], 1e-12);
        assertEquals(0.0, calc._outputSignal[2][0], 1e-12);
        assertEquals(1.0, calc._outputSignal[3][0], 1e-12);
        assertEquals(1.0, calc._outputSignal[4][0], 1e-12);
        assertEquals(0.0, calc._outputSignal[5][0], 1e-12);
    }

    @Test
    void newArrayAllocationPersistsAcrossSteps() throws Exception {
        String vars = "double[] buf = new double[4];\nint idx = 0;";
        String code = """
                buf[idx] = u1;
                idx = (idx + 1) % 4;
                double sum = 0.0;
                for (int i = 0; i < buf.length; i++) {
                    sum += buf[i];
                }
                yOUT[0] = sum;
                return yOUT;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, code, "", vars);
        assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
        ConstantCalculator in = new ConstantCalculator(2.5);
        calc.setInputSignal(0, in, 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);
        assertEquals(2.5, calc._outputSignal[0][0], 1e-12);
        calc.calculateYOUT(1e-6);
        assertEquals(5.0, calc._outputSignal[0][0], 1e-12);
        calc.calculateYOUT(1e-6);
        assertEquals(7.5, calc._outputSignal[0][0], 1e-12);
        calc.calculateYOUT(1e-6);
        assertEquals(10.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void whileLoopBreakContinueAndIterationCap() throws Exception {
        String code = """
                int i = 0;
                double sum = 0.0;
                while (i < 10) {
                    i++;
                    if (i % 2 == 0) {
                        continue;
                    }
                    if (i > 7) {
                        break;
                    }
                    sum += i;
                }
                yOUT[0] = sum;
                return yOUT;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, code);
        assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
        calc.calculateYOUT(1e-6);
        assertEquals(16.0, calc._outputSignal[0][0], 1e-12); // 1 + 3 + 5 + 7

        ScriptBlockCalculator inf = new ScriptBlockCalculator(0, 1,
                "int k = 0; while (true) { k++; } yOUT[0] = k; return yOUT;");
        assertTrue(inf.isCompiled(), "Compile error: " + inf.getCompileError());
        inf.calculateYOUT(1e-6);
        assertEquals(10_000.0, inf._outputSignal[0][0], 1e-12);
    }

    @Test
    void scratchContextReusesStateAndRespectsDebugHook() throws Exception {
        String vars = "double[] buf = {1.0, 2.0};\ndouble acc = 0.0;";
        String code = """
                if (u1 > 0.0) {
                    buf[0] = buf[0] + u1;
                }
                acc = buf[0] + buf[1];
                yOUT[0] = acc;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, code, "", vars);
        assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
        ConstantCalculator in = new ConstantCalculator(0.0);
        calc.setInputSignal(0, in, 0);
        calc.initializeAtSimulationStart(1e-6);

        // Read-only array step (no hook)
        calc.calculateYOUT(1e-6);
        assertEquals(3.0, calc._outputSignal[0][0], 1e-12);

        // Mutating array step (no hook)
        calc._inputSignal[0][0] = 5.0;
        calc.calculateYOUT(1e-6);
        assertEquals(8.0, calc._outputSignal[0][0], 1e-12);

        // Mutating array step with debug hook attached
        int[] hookCalls = {0};
        calc.setDebugHook((ctx, line) -> hookCalls[0]++);
        calc._inputSignal[0][0] = 2.0;
        calc.calculateYOUT(1e-6);
        assertEquals(10.0, calc._outputSignal[0][0], 1e-12);
        assertTrue(hookCalls[0] > 0);
        assertEquals(10.0, calc.snapshot().variables().get("acc"), 1e-12);
    }

    @Test
    void midScriptExceptionAfterArrayWriteDoesNotMutatePersistedArrayState() throws Exception {
        for (boolean useBytecodeVm : new boolean[]{false, true}) {
            String vars = "double[] buf = {1.0, 2.0};";
            String code = """
                    if (u1 > 0.0) {
                        buf[0] = 999.0;
                    }
                    yOUT[0] = buf[0];
                    """;
            ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, code, "", vars);
            calc.setBytecodeVmEnabled(useBytecodeVm);
            assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
            ConstantCalculator in = new ConstantCalculator(0.0);
            calc.setInputSignal(0, in, 0);
            calc.initializeAtSimulationStart(1e-6);

            // Baseline step persists initial buf = {1.0, 2.0}
            calc.calculateYOUT(1e-6);
            assertEquals(1.0, calc._outputSignal[0][0], 1e-12);

            // Trigger an exception inside the fast-path try block AFTER buf[0] = 999.0 runs
            double[] savedOut0 = calc._outputSignal[0];
            calc._outputSignal[0] = null;
            calc._inputSignal[0][0] = 1.0;
            calc.calculateYOUT(1e-6);

            // Restore output buffer and verify persisted buf[0] was NOT mutated
            calc._outputSignal[0] = savedOut0;
            calc._inputSignal[0][0] = 0.0;
            calc.calculateYOUT(1e-6);
            assertEquals(1.0, calc._outputSignal[0][0], 1e-12,
                    "Mid-step exception must not mutate persisted array state (bytecodeVm=" + useBytecodeVm + ")");
        }
    }

    @Test
    void arrayAssignmentDoesNotAliasPersistedArraySlotsAcrossSteps() throws Exception {
        for (boolean useBytecodeVm : new boolean[]{false, true}) {
            String vars = "double[] a = {1.0, 2.0};\ndouble[] b = {0.0, 0.0};";
            String code = """
                    b = a;
                    b[0] = 99.0;
                    yOUT[0] = a[0];
                    """;
            ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, code, "", vars);
            calc.setBytecodeVmEnabled(useBytecodeVm);
            assertTrue(calc.isCompiled(), "Compile error: " + calc.getCompileError());
            calc.initializeAtSimulationStart(1e-6);

            calc.calculateYOUT(1e-6);
            assertEquals(1.0, calc._outputSignal[0][0], 1e-12,
                    "First step must preserve a[0] (bytecodeVm=" + useBytecodeVm + ")");
            calc.calculateYOUT(1e-6);
            assertEquals(1.0, calc._outputSignal[0][0], 1e-12,
                    "Next step must not alias b onto a (bytecodeVm=" + useBytecodeVm + ")");
        }
    }
}
