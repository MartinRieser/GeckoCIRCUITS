/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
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
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 and Tier 3 verification suite for Phase 5 brushed DC and universal AC/DC
 * motors: {@code LK_MOTOR_PERM} (51) and {@code LK_MOTOR} (14) in Separately Excited,
 * Series DC, Shunt DC, and Universal AC/DC modes, including nonlinear field saturation,
 * brush drop, armature reaction, AC iron loss, and anti-parallel {@code LK_THYR} TRIAC
 * phase-angle speed control.
 */
class DcAndUniversalMachineTest {

    private static final double GRID_FREQ_HZ = 50.0;
    private static final double MAINS_V_RMS = 230.0;
    private static final double MAINS_V_PEAK = MAINS_V_RMS * Math.sqrt(2.0);
    private static final double ANALYTICAL_TOL = 0.005; // < 0.5%
    private static final double ENERGY_TOL = 0.01;      // < 1.0%

    private static CircuitModel.ComponentData dcSource(final String name, final long uid,
                                                       final double voltage,
                                                       final String nodeP, final String nodeN,
                                                       final int x) {
        final CircuitModel.ComponentData src = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        src.setUniqueObjectIdentifier(uid);
        src.setTerminalXLabels(new String[]{nodeP});
        src.setTerminalYLabels(new String[]{nodeN});
        src.setRawParameters(new double[]{SourceType.QUELLE_DC, voltage, 0.0, 0.0, 0.0});
        return src;
    }

    private static CircuitModel.ComponentData acSource(final String name, final long uid,
                                                       final double vPeak, final double freqHz,
                                                       final String nodeP, final String nodeN,
                                                       final int x) {
        final CircuitModel.ComponentData src = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        src.setUniqueObjectIdentifier(uid);
        src.setTerminalXLabels(new String[]{nodeP});
        src.setTerminalYLabels(new String[]{nodeN});
        src.setRawParameters(new double[]{SourceType.QUELLE_SIN, vPeak, freqHz, 0.0, 0.0});
        return src;
    }

