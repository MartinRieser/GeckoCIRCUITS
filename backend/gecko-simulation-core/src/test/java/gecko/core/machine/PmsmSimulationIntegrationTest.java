/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.machine;

import gecko.core.allg.SolverType;
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PmsmSimulationIntegrationTest {

    private static int nextTestX = 10;

    private static CircuitModel.ComponentData voltageSource(final String name,
                                                            final long uid,
                                                            final String nodePos,
                                                            final String nodeNeg,
                                                            final double dcVolt,
                                                            final double acAmp,
                                                            final double acFreqHz,
                                                            final double phaseDeg) {
        final double[] p = new double[40];
        if (acFreqHz > 0.0) {
            p[SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_SIN_NEW;
            p[SourceParameters.INDEX_AMPLITUDE_SIN] = acAmp;
            p[SourceParameters.INDEX_FREQUENCY] = acFreqHz;
            p[SourceParameters.INDEX_PHASE_DEG] = phaseDeg;
            p[SourceParameters.INDEX_OFFSET] = dcVolt;
            p[SourceParameters.INDEX_VALUE_DC] = acAmp;
        } else {
            p[SourceParameters.INDEX_SOURCE_TYPE] = SourceType.QUELLE_DC_NEW;
            p[SourceParameters.INDEX_VALUE_DC] = dcVolt;
        }
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, nextTestX, 50, ComponentTerminals.EAST_WEST);
        nextTestX += 10;
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{nodePos});
        c.setTerminalYLabels(new String[]{nodeNeg});
        c.setRawParameters(p);
        return c;
    }

    private static CircuitModel.ComponentData resistor(final String name,
                                                       final long uid,
                                                       final double r,
                                                       final String n1,
                                                       final String n2) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), name, nextTestX, 50, ComponentTerminals.WEST_EAST);
        nextTestX += 10;
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{n1});
        c.setTerminalYLabels(new String[]{n2});
        c.setRawParameters(new double[]{r});
        return c;
    }

    private static CircuitModel.ComponentData pmsm(final String name,
                                                   final long uid,
                                                   final String u,
                                                   final String v,
                                                   final String w,
                                                   final double[] params) {
        return pmsmWithNeutral(name, uid, u, v, w, null, params);
    }

    private static CircuitModel.ComponentData pmsmWithNeutral(final String name,
                                                              final long uid,
                                                              final String u,
                                                              final String v,
                                                              final String w,
                                                              final String n,
                                                              final double[] params) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), name, nextTestX, 10, ComponentTerminals.NORTH_SOUTH);
        nextTestX += 20;
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{u, v, w});
        c.setTerminalYLabels(n != null ? new String[]{n} : new String[0]);
        c.setRawParameters(params);
        return c;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name + " in " + List.of(names));
    }

    private static double[] basePmsmParams(final double rs,
                                           final double ld,
                                           final double lq,
                                           final double psiM,
                                           final double p,
                                           final double j,
                                           final double b) {
        final double[] arr = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        arr[PmsmParameters.INDEX_RS] = rs;
        arr[PmsmParameters.INDEX_LD] = ld;
        arr[PmsmParameters.INDEX_LQ] = lq;
        arr[PmsmParameters.INDEX_FLUX_LINKAGE] = psiM;
        arr[PmsmParameters.INDEX_POLE_PAIRS] = p;
        arr[PmsmParameters.INDEX_INERTIA] = j;
        arr[PmsmParameters.INDEX_FRICTION] = b;
        return arr;
    }

    @Test
    void lockedRotorIpmsmStepMatchesLdAtZeroAndLqAtNinetyDeg() {
        final double rs = 1.0;
        final double ld = 4e-3;
        final double lq = 10e-3;
        final double vStep = 10.0;
        final double dt = 1e-5;
        final double tEnd = 5e-3;

        // At theta_e = 0 deg with balanced v = (V, -V/2, -V/2), v_d = V, v_q = 0, v_0 = 0 (pure Ld)
        final double iaZero = runLockedRotorCurrent(rs, ld, lq, 0.0, vStep, dt, tEnd);
        final double expectedD = (vStep / rs) * (1.0 - Math.exp(-tEnd * rs / ld));
        assertEquals(expectedD, iaZero, expectedD * 0.01);

        // At theta_e = 90 deg with balanced v = (V, -V/2, -V/2), v_d = 0, v_q = -V, v_0 = 0 (pure Lq)
        final double iaNinety = runLockedRotorCurrent(rs, ld, lq, 90.0, vStep, dt, tEnd);
        final double expectedQ = (vStep / rs) * (1.0 - Math.exp(-tEnd * rs / lq));
        assertEquals(expectedQ, iaNinety, expectedQ * 0.01);
        assertTrue(iaZero > iaNinety, "d-axis (smaller Ld) must rise faster than q-axis (larger Lq)");
    }

    private static double runLockedRotorCurrent(final double rs,
                                                final double ld,
                                                final double lq,
                                                final double lockAngleElecDeg,
                                                final double vStep,
                                                final double dt,
                                                final double tEnd) {
        final double[] mp = basePmsmParams(rs, ld, lq, 0.1, 4, 1e-3, 1e-3);
        mp[PmsmParameters.INDEX_WINDING_CONN] = WindingConnection.STAR_FLOATING.getCode();
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        mp[PmsmParameters.INDEX_LOCK_ANGLE_DEG] = lockAngleElecDeg;
        mp[PmsmParameters.INDEX_LOCK_ANGLE_ELEC] = 1.0;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", vStep, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", -0.5 * vStep, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", -0.5 * vStep, 0, 0, 0));
        model.addCircuitComponent(pmsm("PMSM1", 10, "U", "V", "W", mp));

        final SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(dt)
                .simulationDuration(tEnd)
                .signals(List.of("PMSM1.ia", "PMSM1.omega_m", "PMSM1.P_mech", "PMSM1.Te", "PMSM1.Tload"))
                .build();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] ia = signal(res, "PMSM1.ia");
        final float[] omega = signal(res, "PMSM1.omega_m");
        final float[] pMech = signal(res, "PMSM1.P_mech");
        final int last = ia.length - 1;
        assertEquals(0.0f, omega[last], 1e-6f);
        assertEquals(0.0f, pMech[last], 1e-6f);
        return ia[last];
    }

    @Test
    void openCircuitGeneratorBackEmfMatchesAnalyticalRms() {
        final double psiM = 0.15;
        final double p = 4.0;
        final double omegaM = 2.0 * Math.PI * 50.0 / p; // exact 50 Hz electrical (T = 20 ms)
        final double[] mp = basePmsmParams(0.5, 2e-3, 2e-3, psiM, p, 100.0, 0.0);
        mp[PmsmParameters.INDEX_OMEGA0] = omegaM;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(resistor("Ra", 1, 1e6, "U", "0"));
        model.addCircuitComponent(resistor("Rb", 2, 1e6, "V", "0"));
        model.addCircuitComponent(resistor("Rc", 3, 1e6, "W", "0"));
        model.addCircuitComponent(pmsm("GEN", 10, "U", "V", "W", mp));

        final SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(0.06)
                .signals(List.of("U", "V", "W", "GEN.omega_m"))
                .build();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] u = signal(res, "U");
        final float[] v = signal(res, "V");
        double sumSq = 0.0;
        int n = 0;
        // Exact 2 electrical cycles: [0.02 s, 0.06 s) = 800 samples at dt = 50 us
        for (int i = 400; i < 1200; i++) {
            final double vuv = u[i] - v[i];
            sumSq += vuv * vuv;
            n++;
        }
        final double rmsMeas = Math.sqrt(sumSq / n);
        final double rmsExpected = Math.sqrt(1.5) * (p * omegaM) * psiM;
        assertEquals(rmsExpected, rmsMeas, rmsExpected * 0.005);
    }

    @Test
    void parametricSaturationAndThermalScalingRunCleanly() {
        final double[] mp = basePmsmParams(1.0, 4e-3, 8e-3, 0.12, 3, 5e-4, 2e-4);
        mp[PmsmParameters.INDEX_SAT_MODE] = 1.0;
        mp[PmsmParameters.INDEX_LD_SAT] = 1.5e-3;
        mp[PmsmParameters.INDEX_LQ_SAT] = 3.0e-3;
        mp[PmsmParameters.INDEX_ID_KNEE] = 10.0;
        mp[PmsmParameters.INDEX_IQ_KNEE] = 10.0;
        mp[PmsmParameters.INDEX_CROSS_COUPLING] = 0.15;
        mp[PmsmParameters.INDEX_T_STATOR] = 100.0;
        mp[PmsmParameters.INDEX_T_ROTOR] = 80.0;
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", 40.0, 40.0, 50.0, 0.0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", 0.0, 40.0, 50.0, 120.0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", 0.0, 40.0, 50.0, 240.0));
        model.addCircuitComponent(pmsm("PMSM_SAT", 10, "U", "V", "W", mp));

        final SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(1e-5)
                .simulationDuration(0.02)
                .signals(List.of("PMSM_SAT.ia", "PMSM_SAT.Te", "PMSM_SAT.P_cu", "PMSM_SAT.P_elec"))
                .build();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] ia = signal(res, "PMSM_SAT.ia");
        final float[] pCu = signal(res, "PMSM_SAT.P_cu");
        assertTrue(ia.length > 100);
        for (int i = 0; i < ia.length; i++) {
            assertTrue(Float.isFinite(ia[i]));
            assertTrue(pCu[i] >= 0.0f);
        }
    }

    @Test
    void midRunDynamicRotorLockHoldsAngleAndZeroesMechanicalPower() {
        final double[] mp = basePmsmParams(1.0, 3e-3, 3e-3, 0.15, 2, 2e-4, 1e-4);
        mp[PmsmParameters.INDEX_OMEGA0] = 60.0;
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.LOCK_AT_TIME.getCode();
        mp[PmsmParameters.INDEX_LOCK_TIME] = 0.005;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", 0.0, 20.0, 20.0, 0.0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", 0.0, 20.0, 20.0, 120.0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", 0.0, 20.0, 20.0, 240.0));
        model.addCircuitComponent(pmsm("PMSM_JAM", 10, "U", "V", "W", mp));

        final SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(2e-5)
                .simulationDuration(0.01)
                .signals(List.of("PMSM_JAM.omega_m", "PMSM_JAM.theta_m", "PMSM_JAM.P_mech", "PMSM_JAM.Te", "PMSM_JAM.Tload"))
                .build();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] omega = signal(res, "PMSM_JAM.omega_m");
        final float[] theta = signal(res, "PMSM_JAM.theta_m");
        final float[] pMech = signal(res, "PMSM_JAM.P_mech");
        final float[] te = signal(res, "PMSM_JAM.Te");
        final float[] tLoad = signal(res, "PMSM_JAM.Tload");

        assertTrue(omega[10] > 10.0f, "Rotor should be spinning before t_lock");
        final int last = omega.length - 1;
        assertEquals(0.0f, omega[last], 1e-6f);
        assertEquals(0.0f, pMech[last], 1e-6f);
        assertEquals(te[last], tLoad[last], 1e-4f);
        assertEquals(theta[last - 50], theta[last], 1e-5f);
    }

    @Test
    void spinningIpmsmMatchesAnalyticalSteadyStateAcrossAllSolvers() {
        for (SolverType solver : new SolverType[]{SolverType.SOLVER_BE, SolverType.SOLVER_TRZ, SolverType.SOLVER_GS}) {
            assertSpinningIpmsmSteadyState(solver, 0.15, 4e-3, 10e-3, 0.0);
        }
    }

    @Test
    void synrmPureReluctanceTorqueMatchesAnalyticalFormula() {
        assertSpinningIpmsmSteadyState(SolverType.SOLVER_BE, 0.0, 4e-3, 12e-3, 0.0);
    }

    @Test
    void steadyStatePowerConservationHoldsWithCoreLoss() {
        assertSpinningIpmsmSteadyState(SolverType.SOLVER_BE, 0.15, 4e-3, 10e-3, 50.0);
    }

    private static void assertSpinningIpmsmSteadyState(final SolverType solverType,
                                                       final double psiM,
                                                       final double ld,
                                                       final double lq,
                                                       final double rc) {
        final double rs = 1.0;
        final int p = 3;
        final double feHz = 50.0;
        final double omegaE = 2.0 * Math.PI * feHz;
        final double omegaM = omegaE / p;
        final double vPeak = 100.0;
        // MatrixSolver computes v_k = V*sin(w_e*t - toRadians(phaseDeg)).
        // With phaseDeg = (180 - phiDeg, 300 - phiDeg, 60 - phiDeg):
        //   v_a(t) = -V*sin(w_e*t + phi) => v_d = -V*sin(phi), v_q = +V*cos(phi)
        final double phiDeg = 20.0;
        final double phi = Math.toRadians(phiDeg);
        final double vd = -vPeak * Math.sin(phi);
        final double vq = vPeak * Math.cos(phi);

        // Exact analytical 2x2 dq steady state:
        //   Rs*id - w_e*Lq*iq = vd
        //   w_e*Ld*id + Rs*iq = vq - w_e*psi_m
        final double rhsQ = vq - omegaE * psiM;
        final double det = rs * rs + omegaE * omegaE * ld * lq;
        final double idExp = (rs * vd + omegaE * lq * rhsQ) / det;
        final double iqExp = (-omegaE * ld * vd + rs * rhsQ) / det;
        final double teExp = 1.5 * p * (psiM * iqExp + (ld - lq) * idExp * iqExp);

        final double[] mp = basePmsmParams(rs, ld, lq, psiM, p, 1000.0, 0.0);
        mp[PmsmParameters.INDEX_OMEGA0] = omegaM;
        mp[PmsmParameters.INDEX_CORE_LOSS_RC] = rc;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", 0.0, vPeak, feHz, 180.0 - phiDeg));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", 0.0, vPeak, feHz, 300.0 - phiDeg));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", 0.0, vPeak, feHz, 60.0 - phiDeg));
        model.addCircuitComponent(pmsm("IPMSM", 10, "U", "V", "W", mp));

        final SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .solverType(solverType)
                .stepWidth(2e-5)
                .simulationDuration(0.12)
                .signals(List.of("IPMSM.id", "IPMSM.iq", "IPMSM.Te", "IPMSM.P_elec", "IPMSM.P_mech", "IPMSM.P_cu", "IPMSM.P_fe"))
                .build();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), solverType + " failed: " + res.getErrorMessage());

        final float[] id = signal(res, "IPMSM.id");
        final float[] iq = signal(res, "IPMSM.iq");
        final float[] te = signal(res, "IPMSM.Te");
        final float[] pElec = signal(res, "IPMSM.P_elec");
        final float[] pMech = signal(res, "IPMSM.P_mech");
        final float[] pCu = signal(res, "IPMSM.P_cu");
        final float[] pFe = signal(res, "IPMSM.P_fe");
        final int last = id.length - 1;

        assertEquals(idExp, id[last], Math.max(0.1, Math.abs(idExp) * 0.015), solverType + " id mismatch");
        assertEquals(iqExp, iq[last], Math.max(0.1, Math.abs(iqExp) * 0.015), solverType + " iq mismatch");
        assertEquals(teExp, te[last], Math.max(0.1, Math.abs(teExp) * 0.015), solverType + " Te mismatch");

        if (rc > 0.0) {
            final double pOut = pMech[last] + pCu[last] + pFe[last];
            assertTrue(pFe[last] > 0.0f);
            assertEquals(pElec[last], pOut, Math.max(1.0, Math.abs(pElec[last]) * 0.015),
                    solverType + " power balance mismatch");
        }
    }

    @Test
    void deltaDrawsThreeTimesStarPowerAndStarNeutralUsesZeroSequenceL0() {
        final double rs = 2.0;
        final double ld = 3e-3;
        final double lq = 9e-3;
        final double vPeak = 60.0;
        final double feHz = 50.0;

        final double pStar = runSteadyPowerForConnection(WindingConnection.STAR_FLOATING, rs, ld, lq, vPeak, feHz);
        final double pDelta = runSteadyPowerForConnection(WindingConnection.DELTA, rs, ld, lq, vPeak, feHz);
        assertEquals(3.0 * pStar, pDelta, pDelta * 0.01);

        // Star-Neutral single-phase step sees pure L0 = min(Ld, Lq) = ld
        final double vStep = 10.0;
        final double tEnd = 5e-3;
        final double[] mp = basePmsmParams(rs, ld, lq, 0.1, 4, 1e-3, 1e-3);
        mp[PmsmParameters.INDEX_WINDING_CONN] = WindingConnection.STAR_NEUTRAL.getCode();
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        mp[PmsmParameters.INDEX_LOCK_ANGLE_DEG] = 0.0;
        mp[PmsmParameters.INDEX_LOCK_ANGLE_ELEC] = 1.0;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", vStep, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", 0, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", 0, 0, 0, 0));
        model.addCircuitComponent(pmsmWithNeutral("SN", 10, "U", "V", "W", "0", mp));
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(1e-5).simulationDuration(tEnd)
                .signals(List.of("SN.ia")).build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] ia = signal(res, "SN.ia");
        final double expected = (vStep / rs) * (1.0 - Math.exp(-tEnd * rs / ld));
        assertEquals(expected, ia[ia.length - 1], expected * 0.01);
    }

    private static double runSteadyPowerForConnection(final WindingConnection conn,
                                                      final double rs,
                                                      final double ld,
                                                      final double lq,
                                                      final double vPeak,
                                                      final double feHz) {
        final double[] mp = basePmsmParams(rs, ld, lq, 0.0, 2, 100.0, 0.0);
        mp[PmsmParameters.INDEX_WINDING_CONN] = conn.getCode();
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", 0.0, vPeak, feHz, 0.0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", 0.0, vPeak, feHz, 120.0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", 0.0, vPeak, feHz, 240.0));
        model.addCircuitComponent(pmsm("M", 10, "U", "V", "W", mp));
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(2e-5).simulationDuration(0.1)
                .signals(List.of("M.P_elec")).build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] pElec = signal(res, "M.P_elec");
        double sum = 0.0;
        int n = 0;
        for (int i = pElec.length - 1000; i < pElec.length; i++) {
            sum += pElec[i];
            n++;
        }
        return sum / n;
    }

    @Test
    void trapezoidalBldcPeakBackEmfMatchesOmegaTimesPsiM() {
        final double psiM = 0.12;
        final double p = 4.0;
        final double omegaM = 2.0 * Math.PI * 50.0 / p;
        final double[] mp = basePmsmParams(0.5, 2e-3, 2e-3, psiM, p, 100.0, 0.0);
        mp[PmsmParameters.INDEX_OMEGA0] = omegaM;
        mp[PmsmParameters.INDEX_BEMF_MODE] = BackEmfProfile.Mode.TRAPEZOIDAL_BLDC.getCode();

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(resistor("Ra", 1, 1e6, "U", "0"));
        model.addCircuitComponent(resistor("Rb", 2, 1e6, "V", "0"));
        model.addCircuitComponent(resistor("Rc", 3, 1e6, "W", "0"));
        model.addCircuitComponent(pmsm("BLDC", 10, "U", "V", "W", mp));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(2e-5).simulationDuration(0.04)
                .signals(List.of("U", "V")).build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] u = signal(res, "U");
        final float[] v = signal(res, "V");
        double maxAbsLL = 0.0;
        for (int i = u.length / 2; i < u.length; i++) {
            maxAbsLL = Math.max(maxAbsLL, Math.abs(u[i] - v[i]));
        }
        // For floating-star 120-deg trapezoidal BLDC, peak line-to-line back-EMF = 2 * omega_e * psi_m
        // (while line-to-ground peak is 4/3 * omega_e * psi_m due to triplen neutral float).
        final double expectedPeakLL = 2.0 * (p * omegaM) * psiM;
        assertEquals(expectedPeakLL, maxAbsLL, expectedPeakLL * 0.005);
    }

    @Test
    void lookupTable2DSaturationRunsInMnaAndRisesFasterThanLinear() {
        final double rs = 0.5;
        final double vStep = 20.0;
        final double tEnd = 4e-3;
        final String csv = """
                # id, iq, psi_d, psi_q
                -40, -40, -0.09, -0.09
                -40, 40, -0.09, 0.09
                0, -40, 0.0, -0.09
                0, 40, 0.0, 0.09
                40, -40, 0.09, -0.09
                40, 40, 0.09, 0.09
                """;
        // Effective L_lut = 0.09 / 40 = 2.25 mH vs linear L = 6 mH
        final double[] linParams = basePmsmParams(rs, 6e-3, 6e-3, 0.0, 2, 1e-3, 0.0);
        linParams[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        final double[] lutParams = basePmsmParams(rs, 6e-3, 6e-3, 0.0, 2, 1e-3, 0.0);
        lutParams[PmsmParameters.INDEX_SAT_MODE] = 2.0;
        lutParams[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();

        final CircuitModel linModel = new CircuitModel();
        linModel.addCircuitComponent(voltageSource("Va", 1, "U", "0", vStep, 0, 0, 0));
        linModel.addCircuitComponent(voltageSource("Vb", 2, "V", "0", -0.5 * vStep, 0, 0, 0));
        linModel.addCircuitComponent(voltageSource("Vc", 3, "W", "0", -0.5 * vStep, 0, 0, 0));
        linModel.addCircuitComponent(pmsm("LIN", 10, "U", "V", "W", linParams));

        final CircuitModel lutModel = new CircuitModel();
        lutModel.addCircuitComponent(voltageSource("Va", 1, "U", "0", vStep, 0, 0, 0));
        lutModel.addCircuitComponent(voltageSource("Vb", 2, "V", "0", -0.5 * vStep, 0, 0, 0));
        lutModel.addCircuitComponent(voltageSource("Vc", 3, "W", "0", -0.5 * vStep, 0, 0, 0));
        final CircuitModel.ComponentData lutComp = pmsm("LUT", 10, "U", "V", "W", lutParams);
        lutComp.getParameters().put("lutCsv", csv);
        lutModel.addCircuitComponent(lutComp);

        final SimulationResult linRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(linModel).stepWidth(2e-5).simulationDuration(tEnd)
                .signals(List.of("LIN.ia")).build());
        final SimulationResult lutRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(lutModel).stepWidth(2e-5).simulationDuration(tEnd)
                .signals(List.of("LUT.ia")).build());
        assertTrue(linRes.isSuccess(), linRes.getErrorMessage());
        assertTrue(lutRes.isSuccess(), lutRes.getErrorMessage());

        final float[] iaLin = signal(linRes, "LIN.ia");
        final float[] iaLut = signal(lutRes, "LUT.ia");
        assertTrue(iaLut[iaLut.length - 1] > iaLin[iaLin.length - 1] * 1.3);
        final double expectedLut = (vStep / rs) * (1.0 - Math.exp(-tEnd * rs / 2.25e-3));
        assertEquals(expectedLut, iaLut[iaLut.length - 1], expectedLut * 0.02);
    }

    @Test
    void thermalScalingMatchesAnalyticalRsAndPsiMRatios() {
        final double rs25 = 1.0;
        final double dT = 100.0;
        final double i25 = runLockedRotorTempCurrent(rs25, 25.0);
        final double i125 = runLockedRotorTempCurrent(rs25, 125.0);
        final double expectedRatio = 1.0 / (1.0 + PmsmParameters.DEFAULT_ALPHA_CU * dT);
        assertEquals(expectedRatio, i125 / i25, 0.005);

        final double e25 = runOpenCircuitPeakEmf(25.0);
        final double e125 = runOpenCircuitPeakEmf(125.0);
        final double expectedEmfRatio = 1.0 + PmsmParameters.DEFAULT_ALPHA_PM * dT;
        assertEquals(expectedEmfRatio, e125 / e25, 0.005);
    }

    private static double runLockedRotorTempCurrent(final double rs, final double tStatorC) {
        final double[] mp = basePmsmParams(rs, 1e-3, 1e-3, 0.0, 2, 1e-3, 0.0);
        mp[PmsmParameters.INDEX_T_STATOR] = tStatorC;
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(voltageSource("Va", 1, "U", "0", 10.0, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vb", 2, "V", "0", -5.0, 0, 0, 0));
        model.addCircuitComponent(voltageSource("Vc", 3, "W", "0", -5.0, 0, 0, 0));
        model.addCircuitComponent(pmsm("MT", 10, "U", "V", "W", mp));
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(2e-5).simulationDuration(0.02)
                .signals(List.of("MT.ia")).build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] ia = signal(res, "MT.ia");
        return ia[ia.length - 1];
    }

    private static double runOpenCircuitPeakEmf(final double tRotorC) {
        final double[] mp = basePmsmParams(0.5, 2e-3, 2e-3, 0.15, 4, 100.0, 0.0);
        mp[PmsmParameters.INDEX_OMEGA0] = 2.0 * Math.PI * 50.0 / 4.0;
        mp[PmsmParameters.INDEX_T_ROTOR] = tRotorC;
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(resistor("Ra", 1, 1e6, "U", "0"));
        model.addCircuitComponent(resistor("Rb", 2, 1e6, "V", "0"));
        model.addCircuitComponent(resistor("Rc", 3, 1e6, "W", "0"));
        model.addCircuitComponent(pmsm("MG", 10, "U", "V", "W", mp));
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(5e-5).simulationDuration(0.04)
                .signals(List.of("U")).build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] u = signal(res, "U");
        double maxAbs = 0.0;
        for (int i = u.length / 2; i < u.length; i++) {
            maxAbs = Math.max(maxAbs, Math.abs(u[i]));
        }
        return maxAbs;
    }

    @Test
    void classicDqControlPmsmIpesLoadsAndSimulatesFinitley() throws Exception {
        Path ipes = Paths.get("..", "..", "resources", "articles", "ipes_files", "dq_control_pmsm.ipes")
                .normalize().toAbsolutePath();
        if (!Files.exists(ipes)) {
            ipes = Paths.get("resources", "articles", "ipes_files", "dq_control_pmsm.ipes").toAbsolutePath();
        }
        assertTrue(Files.exists(ipes), "Expected dq_control_pmsm.ipes at " + ipes);
        final CircuitModel model = new CircuitFileParser().parse(ipes.toString());
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-6)
                .simulationDuration(5e-3)
                .signals(List.of("PMSM.1.ia", "PMSM.1.omega_m", "PMSM.1.Te"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] ia = signal(res, "PMSM.1.ia");
        final float[] te = signal(res, "PMSM.1.Te");
        assertTrue(ia.length > 50);
        for (int i = 0; i < ia.length; i++) {
            assertTrue(Float.isFinite(ia[i]));
            assertTrue(Float.isFinite(te[i]));
        }
    }
}
