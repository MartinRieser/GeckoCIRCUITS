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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exports GeckoCIRCUITS motor-drive simulation traces for independent
 * Python/SciPy ODE cross-verification ({@code scripts/verify_motor_drives.py}).
 */
class MotorCrossVerificationTraceExporterTest {

    private static CircuitModel.ComponentData sineSource(final String name, final long uid,
                                                         final double amp, final double freq,
                                                         final double phaseDeg,
                                                         final String nodeP, final String nodeN,
                                                         final int x) {
        final CircuitModel.ComponentData src = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        src.setUniqueObjectIdentifier(uid);
        src.setTerminalXLabels(new String[]{nodeP});
        src.setTerminalYLabels(new String[]{nodeN});
        src.setRawParameters(new double[]{SourceType.QUELLE_SIN, amp, freq, 0.0, phaseDeg});
        return src;
    }

    private static CircuitModel.ComponentData motor(final String name, final long uid,
                                                    final double[] params) {
        final CircuitModel.ComponentData m = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), name, 40, 20, ComponentTerminals.NORTH_SOUTH);
        m.setUniqueObjectIdentifier(uid);
        m.setTerminalXLabels(new String[]{"U", "V", "W"});
        m.setTerminalYLabels(new String[0]);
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

    private static String toJsonArray(final float[] arr, final int stride) {
        final StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (int i = 0; i < arr.length; i += stride) {
            if (!first) sb.append(',');
            first = false;
            sb.append(String.format(Locale.ROOT, "%.9g", arr[i]));
        }
        return sb.append(']').toString();
    }

    private static String toJsonArray(final double[] arr, final int stride) {
        final StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (int i = 0; i < arr.length; i += stride) {
            if (!first) sb.append(',');
            first = false;
            sb.append(String.format(Locale.ROOT, "%.9g", arr[i]));
        }
        return sb.append(']').toString();
    }

    private static String exportCase(final String label, final double rs, final double ld, final double lq,
                                     final double psiM, final int polePairs, final double inertia,
                                     final double friction, final double tLoad,
                                     final double vPeak, final double fElec,
                                     final double omega0, final double theta0,
                                     final double dt, final double duration, final int stride) {
        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = rs;
        p[PmsmParameters.INDEX_LD] = ld;
        p[PmsmParameters.INDEX_LQ] = lq;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = psiM;
        p[PmsmParameters.INDEX_POLE_PAIRS] = polePairs;
        p[PmsmParameters.INDEX_INERTIA] = inertia;
        p[PmsmParameters.INDEX_FRICTION] = friction;
        p[PmsmParameters.INDEX_LOAD_TORQUE] = tLoad;
        p[PmsmParameters.INDEX_OMEGA0] = omega0;
        p[PmsmParameters.INDEX_THETA0] = theta0;

        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(sineSource("Va", 1, vPeak, fElec, 0.0, "U", "0", 10));
        model.addCircuitComponent(sineSource("Vb", 2, vPeak, fElec, 120.0, "V", "0", 15));
        model.addCircuitComponent(sineSource("Vc", 3, vPeak, fElec, -120.0, "W", "0", 20));
        model.addCircuitComponent(motor("M1", 4, p));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("M1.id", "M1.iq", "M1.Te", "M1.omega_m", "M1.P_elec", "M1.P_mech", "M1.P_cu"))
                .build());
        assertTrue(res.isSuccess(), label + " failed: " + res.getErrorMessage());

        final double[] t = res.getTimeArray();
        return String.format(Locale.ROOT,
                "\"%s\":{\"rs\":%.12g,\"ld\":%.12g,\"lq\":%.12g,\"psi_m\":%.12g,\"p\":%d,"
                        + "\"j\":%.12g,\"b\":%.12g,\"t_load\":%.12g,\"v_peak\":%.12g,\"f_elec\":%.12g,"
                        + "\"omega0\":%.12g,\"theta0\":%.12g,\"dt\":%.12g,"
                        + "\"t\":%s,\"id\":%s,\"iq\":%s,\"Te\":%s,\"omega_m\":%s,"
                        + "\"P_elec\":%s,\"P_mech\":%s,\"P_cu\":%s}",
                label, rs, ld, lq, psiM, polePairs, inertia, friction, tLoad, vPeak, fElec,
                omega0, theta0, dt,
                toJsonArray(t, stride),
                toJsonArray(signal(res, "M1.id"), stride),
                toJsonArray(signal(res, "M1.iq"), stride),
                toJsonArray(signal(res, "M1.Te"), stride),
                toJsonArray(signal(res, "M1.omega_m"), stride),
                toJsonArray(signal(res, "M1.P_elec"), stride),
                toJsonArray(signal(res, "M1.P_mech"), stride),
                toJsonArray(signal(res, "M1.P_cu"), stride));
    }

    @Test
    void exportMotorCrossVerificationTraces() throws Exception {
        final String spmsm = exportCase("spmsm", 0.5, 0.002, 0.002, 0.15, 2, 0.002, 0.001, 0.0,
                60.0, 50.0, 100.0, 0.0, 2e-5, 0.04, 5);
        final String ipmsm = exportCase("ipmsm", 0.4, 0.002, 0.004, 0.12, 2, 0.003, 0.001, 0.0,
                70.0, 50.0, 120.0, 0.0, 2e-5, 0.04, 5);
        final String synrm = exportCase("synrm", 0.8, 0.010, 0.002, 0.0, 2, 0.004, 0.001, 0.0,
                80.0, 50.0, 150.0, 0.0, 2e-5, 0.04, 5);

        // Open-circuit BLDC trapezoidal back-EMF waveform (locked at fixed speed via huge inertia)
        final double[] bldcP = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        bldcP[PmsmParameters.INDEX_RS] = 1.0;
        bldcP[PmsmParameters.INDEX_LD] = 0.001;
        bldcP[PmsmParameters.INDEX_LQ] = 0.001;
        bldcP[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.10;
        bldcP[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        bldcP[PmsmParameters.INDEX_INERTIA] = 1.0e6;
        bldcP[PmsmParameters.INDEX_OMEGA0] = 100.0; // omega_e = 200 rad/s
        bldcP[PmsmParameters.INDEX_BEMF_MODE] = BackEmfProfile.Mode.TRAPEZOIDAL_BLDC.getCode();

        final CircuitModel bldcModel = new CircuitModel();
        bldcModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "Ra", 10, 10, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(10);
            setTerminalXLabels(new String[]{"U"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(new double[]{1.0e6});
        }});
        bldcModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "Rb", 15, 10, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(11);
            setTerminalXLabels(new String[]{"V"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(new double[]{1.0e6});
        }});
        bldcModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "Rc", 20, 10, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(12);
            setTerminalXLabels(new String[]{"W"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(new double[]{1.0e6});
        }});
        bldcModel.addCircuitComponent(motor("M_BLDC", 13, bldcP));

        final SimulationResult bldcRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(bldcModel)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5e-5)
                .simulationDuration(0.035)
                .signals(List.of("U", "V", "W", "M_BLDC.theta_e"))
                .build());
        assertTrue(bldcRes.isSuccess(), "BLDC failed: " + bldcRes.getErrorMessage());

        final String bldc = String.format(Locale.ROOT,
                "\"bldc\":{\"psi_m\":0.10,\"omega_e\":200.0,\"t\":%s,\"u\":%s,\"v\":%s,\"w\":%s,\"theta_e\":%s}",
                toJsonArray(bldcRes.getTimeArray(), 2),
                toJsonArray(signal(bldcRes, "U"), 2),
                toJsonArray(signal(bldcRes, "V"), 2),
                toJsonArray(signal(bldcRes, "W"), 2),
                toJsonArray(signal(bldcRes, "M_BLDC.theta_e"), 2));

        // 3-phase squirrel-cage induction motor free-run DOL startup trace
        final double imRs = 1.2;
        final double imLls = 0.008;
        final double imLm = 0.15;
        final double imRr = 1.0;
        final double imLlr = 0.008;
        final int imP = 2;
        final double imJ = 0.02;
        final double imB = 0.001;
        final double imVpk = 230.0 * Math.sqrt(2.0);
        final double imFreq = 50.0;
        final double[] imParams = new double[InductionMachineParameters.MIN_ARRAY_LENGTH];
        imParams[InductionMachineParameters.INDEX_RS] = imRs;
        imParams[InductionMachineParameters.INDEX_LLS] = imLls;
        imParams[InductionMachineParameters.INDEX_LM] = imLm;
        imParams[InductionMachineParameters.INDEX_RR] = imRr;
        imParams[InductionMachineParameters.INDEX_LLR] = imLlr;
        imParams[InductionMachineParameters.INDEX_POLE_PAIRS] = imP;
        imParams[InductionMachineParameters.INDEX_INERTIA] = imJ;
        imParams[InductionMachineParameters.INDEX_FRICTION] = imB;

        final CircuitModel imModel = new CircuitModel();
        imModel.addCircuitComponent(sineSource("Va", 20, imVpk, imFreq, 0.0, "U", "0", 10));
        imModel.addCircuitComponent(sineSource("Vb", 21, imVpk, imFreq, 120.0, "V", "0", 15));
        imModel.addCircuitComponent(sineSource("Vc", 22, imVpk, imFreq, -120.0, "W", "0", 20));
        imModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_IMA.getTypeNumber(), "IM1", 40, 20, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(23);
            setTerminalXLabels(new String[]{"U", "V", "W"});
            setTerminalYLabels(new String[0]);
            setRawParameters(imParams);
        }});

        final SimulationResult imRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(imModel)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5e-5)
                .simulationDuration(0.15)
                .signals(List.of("IM1.ialpha", "IM1.ibeta", "IM1.Te", "IM1.omega_m", "IM1.P_elec", "IM1.P_mech", "IM1.P_cu"))
                .build());
        assertTrue(imRes.isSuccess(), "IM failed: " + imRes.getErrorMessage());

        final String imCage = String.format(Locale.ROOT,
                "\"im_cage\":{\"rs\":%.12g,\"lls\":%.12g,\"lm\":%.12g,\"rr\":%.12g,\"llr\":%.12g,\"p\":%d,"
                        + "\"j\":%.12g,\"b\":%.12g,\"v_peak\":%.12g,\"f_elec\":%.12g,"
                        + "\"t\":%s,\"ialpha\":%s,\"ibeta\":%s,\"Te\":%s,\"omega_m\":%s,"
                        + "\"P_elec\":%s,\"P_mech\":%s,\"P_cu\":%s}",
                imRs, imLls, imLm, imRr, imLlr, imP, imJ, imB, imVpk, imFreq,
                toJsonArray(imRes.getTimeArray(), 5),
                toJsonArray(signal(imRes, "IM1.ialpha"), 5),
                toJsonArray(signal(imRes, "IM1.ibeta"), 5),
                toJsonArray(signal(imRes, "IM1.Te"), 5),
                toJsonArray(signal(imRes, "IM1.omega_m"), 5),
                toJsonArray(signal(imRes, "IM1.P_elec"), 5),
                toJsonArray(signal(imRes, "IM1.P_mech"), 5),
                toJsonArray(signal(imRes, "IM1.P_cu"), 5));

        // PM DC startup trace (with brush drop)
        final double dcV = 24.0;
        final double dcRa = 0.8;
        final double dcLa = 0.002;
        final double dcKm = 0.12;
        final double dcVbr = 1.0;
        final double dcIeps = 0.05;
        final double dcJ = 0.0005;
        final double dcB = 0.0005;
        final double dcTload = 0.4;
        final double[] pmDcP = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        pmDcP[DcMachineParameters.INDEX_RA] = dcRa;
        pmDcP[DcMachineParameters.INDEX_LA] = dcLa;
        pmDcP[DcMachineParameters.INDEX_KM_OR_KF] = dcKm;
        pmDcP[DcMachineParameters.INDEX_V_BRUSH] = dcVbr;
        pmDcP[DcMachineParameters.INDEX_I_BRUSH_EPS] = dcIeps;
        pmDcP[DcMachineParameters.INDEX_INERTIA] = dcJ;
        pmDcP[DcMachineParameters.INDEX_FRICTION] = dcB;
        pmDcP[DcMachineParameters.INDEX_LOAD_TORQUE] = dcTload;

        final CircuitModel pmDcModel = new CircuitModel();
        pmDcModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 20, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(30);
            setTerminalXLabels(new String[]{"a1"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(new double[]{SourceType.QUELLE_DC, dcV, 0.0, 0.0, 0.0});
        }});
        pmDcModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PERM.getTypeNumber(), "MPM", 30, 20, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(31);
            setTerminalXLabels(new String[]{"a1"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(pmDcP);
        }});
        final SimulationResult pmDcRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(pmDcModel).solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5e-5).simulationDuration(0.15)
                .signals(List.of("MPM.ia", "MPM.Te", "MPM.omega_m"))
                .build());
        assertTrue(pmDcRes.isSuccess(), "PM DC failed: " + pmDcRes.getErrorMessage());

        final String pmDc = String.format(Locale.ROOT,
                "\"pm_dc\":{\"v_dc\":%.12g,\"ra\":%.12g,\"la\":%.12g,\"km\":%.12g,"
                        + "\"v_brush\":%.12g,\"i_eps\":%.12g,\"j\":%.12g,\"b\":%.12g,\"t_load\":%.12g,"
                        + "\"t\":%s,\"ia\":%s,\"Te\":%s,\"omega_m\":%s}",
                dcV, dcRa, dcLa, dcKm, dcVbr, dcIeps, dcJ, dcB, dcTload,
                toJsonArray(pmDcRes.getTimeArray(), 4),
                toJsonArray(signal(pmDcRes, "MPM.ia"), 4),
                toJsonArray(signal(pmDcRes, "MPM.Te"), 4),
                toJsonArray(signal(pmDcRes, "MPM.omega_m"), 4));

        // Universal AC 50 Hz startup trace (Froelich saturation + brush drop)
        final double uVpk = 230.0 * Math.sqrt(2.0);
        final double uFreq = 50.0;
        final double uRa = 3.5;
        final double uLa = 0.025;
        final double uKf = 0.08;
        final double uRf = 4.0;
        final double uLf = 0.08;
        final double uIsat = 4.0;
        final double uSigma = 0.10;
        final double uVbr = 2.0;
        final double uIeps = 0.05;
        final double uJ = 0.0005;
        final double uB = 0.0002;
        final double[] uP = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        uP[DcMachineParameters.INDEX_EXCITATION_MODE] = DcMachineParameters.MODE_UNIVERSAL_AC;
        uP[DcMachineParameters.INDEX_RA] = uRa;
        uP[DcMachineParameters.INDEX_LA] = uLa;
        uP[DcMachineParameters.INDEX_KM_OR_KF] = uKf;
        uP[DcMachineParameters.INDEX_RF] = uRf;
        uP[DcMachineParameters.INDEX_LF] = uLf;
        uP[DcMachineParameters.INDEX_SAT_CURVE] = DcMachineParameters.SAT_FROELICH;
        uP[DcMachineParameters.INDEX_I_SAT] = uIsat;
        uP[DcMachineParameters.INDEX_FIELD_LEAKAGE_FRAC] = uSigma;
        uP[DcMachineParameters.INDEX_V_BRUSH] = uVbr;
        uP[DcMachineParameters.INDEX_I_BRUSH_EPS] = uIeps;
        uP[DcMachineParameters.INDEX_INERTIA] = uJ;
        uP[DcMachineParameters.INDEX_FRICTION] = uB;

        final CircuitModel uModel = new CircuitModel();
        uModel.addCircuitComponent(sineSource("Vac", 40, uVpk, uFreq, 0.0, "a1", "0", 10));
        uModel.addCircuitComponent(new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR.getTypeNumber(), "MU", 30, 20, ComponentTerminals.NORTH_SOUTH) {{
            setUniqueObjectIdentifier(41);
            setTerminalXLabels(new String[]{"a1"});
            setTerminalYLabels(new String[]{"0"});
            setRawParameters(uP);
        }});
        final SimulationResult uRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(uModel).solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5e-5).simulationDuration(0.12)
                .signals(List.of("MU.ia", "MU.Te", "MU.omega_m"))
                .build());
        assertTrue(uRes.isSuccess(), "Universal AC failed: " + uRes.getErrorMessage());

        final String universalAc = String.format(Locale.ROOT,
                "\"universal_ac\":{\"v_peak\":%.12g,\"f_elec\":%.12g,\"ra\":%.12g,\"la\":%.12g,\"kf\":%.12g,"
                        + "\"rf\":%.12g,\"lf\":%.12g,\"i_sat\":%.12g,\"sigma\":%.12g,"
                        + "\"v_brush\":%.12g,\"i_eps\":%.12g,\"j\":%.12g,\"b\":%.12g,"
                        + "\"t\":%s,\"ia\":%s,\"Te\":%s,\"omega_m\":%s}",
                uVpk, uFreq, uRa, uLa, uKf, uRf, uLf, uIsat, uSigma, uVbr, uIeps, uJ, uB,
                toJsonArray(uRes.getTimeArray(), 4),
                toJsonArray(signal(uRes, "MU.ia"), 4),
                toJsonArray(signal(uRes, "MU.Te"), 4),
                toJsonArray(signal(uRes, "MU.omega_m"), 4));

        final String json = "{" + spmsm + "," + ipmsm + "," + synrm + "," + bldc + "," + imCage
                + "," + pmDc + "," + universalAc + "}\n";
        final Path out = Path.of("target", "cross-verify", "motor_traces.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json, StandardCharsets.UTF_8);
        assertTrue(Files.size(out) > 1000);
    }
}
