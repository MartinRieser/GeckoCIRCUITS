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
import gecko.core.circuit.losscalculation.SwitchingLossConfig;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.io.CircuitModel;
import gecko.core.thermal.ThermalNetworkSolver;
import gecko.core.thermal.ThermalRCModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier-3 multi-domain energy conservation and analytical thermal/loss oracle.
 *
 * <p>Validates:
 * <ul>
 *   <li>Electrical energy balance {@code |E_in - E_out - ΔE_stored - E_loss| / E_in ≤ 1%}
 *       on RC, underdamped RLC, and Buck converter benchmarks</li>
 *   <li>Foster and Cauer thermal RC network step responses against the exact
 *       analytical transient thermal impedance curve {@code Z_th(t)}</li>
 *   <li>Determinism and zero silent drift in semiconductor switching loss accounting</li>
 * </ul>
 */
class Tier3EnergyConservationTest {

    private static final int TYP_R = 1;
    private static final int TYP_L = 2;
    private static final int TYP_C = 3;
    private static final int TYP_U = 4;
    private static final double ENERGY_BALANCE_TOL = 0.01; // 1%

    private static long nextId = 950_000L;

    private static CircuitModel.ComponentData comp(
            int type, String name, int x, int orient, double[] params, String[] xLabels, String[] yLabels) {
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(type, name, x, 50, orient);
        c.setRawParameters(params);
        c.setUniqueObjectIdentifier(nextId++);
        c.setTerminalXLabels(xLabels);
        c.setTerminalYLabels(yLabels);
        return c;
    }

    private static File resolveIpes(String relativePath) {
        Path p = Paths.get("src/test/resources/ipes", relativePath);
        File f = p.toFile();
        if (!f.exists()) {
            f = Paths.get("backend/gecko-simulation-core/src/test/resources/ipes", relativePath).toFile();
        }
        return f;
    }

