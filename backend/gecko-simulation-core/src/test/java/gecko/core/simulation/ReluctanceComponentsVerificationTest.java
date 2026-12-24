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
import gecko.core.io.CircuitModel;
import gecko.core.magnetic.NonlinearReluctance;
import gecko.core.magnetic.NonlinearReluctance.CurveKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier 1 analytical verification and Tier 3 plausibility checks for magnetic
 * reluctance elements: {@code REL_INDUCTOR} (25) and {@code NONLIN_REL} (52).
 */
class ReluctanceComponentsVerificationTest {

    private static int nextX = 100;

    private static CircuitModel.ComponentData elem(int type, String name, double[] params,
                                                   String n1, String n2) {
        int x = nextX;
        nextX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                type, name, x, 50, ComponentTerminals.WEST_EAST);
        c.setRawParameters(params);
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 20000L + x);
        c.setTerminalXLabels(new String[]{n1});
        c.setTerminalYLabels(new String[]{n2});
        return c;
    }

    private static void addGnd(CircuitModel model) {
        CircuitModel.ComponentData g = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 900, 50,
                ComponentTerminals.NORTH_SOUTH);
        g.setTerminalXLabels(new String[]{"0"});
        model.getCircuitComponents().add(g);
    }

    private static float[] extract(SimulationResult res, String signal) {
        DataContainerGlobal dc = res.getDataContainer();
        assertNotNull(dc);
        for (int r = 0; r < dc.getRowLength(); r++) {
            if (signal.equals(dc.getSignalName(r))) {
                int len = dc.getMaximumTimeIndex(r) + 1;
                float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    float v = dc.getValue(r, i);
                    assertTrue(Float.isFinite(v), "Non-finite " + signal + " at step " + i);
                    out[i] = v;
                }
                return out;
            }
        }
        fail("Signal not found: " + signal);
        return new float[0];
    }

    @Test
    void relInductorStandaloneMatchesRlTimeConstant() {
        final double vDc = 10.0;
        final double r = 10.0;
        final double l = 0.01; // tau = 1 ms
        final double tau = l / r;
        final double dt = 1e-5;
        final double duration = 6e-3;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData src = elem(CircuitTypCore.LK_U.getTypeNumber(), "U1",
                new double[]{SourceType.QUELLE_DC_NEW, vDc}, "in", "0");
        src.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(src);
        model.getCircuitComponents().add(elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "Lrel1",
                new double[]{l, 0.0, 20.0}, "in", "mid"));
        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R1",
                new double[]{r}, "mid", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("rel_l_rl.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("mid", "I(Lrel1)"))
                        .build());
        assertTrue(res.isSuccess(), "REL_INDUCTOR RL test failed: " + res.getErrorMessage());

        float[] iArr = extract(res, "I(Lrel1)");
        int idx1Tau = Math.min(iArr.length - 1, (int) Math.round(tau / dt));
        double expected1Tau = (vDc / r) * (1.0 - Math.exp(-1.0));
        assertEquals(expected1Tau, Math.abs(iArr[idx1Tau]), 0.01, "i(tau) must match 63.21%");
        assertEquals(vDc / r, Math.abs(iArr[iArr.length - 1]), 0.005, "i(6*tau) must match V/R");
    }

    @Test
    void nonlinRelAllFourCurvesMatchExactAnalyticalFlux() {
        final double rm0 = 1000.0;        // P0 = 1e-3 H
        final double rmAir = 500.0;       // series air-gap reluctance
        final double phiSat = 1.5e-2;     // 15 mWb
        final double muRSat = 500.0;
        final double[] mmfDrives = {5.0, 25.0, 120.0}; // linear, knee, deep saturation
        final CurveKind[] kinds = {
                CurveKind.FROELICH, CurveKind.TANH, CurveKind.ARCTANGENT, CurveKind.PIECEWISE_LINEAR
        };

        for (int k = 0; k < kinds.length; k++) {
            final NonlinearReluctance refModel = NonlinearReluctance.of(kinds[k], 1.0 / rm0, phiSat, muRSat);
            double prevPhi = -1.0;

            for (double fSrc : mmfDrives) {
                CircuitModel model = new CircuitModel();
                CircuitModel.ComponentData mmf = elem(CircuitTypCore.REL_MMF.getTypeNumber(), "MMF1",
                        new double[]{SourceType.QUELLE_DC_NEW, fSrc}, "n1", "0");
                mmf.setOrientation(ComponentTerminals.EAST_WEST);
                model.getCircuitComponents().add(mmf);
                model.getCircuitComponents().add(elem(CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_air",
                        new double[]{rmAir}, "n1", "n2"));
                model.getCircuitComponents().add(elem(CircuitTypCore.NONLIN_REL.getTypeNumber(), "RmNL",
                        new double[]{rm0, phiSat, (double) k, muRSat}, "n2", "0"));
                addGnd(model);

                SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                        SimulationConfig.builder()
                                .circuitFile("nonlin_rel_" + kinds[k] + ".ipes")
                                .circuitModel(model)
                                .stepWidth(1e-4)
                                .simulationDuration(1e-3)
                                .solverType(SolverType.SOLVER_BE)
                                .signals(List.of("n2", "I(RmNL)"))
                                .build());
                assertTrue(res.isSuccess(), "NONLIN_REL failed for " + kinds[k] + " F=" + fSrc
                        + ": " + res.getErrorMessage());

                float[] n2 = extract(res, "n2");
                float[] fluxArr = extract(res, "I(RmNL)");
                double fCore = Math.abs(n2[n2.length - 1]);
                double phiSolved = Math.abs(fluxArr[fluxArr.length - 1]);

                // Exact constitutive relation: Phi == refModel.flux(F_core)
                double expectedPhi = refModel.flux(fCore);
                assertEquals(expectedPhi, phiSolved, 1e-4 * Math.max(1e-6, expectedPhi),
                        "Flux mismatch for " + kinds[k] + " at F=" + fSrc);

                // Exact KVL in magnetic domain: F_source == F_core + Phi * Rm_air
                assertEquals(fSrc, fCore + phiSolved * rmAir, 1e-3 * fSrc,
                        "MMF conservation mismatch for " + kinds[k] + " at F=" + fSrc);

                // Tier 3 plausibility: strict monotonicity & smooth saturation ceiling
                assertTrue(phiSolved > prevPhi, "Phi(F) must be strictly increasing for " + kinds[k]);
                if (kinds[k] != CurveKind.PIECEWISE_LINEAR) {
                    assertTrue(phiSolved <= phiSat * (1.0 + 1e-6),
                            "Smooth curve flux must remain <= Phi_sat for " + kinds[k]);
                }
                prevPhi = phiSolved;
            }
        }
    }

    @Test
    void coupledRelInductorSaturatesOnNonlinRelCore() {
        final double vDc = 12.0;
        final double rOhm = 6.0;
        final int turns = 50;
        final double rm0 = 1000.0;
        final double phiSat = 1.5e-2;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData src = elem(CircuitTypCore.LK_U.getTypeNumber(), "U1",
                new double[]{SourceType.QUELLE_DC_NEW, vDc}, "in", "0");
        src.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(src);

        CircuitModel.ComponentData coil = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "Lrel1",
                new double[]{1e-3, 0.0, (double) turns}, "in", "mid");
        coil.setParameterStrings(new String[]{"RmCore"});
        model.getCircuitComponents().add(coil);

        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R1",
                new double[]{rOhm}, "mid", "0"));

        // Core component on its own reference node (coupled to Lrel1 via name)
        model.getCircuitComponents().add(elem(CircuitTypCore.NONLIN_REL.getTypeNumber(), "RmCore",
                new double[]{rm0, phiSat, 1.0, 1000.0}, "mag_a", "0"));
        model.getCircuitComponents().add(elem(CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_ref",
                new double[]{rm0}, "mag_a", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("rel_coupled.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("mid", "Phi_Lrel1"))
                        .build());
        assertTrue(res.isSuccess(), "Coupled REL_INDUCTOR failed: " + res.getErrorMessage());

        float[] mid = extract(res, "mid");
        float[] phi = extract(res, "Phi_Lrel1");
        double iSteady = vDc / rOhm; // 2.0 A
        double expectedPhi = phiSat * Math.tanh((1.0 / rm0) * turns * iSteady / phiSat);
        assertEquals(vDc, Math.abs(mid[mid.length - 1]), 0.05, "Saturated coil drops ~0 V in DC steady state");
        assertEquals(expectedPhi, Math.abs(phi[phi.length - 1]), 0.005 * phiSat,
                "Core flux must match exact tanh saturation curve");
    }

    @Test
    void wireOnlyNonlinearReluctanceDividerMatchesAnalyticalFlux() {
        // Zero net labels on all elements: wired solely by coordinate polylines.
        final double fSrc = 50.0;
        final double rmAir = 500.0;
        final double rm0 = 1000.0;
        final double phiSat = 0.015;
        final NonlinearReluctance refModel = NonlinearReluctance.of(CurveKind.TANH, 1.0 / rm0, phiSat, 1000.0);

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mmf = new CircuitModel.ComponentData(
                CircuitTypCore.REL_MMF.getTypeNumber(), "MMF_w", 4, 10, ComponentTerminals.SOUTH_NORTH);
        mmf.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, fSrc});
        mmf.setUniqueObjectIdentifier(21101L);
        model.getCircuitComponents().add(mmf);

        CircuitModel.ComponentData rmGap = new CircuitModel.ComponentData(
                CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_air_w", 10, 8, ComponentTerminals.WEST_EAST);
        rmGap.setRawParameters(new double[]{rmAir});
        rmGap.setUniqueObjectIdentifier(21102L);
        model.getCircuitComponents().add(rmGap);

        CircuitModel.ComponentData rmNl = new CircuitModel.ComponentData(
                CircuitTypCore.NONLIN_REL.getTypeNumber(), "RmNL_w", 16, 10, ComponentTerminals.NORTH_SOUTH);
        rmNl.setRawParameters(new double[]{rm0, phiSat, 1.0, 1000.0});
        rmNl.setUniqueObjectIdentifier(21103L);
        model.getCircuitComponents().add(rmNl);

        CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND_w", 4, 14, ComponentTerminals.NORTH_SOUTH);
        gnd.setUniqueObjectIdentifier(21104L);
        model.getCircuitComponents().add(gnd);

        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{4, 8}, {8, 8}}));
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{12, 8}, {16, 8}}));
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{16, 12}, {4, 12}}));

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("nonlin_rel_wire_only.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(1e-3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("I(RmNL_w)"))
                        .build());
        assertTrue(res.isSuccess(), "Wire-only NONLIN_REL divider failed: " + res.getErrorMessage());

        float[] fluxArr = extract(res, "I(RmNL_w)");
        double phiSolved = Math.abs(fluxArr[fluxArr.length - 1]);
        double fCore = fSrc - phiSolved * rmAir;
        double expectedPhi = refModel.flux(fCore);
        assertEquals(expectedPhi, phiSolved, 1e-4 * Math.max(1e-6, expectedPhi),
                "Wire-only NONLIN_REL flux must satisfy exact constitutive curve and MMF conservation");
    }

    @Test
    void twoRelInductorsOnSharedNonlinearCoreSumMmfAndShareFlux() {
        final double rm0 = 1000.0;
        final double phiSat = 0.02;
        final int n1 = 40;
        final int n2 = 20;

        CircuitModel model = new CircuitModel();

        // Winding 1: 10 V / 5 Ohm = 2.0 A -> 80 A-turns
        CircuitModel.ComponentData u1 = elem(CircuitTypCore.LK_U.getTypeNumber(), "U1",
                new double[]{SourceType.QUELLE_DC_NEW, 10.0}, "in1", "0");
        u1.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(u1);
        CircuitModel.ComponentData lBias = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_bias",
                new double[]{1e-3, 0.0, (double) n1}, "in1", "mid1");
        lBias.setParameterStrings(new String[]{"/RmShared"});
        model.getCircuitComponents().add(lBias);
        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R1",
                new double[]{5.0}, "mid1", "0"));

        // Winding 2: 6 V / 6 Ohm = 1.0 A -> 20 A-turns
        CircuitModel.ComponentData u2 = elem(CircuitTypCore.LK_U.getTypeNumber(), "U2",
                new double[]{SourceType.QUELLE_DC_NEW, 6.0}, "in2", "0");
        u2.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(u2);
        CircuitModel.ComponentData lSense = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_sense",
                new double[]{1e-3, 0.0, (double) n2}, "in2", "mid2");
        lSense.setParameterStrings(new String[]{"/RmShared"});
        model.getCircuitComponents().add(lSense);
        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R2",
                new double[]{6.0}, "mid2", "0"));

        // Shared core
        model.getCircuitComponents().add(elem(CircuitTypCore.NONLIN_REL.getTypeNumber(), "RmShared",
                new double[]{rm0, phiSat, 1.0, 1000.0}, "mag_s", "0"));
        model.getCircuitComponents().add(elem(CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_ref_s",
                new double[]{rm0}, "mag_s", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("rel_shared_core.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Phi_L_bias", "Phi_L_sense"))
                        .build());
        assertTrue(res.isSuccess(), "Shared-core REL_INDUCTOR test failed: " + res.getErrorMessage());

        float[] phi1 = extract(res, "Phi_L_bias");
        float[] phi2 = extract(res, "Phi_L_sense");
        double end1 = Math.abs(phi1[phi1.length - 1]);
        double end2 = Math.abs(phi2[phi2.length - 1]);
        double expectedPhi = phiSat * Math.tanh((1.0 / rm0) * (n1 * 2.0 + n2 * 1.0) / phiSat);

        assertEquals(end1, end2, 1e-6, "Series windings on the same core must share identical flux");
        assertEquals(expectedPhi, end1, 0.01 * expectedPhi,
                "Shared core flux must reflect summed MMF N1*i1 + N2*i2");
    }

    @Test
    void sharedCoreTwoWindingTransformerMatchesPhasorTransferAndEnergyConservation() {
        // Linear shared core: Rm = 1000 A-t/Wb -> P = 1e-3 H/turn^2
        // N1 = 20, N2 = 10 -> turns ratio n = 0.5, L1 ≈ 0.4 H, L2 ≈ 0.1 H, M ≈ 0.2 H
        // At f = 50 Hz, omega*L1 = 125.7 Ohm >> reflected R_load = 4*10 = 40 Ohm (wait: let's use smaller Rm=100 so magnetizing current is tiny)
        final double rm = 100.0; // P = 0.01 H/turn^2 -> L1 = 4.0 H, L2 = 1.0 H -> wL1 = 1257 Ohm >> 40 Ohm!
        final int n1 = 20;
        final int n2 = 10;
        final double vPeak = 100.0;
        final double freq = 50.0;
        final double rLoad = 10.0;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData u1 = elem(CircuitTypCore.LK_U.getTypeNumber(), "U_ac",
                new double[]{SourceType.QUELLE_SIN, vPeak, freq, 0.0, 0.0, 0.0}, "vp", "0");
        u1.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(u1);

        CircuitModel.ComponentData lPri = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_pri",
                new double[]{1e-3, 0.0, (double) n1}, "vp", "0");
        lPri.setParameterStrings(new String[]{"/Rm_xfmr"});
        model.getCircuitComponents().add(lPri);

        CircuitModel.ComponentData lSec = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_sec",
                new double[]{1e-3, 0.0, (double) n2}, "vs", "0");
        lSec.setParameterStrings(new String[]{"/Rm_xfmr"});
        model.getCircuitComponents().add(lSec);

        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R_load",
                new double[]{rLoad}, "vs", "0"));

        model.getCircuitComponents().add(elem(CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_xfmr",
                new double[]{rm}, "mag_x", "0"));
        addGnd(model);

        final double dt = 5e-5;
        final double duration = 0.1; // 5 cycles at 50 Hz
        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("rel_xfmr_linear.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("vp", "vs", "I(U_ac)", "I(R_load)"))
                        .build());
        assertTrue(res.isSuccess(), "Shared-core linear transformer failed: " + res.getErrorMessage());

        float[] vp = extract(res, "vp");
        float[] vs = extract(res, "vs");
        float[] ip = extract(res, "I(U_ac)");
        float[] is = extract(res, "I(R_load)");

        // Measure over the last 2 cycles (40 ms)
        int start = Math.max(0, vp.length - (int) Math.round(0.04 / dt));
        double sumVp2 = 0.0, sumVs2 = 0.0, sumPin = 0.0, sumPout = 0.0;
        int n = 0;
        for (int k = start; k < vp.length; k++) {
            sumVp2 += vp[k] * vp[k];
            sumVs2 += vs[k] * vs[k];
            sumPin += Math.abs(vp[k] * ip[k]); // check RMS apparent and average real below
            sumPout += vs[k] * vs[k] / rLoad;
            n++;
        }
        double vpRms = Math.sqrt(sumVp2 / n);
        double vsRms = Math.sqrt(sumVs2 / n);
        double pOut = sumPout / n;
        // Real input power (average of -vp * i_U_ac, sign convention agnostic -> abs of mean)
        double signedPin = 0.0;
        for (int k = start; k < vp.length; k++) {
            signedPin += vp[k] * ip[k];
        }
        double pIn = Math.abs(signedPin / n);

        double expectedRatio = (double) n2 / n1; // 0.5
        assertEquals(expectedRatio, vsRms / vpRms, 0.015,
                "Secondary/primary RMS voltage ratio must match N2/N1");
        assertEquals(pIn, pOut, 0.03 * pIn,
                "Transformer must conserve average real power (Pin ≈ Pout)");
    }

    @Test
    void sharedCoreNonlinearSaturableTransformerTransfersDistortedFluxAndVoltage() {
        final double rm0 = 200.0;
        final double phiSat = 0.015;
        final int n1 = 30;
        final int n2 = 15;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData u1 = elem(CircuitTypCore.LK_U.getTypeNumber(), "U_sat",
                new double[]{SourceType.QUELLE_SIN, 120.0, 50.0, 0.0, 0.0, 0.0}, "vp", "0");
        u1.setOrientation(ComponentTerminals.EAST_WEST);
        model.getCircuitComponents().add(u1);

        CircuitModel.ComponentData lPri = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_pri_s",
                new double[]{1e-3, 0.0, (double) n1}, "vp", "0");
        lPri.setParameterStrings(new String[]{"/Rm_sat_x"});
        model.getCircuitComponents().add(lPri);

        CircuitModel.ComponentData lSec = elem(CircuitTypCore.REL_INDUCTOR.getTypeNumber(), "L_sec_s",
                new double[]{1e-3, 0.0, (double) n2}, "vs", "0");
        lSec.setParameterStrings(new String[]{"/Rm_sat_x"});
        model.getCircuitComponents().add(lSec);

        model.getCircuitComponents().add(elem(CircuitTypCore.LK_R.getTypeNumber(), "R_load_s",
                new double[]{25.0}, "vs", "0"));
        model.getCircuitComponents().add(elem(CircuitTypCore.NONLIN_REL.getTypeNumber(), "Rm_sat_x",
                new double[]{rm0, phiSat, 1.0, 1000.0}, "mag_sx", "0"));
        model.getCircuitComponents().add(elem(CircuitTypCore.REL_RELUCTANCE.getTypeNumber(), "Rm_ref_sx",
                new double[]{rm0}, "mag_sx", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("rel_xfmr_sat.ipes")
                        .circuitModel(model)
                        .stepWidth(5e-5)
                        .simulationDuration(0.08)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("vp", "vs", "Phi_L_pri_s"))
                        .build());
        assertTrue(res.isSuccess(), "Shared-core saturable transformer failed: " + res.getErrorMessage());

        float[] vp = extract(res, "vp");
        float[] vs = extract(res, "vs");
        float[] phi = extract(res, "Phi_L_pri_s");
        double vsMax = 0.0, vpMax = 0.0, phiMax = 0.0;
        for (int k = vp.length / 2; k < vp.length; k++) {
            vpMax = Math.max(vpMax, Math.abs(vp[k]));
            vsMax = Math.max(vsMax, Math.abs(vs[k]));
            phiMax = Math.max(phiMax, Math.abs(phi[k]));
        }
        assertTrue(vsMax > 10.0, "Secondary must receive significant induced voltage, got " + vsMax);
        assertTrue(phiMax <= phiSat * 1.05, "Core flux must remain bounded by saturation flux " + phiSat);
        assertTrue(vsMax < vpMax * 0.75, "Step-down secondary peak must stay below primary");
    }
}
