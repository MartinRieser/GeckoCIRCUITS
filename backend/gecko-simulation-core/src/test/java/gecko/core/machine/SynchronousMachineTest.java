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
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1–3 verification tests for Phase 3 synchronous machines without permanent magnets:
 * saturable SynRM and 5-winding wound-rotor synchronous machines
 * ({@code LK_MOTOR_SMSALIENT} [16] and {@code LK_MOTOR_SMROUND} [17]).
 */
class SynchronousMachineTest {

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name + " in " + List.of(names));
    }

    private static CircuitModel.ComponentData dcSource(final String name, final long uid, final double v,
                                                       final String p, final String n, final int x) {
        final CircuitModel.ComponentData s = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        s.setUniqueObjectIdentifier(uid);
        s.setTerminalXLabels(new String[]{p});
        s.setTerminalYLabels(new String[]{n});
        s.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, v});
        return s;
    }

    private static CircuitModel.ComponentData sinSource(final String name, final long uid, final double vPeak,
                                                        final double freq, final double phaseDeg,
                                                        final String p, final String n, final int x) {
        final CircuitModel.ComponentData s = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        s.setUniqueObjectIdentifier(uid);
        s.setTerminalXLabels(new String[]{p});
        s.setTerminalYLabels(new String[]{n});
        s.setRawParameters(new double[]{SourceType.QUELLE_SIN, vPeak, freq, 0.0, phaseDeg});
        return s;
    }

    private static CircuitModel.ComponentData res(final String name, final long uid, final double r,
                                                  final String p, final String n, final int x) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{p});
        c.setTerminalYLabels(new String[]{n});
        c.setRawParameters(new double[]{r});
        return c;
    }

    private static CircuitModel.ComponentData sm(final String name, final long uid, final boolean roundRotor,
                                                 final double[] params) {
        final int type = roundRotor
                ? CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()
                : CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber();
        final CircuitModel.ComponentData m = new CircuitModel.ComponentData(
                type, name, 40, 20, ComponentTerminals.NORTH_SOUTH);
        m.setUniqueObjectIdentifier(uid);
        m.setTerminalXLabels(new String[]{"U", "V", "W"});
        m.setTerminalYLabels(new String[]{"FP", "FM"});
        m.setRawParameters(params);
        return m;
    }

    @Test
    void synRmReluctanceTorqueAndNonlinearSaturationDroop() {
        final double ld = 0.018;
        final double lq = 0.003;
        final int p = 2;
        final double id = 30.0;
        final double iq = 30.0;

        final FluxSaturationModel.LinearFluxModel linear =
                new FluxSaturationModel.LinearFluxModel(ld, lq);
        final FluxSaturationModel.ParametricSaturationFluxModel sat =
                new FluxSaturationModel.ParametricSaturationFluxModel(ld, lq, 0.006, 0.0022, 25.0, 25.0, 0.15);

        final FluxSaturationModel.FluxSample psiLin = linear.evaluate(id, iq);
        final FluxSaturationModel.FluxSample psiSat = sat.evaluate(id, iq);

        final double teLin = 1.5 * p * (psiLin.psiIndD() * iq - psiLin.psiIndQ() * id);
        final double teSat = 1.5 * p * (psiSat.psiIndD() * iq - psiSat.psiIndQ() * id);

        assertEquals(1.5 * p * (ld - lq) * id * iq, teLin, 1e-9);
        assertTrue(teSat > 0.0 && teSat < teLin * 0.85,
                "Nonlinear SynRM saturation must substantially reduce reluctance torque at high current");
    }

    @Test
    void woundRotorSmOpenCircuitEmfMatchesMutualFieldFlux() {
        for (final boolean roundRotor : new boolean[]{false, true}) {
            final double[] p = new double[SynchronousMachineParameters.MIN_ARRAY_LENGTH];
            p[SynchronousMachineParameters.INDEX_RS] = 0.5;
            p[SynchronousMachineParameters.INDEX_LD] = 0.010;
            p[SynchronousMachineParameters.INDEX_LQ] = 0.005;
            p[SynchronousMachineParameters.INDEX_MFD] = 0.05;
            p[SynchronousMachineParameters.INDEX_RF] = 5.0;
            p[SynchronousMachineParameters.INDEX_LF] = 0.8; // realizable mutual coupling for Mf=0.05, Ld=0.01
            p[SynchronousMachineParameters.INDEX_IF0] = 2.0; // steady 2 A = 10 V / 5 Ohm
            p[SynchronousMachineParameters.INDEX_POLE_PAIRS] = 2.0;
            p[SynchronousMachineParameters.INDEX_INERTIA] = 1.0e6; // constant speed
            p[SynchronousMachineParameters.INDEX_OMEGA0] = 100.0; // omega_e = 200 rad/s

            final CircuitModel model = new CircuitModel();
            model.addCircuitComponent(dcSource("Vf", 1, 10.0, "FP", "FM", 60));
            model.addCircuitComponent(res("Rfm", 2, 1e-3, "FM", "0", 65));
            model.addCircuitComponent(res("Ra", 3, 1e5, "U", "0", 10));
            model.addCircuitComponent(res("Rb", 4, 1e5, "V", "0", 15));
            model.addCircuitComponent(res("Rc", 5, 1e5, "W", "0", 20));
            model.addCircuitComponent(sm("SM1", 6, roundRotor, p));

            final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                    .circuitModel(model)
                    .solverType(SolverType.SOLVER_TRZ)
                    .stepWidth(5e-5)
                    .simulationDuration(0.04)
                    .signals(List.of("U", "V", "W", "SM1.if"))
                    .build());
            assertTrue(res.isSuccess(), res.getErrorMessage());

            final float[] u = signal(res, "U");
            final float[] iF = signal(res, "SM1.if");
            double peakU = 0.0;
            for (int i = u.length / 2; i < u.length; i++) {
                peakU = Math.max(peakU, Math.abs(u[i]));
            }
            // Expected peak phase EMF = omega_e * Mf * if = 200 * 0.05 * 2.0 = 20.0 V
            final double expected = 200.0 * 0.05 * 2.0;
            assertEquals(2.0, iF[iF.length - 1], 0.05);
            assertEquals(expected, peakU, expected * 0.02,
                    "Open-circuit EMF must match omega_e * Mf * if for roundRotor=" + roundRotor);
        }
    }

    @Test
    void woundRotorSmVCurveReactivePowerAndCurrentMinimum() {
        // Sweep field excitation from under-excited (0.5 A) through unity (~3.0 A) to over-excited (6.0 A)
        final double[] ifLevels = {0.5, 3.0, 6.0};
        final double[] qValues = new double[3];
        final double[] iMagValues = new double[3];

        for (int idx = 0; idx < ifLevels.length; idx++) {
            final double iFTarget = ifLevels[idx];
            final double[] p = new double[SynchronousMachineParameters.MIN_ARRAY_LENGTH];
            p[SynchronousMachineParameters.INDEX_RS] = 0.4;
            p[SynchronousMachineParameters.INDEX_LD] = 0.008;
            p[SynchronousMachineParameters.INDEX_LQ] = 0.008;
            p[SynchronousMachineParameters.INDEX_MFD] = 0.08;
            p[SynchronousMachineParameters.INDEX_RF] = 5.0;
            p[SynchronousMachineParameters.INDEX_LF] = 2.0; // realizable mutual coupling for Mf=0.08, Ld=0.008
            p[SynchronousMachineParameters.INDEX_IF0] = iFTarget;
            p[SynchronousMachineParameters.INDEX_POLE_PAIRS] = 2.0;
            p[SynchronousMachineParameters.INDEX_INERTIA] = 1.0e6;
            // Grid omega_src = 2*pi*50 = 314.159 rad/s => omega_m = omega_src / p = 157.08 rad/s
            final double omegaSync = 2.0 * Math.PI * 50.0 / 2.0;
            p[SynchronousMachineParameters.INDEX_OMEGA0] = omegaSync;
            // Align d(psi_a)/dt = -w_e*Mf*if*sin(theta_e) in phase with v_a = +Vpk*sin(w*t) => theta_e(0) = pi
            p[SynchronousMachineParameters.INDEX_THETA0] = Math.PI / 2.0;

            final double vPeak = 75.0; // matches E_f = 314.16 * 0.08 * 3.0 = 75.4 V near unity PF
            final CircuitModel model = new CircuitModel();
            model.addCircuitComponent(sinSource("Va", 1, vPeak, 50.0, 0.0, "U", "0", 10));
            model.addCircuitComponent(sinSource("Vb", 2, vPeak, 50.0, 120.0, "V", "0", 15));
            model.addCircuitComponent(sinSource("Vc", 3, vPeak, 50.0, -120.0, "W", "0", 20));
            model.addCircuitComponent(dcSource("Vf", 4, iFTarget * 5.0, "FP", "0", 60));
            model.addCircuitComponent(sm("SM1", 5, true, p));
            // Set FM terminal label to 0 directly
            model.getCircuitComponents().get(4).setTerminalYLabels(new String[]{"FP", "0"});

            final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                    .circuitModel(model)
                    .solverType(SolverType.SOLVER_TRZ)
                    .stepWidth(5e-5)
                    .simulationDuration(0.08)
                    .signals(List.of("SM1.Q_elec", "SM1.id", "SM1.iq"))
                    .build());
            assertTrue(res.isSuccess(), res.getErrorMessage());

            final float[] qArr = signal(res, "SM1.Q_elec");
            final float[] idArr = signal(res, "SM1.id");
            final float[] iqArr = signal(res, "SM1.iq");
            final int start = (int) (qArr.length * 0.7);
            double qSum = 0.0;
            double iSum = 0.0;
            for (int i = start; i < qArr.length; i++) {
                qSum += qArr[i];
                iSum += Math.hypot(idArr[i], iqArr[i]);
            }
            qValues[idx] = qSum / (qArr.length - start);
            iMagValues[idx] = iSum / (qArr.length - start);
        }

        // Under-excited absorbs reactive power (Q > 0), over-excited exports reactive power (Q < 0)
        assertTrue(qValues[0] > 0.0, "Under-excited SM should absorb inductive Q > 0, got " + qValues[0]);
        assertTrue(qValues[2] < 0.0, "Over-excited SM should export capacitive Q < 0, got " + qValues[2]);
        assertTrue(iMagValues[1] < iMagValues[0] && iMagValues[1] < iMagValues[2],
                "V-curve stator current magnitude should reach minimum near unity PF");
    }

    @Test
    void woundRotorSmDamperWindingsDampLoadStepSwing() {
        final double[] pNoDamper = new double[SynchronousMachineParameters.MIN_ARRAY_LENGTH];
        pNoDamper[SynchronousMachineParameters.INDEX_RS] = 0.5;
        pNoDamper[SynchronousMachineParameters.INDEX_LD] = 0.012;
        pNoDamper[SynchronousMachineParameters.INDEX_LQ] = 0.006;
        pNoDamper[SynchronousMachineParameters.INDEX_MFD] = 0.08;
        pNoDamper[SynchronousMachineParameters.INDEX_RF] = 5.0;
        pNoDamper[SynchronousMachineParameters.INDEX_LF] = 0.3;
        pNoDamper[SynchronousMachineParameters.INDEX_IF0] = 2.0;
        pNoDamper[SynchronousMachineParameters.INDEX_POLE_PAIRS] = 2.0;
        pNoDamper[SynchronousMachineParameters.INDEX_INERTIA] = 0.02;
        pNoDamper[SynchronousMachineParameters.INDEX_FRICTION] = 0.001;
        pNoDamper[SynchronousMachineParameters.INDEX_LOAD_TORQUE] = 3.0;
        pNoDamper[SynchronousMachineParameters.INDEX_OMEGA0] = 2.0 * Math.PI * 50.0 / 2.0;
        pNoDamper[SynchronousMachineParameters.INDEX_THETA0] = (Math.PI / 2.0 - 0.1) / 2.0;

        final double[] pDamper = pNoDamper.clone();
        pDamper[SynchronousMachineParameters.INDEX_RKD] = 0.8;
        pDamper[SynchronousMachineParameters.INDEX_LKD] = 0.01;
        pDamper[SynchronousMachineParameters.INDEX_RKQ] = 0.8;
        pDamper[SynchronousMachineParameters.INDEX_LKQ] = 0.01;

        final double omegaSync = 2.0 * Math.PI * 50.0 / 2.0;
        double maxSwingNoDamper = 0.0;
        double maxSwingDamper = 0.0;
        double maxIkq = 0.0;

        for (int run = 0; run < 2; run++) {
            final boolean withDamper = run == 1;
            final CircuitModel model = new CircuitModel();
            model.addCircuitComponent(sinSource("Va", 1, 60.0, 50.0, 0.0, "U", "0", 10));
            model.addCircuitComponent(sinSource("Vb", 2, 60.0, 50.0, 120.0, "V", "0", 15));
            model.addCircuitComponent(sinSource("Vc", 3, 60.0, 50.0, -120.0, "W", "0", 20));
            model.addCircuitComponent(dcSource("Vf", 4, 10.0, "FP", "0", 60));
            final var m = sm("SM1", 5, false, withDamper ? pDamper : pNoDamper);
            m.setTerminalYLabels(new String[]{"FP", "0"});
            model.addCircuitComponent(m);

            final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                    .circuitModel(model)
                    .solverType(SolverType.SOLVER_BE)
                    .stepWidth(1e-4)
                    .simulationDuration(0.15)
                    .signals(List.of("SM1.omega_m", "SM1.ikd", "SM1.ikq"))
                    .build());
            assertTrue(res.isSuccess(), res.getErrorMessage());

            final float[] w = signal(res, "SM1.omega_m");
            final float[] ikq = signal(res, "SM1.ikq");
            double swing = 0.0;
            for (int i = 0; i < w.length; i++) {
                swing = Math.max(swing, Math.abs(w[i] - omegaSync));
                if (withDamper) {
                    maxIkq = Math.max(maxIkq, Math.abs(ikq[i]));
                }
            }
            if (withDamper) {
                maxSwingDamper = swing;
            } else {
                maxSwingNoDamper = swing;
            }
        }

        assertTrue(maxIkq > 0.1, "Damper winding q-axis current should be excited during load swing");
        assertTrue(maxSwingDamper < maxSwingNoDamper,
                "Damper windings must reduce rotor swing amplitude (damper=" + maxSwingDamper
                        + " vs no-damper=" + maxSwingNoDamper + ")");
    }

    @Test
    void woundRotorSmThermalScalingLockAndRollbackSnapshot() {
        final double[] p = new double[SynchronousMachineParameters.MIN_ARRAY_LENGTH];
        p[SynchronousMachineParameters.INDEX_RS] = 1.0;
        p[SynchronousMachineParameters.INDEX_RF] = 10.0;
        p[SynchronousMachineParameters.INDEX_LD] = 0.01;
        p[SynchronousMachineParameters.INDEX_LQ] = 0.005;
        p[SynchronousMachineParameters.INDEX_LF] = 0.8;
        p[SynchronousMachineParameters.INDEX_MFD] = 0.05;
        p[SynchronousMachineParameters.INDEX_T_REF] = 25.0;
        p[SynchronousMachineParameters.INDEX_T_STATOR] = 125.0; // +100 K
        p[SynchronousMachineParameters.INDEX_T_ROTOR] = 125.0;
        p[SynchronousMachineParameters.INDEX_ALPHA_CU] = 0.004;
        p[SynchronousMachineParameters.INDEX_ALPHA_F] = 0.004;
        p[SynchronousMachineParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        p[SynchronousMachineParameters.INDEX_LOCK_ANGLE_DEG] = 30.0;

        final WoundRotorSmMachineModel sm = SynchronousMachineParameters.createModel(
                "SM1", p, false, false, SolverType.SOLVER_BE);
        assertEquals(1.4, sm.getBranchResistance(0), 1e-9);
        assertEquals(14.0, sm.getBranchResistance(3), 1e-9);

        final Object snap = sm.captureSnapshot();
        sm.commitStep(new double[]{5, -2.5, -2.5, 2.0}, new double[]{10, -5, -5, 28}, 1e-4, 0.0, 0.0, 0.0);
        final double te1 = sm.getSignalValue("Te");
        assertEquals(0.0, sm.getSignalValue("omega_m"), 1e-12); // rigidly locked

        sm.restoreSnapshot(snap);
        sm.commitStep(new double[]{5, -2.5, -2.5, 2.0}, new double[]{10, -5, -5, 28}, 1e-4, 0.0, 0.0, 0.0);
        assertEquals(te1, sm.getSignalValue("Te"), 1e-12);
    }
}
