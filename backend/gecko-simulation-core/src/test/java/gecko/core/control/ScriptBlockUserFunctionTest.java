package gecko.core.control;

import gecko.core.control.calculators.ConstantCalculator;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.control.calculators.ScriptDebugContext;
import gecko.core.control.calculators.ScriptDebugHook;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScriptBlockUserFunctionTest {

    @Test
    void doubleHelperFunctionWithReturnAndLocalScoping() {
        String staticVars = "double x = 42.0;";
        String staticCode = """
                double squarePlus(double x, double offset) {
                    return x * x + offset;
                }
                """;
        String source = """
                double r = squarePlus(3.0, 1.0);
                yOUT[0] = r;
                yOUT[1] = x;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 2, source, staticCode, staticVars);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);

        assertEquals(10.0, calc._outputSignal[0][0], 1e-12);
        // Local parameter `x` must not overwrite persistent global `x`
        assertEquals(42.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void voidHelperFunctionsMutateSharedStateAndOutputs() throws Exception {
        String staticVars = """
                double i_alpha = 0.0;
                double i_beta = 0.0;
                double i_d = 0.0;
                double i_q = 0.0;
                """;
        String staticCode = """
                void uvwToAb(double iu, double iv, double iw) {
                    i_alpha = (2.0 / 3.0) * (iu - 0.5 * iv - 0.5 * iw);
                    i_beta = 0.5773502691896257 * (iv - iw);
                }

                void abToDq(double theta) {
                    double c = cos(theta);
                    double s = sin(theta);
                    i_d = i_alpha * c + i_beta * s;
                    i_q = -i_alpha * s + i_beta * c;
                }
                """;
        String source = """
                uvwToAb(xIN[0], xIN[1], xIN[2]);
                abToDq(0.0);
                yOUT[0] = i_d;
                yOUT[1] = i_q;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(3, 2, source, staticCode, staticVars);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.setInputSignal(0, new ConstantCalculator(1.0), 0);
        calc.setInputSignal(1, new ConstantCalculator(-0.5), 0);
        calc.setInputSignal(2, new ConstantCalculator(-0.5), 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);

        assertEquals(1.0, calc._outputSignal[0][0], 1e-9);
        assertEquals(0.0, calc._outputSignal[1][0], 1e-9);
    }

    @Test
    void sharedHelperFunctionCallableFromMultiTaskBlockConfig() throws Exception {
        String staticCode = """
                double clamp(double v, double lo, double hi) {
                    if (v < lo) { return lo; }
                    if (v > hi) { return hi; }
                    return v;
                }
                """;
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("u", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(ControlBlockConfig.TaskConfig.everyStep("main", "out.y = clamp(in.u, -2.0, 2.0);")),
                2, "", false
        );
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "", staticCode, "", cfg, null, null);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.setInputSignal(0, new ConstantCalculator(5.0), 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);
        assertEquals(2.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void recursionIsCappedWithoutStackOverflow() {
        String staticCode = """
                double recurse(double n) {
                    return recurse(n + 1.0);
                }
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = recurse(0.0);", staticCode, "");
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.initializeAtSimulationStart(1e-6);
        assertDoesNotThrow(() -> calc.calculateYOUT(1e-6));
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void unknownFunctionInHelperFailsCompilation() {
        String staticCode = """
                double bad(double x) {
                    return nopeFunc(x);
                }
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = bad(1.0);", staticCode, "");
        assertFalse(calc.isCompiled());
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().contains("nopeFunc"));
    }

    @Test
    void inlineHelperFunctionDefinedInTaskCodeWorks() throws Exception {
        String source = """
                double twice(double v) {
                    return 2.0 * v;
                }
                yOUT[0] = twice(xIN[0]);
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, source);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.setInputSignal(0, new ConstantCalculator(3.5), 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);
        assertEquals(7.0, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void typedLocalsInsideHelperDoNotLeakOrOverwriteGlobals() throws Exception {
        String staticVars = "double c = 99.0;";
        String staticCode = """
                double compute(double angle) {
                    double c = cos(angle);
                    double s = sin(angle);
                    double t_tmp = 1.0, extra_tmp = 2.0;
                    return c + s + t_tmp + extra_tmp;
                }
                """;
        String source = """
                yOUT[0] = compute(0.0);
                yOUT[1] = c;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 2, source, staticCode, staticVars);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);

        assertEquals(4.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(99.0, calc._outputSignal[1][0], 1e-12);
        assertFalse(calc.snapshot().variables().containsKey("s"), "local 's' must not leak into stateVariables");
        assertFalse(calc.snapshot().variables().containsKey("t_tmp"), "local 't_tmp' must not leak");
        assertFalse(calc.snapshot().variables().containsKey("extra_tmp"), "comma-declared local 'extra_tmp' must not leak");
    }

    @Test
    void voidCallInsideNestedIfDoesNotClobberOutput0() throws Exception {
        String staticVars = "double acc = 0.0;";
        String staticCode = """
                double bump() {
                    acc = acc + 1.0;
                    return 999.0;
                }
                """;
        String source = """
                yOUT[0] = 42.0;
                if (xIN[0] > 0.0) {
                    bump();
                }
                yOUT[1] = acc;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 2, source, staticCode, staticVars);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.setInputSignal(0, new ConstantCalculator(1.0), 0);
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);

        assertEquals(42.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(1.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void redefiningBuiltinFunctionFailsCompilation() {
        String staticCode = """
                double sin(double x) {
                    return x;
                }
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = sin(1.0);", staticCode, "");
        assertFalse(calc.isCompiled());
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().toLowerCase().contains("sin"));
    }

    @Test
    void inlineHelperInOneTaskIsNotVisibleToOtherTask() {
        String task1Code = """
                double onlyTask1(double x) {
                    return x + 1.0;
                }
                out.y = onlyTask1(in.u);
                """;
        String task2Code = "out.y = onlyTask1(in.u);";
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("u", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(
                        ControlBlockConfig.TaskConfig.everyStep("t1", task1Code),
                        ControlBlockConfig.TaskConfig.everyStep("t2", task2Code)),
                2, "", false
        );
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "", "", "", cfg, null, null);
        assertFalse(calc.isCompiled(), "task2 must not see task1's inline helper");
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().contains("onlyTask1"));
    }

    @Test
    void helperBodyDebugLinesMatchOriginalSourceLines() {
        String staticCode = "\n\ndouble helper(double v) {\n    return v * 2.0;\n}\n";
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, "yOUT[0] = helper(3.0);", staticCode, "");
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        List<Integer> visitedLines = new ArrayList<>();
        calc.setDebugHook(new ScriptDebugHook() {
            @Override
            public void beforeStatement(ScriptDebugContext ctx, int lineNumber) {
                visitedLines.add(lineNumber);
            }
        });
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);
        // `return v * 2.0;` is on line 4 of staticCode
        assertTrue(visitedLines.contains(4), "expected helper body line 4 in " + visitedLines);
    }

    @Test
    void localArraysAndFinalLocalsDoNotLeakOrOverwriteGlobals() {
        String staticVars = """
                double[] buf = {10.0, 20.0};
                double tmp = 77.0;
                """;
        String staticCode = """
                double work() {
                    double[] buf = {1.0, 2.0};
                    double arr[] = new double[2];
                    arr[0] = 3.0;
                    arr[1] = 4.0;
                    final double tmp = 5.0;
                    return buf[0] + buf[1] + arr[0] + arr[1] + tmp;
                }
                """;
        String source = """
                yOUT[0] = work();
                yOUT[1] = buf[0] + buf[1];
                yOUT[2] = tmp;
                """;
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 3, source, staticCode, staticVars);
        assertTrue(calc.isCompiled(), "unexpected compile error: " + calc.getCompileError());
        calc.initializeAtSimulationStart(1e-6);
        calc.calculateYOUT(1e-6);

        assertEquals(15.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(30.0, calc._outputSignal[1][0], 1e-12);
        assertEquals(77.0, calc._outputSignal[2][0], 1e-12);
        assertFalse(calc.snapshot().variables().containsKey("arr"), "local array 'arr' must not leak");
    }

    @Test
    void taskLocalHelperCannotShadowStaticCodeHelper() {
        String staticCode = "double dup(double x) { return x; }";
        String taskCode = "double dup(double x) { return x * 2.0; }\nout.y = dup(in.u);";
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("u", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(ControlBlockConfig.TaskConfig.everyStep("t1", taskCode)),
                2, "", false
        );
        ScriptBlockCalculator calc = new ScriptBlockCalculator(1, 1, "", staticCode, "", cfg, null, null);
        assertFalse(calc.isCompiled(), "task-local helper must not shadow staticCode helper");
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().contains("dup"));
        assertDoesNotThrow(() -> calc.calculateYOUT(1e-6));
    }

    @Test
    void singleScriptDuplicateFunctionDoesNotThrowOnCalculateYOUT() {
        String staticCode = "double dup(double x) { return x; }";
        String source = "double dup(double x) { return x * 2.0; }\nyOUT[0] = dup(3.0);";
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, source, staticCode, "");
        assertFalse(calc.isCompiled(), "source helper must not shadow staticCode helper");
        assertNotNull(calc.getCompileError());
        assertTrue(calc.getCompileError().contains("dup"));
        assertDoesNotThrow(() -> calc.calculateYOUT(1e-6));
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);
    }
}
