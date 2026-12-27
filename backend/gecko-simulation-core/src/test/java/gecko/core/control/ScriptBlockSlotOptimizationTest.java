/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.control.calculators.ScriptDebugSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptBlockSlotOptimizationTest {

    @Test
    void slotIndexedExecutionSupportsShadowingRecursionArraysAndSnapshots() {
        String staticVars = """
                double gain = 2.0;
                double derived = gain * 3.0;
                double acc = 0.0;
                double[] buf = {1.0, 2.0, 3.0};
                double e = 10.0;
                double fact(double n) {
                    if (n <= 1.0) { return 1.0; }
                    double prev = fact(n - 1.0);
                    return n * prev;
                }
                double helper(double x) {
                    double e = 4.0;
                    double[] buf = new double[2];
                    buf[0] = x + e;
                    return buf[0];
                }
                """;
        String code = """
                double v = in.u * gain + derived;
                acc = acc + helper(v) + buf[1] + fact(4.0) + e + PI;
                buf[0] = buf[0] + 1.0;
                out.y = acc;
                """;
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("u", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(new ControlBlockConfig.TaskConfig(
                        "t1", "PERIODIC", 10000.0, 0.0, 0, "", "RISING", 0.5, "", "VALLEY", 0.0, 1, "", 0, code)),
                0, "", false);
        ScriptBlockCalculator calc = new ScriptBlockCalculator(
                1, 1, "", "", staticVars, cfg, null, null);
        assertTrue(calc.isCompiled(), calc.getCompileError());

        // Override gain -> derived must recompute from overridden gain (5 * 3 = 15)
        calc.setInitialVariableOverrides(Map.of("gain", 5.0));
        double[] in = {2.0};
        calc._inputSignal[0] = in;
        calc.initializeAtSimulationStart(1e-4);

        List<Integer> visitedLines = new ArrayList<>();
        calc.setDebugHook((ctx, line) -> visitedLines.add(line));
        calc.setSimulationTime(0.0);
        calc.calculateYOUT(1e-4);

        // v = 2*5 + 15 = 25; helper(25) = 29; buf[1] = 2; fact(4) = 24; e = 10 (not shadowed!); PI = Math.PI
        double expected = 29.0 + 2.0 + 24.0 + 10.0 + Math.PI;
        assertEquals(expected, calc._outputSignal[0][0], 1e-12);
        assertTrue(!visitedLines.isEmpty(), "debug hook must still observe statements");

        ScriptDebugSnapshot snap = calc.snapshot();
        assertNotNull(snap);
        assertEquals(15.0, snap.variables().get("derived"), 1e-12);
        assertEquals(10.0, snap.variables().get("e"), 1e-12, "local e must not leak");
        assertEquals(expected, snap.variables().get("acc"), 1e-12);

        // Second step verifies persistent array buf[0] incremented (1->2) while local buf did not clobber it
        calc.setSimulationTime(1e-4);
        calc.calculateYOUT(1e-4);
        assertEquals(2.0 * expected, calc._outputSignal[0][0], 1e-12);
    }

    @Test
    void unsetMathConstantFallbackWorksWhenVariableNotAssigned() {
        String code = "yOUT[0] = E + PI;";
        ScriptBlockCalculator calc = new ScriptBlockCalculator(0, 1, code);
        assertTrue(calc.isCompiled(), calc.getCompileError());
        calc.initializeAtSimulationStart(1e-5);
        calc.calculateYOUT(1e-5);
        assertEquals(Math.E + Math.PI, calc._outputSignal[0][0], 1e-12);
    }
}
