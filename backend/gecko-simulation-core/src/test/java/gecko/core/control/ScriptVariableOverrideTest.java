/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.io.ParameterOverrideApplicator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@code CTRL_SCRIPT} initial {@code staticVariables} overrides and
 * extended {@code LK_MOTOR_PMSM} semantic parameter aliases.
 */
class ScriptVariableOverrideTest {

    @Test
    void hasDeclaredVariableMatchesTopLevelScalarsOnly() {
        String vars = """
                // double commented_out = 1.0;
                double cfg_dir = 1.0;
                double a = 1.0, cfg_scale = 2.5;
                int cfg_mode = 0;
                double[] arr = {1.0, 2.0};
                """;
        String code = """
                double helper(double param_only) {
                    double local_var = 3.0;
                    return param_only + local_var;
                }
                /* double block_commented = 4.0; */
                """;

        assertTrue(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "cfg_dir"));
        assertTrue(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "cfg_scale"));
        assertTrue(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "cfg_mode"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "commented_out"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "block_commented"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "param_only"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "local_var"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "arr"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "helper"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(vars, code, "bad-name"));

        // Braces/semicolons inside string/char literals and commas inside initializer calls
        String edgeVars = """
                String s = "{ } ; double fake = 1.0;";
                char ch = '}';
                double x = max(1.0, 2.0), y = 3.0;
                """;
        assertTrue(ScriptBlockCalculator.hasDeclaredVariable(edgeVars, "", "x"));
        assertTrue(ScriptBlockCalculator.hasDeclaredVariable(edgeVars, "", "y"));
        assertFalse(ScriptBlockCalculator.hasDeclaredVariable(edgeVars, "", "fake"));
    }

    @Test
    void overridesApplyBeforeDerivedInitExpressions() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(1016, "CTRL_MCU", 0, 0, 503);
        mcu.setParameter("sourceCode", "yOUT[0] = lim; yOUT[1] = lim2; yOUT[2] = b; return yOUT;");
        mcu.setParameter("staticVariables",
                "double gain = 1.0; double lim = gain * 2.0; double a = 1.0, b = a * 2.0;");
        mcu.setParameter("staticCode", "double lim2 = gain * 3.0;");
        mcu.setParameter("anzXIN", 0.0);
        mcu.setParameter("anzYOUT", 3.0);
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("CTRL_MCU.gain", 5.0, "CTRL_MCU.a", 4.0));
        assertEquals(2, res.appliedCount());

        var coupling = ControlCalculatorBuilder.build(model, null);
        ScriptBlockCalculator script = coupling.calculators().stream()
                .filter(ScriptBlockCalculator.class::isInstance)
                .map(ScriptBlockCalculator.class::cast)
                .findFirst().orElseThrow();
        script.initializeAtSimulationStart(1e-4);
        script.calculateYOUT(1e-4);
        assertEquals(10.0, script._outputSignal[0][0], 1e-12);
        assertEquals(15.0, script._outputSignal[1][0], 1e-12);
        assertEquals(8.0, script._outputSignal[2][0], 1e-12);
    }

    @Test
    void existingScriptKeyIsNotShadowedAndNonFiniteOverridesAreRejected() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(1016, "CTRL_MCU", 0, 0, 503);
        mcu.setParameter("value", 1.0);
        mcu.setParameter("staticVariables", "double gain = 1.0;");
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "CTRL_MCU.value", 7.0,
                        "CTRL_MCU.gain", Double.NaN));
        assertEquals(1, res.appliedCount());
        assertEquals(7.0, mcu.getParameters().get("value"));
        assertFalse(mcu.getParameters().containsKey(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX + "value"));
        assertEquals(List.of("CTRL_MCU.gain"), res.unmatchedPaths());
        assertFalse(mcu.getParameters().containsKey(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX + "gain"));

        ParameterOverrideApplicator.OverrideResult forced = ParameterOverrideApplicator.applyOverridesForce(
                model, Map.of("CTRL_MCU.gain", Double.POSITIVE_INFINITY));
        assertEquals(0, forced.appliedCount());
        assertEquals(List.of("CTRL_MCU.gain"), forced.unmatchedPaths());
    }

    @Test
    void applicatorOverridesDeclaredScriptVarAndRejectsTypo() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(1016, "CTRL_MCU", 0, 0, 503);
        mcu.setParameter("sourceCode", "yOUT[0] = cfg_scale * cfg_dir; return yOUT;");
        mcu.setParameter("staticVariables", "double cfg_dir = 1.0; double cfg_scale = 2.0;");
        mcu.setParameter("anzXIN", 0.0);
        mcu.setParameter("anzYOUT", 1.0);
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "CTRL_MCU.cfg_dir", -1.0,
                        "CTRL_MCU.cfg_scale", 5.0,
                        "CTRL_MCU.cfg_typo", 9.0));
        assertEquals(2, res.appliedCount());
        assertEquals(1, res.failedCount());
        assertEquals(List.of("CTRL_MCU.cfg_typo"), res.unmatchedPaths());
        assertEquals(-1.0, mcu.getParameters().get(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX + "cfg_dir"));
        assertEquals(5.0, mcu.getParameters().get(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX + "cfg_scale"));
        assertFalse(mcu.getParameters().containsKey(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX + "cfg_typo"));

        // Verify ControlCalculatorBuilder wires the overrides into ScriptBlockCalculator
        var coupling = ControlCalculatorBuilder.build(model, null);
        ScriptBlockCalculator script = coupling.calculators().stream()
                .filter(ScriptBlockCalculator.class::isInstance)
                .map(ScriptBlockCalculator.class::cast)
                .findFirst().orElseThrow();
        script.initializeAtSimulationStart(1e-4);
        script.calculateYOUT(1e-4);
        assertEquals(-5.0, script._outputSignal[0][0], 1e-12);
    }

    @Test
    void pmsmExtendedSemanticAliasesResolveAndApply() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData pmsm = new CircuitModel.ComponentData(15, "M_PMSM", 0, 0, 504);
        pmsm.setRawParameters(new double[60]);
        model.addCircuitComponent(pmsm);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "M_PMSM.t_stator", 120.0,
                        "M_PMSM.t_rotor", 100.0,
                        "M_PMSM.lock_hold_torque", 3.5,
                        "M_PMSM.load_p0", 10.0,
                        "M_PMSM.thermal_preset", 3.0,
                        "M_PMSM.i_demag", 18.0));
        assertEquals(6, res.appliedCount(), () -> "Unmatched: " + res.unmatchedPaths());
        assertEquals(0, res.failedCount());
        assertEquals(120.0, pmsm.getRawParameters()[44], 1e-12);
        assertEquals(100.0, pmsm.getRawParameters()[45], 1e-12);
        assertEquals(3.5, pmsm.getRawParameters()[40], 1e-12);
        assertEquals(10.0, pmsm.getRawParameters()[46], 1e-12);
        assertEquals(3.0, pmsm.getRawParameters()[55], 1e-12);
        assertEquals(18.0, pmsm.getRawParameters()[59], 1e-12);
    }
}