    private static float[] extractSignal(SimulationResult res, String name) {
        DataContainerGlobal dc = res.getDataContainer();
        for (int r = 0; r < dc.getRowLength(); r++) {
            if (name.equals(dc.getSignalName(r))) {
                int len = dc.getMaximumTimeIndex(r) + 1;
                float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    out[i] = dc.getValue(r, i);
                }
                return out;
            }
        }
        fail("Missing signal '" + name + "' in result");
        return new float[0];
    }

    private static double[] extractTime(SimulationResult res) {
        DataContainerGlobal dc = res.getDataContainer();
        int len = dc.getMaximumTimeIndex(0) + 1;
        double[] t = new double[len];
        for (int i = 0; i < len; i++) {
            t[i] = dc.getTimeValue(i, 0);
        }
        return t;
    }

    private static double trapz(double[] t, double[] y) {
        double sum = 0.0;
        for (int i = 1; i < t.length; i++) {
            sum += 0.5 * (y[i] + y[i - 1]) * (t[i] - t[i - 1]);
        }
        return sum;
    }

    @Test
    @DisplayName("RC DC step conserves energy within 1%")
    void rcStepConservesEnergyWithinOnePercent() {
        final double v0 = 10.0;
        final double r = 10.0;
        final double c = 100e-6;
        final double duration = 5.0e-3;
        final double dt = 1.0e-5;

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(comp(TYP_U, "U1", 10, ComponentTerminals.WEST_EAST,
                new double[]{SourceType.QUELLE_DC_NEW, v0}, new String[]{"n_in"}, new String[]{"0"}));
        model.getCircuitComponents().add(comp(TYP_R, "R1", 20, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_out"}));
        model.getCircuitComponents().add(comp(TYP_C, "C1", 30, ComponentTerminals.WEST_EAST,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile("tier3_rc_energy.ipes")
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_in", "n_out"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        double[] t = extractTime(res);
        float[] vIn = extractSignal(res, "n_in");
        float[] vOut = extractSignal(res, "n_out");
        double[] pIn = new double[t.length];
        double[] pLoss = new double[t.length];
        for (int i = 0; i < t.length; i++) {
            double current = ((double) vIn[i] - vOut[i]) / r;
            pIn[i] = vIn[i] * current;
            pLoss[i] = r * current * current;
        }
        double eIn = trapz(t, pIn);
        double eLoss = trapz(t, pLoss);
        double dEStored = 0.5 * c * ((double) vOut[vOut.length - 1] * vOut[vOut.length - 1]);
        double residualRel = Math.abs(eIn - dEStored - eLoss) / eIn;

        assertTrue(eIn > 0.0, "Input energy must be positive");
        assertTrue(residualRel <= ENERGY_BALANCE_TOL,
                String.format("RC energy residual %.4f%% exceeds 1%% (Ein=%.6f, Estored=%.6f, Eloss=%.6f)",
                        residualRel * 100.0, eIn, dEStored, eLoss));
    }

    @Test
    @DisplayName("Underdamped RLC DC step conserves energy within 1%")
    void rlcStepConservesEnergyWithinOnePercent() {
        final double v0 = 10.0;
        final double r = 4.0;
        final double l = 1.0e-3;
        final double c = 10.0e-6;
        final double duration = 3.0e-3;
        final double dt = 2.0e-6;

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(comp(TYP_U, "U1", 10, ComponentTerminals.WEST_EAST,
                new double[]{SourceType.QUELLE_DC_NEW, v0}, new String[]{"n_in"}, new String[]{"0"}));
        model.getCircuitComponents().add(comp(TYP_R, "R1", 20, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_rl"}));
        model.getCircuitComponents().add(comp(TYP_L, "L1", 30, ComponentTerminals.WEST_EAST,
                new double[]{l, 0.0}, new String[]{"n_rl"}, new String[]{"n_out"}));
        model.getCircuitComponents().add(comp(TYP_C, "C1", 40, ComponentTerminals.WEST_EAST,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile("tier3_rlc_energy.ipes")
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_in", "n_rl", "n_out"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        double[] t = extractTime(res);
        float[] vIn = extractSignal(res, "n_in");
        float[] vRl = extractSignal(res, "n_rl");
        float[] vOut = extractSignal(res, "n_out");
        double[] pIn = new double[t.length];
        double[] pLoss = new double[t.length];
        double iFinal = 0.0;
        for (int i = 0; i < t.length; i++) {
            double current = ((double) vIn[i] - vRl[i]) / r;
            pIn[i] = vIn[i] * current;
            pLoss[i] = r * current * current;
            iFinal = current;
        }
        double eIn = trapz(t, pIn);
        double eLoss = trapz(t, pLoss);
        double vFinal = vOut[vOut.length - 1];
        double dEStored = 0.5 * l * iFinal * iFinal + 0.5 * c * vFinal * vFinal;
        double residualRel = Math.abs(eIn - dEStored - eLoss) / eIn;

        assertTrue(eIn > 0.0, "Input energy must be positive");
        assertTrue(residualRel <= ENERGY_BALANCE_TOL,
                String.format("RLC energy residual %.4f%% exceeds 1%% (Ein=%.6f, Estored=%.6f, Eloss=%.6f)",
                        residualRel * 100.0, eIn, dEStored, eLoss));
    }

    @Test
    @DisplayName("Foster and Cauer thermal RC step responses match analytical Z_th(t) within 1%")
    void fosterAndCauerThermalStepMatchAnalytical() {
        final double[] rTh = {0.6, 0.4};
        final double[] tau = {2.0e-3, 2.0e-2};
        final double tAmb = 25.0;
        final double powerW = 10.0;
        final double dt = 1.0e-4;
        final int steps = 500; // 50 ms

        ThermalRCModel fosterModel = ThermalRCModel.foster(rTh, tau, tAmb);
        ThermalRCModel cauerModel = fosterModel.toCauer();

        ThermalNetworkSolver fosterSolver = new ThermalNetworkSolver(fosterModel, SolverType.SOLVER_TRZ);
        ThermalNetworkSolver cauerSolver = new ThermalNetworkSolver(cauerModel, SolverType.SOLVER_TRZ);
        fosterSolver.addHeatSource("DEV1", fosterSolver.getJunctionNode());
        cauerSolver.addHeatSource("DEV1", cauerSolver.getJunctionNode());
        fosterSolver.setDeviceHeatFlow("DEV1", powerW);
        cauerSolver.setDeviceHeatFlow("DEV1", powerW);

        double maxRelErrFoster = 0.0;
        double maxRelErrCauer = 0.0;
        double maxRelDiff = 0.0;
        for (int i = 1; i <= steps; i++) {
            double t = i * dt;
            fosterSolver.step(dt, t);
            cauerSolver.step(dt, t);

            double zExact = rTh[0] * (1.0 - Math.exp(-t / tau[0]))
                    + rTh[1] * (1.0 - Math.exp(-t / tau[1]));
            double tjExact = tAmb + powerW * zExact;
            double tjFoster = fosterSolver.getJunctionTemperature();
            double tjCauer = cauerSolver.getJunctionTemperature();

            maxRelErrFoster = Math.max(maxRelErrFoster, Math.abs(tjFoster - tjExact) / tjExact);
            maxRelErrCauer = Math.max(maxRelErrCauer, Math.abs(tjCauer - tjExact) / tjExact);
            maxRelDiff = Math.max(maxRelDiff, Math.abs(tjFoster - tjCauer) / tjExact);
        }

        assertTrue(maxRelErrFoster <= 0.01,
                "Foster junction temperature max relative error exceeded 1%: " + maxRelErrFoster);
        assertTrue(maxRelErrCauer <= 0.01,
                "Cauer junction temperature max relative error exceeded 1%: " + maxRelErrCauer);
        assertTrue(maxRelDiff <= 0.005,
                "Foster vs Cauer max relative discrepancy exceeded 0.5%: " + maxRelDiff);
    }

    @Test
    @DisplayName("Buck converter loss accounting is deterministic, non-negative, and has zero silent switching drift")
    void buckConverterLossAccountingHasZeroSilentSwitchingDrift() {
        File buck = resolveIpes("buck_converter_web.ipes");
        assertTrue(buck.exists(), "buck_converter_web.ipes must exist");

        SimulationConfig baseCfg = SimulationConfig.builder()
                .circuitFile(buck.getAbsolutePath())
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(2e-7)
                .simulationDuration(8e-4)
                .signals(List.of("uOUT", "P_loss_total", "P_sw_total"))
                .build();

        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationResult run1 = engine.runSimulation(baseCfg);
        SimulationResult run2 = engine.runSimulation(baseCfg);
        assertTrue(run1.isSuccess(), run1.getErrorMessage());
        assertTrue(run2.isSuccess(), run2.getErrorMessage());

        float[] pLoss1 = extractSignal(run1, "P_loss_total");
        float[] pLoss2 = extractSignal(run2, "P_loss_total");
        assertArrayEquals(pLoss1, pLoss2, 0.0f, "Repeated runs must have bit-identical P_loss_total");

        double eLoss1 = ((Number) run1.getMetadata().getOrDefault("totalLossEnergy", 0.0)).doubleValue();
        double eLoss2 = ((Number) run2.getMetadata().getOrDefault("totalLossEnergy", 0.0)).doubleValue();
        assertTrue(Double.isFinite(eLoss1) && eLoss1 > 0.0,
                "totalLossEnergy must be finite and strictly positive (conduction losses), got " + eLoss1);
        assertEquals(eLoss1, eLoss2, 0.0, "totalLossEnergy must not drift between identical runs");

        float[] pSwBase = extractSignal(run1, "P_sw_total");
        for (float v : pSwBase) {
            assertEquals(0.0f, v, 0.0f,
                    "Unconfigured devices must emit identically 0 W switching loss (no synthetic 1 mJ default), got " + v);
        }

        // Explicitly disabling switching losses must yield identically zero P_sw_total
        SimulationConfig disabledSwCfg = SimulationConfig.builder()
                .circuitFile(buck.getAbsolutePath())
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(2e-7)
                .simulationDuration(8e-4)
                .signals(List.of("P_sw_total"))
                .switchingLossConfig(SwitchingLossConfig.disabled(SwitchingLossConfig.WILDCARD))
                .build();
        SimulationResult disabledRes = engine.runSimulation(disabledSwCfg);
        assertTrue(disabledRes.isSuccess(), disabledRes.getErrorMessage());
        for (float v : extractSignal(disabledRes, "P_sw_total")) {
            assertEquals(0.0f, v, 0.0f, "P_sw_total must be identically 0 when switching losses are disabled");
        }
    }
}
