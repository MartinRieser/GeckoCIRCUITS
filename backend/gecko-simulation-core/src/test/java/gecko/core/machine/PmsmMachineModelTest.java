/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.machine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PmsmMachineModelTest {

    @Test
    void sinusoidalBackEmfMatchesParkTorqueConvention() {
        final BackEmfProfile profile = BackEmfProfile.sinusoidal();
        final double thetaE = 0.73;
        final double iq = 12.5;
        final double ia = -iq * Math.sin(thetaE);
        final double ib = -iq * Math.sin(thetaE - 2.0 * Math.PI / 3.0);
        final double ic = -iq * Math.sin(thetaE - 4.0 * Math.PI / 3.0);
        final double[] f = profile.normalizedPhaseEmf(thetaE);
        final double dot = f[0] * ia + f[1] * ib + f[2] * ic;
        assertEquals(1.5 * iq, dot, 1e-12);
    }

    @Test
    void trapezoidalBldcHasFlatTopAndZeroCrossings() {
        assertEquals(0.0, BackEmfProfile.trapezoidalShape(0.0), 1e-12);
        assertEquals(1.0, BackEmfProfile.trapezoidalShape(Math.PI / 2.0), 1e-12);
        assertEquals(1.0, BackEmfProfile.trapezoidalShape(Math.PI / 4.0), 1e-12);
        assertEquals(-1.0, BackEmfProfile.trapezoidalShape(3.0 * Math.PI / 2.0), 1e-12);
    }

    @Test
    void parametricSaturationIsMonotonicAndReducesDifferentialInductance() {
        final var model = new FluxSaturationModel.ParametricSaturationFluxModel(
                4e-3, 10e-3, 1.5e-3, 3e-3, 20.0, 20.0, 0.25);
        final var s0 = model.evaluate(0.0, 0.0);
        final var s1 = model.evaluate(25.0, 0.0);
        final var s2 = model.evaluate(60.0, 0.0);
        assertEquals(4e-3, s0.lDiffD(), 1e-9);
        assertTrue(s1.psiIndD() > s0.psiIndD());
        assertTrue(s2.psiIndD() > s1.psiIndD());
        assertTrue(s1.lDiffD() < s0.lDiffD());
        assertTrue(s2.lDiffD() < s1.lDiffD());
        assertTrue(s2.lDiffD() >= 1.5e-3 - 1e-12);

        // Cross-coupling lowers d-axis flux when q-axis current is high
        final var sCross = model.evaluate(25.0, 40.0);
        assertTrue(sCross.psiIndD() < s1.psiIndD());
    }

    @Test
    void lookupTable2DCsvParsesAndInterpolatesFlux() {
        final String csv = """
                # id, iq, psi_d, psi_q
                0, 0, 0.0, 0.0
                0, 10, 0.0, 0.08
                10, 0, 0.05, 0.0
                10, 10, 0.045, 0.075
                """;
        final var lut = FluxSaturationModel.LookupTable2DFluxModel.parseCsv(csv);
        final var mid = lut.evaluate(5.0, 5.0);
        assertEquals(0.02375, mid.psiIndD(), 1e-9);
        assertEquals(0.03875, mid.psiIndQ(), 1e-9);
    }

    @Test
    void freeCoastDownMatchesAnalyticalExponential() {
        final double j = 0.002;
        final double b = 0.01;
        final double omega0 = 100.0;
        final double dt = 1e-5;
        final double tEnd = 0.2;
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                j, b, 0.0, 0.1, 1.0, 1.0, 4, omega0, 0.0,
                new MechanicalLoadModel.ConstantTorqueLoad(0.0),
                RotorLockConfig.unlocked());
        for (double t = 0.0; t < tEnd; t += dt) {
            shaft.step(0.0, t, dt, 0.0, 0.0);
        }
        final double expected = omega0 * Math.exp(-(b / j) * tEnd);
        assertEquals(expected, shaft.getOmegaM(), expected * 0.005);
    }

    @Test
    void rotorLockAlwaysLockedAndFiniteHoldingTorqueSlip() {
        final int polePairs = 4;
        final double lockElecRad = Math.PI / 2.0; // 90 deg electrical
        final MechanicalShaftRuntime rigid = new MechanicalShaftRuntime(
                0.001, 0.001, 0.0, 0.1, 1.0, 1.0, polePairs, 50.0, 0.0,
                new MechanicalLoadModel.ConstantTorqueLoad(0.0),
                RotorLockConfig.lockedAtAngle(lockElecRad, true));
        rigid.step(12.0, 0.0, 1e-4, 0.0, 0.0);
        assertTrue(rigid.isLocked());
        assertEquals(0.0, rigid.getOmegaM(), 1e-12);
        assertEquals(lockElecRad, rigid.getThetaE(), 1e-12);
        assertEquals(12.0, rigid.getLastLoadTorque(), 1e-12);
        assertEquals(0.0, rigid.getLastMechanicalPower(), 1e-12);

        // Finite holding torque: holds at 4 N*m, slips at 10 N*m
        final var brakeCfg = new RotorLockConfig(
                RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE, 0.0, true, 0.0, 5.0);
        final MechanicalShaftRuntime brake = new MechanicalShaftRuntime(
                0.001, 0.0, 0.0, 0.1, 1.0, 1.0, polePairs, 0.0, 0.0,
                new MechanicalLoadModel.ConstantTorqueLoad(0.0),
                brakeCfg);
        brake.step(4.0, 0.0, 1e-4, 0.0, 0.0);
        assertTrue(brake.isLocked());
        assertEquals(0.0, brake.getOmegaM(), 1e-12);

        brake.step(10.0, 1e-4, 1e-4, 0.0, 0.0);
        assertFalse(brake.isLocked());
        // Net accelerating torque = 10 - 5 = 5 N*m -> delta omega = 5/0.001 * 1e-4 = 0.5 rad/s
        assertEquals(0.5, brake.getOmegaM(), 1e-4);
    }

    @Test
    void rotorLockAtTimeCapturesInstantaneousAngle() {
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                0.001, 0.0, 0.0, 0.1, 1.0, 1.0, 2, 100.0, 0.0,
                new MechanicalLoadModel.ConstantTorqueLoad(0.0),
                new RotorLockConfig(RotorLockConfig.RotorLockMode.LOCK_AT_TIME, 0.0, false, 0.005,
                        Double.POSITIVE_INFINITY));
        final double dt = 1e-4;
        double angleAtLock = 0.0;
        for (int i = 0; i < 100; i++) {
            final double t = i * dt;
            if (Math.abs(t - 0.005) < 1e-9) {
                angleAtLock = shaft.getThetaM();
            }
            shaft.step(2.0, t, dt, 0.0, 0.0);
        }
        assertTrue(shaft.isLocked());
        assertEquals(0.0, shaft.getOmegaM(), 1e-12);
        assertEquals(angleAtLock, shaft.getThetaM(), 1e-12);
        assertEquals(2.0, shaft.getLastLoadTorque(), 1e-12);
    }
}
