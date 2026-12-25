/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FluxObserverCalculatorTest {

    @Test
    void tracksRotatingPmsmFluxAngleAndSpeed() {
        final double rs = 0.25;
        final double ls = 1.5e-3;
        final double psiM = 0.045;
        final int polePairs = 4;
        final double wMech = 120.0;
        final double wElec = wMech * polePairs;
        final double iq = 2.0;
        final double dt = 2e-6;
        final double totalT = 0.15;

        FluxObserverCalculator obs = new FluxObserverCalculator(
                FluxObserverCalculator.MODE_PMSM_ORTEGA,
                rs, ls, psiM, polePairs, 50000.0, 24.0,
                FluxObserverCalculator.VOLTAGE_MODE_DIRECT_ABC, 0.0, 500.0);
        obs.initializeAtSimulationStart(dt);
        for (int i = 0; i < 7; i++) {
            obs._inputSignal[i] = new double[1];
        }

        final int steps = (int) Math.round(totalT / dt);
        double trueTheta = 0.0;
        for (int k = 0; k < steps; k++) {
            double ct = Math.cos(trueTheta);
            double st = Math.sin(trueTheta);
            double iAl = -iq * st;
            double iBe = iq * ct;
            double vD = -wElec * ls * iq;
            double vQ = rs * iq + wElec * psiM;
            double vAl = vD * ct - vQ * st;
            double vBe = vD * st + vQ * ct;

            double ia = iAl;
            double ib = -0.5 * iAl + 0.8660254037844386 * iBe;
            double ic = -0.5 * iAl - 0.8660254037844386 * iBe;
            double va = vAl;
            double vb = -0.5 * vAl + 0.8660254037844386 * vBe;
            double vc = -0.5 * vAl - 0.8660254037844386 * vBe;

            obs._inputSignal[0][0] = ia;
            obs._inputSignal[1][0] = ib;
            obs._inputSignal[2][0] = ic;
            obs._inputSignal[3][0] = va;
            obs._inputSignal[4][0] = vb;
            obs._inputSignal[5][0] = vc;
            obs._inputSignal[6][0] = 48.0;
            obs.calculateYOUT(dt);
            trueTheta += wElec * dt;
        }

        double estTheta = obs._outputSignal[0][0];
        double estW = obs._outputSignal[1][0];
        double psiMag = Math.hypot(obs._outputSignal[2][0], obs._outputSignal[3][0]);
        double angleErr = Math.atan2(Math.sin(trueTheta - estTheta), Math.cos(trueTheta - estTheta));

        assertEquals(wMech, estW, 1.2, "Estimated mechanical speed should match 120 rad/s within 1%");
        assertEquals(psiM, psiMag, psiM * 0.02, "Estimated flux magnitude should match psi_m");
        assertTrue(Math.abs(angleErr) < 0.05, "Electrical angle error too large: " + angleErr);
    }

    @Test
    void asmRotorFluxModeScalesByLrLmRatioAndTracksFrequency() {
        final double dt = 5e-6;
        final double lrLm = 1.08;
        final double psiRNom = 0.65;
        final double wE = 2.0 * Math.PI * 40.0;
        final double vPk = wE * (psiRNom / lrLm);

        FluxObserverCalculator obs = new FluxObserverCalculator(
                FluxObserverCalculator.MODE_ASM_ROTOR_FLUX,
                0.0, 0.0, psiRNom, 2.0, 10000.0, 20.0,
                FluxObserverCalculator.VOLTAGE_MODE_DIRECT_ABC, 0.0, 300.0, lrLm);
        obs.initializeAtSimulationStart(dt);
        for (int i = 0; i < 7; i++) {
            obs._inputSignal[i] = new double[1];
        }
        for (int k = 0; k < 40000; k++) {
            double th = wE * k * dt;
            // v = d(psi_s)/dt for psi_s = (psiRNom/lrLm) * [cos(th), sin(th)]
            double vAl = -vPk * Math.sin(th);
            double vBe = vPk * Math.cos(th);
            obs._inputSignal[3][0] = vAl;
            obs._inputSignal[4][0] = -0.5 * vAl + 0.8660254037844386 * vBe;
            obs._inputSignal[5][0] = -0.5 * vAl - 0.8660254037844386 * vBe;
            obs.calculateYOUT(dt);
        }
        double psiMag = Math.hypot(obs._outputSignal[2][0], obs._outputSignal[3][0]);
        assertEquals(psiRNom, psiMag, psiRNom * 0.05, "ASM rotor flux magnitude should scale by Lr/Lm");
        assertEquals(wE / 2.0, obs._outputSignal[1][0], (wE / 2.0) * 0.02, "ASM PLL speed should track 40 Hz");
    }

    @Test
    void dutyModeWithZeroVdcDoesNotFabricateFallbackVoltage() {
        final double dt = 2e-6;
        FluxObserverCalculator obs = new FluxObserverCalculator(
                FluxObserverCalculator.MODE_PMSM_ORTEGA,
                0.0, 0.0, 0.045, 4.0, 0.0, 24.0,
                FluxObserverCalculator.VOLTAGE_MODE_DUTIES, 0.0, 500.0);
        obs.initializeAtSimulationStart(dt);
        for (int i = 0; i < 7; i++) {
            obs._inputSignal[i] = new double[1];
        }
        // Unbalanced duty cycle with v_dc = 0 must NOT integrate a fake 48 V bus!
        obs._inputSignal[3][0] = 0.9;
        obs._inputSignal[4][0] = 0.1;
        obs._inputSignal[5][0] = 0.1;
        obs._inputSignal[6][0] = 0.0;
        for (int k = 0; k < 500; k++) {
            obs.calculateYOUT(dt);
        }
        assertEquals(0.045, obs._outputSignal[2][0], 1e-12);
        assertEquals(0.0, obs._outputSignal[3][0], 1e-12);
    }
}
