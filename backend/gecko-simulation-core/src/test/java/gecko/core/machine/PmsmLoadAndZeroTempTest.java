/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.machine;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PmsmLoadAndZeroTempTest {

    @Test
    void opposingConstantLoadOpposesBothDirectionsAndVanishesAtZero() {
        double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        Arrays.fill(p, Double.NaN);
        p[PmsmParameters.INDEX_LOAD_TYPE] = 7.0;
        p[PmsmParameters.INDEX_LOAD_TORQUE] = 1.5;
        p[PmsmParameters.INDEX_LOAD_P0] = 0.5;

        MechanicalLoadModel load = PmsmParameters.createLoadModel(p, false);
        assertInstanceOf(MechanicalLoadModel.OpposingConstantLoad.class, load);
        assertEquals(0.0, load.computeTorque(0.0, 0.0, 0.0, 1e-6, 0.0), 1e-12);
        assertTrue(load.computeTorque(50.0, 0.0, 0.0, 1e-6, 0.0) > 1.49);
        assertTrue(load.computeTorque(-50.0, 0.0, 0.0, 1e-6, 0.0) < -1.49);
    }

    @Test
    void zeroCelsiusIsHonoredOnModernAndNaNPaddedArraysWhileLegacyZerosStayCompatible() {
        // 1. Legacy zero-filled array: all thermal slots are 0.0 -> falls back to 25.0 C
        double[] legacy = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        assertEquals(25.0, PmsmParameters.tRef(legacy), 1e-12);
        assertEquals(25.0, PmsmParameters.tStator(legacy), 1e-12);
        assertEquals(25.0, PmsmParameters.tRotor(legacy), 1e-12);
        assertEquals(25.0, PmsmParameters.createThermalMonitor(legacy).getStatorWindingTempC(), 1e-12);

        // 2. Modern array with alpha_cu populated: explicit 0.0 C is preserved!
        double[] modern = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        modern[PmsmParameters.INDEX_ALPHA_CU] = PmsmParameters.DEFAULT_ALPHA_CU;
        modern[PmsmParameters.INDEX_ALPHA_PM] = PmsmParameters.DEFAULT_ALPHA_PM;
        modern[PmsmParameters.INDEX_T_REF] = 25.0;
        modern[PmsmParameters.INDEX_T_STATOR] = 0.0;
        modern[PmsmParameters.INDEX_T_ROTOR] = 0.0;
        modern[PmsmParameters.INDEX_T_AMB] = 0.0;
        assertEquals(0.0, PmsmParameters.tStator(modern), 1e-12);
        assertEquals(0.0, PmsmParameters.tRotor(modern), 1e-12);
        MachineThermalMonitor monZero = PmsmParameters.createThermalMonitor(modern);
        assertEquals(0.0, monZero.getStatorWindingTempC(), 1e-12);
        assertEquals(0.0, monZero.getRotorTempC(), 1e-12);

        // 3. Explicit TEMP_UNSET sentinel inherits tRef (25.0 C); verify ambient cools toward 25 C
        modern[PmsmParameters.INDEX_T_AMB] = PmsmParameters.TEMP_UNSET;
        modern[PmsmParameters.INDEX_THERMAL_PRESET] = 1.0;
        MachineThermalMonitor monUnset = PmsmParameters.createThermalMonitor(modern);
        monUnset.step(0.0, 0.0, 0.0, 0.0, 100.0);
        assertTrue(monUnset.getStatorWindingTempC() > 0.0);

        // 4. NaN-padded array with explicit t_ref = 0.0 C preserves 0.0 C
        double[] nanPadded = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        Arrays.fill(nanPadded, Double.NaN);
        nanPadded[PmsmParameters.INDEX_T_REF] = 0.0;
        assertEquals(0.0, PmsmParameters.tRef(nanPadded), 1e-12);
        assertEquals(0.0, PmsmParameters.tStator(nanPadded), 1e-12);
        assertEquals(0.0, PmsmParameters.createThermalMonitor(nanPadded).getStatorWindingTempC(), 1e-12);

        // 5. Explicit param43 = 0.0 override on NaN-padded raw array preserves 0.0 C
        gecko.core.io.CircuitModel.ComponentData comp = new gecko.core.io.CircuitModel.ComponentData(15, "M1");
        double[] rawNan = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        Arrays.fill(rawNan, Double.NaN);
        comp.setRawParameters(rawNan);
        comp.getParameters().put("param43", 0.0);
        double[] extracted = PmsmParameters.extractArray(comp);
        assertEquals(0.0, PmsmParameters.tRef(extracted), 1e-12);
        assertEquals(PmsmParameters.DEFAULT_ALPHA_CU, PmsmParameters.alphaCu(extracted), 1e-12);
    }
}