    private static CircuitModel.ComponentData thyristor(final String name, final long uid,
                                                        final String anode, final String cathode,
                                                        final int x, final int y) {
        final CircuitModel.ComponentData t = new CircuitModel.ComponentData(
                CircuitTypCore.LK_THYR.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        t.setUniqueObjectIdentifier(uid);
        t.setTerminalXLabels(new String[]{anode});
        t.setTerminalYLabels(new String[]{cathode});
        // slots: [0]=rD, [1]=u_f, [2]=r_on, [3]=r_off, [8]=gate, [9]=t_q
        t.setRawParameters(new double[]{1.0e6, 0.8, 0.05, 1.0e6, 0.0, 0.0, 0.0, 0.0, 0.0, 20.0e-6});
        return t;
    }

    private static CircuitModel.ComponentData gate(final String name, final long uid,
                                                   final String targetSwitch, final String inSignal,
                                                   final int x, final int y) {
        final CircuitModel.ComponentData g = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_GATE.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        g.setFamily("CONTROL");
        g.setUniqueObjectIdentifier(uid);
        g.setParameterStrings(new String[]{"/" + targetSwitch});
        g.setTerminalXLabels(new String[]{inSignal});
        g.setTerminalYLabels(new String[0]);
        return g;
    }

    private static CircuitModel.ComponentData dcMotor2Pin(final int typeNum, final String name, final long uid,
                                                          final String a1, final String a2,
                                                          final double[] params) {
        final CircuitModel.ComponentData m = new CircuitModel.ComponentData(
                typeNum, name, 40, 20, ComponentTerminals.NORTH_SOUTH);
        m.setUniqueObjectIdentifier(uid);
        m.setTerminalXLabels(new String[]{a1});
        m.setTerminalYLabels(new String[]{a2});
        m.setRawParameters(params);
        return m;
    }

    private static CircuitModel.ComponentData dcMotor4Pin(final String name, final long uid,
                                                          final String a1, final String a2,
                                                          final String fp, final String fm,
                                                          final double[] params) {
        final CircuitModel.ComponentData m = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR.getTypeNumber(), name, 40, 20, ComponentTerminals.NORTH_SOUTH);
        m.setUniqueObjectIdentifier(uid);
        m.setTerminalXLabels(new String[]{a1, a2});
        m.setTerminalYLabels(new String[]{fp, fm});
        m.setRawParameters(params);
        return m;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name);
    }

    private static double meanTail(final float[] data, final int startIdx) {
        double sum = 0.0;
        for (int i = startIdx; i < data.length; i++) {
            sum += data[i];
        }
        return sum / (data.length - startIdx);
    }

    private static double rmsTail(final float[] data, final int startIdx) {
        double sumSq = 0.0;
        for (int i = startIdx; i < data.length; i++) {
            sumSq += (double) data[i] * data[i];
        }
        return Math.sqrt(sumSq / (data.length - startIdx));
    }

    private static void assertAllFinite(final SimulationResult res, final List<String> keys) {
        for (final String k : keys) {
            for (final float v : signal(res, k)) {
                assertTrue(Float.isFinite(v), "Non-finite value in signal " + k);
            }
        }
    }

    @Test
    void pmDcSpeedTorqueDroopAndEnergyBalanceMatchAnalytical() {
        final double vDc = 24.0;
        final double ra = 0.8;
        final double la = 2.0e-3;
        final double km = 0.12;
        final double vBrush = 1.0;
        final double b = 5.0e-4;
        final double j = 5.0e-4;
        final double tLoad = 0.4;

        final double[] p = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        p[DcMachineParameters.INDEX_RA] = ra;
        p[DcMachineParameters.INDEX_LA] = la;
        p[DcMachineParameters.INDEX_KM_OR_KF] = km;
        p[DcMachineParameters.INDEX_FRICTION] = b;
        p[DcMachineParameters.INDEX_INERTIA] = j;
        p[DcMachineParameters.INDEX_LOAD_TORQUE] = tLoad;
        p[DcMachineParameters.INDEX_V_BRUSH] = vBrush;
        p[DcMachineParameters.INDEX_I_BRUSH_EPS] = 0.02;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(dcSource("V1", 1, vDc, "a1", "0", 10));
        model.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR_PERM.getTypeNumber(), "M1", 2, "a1", "0", p));

        final List<String> sigs = List.of("M1.ia", "M1.omega_m", "M1.Te", "M1.P_elec", "M1.P_mech", "M1.P_cu", "M1.P_brush");
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5.0e-5)
                .simulationDuration(0.35)
                .signals(sigs)
                .build());
        assertTrue(res.isSuccess(), "PM DC failed: " + res.getErrorMessage());
        assertAllFinite(res, sigs);

        // Exact steady-state analytical solution:
        // V_dc - V_brush = R_a * I_a + K_m * omega_m,  K_m * I_a = T_load + B * omega_m
        final double wRef = ((vDc - vBrush) * km - ra * tLoad) / (km * km + ra * b);
        final double iRef = (tLoad + b * wRef) / km;

        final int tail = (int) (res.getTimeArray().length * 0.85);
        final double wMeas = meanTail(signal(res, "M1.omega_m"), tail);
        final double iMeas = meanTail(signal(res, "M1.ia"), tail);
        final double pElec = meanTail(signal(res, "M1.P_elec"), tail);
        final double pMech = meanTail(signal(res, "M1.P_mech"), tail);
        final double pCu = meanTail(signal(res, "M1.P_cu"), tail);
        final double pBrush = meanTail(signal(res, "M1.P_brush"), tail);

        assertTrue(Math.abs(wMeas - wRef) / wRef < ANALYTICAL_TOL,
                String.format("PM DC speed err: got %.3f vs ref %.3f rad/s", wMeas, wRef));
        assertTrue(Math.abs(iMeas - iRef) / iRef < ANALYTICAL_TOL,
                String.format("PM DC current err: got %.3f vs ref %.3f A", iMeas, iRef));
        assertTrue(pBrush > 0.0, "Brush contact loss must be positive");
        final double balanceErr = Math.abs(pElec - (pMech + pCu)) / Math.max(1.0, Math.abs(pElec));
        assertTrue(balanceErr < ENERGY_TOL,
                String.format("PM DC power balance err=%.3f%% (P_e=%.2f, P_m=%.2f, P_cu=%.2f)", balanceErr * 100.0, pElec, pMech, pCu));
    }

    @Test
    void separatelyExcitedDcSaturationAndArmatureReaction() {
        final double kf = 0.08;
        final double iSat = 2.0;
        final double rf = 10.0;
        final double vFieldHigh = 80.0; // i_f = 8.0 A (deeply saturated)

        for (final int curve : new int[]{DcMachineParameters.SAT_FROELICH, DcMachineParameters.SAT_TANH}) {
            final double[] p = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
            p[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_SEPARATE;
            p[DcMachineParameters.INDEX_RA] = 1.0;
            p[DcMachineParameters.INDEX_LA] = 5.0e-3;
            p[DcMachineParameters.INDEX_KM_OR_KF] = kf;
            p[DcMachineParameters.INDEX_RF] = rf;
            p[DcMachineParameters.INDEX_LF] = 0.1;
            p[DcMachineParameters.INDEX_SAT_CURVE] = curve;
            p[DcMachineParameters.INDEX_I_SAT] = iSat;
            p[DcMachineParameters.INDEX_INERTIA] = 1.0e5; // locked speed for torque check

            final CircuitModel model = new CircuitModel();
            model.addCircuitComponent(dcSource("Va", 1, 10.0, "a1", "0", 10));
            model.addCircuitComponent(dcSource("Vf", 2, vFieldHigh, "fp", "0", 15));
            model.addCircuitComponent(dcMotor4Pin("M1", 3, "a1", "0", "fp", "0", p));

            final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                    .circuitModel(model)
                    .solverType(SolverType.SOLVER_TRZ)
                    .stepWidth(5.0e-5)
                    .simulationDuration(0.15)
                    .signals(List.of("M1.if", "M1.ia", "M1.phi_eff", "M1.Te"))
                    .build());
            assertTrue(res.isSuccess(), "Separate DC failed: " + res.getErrorMessage());

            final int tail = (int) (res.getTimeArray().length * 0.85);
            final double ifVal = meanTail(signal(res, "M1.if"), tail);
            final double phiVal = meanTail(signal(res, "M1.phi_eff"), tail);
            final double u = ifVal / iSat;
            final double phiRef = (curve == DcMachineParameters.SAT_FROELICH)
                    ? kf * iSat * (u / (1.0 + Math.abs(u)))
                    : kf * iSat * Math.tanh(u);
            assertTrue(Math.abs(phiVal - phiRef) / phiRef < ANALYTICAL_TOL,
                    String.format("curve=%d phi_eff err: got %.5f vs ref %.5f", curve, phiVal, phiRef));
        }

        // Armature reaction weakens flux and reduces torque at high current
        final double[] pNoAr = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        pNoAr[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_SEPARATE;
        pNoAr[DcMachineParameters.INDEX_RA] = 0.5;
        pNoAr[DcMachineParameters.INDEX_LA] = 5.0e-3;
        pNoAr[DcMachineParameters.INDEX_KM_OR_KF] = kf;
        pNoAr[DcMachineParameters.INDEX_RF] = rf;
        pNoAr[DcMachineParameters.INDEX_LF] = 0.05;
        pNoAr[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_LINEAR;
        pNoAr[DcMachineParameters.INDEX_INERTIA] = 1.0e5;

        final double[] pWithAr = pNoAr.clone();
        pWithAr[DcMachineParameters.INDEX_ARMATURE_REACTION] = 0.05;

        final CircuitModel m1 = new CircuitModel();
        m1.addCircuitComponent(dcSource("Va", 1, 15.0, "a1", "0", 10));
        m1.addCircuitComponent(dcSource("Vf", 2, 20.0, "fp", "0", 15));
        m1.addCircuitComponent(dcMotor4Pin("M1", 3, "a1", "0", "fp", "0", pNoAr));
        final SimulationResult rNoAr = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(m1).solverType(SolverType.SOLVER_TRZ).stepWidth(5.0e-5).simulationDuration(0.10)
                .signals(List.of("M1.phi_eff")).build());

        final CircuitModel m2 = new CircuitModel();
        m2.addCircuitComponent(dcSource("Va", 1, 15.0, "a1", "0", 10));
        m2.addCircuitComponent(dcSource("Vf", 2, 20.0, "fp", "0", 15));
        m2.addCircuitComponent(dcMotor4Pin("M1", 3, "a1", "0", "fp", "0", pWithAr));
        final SimulationResult rWithAr = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(m2).solverType(SolverType.SOLVER_TRZ).stepWidth(5.0e-5).simulationDuration(0.10)
                .signals(List.of("M1.phi_eff")).build());

        final int tail = (int) (rNoAr.getTimeArray().length * 0.85);
        assertTrue(meanTail(signal(rWithAr, "M1.phi_eff"), tail) < 0.65 * meanTail(signal(rNoAr, "M1.phi_eff"), tail),
                "Armature reaction must noticeably weaken air-gap flux at high armature current");
    }

    @Test
    void shuntAndSeriesDcCharacteristicBehavior() {
        // Shunt DC (2-pin, internal parallel field winding)
        final double[] pShunt = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        pShunt[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_SHUNT_DC;
        pShunt[DcMachineParameters.INDEX_RA] = 1.2;
        pShunt[DcMachineParameters.INDEX_LA] = 5.0e-3;
        pShunt[DcMachineParameters.INDEX_KM_OR_KF] = 0.8;
        pShunt[DcMachineParameters.INDEX_RF] = 110.0;
        pShunt[DcMachineParameters.INDEX_LF] = 0.5;
        pShunt[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_LINEAR;
        pShunt[DcMachineParameters.INDEX_FRICTION] = 1.0e-3;
        pShunt[DcMachineParameters.INDEX_INERTIA] = 0.005;

        final CircuitModel mShunt = new CircuitModel();
        mShunt.addCircuitComponent(dcSource("V1", 1, 220.0, "a1", "0", 10));
        mShunt.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR.getTypeNumber(), "M1", 2, "a1", "0", pShunt));
        final SimulationResult rShunt = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(mShunt).solverType(SolverType.SOLVER_TRZ).stepWidth(5.0e-5).simulationDuration(0.30)
                .signals(List.of("M1.if", "M1.omega_m")).build());
        assertTrue(rShunt.isSuccess(), "Shunt DC failed: " + rShunt.getErrorMessage());
        final int tailS = (int) (rShunt.getTimeArray().length * 0.85);
        assertEquals(2.0, meanTail(signal(rShunt, "M1.if"), tailS), 0.02, "Shunt field current must equal V/Rf");
        assertTrue(meanTail(signal(rShunt, "M1.omega_m"), tailS) > 100.0, "Shunt DC must accelerate to positive speed");

        // Series DC (2-pin): light load runs significantly faster than heavy load
        final double[] pLight = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        pLight[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_SERIES_DC;
        pLight[DcMachineParameters.INDEX_RA] = 0.5;
        pLight[DcMachineParameters.INDEX_LA] = 2.0e-3;
        pLight[DcMachineParameters.INDEX_KM_OR_KF] = 0.02;
        pLight[DcMachineParameters.INDEX_RF] = 0.5;
        pLight[DcMachineParameters.INDEX_LF] = 3.0e-3;
        pLight[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_FROELICH;
        pLight[DcMachineParameters.INDEX_I_SAT] = 15.0;
        pLight[DcMachineParameters.INDEX_LOAD_TORQUE] = 0.2;
        pLight[DcMachineParameters.INDEX_FRICTION] = 1.0e-3;
        pLight[DcMachineParameters.INDEX_INERTIA] = 0.002;
        final double[] pHeavy = pLight.clone();
        pHeavy[DcMachineParameters.INDEX_LOAD_TORQUE] = 1.2;

        final CircuitModel mLight = new CircuitModel();
        mLight.addCircuitComponent(dcSource("V1", 1, 24.0, "a1", "0", 10));
        mLight.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR.getTypeNumber(), "M1", 2, "a1", "0", pLight));
        final SimulationResult rLight = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(mLight).solverType(SolverType.SOLVER_TRZ).stepWidth(5.0e-5).simulationDuration(0.30)
                .signals(List.of("M1.omega_m")).build());

        final CircuitModel mHeavy = new CircuitModel();
        mHeavy.addCircuitComponent(dcSource("V1", 1, 24.0, "a1", "0", 10));
        mHeavy.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR.getTypeNumber(), "M1", 2, "a1", "0", pHeavy));
        final SimulationResult rHeavy = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(mHeavy).solverType(SolverType.SOLVER_TRZ).stepWidth(5.0e-5).simulationDuration(0.30)
                .signals(List.of("M1.omega_m")).build());

        final int tailSer = (int) (rLight.getTimeArray().length * 0.85);
        final double wLight = meanTail(signal(rLight, "M1.omega_m"), tailSer);
        final double wHeavy = meanTail(signal(rHeavy, "M1.omega_m"), tailSer);
        assertTrue(wLight > 1.5 * wHeavy,
                String.format("Series DC must exhibit characteristic inverse speed-torque droop (light=%.1f vs heavy=%.1f rad/s)",
                        wLight, wHeavy));
    }

    @Test
    void universalAcMotorRunsUnidirectionallyOn50HzMainsWithIronLossAndSaturation() {
        final double[] p = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        p[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_UNIVERSAL_AC;
        p[DcMachineParameters.INDEX_RA] = 3.5;
        p[DcMachineParameters.INDEX_LA] = 0.025;
        p[DcMachineParameters.INDEX_KM_OR_KF] = 0.08;
        p[DcMachineParameters.INDEX_RF] = 4.0;
        p[DcMachineParameters.INDEX_LF] = 0.08;
        p[DcMachineParameters.INDEX_V_BRUSH] = 2.0;
        p[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_AUTO; // Auto-Froelich on Universal
        p[DcMachineParameters.INDEX_I_SAT] = 4.0;
        p[DcMachineParameters.INDEX_CORE_LOSS_RC] = 1200.0;
        p[DcMachineParameters.INDEX_FRICTION] = 2.0e-4;
        p[DcMachineParameters.INDEX_INERTIA] = 5.0e-4;
        p[DcMachineParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        p[DcMachineParameters.INDEX_LOAD_K2] = 5.0e-6;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(acSource("Vac", 1, MAINS_V_PEAK, GRID_FREQ_HZ, "a1", "0", 10));
        model.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR.getTypeNumber(), "M1", 2, "a1", "0", p));

        final List<String> sigs = List.of("M1.ia", "M1.Te", "M1.omega_m", "M1.P_elec", "M1.P_mech", "M1.P_cu", "M1.P_fe");
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5.0e-5)
                .simulationDuration(0.30)
                .signals(sigs)
                .build());
        assertTrue(res.isSuccess(), "Universal AC failed: " + res.getErrorMessage());
        assertAllFinite(res, sigs);

        final int tail = (int) (res.getTimeArray().length * 0.80);
        final float[] te = signal(res, "M1.Te");
        for (int i = tail; i < te.length; i++) {
            assertTrue(te[i] >= -1.0e-6, "Universal AC torque must be unidirectional (>= 0) on both AC half-cycles");
        }
        assertTrue(meanTail(signal(res, "M1.omega_m"), tail) > 100.0, "Universal AC motor must spin up under fan load");
        assertTrue(meanTail(signal(res, "M1.P_fe"), tail) > 30.0, "AC laminated-core iron loss must be drawn from mains");

        // Cycle-averaged power balance check
        final double pElec = meanTail(signal(res, "M1.P_elec"), tail);
        final double pMech = meanTail(signal(res, "M1.P_mech"), tail);
        final double pCu = meanTail(signal(res, "M1.P_cu"), tail);
        final double pFe = meanTail(signal(res, "M1.P_fe"), tail);
        final double balErr = Math.abs(pElec - (pMech + pCu + pFe)) / Math.max(1.0, Math.abs(pElec));
        assertTrue(balErr < ENERGY_TOL,
                String.format("Universal AC power balance err=%.3f%% (P_e=%.1f, P_m=%.1f, P_cu=%.1f, P_fe=%.1f)",
                        balErr * 100.0, pElec, pMech, pCu, pFe));
    }

    private SimulationResult runTriacUniversalMotor(final double firingAngleDeg) {
        final double[] p = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        p[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_UNIVERSAL_AC;
        p[DcMachineParameters.INDEX_RA] = 3.5;
        p[DcMachineParameters.INDEX_LA] = 0.025;
        p[DcMachineParameters.INDEX_KM_OR_KF] = 0.08;
        p[DcMachineParameters.INDEX_RF] = 4.0;
        p[DcMachineParameters.INDEX_LF] = 0.08;
        p[DcMachineParameters.INDEX_V_BRUSH] = 2.0;
        p[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_FROELICH;
        p[DcMachineParameters.INDEX_I_SAT] = 4.0;
        p[DcMachineParameters.INDEX_CORE_LOSS_RC] = 1200.0;
        p[DcMachineParameters.INDEX_FRICTION] = 2.0e-4;
        p[DcMachineParameters.INDEX_INERTIA] = 5.0e-4;
        p[DcMachineParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        p[DcMachineParameters.INDEX_LOAD_K2] = 5.0e-6;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(acSource("Vac", 1, MAINS_V_PEAK, GRID_FREQ_HZ, "line", "0", 10));
        // Anti-parallel SCR pair forming a bidirectional TRIAC
        model.addCircuitComponent(thyristor("T_pos", 2, "line", "motor_in", 20, 15));
        model.addCircuitComponent(thyristor("T_neg", 3, "motor_in", "line", 20, 25));
        model.addCircuitComponent(dcMotor2Pin(CircuitTypCore.LK_MOTOR.getTypeNumber(), "M1", 4, "motor_in", "0", p));

        // Phase-angle gate firing pulse generator (CTRL_SCRIPT -> g_pos, g_neg)
        final String code = String.format(Locale.ROOT,
                "double period = %.12g;\n"
                        + "double half = 0.5 * period;\n"
                        + "double alpha = (%.12g / 180.0) * half;\n"
                        + "double pulseW = 0.0005;\n"
                        + "double phase = time %% period;\n"
                        + "yOUT[0] = (phase >= alpha && phase < alpha + pulseW) ? 1.0 : 0.0;\n"
                        + "yOUT[1] = (phase >= half + alpha && phase < half + alpha + pulseW) ? 1.0 : 0.0;\n"
                        + "return yOUT;\n",
                1.0 / GRID_FREQ_HZ, firingAngleDeg);
        final CircuitModel.ComponentData script = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_SCRIPT.getTypeNumber(), "TRIAC_CTRL", 5, 40, ComponentTerminals.NORTH_SOUTH);
        script.setFamily("CONTROL");
        script.setUniqueObjectIdentifier(5);
        script.getParameters().put("sourceCode", code);
        script.setTerminalXLabels(new String[0]);
        script.setTerminalYLabels(new String[]{"g_pos", "g_neg"});
        model.addControlComponent(script);
        model.addControlComponent(gate("G_pos", 6, "T_pos", "g_pos", 15, 40));
        model.addControlComponent(gate("G_neg", 7, "T_neg", "g_neg", 15, 45));

        final List<String> sigs = List.of("M1.ia", "M1.Te", "M1.omega_m", "line", "motor_in");
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(2.5e-5)
                .simulationDuration(0.24)
                .signals(sigs)
                .build());
        assertTrue(res.isSuccess(), "TRIAC universal motor failed at alpha=" + firingAngleDeg + ": " + res.getErrorMessage());
        assertAllFinite(res, sigs);
        return res;
    }

    @Test
    void triacPhaseAngleControlProducesDiscontinuousCurrentAndSpeedControl() {
        final SimulationResult rFast = runTriacUniversalMotor(35.0);
        final SimulationResult rSlow = runTriacUniversalMotor(110.0);

        final int tail = (int) (rFast.getTimeArray().length * 0.75);
        final double wFast = meanTail(signal(rFast, "M1.omega_m"), tail);
        final double wSlow = meanTail(signal(rSlow, "M1.omega_m"), tail);
        final double iRmsFast = rmsTail(signal(rFast, "M1.ia"), tail);
        final double iRmsSlow = rmsTail(signal(rSlow, "M1.ia"), tail);

        assertTrue(wFast > 1.3 * wSlow,
                String.format("Firing angle 35 deg (%.1f rad/s) must run significantly faster than 110 deg (%.1f rad/s)",
                        wFast, wSlow));
        assertTrue(iRmsFast > 1.3 * iRmsSlow,
                String.format("Firing angle 35 deg (%.2f Arms) must draw more current than 110 deg (%.2f Arms)",
                        iRmsFast, iRmsSlow));

        // Verify discontinuous current at alpha = 110 deg (zero-current intervals present)
        final float[] iaSlow = signal(rSlow, "M1.ia");
        int zeroCount = 0;
        for (int i = tail; i < iaSlow.length; i++) {
            if (Math.abs(iaSlow[i]) < 0.02) {
                zeroCount++;
            }
        }
        assertTrue(zeroCount > (iaSlow.length - tail) * 0.10,
                "TRIAC drive at 110 deg must exhibit discontinuous zero-current intervals");
    }

    @Test
    void thermalScalingAndRollbackParity() {
        final double[] pCold = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        pCold[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_UNIVERSAL_AC;
        pCold[DcMachineParameters.INDEX_RA] = 3.0;
        pCold[DcMachineParameters.INDEX_RF] = 3.0;
        pCold[DcMachineParameters.INDEX_LA] = 0.02;
        pCold[DcMachineParameters.INDEX_LF] = 0.06;
        pCold[DcMachineParameters.INDEX_KM_OR_KF] = 0.08;
        final double[] pHot = pCold.clone();
        pHot[DcMachineParameters.INDEX_T_STATOR] = 125.0;
        pHot[DcMachineParameters.INDEX_T_ROTOR] = 125.0;

        final DcAndUniversalMachineModel mCold = DcMachineParameters.createModel(
                "Cold", pCold, false, false, SolverType.SOLVER_TRZ);
        final DcAndUniversalMachineModel mHot = DcMachineParameters.createModel(
                "Hot", pHot, false, false, SolverType.SOLVER_TRZ);
        assertTrue(mHot.getStatorResistance() > mCold.getStatorResistance() * 1.35,
                "Series winding resistance must scale upward at 125 degC");

        // Rollback snapshot parity
        final Object snap = mCold.captureSnapshot();
        mCold.commitStep(new double[]{3.0}, new double[]{200.0}, 5.0e-5, 0.0, 0.0, 0.0);
        final double teAfter = mCold.getSignalValue("Te");
        final double phiAfter = mCold.getSignalValue("phi_eff");
        mCold.restoreSnapshot(snap);
        mCold.commitStep(new double[]{3.0}, new double[]{200.0}, 5.0e-5, 0.0, 0.0, 0.0);
        assertEquals(teAfter, mCold.getSignalValue("Te"), 1.0e-12, "Rollback replay Te mismatch");
        assertEquals(phiAfter, mCold.getSignalValue("phi_eff"), 1.0e-12, "Rollback replay phi_eff mismatch");
    }
}
