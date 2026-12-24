/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.simulation;

import gecko.core.allg.SolverType;
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.datacontainer.DataContainerSimple;
import gecko.core.io.CircuitModel;
import gecko.core.signal.Cispr16Fft;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exports actual GeckoCIRCUITS simulation waveforms for the newly implemented
 * thermal, analog, EMC, and nonlinear-magnetics components to {@code target/cross-verify/traces.json} so
 * {@code scripts/verify_new_components.py} can independently cross-verify them
 * against {@code numpy}/{@code scipy} reference solvers.
 */
class CrossVerificationTraceExporterTest {

    private static int nextX = 100;

    private static CircuitModel.ComponentData comp(int type, String family, String name,
                                                   int orient, double[] params,
                                                   String[] xLabels, String[] yLabels) {
        int x = nextX;
        nextX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(type, name, x, 50, orient);
        c.setFamily(family);
        c.setRawParameters(params);
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 30000L + x);
        c.setTerminalXLabels(xLabels);
        c.setTerminalYLabels(yLabels);
        return c;
    }

    private static float[] signal(SimulationResult res, String name) {
        DataContainerGlobal dc = res.getDataContainer();
        for (int r = 0; r < dc.getRowLength(); r++) {
            if (name.equals(dc.getSignalName(r))) {
                int len = dc.getMaximumTimeIndex(r) + 1;
                float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    float v = dc.getValue(r, i);
                    assertTrue(Float.isFinite(v), "Non-finite " + name + " at " + i);
                    out[i] = v;
                }
                return out;
            }
        }
        fail("Missing signal: " + name);
        return new float[0];
    }

    private static String floatArrayJson(float[] arr) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.US, "%.8g", arr[i]));
        }
        return sb.append(']').toString();
    }

    private static String doubleArrayJson(double[] arr) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.US, "%.8g", arr[i]));
        }
        return sb.append(']').toString();
    }

    @Test
    void exportCrossVerificationTraces() throws IOException {
        Map<String, String> sections = new LinkedHashMap<>();

        // 1. Thermal Cauer step response
        {
            double dt = 1e-4, dur = 0.12, pW = 20.0, rth = 2.0, cth = 0.01, tAmb = 25.0;
            CircuitModel m = new CircuitModel();
            m.getThermalComponents().add(comp(41, "THERM", "Pv1", ComponentTerminals.WEST_EAST,
                    new double[]{SourceType.QUELLE_DC_NEW, pW}, new String[]{"0"}, new String[]{"Tj"}));
            m.getThermalComponents().add(comp(42, "THERM", "MOD1", ComponentTerminals.WEST_EAST,
                    new double[]{rth, cth, tAmb}, new String[]{"Tj"}, new String[]{"T_amb"}));
            m.getThermalComponents().add(comp(48, "THERM", "Tamb1", ComponentTerminals.NORTH_SOUTH,
                    new double[]{SourceType.QUELLE_DC_NEW, tAmb}, new String[]{"T_amb"}, new String[0]));
            m.getThermalComponents().add(comp(50, "THERM", "TH_GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));
            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder().circuitFile("cv_therm.ipes").circuitModel(m)
                            .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_TRZ)
                            .signals(List.of("Tj")).build());
            assertTrue(res.isSuccess(), res.getErrorMessage());
            float[] tj = signal(res, "Tj");
            double[] t = new double[tj.length];
            for (int i = 0; i < t.length; i++) t[i] = i * dt;
            sections.put("thermal_cauer", String.format(Locale.US,
                    "{\"power_w\":%.6g,\"rth\":%.6g,\"cth\":%.6g,\"t_amb\":%.6g,\"t\":%s,\"tj\":%s}",
                    pW, rth, cth, tAmb, doubleArrayJson(t), floatArrayJson(tj)));
        }

        // 2. Op-Amp inverting + single-pole AC + saturation clamp
        {
            double[] opP = new double[20];
            opP[0] = 1e7; opP[1] = 0.01; opP[4] = 1000.0; opP[5] = 100.0; opP[7] = 12.0; opP[8] = -12.0;
            CircuitModel mSat = new CircuitModel();
            mSat.getCircuitComponents().add(comp(4, "LK", "V1", ComponentTerminals.EAST_WEST,
                    new double[]{SourceType.QUELLE_DC_NEW, 5.0}, new String[]{"in"}, new String[]{"0"}));
            mSat.getCircuitComponents().add(comp(1, "LK", "Rin", ComponentTerminals.WEST_EAST,
                    new double[]{10_000.0}, new String[]{"in"}, new String[]{"inv"}));
            mSat.getCircuitComponents().add(comp(1, "LK", "Rf", ComponentTerminals.WEST_EAST,
                    new double[]{100_000.0}, new String[]{"inv"}, new String[]{"out"}));
            double[] satP = opP.clone(); satP[4] = 0.0; satP[5] = 1e5;
            mSat.getCircuitComponents().add(comp(22, "LK", "OP1", ComponentTerminals.WEST_EAST,
                    satP, new String[]{"0", "inv"}, new String[]{"out", "0"}));
            mSat.getCircuitComponents().add(comp(1, "LK", "RL", ComponentTerminals.WEST_EAST,
                    new double[]{10_000.0}, new String[]{"out"}, new String[]{"0"}));
            mSat.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));
            SimulationResult satRes = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder().circuitFile("cv_op_sat.ipes").circuitModel(mSat)
                            .stepWidth(1e-5).simulationDuration(1e-3).signals(List.of("out")).build());
            assertTrue(satRes.isSuccess(), satRes.getErrorMessage());
            float[] satOut = signal(satRes, "out");

            // Single-pole AC sweep (100 Hz, 11 kHz)
            double[] acFreqs = {100.0, 11_000.0};
            double[] acPeaks = new double[acFreqs.length];
            for (int fIdx = 0; fIdx < acFreqs.length; fIdx++) {
                double f = acFreqs[fIdx];
                double dt = 1.0 / (f * 100.0);
                double dur = 12.0 / f;
                double[] sinP = new double[25];
                sinP[0] = SourceType.QUELLE_SIN_NEW; sinP[1] = 0.2; sinP[2] = f; sinP[20] = 0.2;
                CircuitModel mAc = new CircuitModel();
                mAc.getCircuitComponents().add(comp(4, "LK", "V1", ComponentTerminals.EAST_WEST,
                        sinP, new String[]{"in"}, new String[]{"0"}));
                mAc.getCircuitComponents().add(comp(1, "LK", "R1", ComponentTerminals.WEST_EAST,
                        new double[]{10_000.0}, new String[]{"inv"}, new String[]{"0"}));
                mAc.getCircuitComponents().add(comp(1, "LK", "Rf", ComponentTerminals.WEST_EAST,
                        new double[]{90_000.0}, new String[]{"inv"}, new String[]{"out"}));
                mAc.getCircuitComponents().add(comp(22, "LK", "OP1", ComponentTerminals.WEST_EAST,
                        opP, new String[]{"in", "inv"}, new String[]{"out", "0"}));
                mAc.getCircuitComponents().add(comp(1, "LK", "RL", ComponentTerminals.WEST_EAST,
                        new double[]{10_000.0}, new String[]{"out"}, new String[]{"0"}));
                mAc.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                        new double[0], new String[]{"0"}, new String[0]));
                SimulationResult acRes = new HeadlessSimulationEngine().runSimulation(
                        SimulationConfig.builder().circuitFile("cv_op_ac.ipes").circuitModel(mAc)
                                .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_TRZ)
                                .signals(List.of("out")).build());
                assertTrue(acRes.isSuccess(), acRes.getErrorMessage());
                float[] out = signal(acRes, "out");
                double peak = 0.0;
                for (int i = out.length / 2; i < out.length; i++) peak = Math.max(peak, Math.abs(out[i]));
                acPeaks[fIdx] = peak;
            }
            sections.put("opamp", String.format(Locale.US,
                    "{\"u_min\":-12,\"u_max\":12,\"sat_out\":%s,\"ac_freqs\":%s,\"ac_peaks\":%s,\"v_amp\":0.2,\"av\":100,\"fp\":1000,\"g0_ideal\":10}",
                    floatArrayJson(satOut), doubleArrayJson(acFreqs), doubleArrayJson(acPeaks)));
        }

        // 3. LISN CISPR 16-1-2 impedance sweep
        {
            double[] freqs = {10e3, 150e3, 1e6, 10e6};
            double[] zMag = new double[freqs.length];
            for (int fIdx = 0; fIdx < freqs.length; fIdx++) {
                double f = freqs[fIdx];
                double dt = 1.0 / (f * 100.0);
                double dur = 12.0 / f;
                double[] sinP = new double[25];
                sinP[0] = SourceType.QUELLE_SIN_NEW; sinP[1] = 1.0; sinP[2] = f; sinP[20] = 1.0;
                CircuitModel m = new CircuitModel();
                m.getCircuitComponents().add(comp(13, "LK", "LISN1", ComponentTerminals.WEST_EAST,
                        new double[]{0.0}, new String[]{"0"}, new String[]{"eut"}));
                m.getCircuitComponents().add(comp(5, "LK", "I1", ComponentTerminals.WEST_EAST,
                        sinP, new String[]{"0"}, new String[]{"eut"}));
                m.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                        new double[0], new String[]{"0"}, new String[0]));
                SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                        SimulationConfig.builder().circuitFile("cv_lisn.ipes").circuitModel(m)
                                .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_TRZ)
                                .signals(List.of("eut")).build());
                assertTrue(res.isSuccess(), res.getErrorMessage());
                float[] eut = signal(res, "eut");
                double peak = 0.0;
                for (int i = (eut.length * 3) / 4; i < eut.length; i++) peak = Math.max(peak, Math.abs(eut[i]));
                zMag[fIdx] = peak;
            }
            sections.put("lisn_cispr16", String.format(Locale.US,
                    "{\"l_line\":5e-5,\"c_meas\":1e-7,\"r_meas\":50,\"freqs\":%s,\"z_mag\":%s}",
                    doubleArrayJson(freqs), doubleArrayJson(zMag)));
        }

        // 4. Nonlinear reluctance divider across all 4 curve families
        {
            double rm0 = 1000.0, rmAir = 500.0, phiSat = 1.5e-2, muRSat = 500.0;
            double[] mmfs = {5.0, 25.0, 120.0};
            String[] names = {"FROELICH", "TANH", "ARCTANGENT", "PIECEWISE_LINEAR"};
            StringBuilder curvesJson = new StringBuilder("{");
            for (int k = 0; k < names.length; k++) {
                double[] phiSolved = new double[mmfs.length];
                double[] fCoreSolved = new double[mmfs.length];
                for (int mIdx = 0; mIdx < mmfs.length; mIdx++) {
                    CircuitModel m = new CircuitModel();
                    m.getCircuitComponents().add(comp(26, "LK", "MMF1", ComponentTerminals.EAST_WEST,
                            new double[]{SourceType.QUELLE_DC_NEW, mmfs[mIdx]}, new String[]{"n1"}, new String[]{"0"}));
                    m.getCircuitComponents().add(comp(24, "LK", "Rm_air", ComponentTerminals.WEST_EAST,
                            new double[]{rmAir}, new String[]{"n1"}, new String[]{"n2"}));
                    m.getCircuitComponents().add(comp(52, "LK", "RmNL", ComponentTerminals.WEST_EAST,
                            new double[]{rm0, phiSat, (double) k, muRSat}, new String[]{"n2"}, new String[]{"0"}));
                    m.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                            new double[0], new String[]{"0"}, new String[0]));
                    SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                            SimulationConfig.builder().circuitFile("cv_rel.ipes").circuitModel(m)
                                    .stepWidth(1e-4).simulationDuration(1e-3).solverType(SolverType.SOLVER_BE)
                                    .signals(List.of("n2", "I(RmNL)")).build());
                    assertTrue(res.isSuccess(), res.getErrorMessage());
                    float[] n2 = signal(res, "n2");
                    float[] phi = signal(res, "I(RmNL)");
                    fCoreSolved[mIdx] = Math.abs(n2[n2.length - 1]);
                    phiSolved[mIdx] = Math.abs(phi[phi.length - 1]);
                }
                if (k > 0) curvesJson.append(',');
                curvesJson.append(String.format(Locale.US, "\"%s\":{\"phi\":%s,\"f_core\":%s}",
                        names[k], doubleArrayJson(phiSolved), doubleArrayJson(fCoreSolved)));
            }
            curvesJson.append('}');
            sections.put("nonlin_rel", String.format(Locale.US,
                    "{\"rm0\":%.6g,\"rm_air\":%.6g,\"phi_sat\":%.6g,\"mu_r_sat\":%.6g,\"mmfs\":%s,\"curves\":%s}",
                    rm0, rmAir, phiSat, muRSat, doubleArrayJson(mmfs), curvesJson));
        }

        // 5. Closed-loop electro-thermal feedback on schematic TH_PvCHIP
        {
            double vDc = 10.0, r0 = 5.0, alpha = 0.005, rth = 2.0, cth = 2e-3, tAmb = 25.0;
            double dt = 1e-4, dur = 0.08;
            CircuitModel m = new CircuitModel();
            CircuitModel.ComponentData u1 = comp(4, "LK", "U_fb", ComponentTerminals.EAST_WEST,
                    new double[]{SourceType.QUELLE_DC_NEW, vDc}, new String[]{"vin"}, new String[]{"0"});
            m.getCircuitComponents().add(u1);
            CircuitModel.ComponentData rHot = comp(1, "LK", "R_hot", ComponentTerminals.WEST_EAST,
                    new double[]{r0}, new String[]{"vin"}, new String[]{"0"});
            rHot.setUniqueObjectIdentifier(81001L);
            m.getCircuitComponents().add(rHot);
            m.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));

            CircuitModel.ComponentData pv = comp(41, "THERM", "Pv_hot", ComponentTerminals.WEST_EAST,
                    new double[]{403.0, 0.0, alpha, tAmb}, new String[]{"0"}, new String[]{"Tj"});
            pv.setCoupledReferenceID(81001L);
            pv.setParameterStrings(new String[]{"/R_hot"});
            m.getThermalComponents().add(pv);
            m.getThermalComponents().add(comp(42, "THERM", "MOD_hot", ComponentTerminals.WEST_EAST,
                    new double[]{rth, cth, tAmb}, new String[]{"Tj"}, new String[]{"T_amb"}));
            m.getThermalComponents().add(comp(48, "THERM", "Tamb_hot", ComponentTerminals.NORTH_SOUTH,
                    new double[]{SourceType.QUELLE_DC_NEW, tAmb}, new String[]{"T_amb"}, new String[0]));
            m.getThermalComponents().add(comp(50, "THERM", "TH_GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));

            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder().circuitFile("cv_therm_fb.ipes").circuitModel(m)
                            .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_BE)
                            .signals(List.of("Tj")).build());
            assertTrue(res.isSuccess(), res.getErrorMessage());
            float[] tj = signal(res, "Tj");
            double[] t = new double[tj.length];
            for (int i = 0; i < t.length; i++) t[i] = i * dt;
            sections.put("thermal_feedback", String.format(Locale.US,
                    "{\"v_dc\":%.6g,\"r0\":%.6g,\"alpha\":%.6g,\"rth\":%.6g,\"cth\":%.6g,\"t_amb\":%.6g,\"t\":%s,\"tj\":%s}",
                    vDc, r0, alpha, rth, cth, tAmb, doubleArrayJson(t), floatArrayJson(tj)));
        }

        // 6. Shared-core two-winding REL_INDUCTOR transformer
        {
            double rm = 100.0, rLoad = 10.0, vPeak = 100.0, freq = 50.0, dt = 5e-5, dur = 0.1;
            int n1 = 20, n2 = 10;
            CircuitModel m = new CircuitModel();
            double[] sinP = new double[25];
            sinP[0] = SourceType.QUELLE_SIN_NEW; sinP[1] = vPeak; sinP[2] = freq; sinP[20] = vPeak;
            m.getCircuitComponents().add(comp(4, "LK", "U_ac", ComponentTerminals.EAST_WEST,
                    sinP, new String[]{"vp"}, new String[]{"0"}));
            CircuitModel.ComponentData lPri = comp(25, "LK", "L_pri", ComponentTerminals.WEST_EAST,
                    new double[]{1e-3, 0.0, (double) n1}, new String[]{"vp"}, new String[]{"0"});
            lPri.setParameterStrings(new String[]{"/Rm_xfmr"});
            m.getCircuitComponents().add(lPri);
            CircuitModel.ComponentData lSec = comp(25, "LK", "L_sec", ComponentTerminals.WEST_EAST,
                    new double[]{1e-3, 0.0, (double) n2}, new String[]{"vs"}, new String[]{"0"});
            lSec.setParameterStrings(new String[]{"/Rm_xfmr"});
            m.getCircuitComponents().add(lSec);
            m.getCircuitComponents().add(comp(1, "LK", "R_load", ComponentTerminals.WEST_EAST,
                    new double[]{rLoad}, new String[]{"vs"}, new String[]{"0"}));
            m.getCircuitComponents().add(comp(24, "LK", "Rm_xfmr", ComponentTerminals.WEST_EAST,
                    new double[]{rm}, new String[]{"mag_x"}, new String[]{"0"}));
            m.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));

            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder().circuitFile("cv_xfmr.ipes").circuitModel(m)
                            .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_TRZ)
                            .signals(List.of("vp", "vs", "I(U_ac)", "I(R_load)")).build());
            assertTrue(res.isSuccess(), res.getErrorMessage());
            float[] vp = signal(res, "vp");
            float[] vs = signal(res, "vs");
            float[] ip = signal(res, "I(U_ac)");
            float[] is = signal(res, "I(R_load)");
            sections.put("shared_core_transformer", String.format(Locale.US,
                    "{\"rm\":%.6g,\"n1\":%d,\"n2\":%d,\"leakage\":1e-3,\"r_load\":%.6g,\"v_peak\":%.6g,\"freq\":%.6g,\"dt\":%.6g,\"vp\":%s,\"vs\":%s,\"ip\":%s,\"is\":%s}",
                    rm, n1, n2, rLoad, vPeak, freq, dt,
                    floatArrayJson(vp), floatArrayJson(vs), floatArrayJson(ip), floatArrayJson(is)));
        }

        // 7. Op-Amp explicit slew-rate limiting step response
        {
            double slewRate = 5e5, vStep = 10.0, dt = 2e-7, dur = 4e-5;
            CircuitModel m = new CircuitModel();
            m.getCircuitComponents().add(comp(4, "LK", "V_step", ComponentTerminals.EAST_WEST,
                    new double[]{SourceType.QUELLE_DC_NEW, vStep}, new String[]{"vin"}, new String[]{"0"}));
            double[] opP = new double[20];
            opP[0] = 1e7; opP[1] = 0.05; opP[4] = 0.0; opP[5] = 1e5; opP[6] = slewRate; opP[7] = 12.0; opP[8] = -12.0;
            CircuitModel.ComponentData op = comp(22, "LK", "OP_sr", ComponentTerminals.WEST_EAST,
                    opP, new String[]{"vin", "vout"}, new String[]{"vout", "0"});
            op.setParameter("param6", slewRate);
            m.getCircuitComponents().add(op);
            m.getCircuitComponents().add(comp(1, "LK", "RL", ComponentTerminals.WEST_EAST,
                    new double[]{10_000.0}, new String[]{"vout"}, new String[]{"0"}));
            m.getCircuitComponents().add(comp(31, "LK", "GND", ComponentTerminals.NORTH_SOUTH,
                    new double[0], new String[]{"0"}, new String[0]));

            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder().circuitFile("cv_op_slew.ipes").circuitModel(m)
                            .stepWidth(dt).simulationDuration(dur).solverType(SolverType.SOLVER_BE)
                            .signals(List.of("vout")).build());
            assertTrue(res.isSuccess(), res.getErrorMessage());
            float[] vOut = signal(res, "vout");
            double[] t = new double[vOut.length];
            for (int i = 0; i < t.length; i++) t[i] = i * dt;
            sections.put("opamp_slew", String.format(Locale.US,
                    "{\"slew_rate\":%.6g,\"v_step\":%.6g,\"t\":%s,\"v_out\":%s}",
                    slewRate, vStep, doubleArrayJson(t), floatArrayJson(vOut)));
        }

        // 8. Cispr16Fft two-tone spectrum (rectangular & Blackman)
        {
            double sampleRate = 2_048_000.0;
            double f1 = 150_000.0, a1 = 1.0, f2 = 450_000.0, a2 = 0.25;
            int nTotal = 2050;
            DataContainerSimple cRect = DataContainerSimple.fabricConstantDtTimeSeries(1, nTotal);
            DataContainerSimple cBm = DataContainerSimple.fabricConstantDtTimeSeries(1, nTotal);
            double dt = 1.0 / sampleRate;
            for (int i = 0; i < nTotal; i++) {
                float v = (float) (a1 * Math.sin(2.0 * Math.PI * f1 * i * dt)
                        + a2 * Math.sin(2.0 * Math.PI * f2 * i * dt));
                cRect.insertValuesAtEnd(new float[]{v}, i * dt);
                cBm.insertValuesAtEnd(new float[]{v}, i * dt);
            }
            Cispr16Fft fftRect = new Cispr16Fft(cRect, false);
            Cispr16Fft fftBm = new Cispr16Fft(cBm, true);

            // Non-coherent tone pair to genuinely exercise Blackman sidelobe suppression
            double fLeak = 150_500.0;
            int nLeak = 4098;
            DataContainerSimple cLeakRect = DataContainerSimple.fabricConstantDtTimeSeries(1, nLeak);
            DataContainerSimple cLeakBm = DataContainerSimple.fabricConstantDtTimeSeries(1, nLeak);
            for (int i = 0; i < nLeak; i++) {
                float v = (float) (a1 * Math.sin(2.0 * Math.PI * fLeak * i * dt)
                        + a2 * Math.sin(2.0 * Math.PI * f2 * i * dt));
                cLeakRect.insertValuesAtEnd(new float[]{v}, i * dt);
                cLeakBm.insertValuesAtEnd(new float[]{v}, i * dt);
            }
            Cispr16Fft fftLeakRect = new Cispr16Fft(cLeakRect, false);
            Cispr16Fft fftLeakBm = new Cispr16Fft(cLeakBm, true);

            sections.put("cispr16_fft", String.format(Locale.US,
                    "{\"sample_rate\":%.6g,\"f1\":%.6g,\"a1\":%.6g,\"f2\":%.6g,\"a2\":%.6g,\"resampled_n\":%d,\"base_frequency\":%.8g,\"rect_mag\":%s,\"bm_mag\":%s,\"leakage_base_frequency\":%.8g,\"leakage_rect_mag\":%s,\"leakage_bm_mag\":%s}",
                    sampleRate, f1, a1, f2, a2, fftRect._resampledN, fftRect.baseFrequency,
                    floatArrayJson(fftRect._magnitudes), floatArrayJson(fftBm._magnitudes),
                    fftLeakRect.baseFrequency,
                    floatArrayJson(fftLeakRect._magnitudes), floatArrayJson(fftLeakBm._magnitudes)));
        }

        StringBuilder json = new StringBuilder("{\n");
        int idx = 0;
        for (Map.Entry<String, String> e : sections.entrySet()) {
            if (idx++ > 0) json.append(",\n");
            json.append("  \"").append(e.getKey()).append("\": ").append(e.getValue());
        }
        json.append("\n}\n");

        Path outPath = Paths.get("target/cross-verify/traces.json");
        Files.createDirectories(outPath.getParent());
        Files.writeString(outPath, json.toString(), StandardCharsets.UTF_8);
        assertTrue(Files.exists(outPath) && Files.size(outPath) > 100);
    }
}
