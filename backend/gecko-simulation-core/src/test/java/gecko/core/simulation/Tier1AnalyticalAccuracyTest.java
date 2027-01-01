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
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.netlist.NetlistBuilder;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.datacontainer.DataContainerSimple;
import gecko.core.io.CircuitModel;
import gecko.core.signal.CharacteristicsCalculator;
import gecko.core.simulation.solver.ComponentCurrentCalculator;
import gecko.core.simulation.solver.InitialConditionSolver;
import gecko.core.simulation.solver.MatrixSolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier-1 exact analytical closed-form verification and analytics invariants.
 *
 * <p>Validates:
 * <ul>
 *   <li>RC, RL, and underdamped RLC step responses against closed-form analytical solutions</li>
 *   <li>Empirical convergence order {@code p = log2(E(dt) / E(dt/2))} in {@code [0.9, 1.1]} for BE
 *       and {@code [1.85, 2.15]} for TRZ</li>
 *   <li>Ideal Buck and Boost converter steady-state conversion ratios</li>
 *   <li>{@link CharacteristicsCalculator} dimensionless shape factor, zero-NaN guards, and
 *       time-weighted integration on DC, pure sine, and variable-step waveforms</li>
 * </ul>
 */
class Tier1AnalyticalAccuracyTest {

    private static final int TYP_R = 1;
    private static final int TYP_L = 2;
    private static final int TYP_C = 3;
    private static final int TYP_U = 4;

    private static long nextId = 900_000L;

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

    private static CircuitModel buildRcCircuit(int sourceType, double[] sourceParams, double r, double c) {
        CircuitModel m = new CircuitModel();
        m.getCircuitComponents().add(comp(TYP_U, "U1", 10, ComponentTerminals.WEST_EAST,
                sourceParams, new String[]{"n_in"}, new String[]{"0"}));
        m.getCircuitComponents().add(comp(TYP_R, "R1", 20, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_out"}));
        m.getCircuitComponents().add(comp(TYP_C, "C1", 30, ComponentTerminals.WEST_EAST,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        return m;
    }

    private static CircuitModel buildRlCircuit(double[] sourceParams, double r, double l) {
        CircuitModel m = new CircuitModel();
        m.getCircuitComponents().add(comp(TYP_U, "U1", 10, ComponentTerminals.WEST_EAST,
                sourceParams, new String[]{"n_in"}, new String[]{"0"}));
        m.getCircuitComponents().add(comp(TYP_R, "R1", 20, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_mid"}));
        m.getCircuitComponents().add(comp(TYP_L, "L1", 30, ComponentTerminals.WEST_EAST,
                new double[]{l, 0.0}, new String[]{"n_mid"}, new String[]{"0"}));
        return m;
    }

    private static CircuitModel buildRlcCircuit(double[] sourceParams, double r, double l, double c) {
        CircuitModel m = new CircuitModel();
        m.getCircuitComponents().add(comp(TYP_U, "U1", 10, ComponentTerminals.WEST_EAST,
                sourceParams, new String[]{"n_in"}, new String[]{"0"}));
        m.getCircuitComponents().add(comp(TYP_R, "R1", 20, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_rl"}));
        m.getCircuitComponents().add(comp(TYP_L, "L1", 30, ComponentTerminals.WEST_EAST,
                new double[]{l, 0.0}, new String[]{"n_rl"}, new String[]{"n_out"}));
        m.getCircuitComponents().add(comp(TYP_C, "C1", 40, ComponentTerminals.WEST_EAST,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        return m;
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

    private static double l2ErrorOnGrid(
            float[] values, double dt, int stride, java.util.function.DoubleUnaryOperator exact) {
        double sumSq = 0.0;
        int n = 0;
        for (int i = stride; i < values.length; i += stride) {
            double t = i * dt;
            double err = values[i] - exact.applyAsDouble(t);
            sumSq += err * err;
            n++;
        }
        return Math.sqrt(sumSq / n);
    }

    private static double tailMean(float[] values, double startFrac) {
        int start = (int) (values.length * startFrac);
        double sum = 0.0;
        int count = values.length - start;
        for (int i = start; i < values.length; i++) {
            sum += values[i];
        }
        return sum / count;
    }

    private static double log2Ratio(double eCoarse, double eFine) {
        assertTrue(eCoarse > 0.0 && eFine > 0.0,
                "Errors must be positive: coarse=" + eCoarse + ", fine=" + eFine);
        return Math.log(eCoarse / eFine) / Math.log(2.0);
    }

    @Test
    @DisplayName("RC sinusoidal response matches closed-form with O(dt) BE and O(dt^2) TRZ convergence")
    void rcStepConvergenceOrderAndSteadyState() {
        final double amp = 10.0;
        final double freq = 200.0; // Hz
        final double omega = 2.0 * Math.PI * freq;
        final double r = 10.0;
        final double c = 100e-6; // tau = 1 ms
        final double tau = r * c;
        final double denom = 1.0 + Math.pow(omega * tau, 2);
        final double duration = 5.0e-3; // 1 full period = 5*tau
        final double dtCoarse = 5.0e-5;
        final double dtFine = dtCoarse / 2.0;

        double[] sinParams = {SourceType.QUELLE_SIN_NEW, amp, freq, 0.0, 0.0, 0.0};
        java.util.function.DoubleUnaryOperator exact = t ->
                (amp / denom) * (Math.sin(omega * t) - omega * tau * Math.cos(omega * t)
                        + omega * tau * Math.exp(-t / tau));
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();

        double[] orders = new double[2];
        SolverType[] solvers = {SolverType.SOLVER_BE, SolverType.SOLVER_TRZ};
        for (int s = 0; s < solvers.length; s++) {
            SimulationResult resCoarse = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rc_coarse.ipes")
                    .circuitModel(buildRcCircuit(SourceType.QUELLE_SIN_NEW, sinParams, r, c))
                    .solverType(solvers[s])
                    .stepWidth(dtCoarse)
                    .simulationDuration(duration)
                    .signals(List.of("n_out"))
                    .build());
            assertTrue(resCoarse.isSuccess(), resCoarse.getErrorMessage());

            SimulationResult resFine = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rc_fine.ipes")
                    .circuitModel(buildRcCircuit(SourceType.QUELLE_SIN_NEW, sinParams, r, c))
                    .solverType(solvers[s])
                    .stepWidth(dtFine)
                    .simulationDuration(duration)
                    .signals(List.of("n_out"))
                    .build());
            assertTrue(resFine.isSuccess(), resFine.getErrorMessage());

            double eCoarse = l2ErrorOnGrid(extractSignal(resCoarse, "n_out"), dtCoarse, 1, exact);
            double eFine = l2ErrorOnGrid(extractSignal(resFine, "n_out"), dtFine, 2, exact);
            orders[s] = log2Ratio(eCoarse, eFine);
        }

        assertTrue(orders[0] >= 0.9 && orders[0] <= 1.1,
                "RC BE convergence order expected in [0.9, 1.1], got " + orders[0]);
        assertTrue(orders[1] >= 1.85 && orders[1] <= 2.15,
                "RC TRZ convergence order expected in [1.85, 2.15], got " + orders[1]);

        // DC step steady-state accuracy check (V_C(5*tau) = V_0 * (1 - exp(-5)))
        double[] dcParams = {SourceType.QUELLE_DC_NEW, amp};
        SimulationResult stepRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_rc_step.ipes")
                .circuitModel(buildRcCircuit(SourceType.QUELLE_DC_NEW, dcParams, r, c))
                .solverType(SolverType.SOLVER_BE)
                .stepWidth(2.0e-5)
                .simulationDuration(6.0e-3)
                .signals(List.of("n_out"))
                .build());
        assertTrue(stepRes.isSuccess(), stepRes.getErrorMessage());
        float[] vStep = extractSignal(stepRes, "n_out");
        assertEquals(amp * (1.0 - Math.exp(-6.0)), vStep[vStep.length - 1], 0.05);
    }

    @Test
    @DisplayName("RL sinusoidal response matches closed-form with O(dt) BE and O(dt^2) TRZ convergence")
    void rlStepConvergenceOrderAndSteadyState() {
        final double amp = 10.0;
        final double freq = 200.0;
        final double omega = 2.0 * Math.PI * freq;
        final double r = 10.0;
        final double l = 10e-3; // tau = 1 ms
        final double tau = l / r;
        final double denom = 1.0 + Math.pow(omega * tau, 2);
        final double duration = 5.0e-3;
        final double dtCoarse = 5.0e-5;
        final double dtFine = dtCoarse / 2.0;

        // Node n_mid voltage = v_L(t) = v_in(t) - R*i_L(t)
        double[] sinParams = {SourceType.QUELLE_SIN_NEW, amp, freq, 0.0, 0.0, 0.0};
        java.util.function.DoubleUnaryOperator exactVMid = t ->
                amp * Math.sin(omega * t) - (amp / denom) * (Math.sin(omega * t)
                        - omega * tau * Math.cos(omega * t) + omega * tau * Math.exp(-t / tau));
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();

        double[] orders = new double[2];
        SolverType[] solvers = {SolverType.SOLVER_BE, SolverType.SOLVER_TRZ};
        for (int s = 0; s < solvers.length; s++) {
            SimulationResult resCoarse = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rl_coarse.ipes")
                    .circuitModel(buildRlCircuit(sinParams, r, l))
                    .solverType(solvers[s])
                    .stepWidth(dtCoarse)
                    .simulationDuration(duration)
                    .signals(List.of("n_mid"))
                    .build());
            assertTrue(resCoarse.isSuccess(), resCoarse.getErrorMessage());

            SimulationResult resFine = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rl_fine.ipes")
                    .circuitModel(buildRlCircuit(sinParams, r, l))
                    .solverType(solvers[s])
                    .stepWidth(dtFine)
                    .simulationDuration(duration)
                    .signals(List.of("n_mid"))
                    .build());
            assertTrue(resFine.isSuccess(), resFine.getErrorMessage());

            double eCoarse = l2ErrorOnGrid(extractSignal(resCoarse, "n_mid"), dtCoarse, 1, exactVMid);
            double eFine = l2ErrorOnGrid(extractSignal(resFine, "n_mid"), dtFine, 2, exactVMid);
            orders[s] = log2Ratio(eCoarse, eFine);
        }

        assertTrue(orders[0] >= 0.9 && orders[0] <= 1.1,
                "RL BE convergence order expected in [0.9, 1.1], got " + orders[0]);
        assertTrue(orders[1] >= 1.85 && orders[1] <= 2.15,
                "RL TRZ convergence order expected in [1.85, 2.15], got " + orders[1]);

        // DC step steady-state accuracy check (v_L(6*tau) = V_0 * exp(-6))
        double[] dcParams = {SourceType.QUELLE_DC_NEW, amp};
        SimulationResult stepRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_rl_step.ipes")
                .circuitModel(buildRlCircuit(dcParams, r, l))
                .solverType(SolverType.SOLVER_BE)
                .stepWidth(2.0e-5)
                .simulationDuration(6.0e-3)
                .signals(List.of("n_mid"))
                .build());
        assertTrue(stepRes.isSuccess(), stepRes.getErrorMessage());
        float[] vStep = extractSignal(stepRes, "n_mid");
        assertEquals(amp * Math.exp(-6.0), vStep[vStep.length - 1], 0.05);
    }

    @Test
    @DisplayName("Underdamped RLC response matches closed-form with O(dt) BE and O(dt^2) TRZ convergence")
    void rlcStepConvergenceOrder() {
        final double amp = 10.0;
        final double freq = 1000.0; // Hz (near resonance f0 ~ 1.59 kHz)
        final double omega = 2.0 * Math.PI * freq;
        final double r = 2.0;
        final double l = 1.0e-3;
        final double c = 10.0e-6;
        final double alpha = r / (2.0 * l);
        final double omega0Sq = 1.0 / (l * c);
        final double omegaD = Math.sqrt(omega0Sq - alpha * alpha);
        final double duration = 1.5e-3;
        final double dtCoarse = 2.5e-6;
        final double dtFine = dtCoarse / 2.0;

        // Closed-form solution for v_C'' + 2*alpha*v_C' + omega0^2*v_C = omega0^2*A*sin(omega*t),
        // v_C(0) = 0, v_C'(0) = 0 (continuous start avoids the t=0 step-discontinuity BE startup term).
        final double diff = omega0Sq - omega * omega;
        final double damp = 2.0 * alpha * omega;
        final double denom = diff * diff + damp * damp;
        final double pCoeff = omega0Sq * amp * diff / denom;
        final double qCoeff = -omega0Sq * amp * damp / denom;
        final double c1 = -qCoeff;
        final double c2 = (alpha * c1 - pCoeff * omega) / omegaD;

        double[] sinParams = {SourceType.QUELLE_SIN_NEW, amp, freq, 0.0, 0.0, 0.0};
        java.util.function.DoubleUnaryOperator exactVc = t ->
                pCoeff * Math.sin(omega * t) + qCoeff * Math.cos(omega * t)
                        + Math.exp(-alpha * t) * (c1 * Math.cos(omegaD * t) + c2 * Math.sin(omegaD * t));
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();

        double[] orders = new double[2];
        SolverType[] solvers = {SolverType.SOLVER_BE, SolverType.SOLVER_TRZ};
        for (int s = 0; s < solvers.length; s++) {
            SimulationResult resCoarse = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rlc_coarse.ipes")
                    .circuitModel(buildRlcCircuit(sinParams, r, l, c))
                    .solverType(solvers[s])
                    .stepWidth(dtCoarse)
                    .simulationDuration(duration)
                    .signals(List.of("n_out"))
                    .build());
            assertTrue(resCoarse.isSuccess(), resCoarse.getErrorMessage());

            SimulationResult resFine = engine.runSimulation(SimulationConfig.builder()
                    .circuitFile("tier1_rlc_fine.ipes")
                    .circuitModel(buildRlcCircuit(sinParams, r, l, c))
                    .solverType(solvers[s])
                    .stepWidth(dtFine)
                    .simulationDuration(duration)
                    .signals(List.of("n_out"))
                    .build());
            assertTrue(resFine.isSuccess(), resFine.getErrorMessage());

            double eCoarse = l2ErrorOnGrid(extractSignal(resCoarse, "n_out"), dtCoarse, 1, exactVc);
            double eFine = l2ErrorOnGrid(extractSignal(resFine, "n_out"), dtFine, 2, exactVc);
            orders[s] = log2Ratio(eCoarse, eFine);
        }

        assertTrue(orders[0] >= 0.9 && orders[0] <= 1.1,
                "RLC BE convergence order expected in [0.9, 1.1], got " + orders[0]);
        assertTrue(orders[1] >= 1.85 && orders[1] <= 2.15,
                "RLC TRZ convergence order expected in [1.85, 2.15], got " + orders[1]);

        // Also check DC step response matches exact analytical curve (peak overshoot + settling)
        double[] dcParams = {SourceType.QUELLE_DC_NEW, amp};
        java.util.function.DoubleUnaryOperator exactStep = t ->
                amp * (1.0 - Math.exp(-alpha * t) * (Math.cos(omegaD * t) + (alpha / omegaD) * Math.sin(omegaD * t)));
        SimulationResult stepRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_rlc_step.ipes")
                .circuitModel(buildRlcCircuit(dcParams, r, l, c))
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5.0e-6)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(stepRes.isSuccess(), stepRes.getErrorMessage());
        double stepL2Err = l2ErrorOnGrid(extractSignal(stepRes, "n_out"), 5.0e-6, 1, exactStep);
        assertTrue(stepL2Err < 0.25, "RLC step L2 error should be small, got " + stepL2Err);
    }

    @Test
    @DisplayName("Buck converter steady-state output voltage matches D * Vin within parasitic drop")
    void buckConverterSteadyStateAccuracy() {
        File buck = resolveIpes("buck_converter_web.ipes");
        assertTrue(buck.exists(), "buck_converter_web.ipes must exist");

        // Vin=12V, D=0.417, fsw=100kHz, rOn=0.01 Ohm, Rload=1.0 Ohm -> Vout_ideal=5.004 V, Vout_actual~4.95 V
        SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile(buck.getAbsolutePath())
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(2e-7)
                .simulationDuration(1.5e-3)
                .signals(List.of("uOUT"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        double vOutMean = tailMean(extractSignal(res, "uOUT"), 0.7);
        assertEquals(4.95, vOutMean, 0.15, "Buck Vout steady state must match D * Vin minus r_on drop");
    }

    @Test
    @DisplayName("Boost converter steady-state output voltage matches Vin / (1 - D) within parasitic drop")
    void boostConverterSteadyStateAccuracy() {
        File boost = resolveIpes("web_editor_boost.ipes");
        assertTrue(boost.exists(), "web_editor_boost.ipes must exist");

        // Vin=12V, D=0.5, fsw=50kHz, L=200uH, C=100uF, Rload=20 Ohm -> Vout_ideal=24.0 V
        SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile(boost.getAbsolutePath())
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5e-7)
                .simulationDuration(1.2e-2)
                .signals(List.of("v_out"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        double vOutMean = tailMean(extractSignal(res, "v_out"), 0.75);
        assertEquals(24.0, vOutMean, 0.8, "Boost Vout steady state must match Vin / (1 - D)");
    }

    @Test
    @DisplayName("CharacteristicsCalculator invariants hold on DC, sine, and variable-step waveforms")
    void analyticsInvariantsHold() {
        // Pure DC
        DataContainerSimple dc = DataContainerSimple.fabricArrayTimeSeries(1, 100);
        for (int i = 0; i < 100; i++) {
            dc.insertValuesAtEnd(new float[]{12.0f}, i * 0.001);
        }
        CharacteristicsCalculator dcCalc = CharacteristicsCalculator.calculateFabric(dc, 0.0, 0.099);
        assertEquals(12.0, dcCalc.getAVGValue(0), 1e-5);
        assertEquals(12.0, dcCalc.getRMS2Value(0), 1e-5);
        assertEquals(1.0, dcCalc.getShapeValue(0), 1e-5);
        assertEquals(0.0, dcCalc.getTHDValue(0), 1e-6);
        assertEquals(0.0, dcCalc.getRippleValue(0), 1e-6);

        // Pure sine
        int n = 400;
        double period = 0.02;
        DataContainerSimple sine = DataContainerSimple.fabricArrayTimeSeries(1, n + 1);
        for (int i = 0; i <= n; i++) {
            double t = period * i / n;
            sine.insertValuesAtEnd(new float[]{(float) (10.0 * Math.sin(2.0 * Math.PI * t / period))}, t);
        }
        CharacteristicsCalculator sineCalc = CharacteristicsCalculator.calculateFabric(sine, 0.0, period);
        assertEquals(Math.PI / (2.0 * Math.sqrt(2.0)), sineCalc.getShapeValue(0), 1e-4);
        assertEquals(0.0, sineCalc.getTHDValue(0), 1e-3);
        assertFalse(Double.isNaN(sineCalc.getTHDValue(0)));
        assertFalse(Double.isNaN(sineCalc.getKlirrValue(0)));

        // Variable-step piecewise-constant pulse: [0, 0.2]=10 (dense), (0.2, 1.0]=0 (sparse)
        DataContainerSimple pulse = DataContainerSimple.fabricArrayTimeSeries(1, 40);
        for (int i = 0; i <= 20; i++) {
            pulse.insertValuesAtEnd(new float[]{10.0f}, i * 0.01);
        }
        for (double t : new double[]{0.2001, 0.5, 0.8, 1.0}) {
            pulse.insertValuesAtEnd(new float[]{0.0f}, t);
        }
        CharacteristicsCalculator pulseCalc = CharacteristicsCalculator.calculateFabric(pulse, 0.0, 1.0);
        assertEquals(2.0, pulseCalc.getAVGValue(0), 0.01);
        assertEquals(Math.sqrt(20.0), pulseCalc.getRMS2Value(0), 0.02);
    }

    @Test
    @DisplayName("Variable-step BDF2 (SOLVER_GS) preserves exact fixed-step collapse and achieves 2nd-order convergence")
    void variableStepBdf2SecondOrderConvergence() {
        // Fixed-step collapse check (exact bit-identity)
        assertEquals(1.5, MatrixSolver.bdf2A0(1.0));
        assertEquals(2.0, MatrixSolver.bdf2A1(1.0));
        assertEquals(0.5, MatrixSolver.bdf2A2(1.0));

        // Consistency check for arbitrary ratio r = 1.7
        double r = 1.7;
        assertEquals(0.0, MatrixSolver.bdf2A0(r) - MatrixSolver.bdf2A1(r) + MatrixSolver.bdf2A2(r), 1e-15);

        double rOhm = 100.0;
        double cFarad = 1e-6;
        double tau = rOhm * cFarad;
        double vSrc = 10.0;
        double tEnd = 5.0 * tau;

        double errCoarse = runVariableStepRcBdf2Error(rOhm, cFarad, vSrc, tEnd, 20);
        double errFine = runVariableStepRcBdf2Error(rOhm, cFarad, vSrc, tEnd, 40);
        double order = Math.log(errCoarse / errFine) / Math.log(2.0);
        assertTrue(order >= 1.85 && order <= 2.15,
                String.format("Variable-step BDF2 convergence order %.4f outside [1.85, 2.15] (err=%.3e, %.3e)",
                        order, errCoarse, errFine));
    }

    private static double runVariableStepRcBdf2Error(double rOhm, double cFarad, double vSrc,
                                                     double tEnd, int pairs) {
        double[] srcParams = new double[]{SourceType.QUELLE_DC, vSrc, 0.0, 0.0, 0.0, 0.0};
        CircuitModel model = buildRcCircuit(SourceType.QUELLE_DC, srcParams, rOhm, cFarad);
        CircuitNetlist netlist = NetlistBuilder.buildFromCircuitModel(model);
        MatrixSolver solver = new MatrixSolver(SolverType.SOLVER_GS);
        solver.initializeMatrices(netlist.getNodeMax(), netlist.getVoltageSourceMax(), netlist.getElementCount());
        InitialConditionSolver ics = new InitialConditionSolver(SolverType.SOLVER_GS);
        ics.setInitialConditions(solver, netlist, SolverType.SOLVER_GS);
        ComponentCurrentCalculator calc = new ComponentCurrentCalculator();

        int vOutNode = netlist.getLabelResolver().getIndex("n_out");
        double tau = rOhm * cFarad;
        double h = tEnd / pairs;
        double dtShort = 0.35 * h;
        double dtLong = 0.65 * h;
        double t = 0.0;
        double maxErr = 0.0;

        // First step: seed with exact solution at dtShort so startup error doesn't mask BDF2 order
        t = dtShort;
        double v1Exact = vSrc * (1.0 - Math.exp(-t / tau));
        double i1Exact = (vSrc - v1Exact) / rOhm;
        solver.getP()[vOutNode] = v1Exact;
        solver.getICurrent()[2] = i1Exact;
        solver.updateNodePotentials(dtShort, t);

        for (int k = 1; k < 2 * pairs; k++) {
            double stepDt = (k % 2 == 1) ? dtLong : dtShort;
            t += stepDt;
            solver.buildMatrixA(netlist, stepDt, t, false);
            solver.buildVectorB(netlist, stepDt, t, false);
            solver.solve();
            calc.calculateComponentCurrents(solver, netlist, 1.0, stepDt, t, false, 0);
            solver.updateNodePotentials(stepDt, t);

            double exact = vSrc * (1.0 - Math.exp(-t / tau));
            double err = Math.abs(solver.getP()[vOutNode] - exact);
            if (err > maxErr) {
                maxErr = err;
            }
        }
        return maxErr / vSrc;
    }

    @Test
    @DisplayName("TR-BDF2 (SOLVER_TRBDF2) achieves 2nd-order convergence on RC, RL, and RLC")
    void trBdf2SecondOrderConvergenceRcRlRlc() {
        assertEquals(3, SolverType.SOLVER_TRBDF2.getOldGeckoIndex());
        assertEquals("tr-bdf2", SolverType.SOLVER_TRBDF2.toString());
        assertEquals(SolverType.SOLVER_TRBDF2, SolverType.fromOldGeckoIndex(3));
        assertEquals(MatrixSolver.TRBDF2_CAP_FACTOR,
                MatrixSolver.TRBDF2_BDF2_A0 / MatrixSolver.TRBDF2_ONE_MINUS_GAMMA, 1e-14);
        assertEquals(MatrixSolver.TRBDF2_IND_FACTOR,
                MatrixSolver.TRBDF2_ONE_MINUS_GAMMA / MatrixSolver.TRBDF2_BDF2_A0, 1e-14);

        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        final double amp = 10.0;
        final double freq = 200.0;
        final double omega = 2.0 * Math.PI * freq;
        final double[] sinParams = {SourceType.QUELLE_SIN_NEW, amp, freq, 0.0, 0.0, 0.0};

        // 1. RC sinusoidal response
        final double rcR = 10.0;
        final double rcC = 100e-6;
        final double rcTau = rcR * rcC;
        final double rcDenom = 1.0 + Math.pow(omega * rcTau, 2);
        final java.util.function.DoubleUnaryOperator rcExact = t ->
                (amp / rcDenom) * (Math.sin(omega * t) - omega * rcTau * Math.cos(omega * t)
                        + omega * rcTau * Math.exp(-t / rcTau));
        double rcOrder = measureConvergenceOrder(engine, SolverType.SOLVER_TRBDF2,
                () -> buildRcCircuit(SourceType.QUELLE_SIN_NEW, sinParams, rcR, rcC),
                "n_out", 5.0e-5, 5.0e-3, rcExact);
        assertTrue(rcOrder >= 1.85 && rcOrder <= 2.15,
                "RC TR-BDF2 convergence order expected in [1.85, 2.15], got " + rcOrder);

        // 2. RL sinusoidal response (node n_mid voltage = v_L(t) = v_in(t) - R*i_L(t))
        final double rlR = 10.0;
        final double rlL = 10e-3;
        final double rlTau = rlL / rlR;
        final double rlDenom = 1.0 + Math.pow(omega * rlTau, 2);
        final java.util.function.DoubleUnaryOperator rlExact = t ->
                amp * Math.sin(omega * t) - (amp / rlDenom) * (Math.sin(omega * t)
                        - omega * rlTau * Math.cos(omega * t) + omega * rlTau * Math.exp(-t / rlTau));
        double rlOrder = measureConvergenceOrder(engine, SolverType.SOLVER_TRBDF2,
                () -> buildRlCircuit(sinParams, rlR, rlL),
                "n_mid", 5.0e-5, 5.0e-3, rlExact);
        assertTrue(rlOrder >= 1.85 && rlOrder <= 2.15,
                "RL TR-BDF2 convergence order expected in [1.85, 2.15], got " + rlOrder);

        // 3. Underdamped RLC sinusoidal response (continuous start at t = 0)
        final double rlcFreq = 1000.0;
        final double rlcOmega = 2.0 * Math.PI * rlcFreq;
        final double[] rlcSinParams = {SourceType.QUELLE_SIN_NEW, amp, rlcFreq, 0.0, 0.0, 0.0};
        final double rlcR = 2.0;
        final double rlcL = 1.0e-3;
        final double rlcC = 10.0e-6;
        final double alpha = rlcR / (2.0 * rlcL);
        final double w0Sq = 1.0 / (rlcL * rlcC);
        final double wd = Math.sqrt(w0Sq - alpha * alpha);
        final double diff = w0Sq - rlcOmega * rlcOmega;
        final double damp = 2.0 * alpha * rlcOmega;
        final double rlcDenom = diff * diff + damp * damp;
        final double pCoeff = w0Sq * amp * diff / rlcDenom;
        final double qCoeff = -w0Sq * amp * damp / rlcDenom;
        final double c1 = -qCoeff;
        final double c2 = (alpha * c1 - pCoeff * rlcOmega) / wd;
        final java.util.function.DoubleUnaryOperator rlcExact = t ->
                pCoeff * Math.sin(rlcOmega * t) + qCoeff * Math.cos(rlcOmega * t)
                        + Math.exp(-alpha * t) * (c1 * Math.cos(wd * t) + c2 * Math.sin(wd * t));
        double rlcOrder = measureConvergenceOrder(engine, SolverType.SOLVER_TRBDF2,
                () -> buildRlcCircuit(rlcSinParams, rlcR, rlcL, rlcC),
                "n_out", 2.5e-6, 1.5e-3, rlcExact);
        assertTrue(rlcOrder >= 1.85 && rlcOrder <= 2.15,
                "RLC TR-BDF2 convergence order expected in [1.85, 2.15], got " + rlcOrder);
    }

    private static double measureConvergenceOrder(
            HeadlessSimulationEngine engine,
            SolverType solverType,
            java.util.function.Supplier<CircuitModel> modelFactory,
            String signalName,
            double dtCoarse,
            double duration,
            java.util.function.DoubleUnaryOperator exact) {
        SimulationResult coarse = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_trbdf2_coarse.ipes")
                .circuitModel(modelFactory.get())
                .solverType(solverType)
                .stepWidth(dtCoarse)
                .simulationDuration(duration)
                .signals(List.of(signalName))
                .build());
        assertTrue(coarse.isSuccess(), coarse.getErrorMessage());

        double dtFine = dtCoarse / 2.0;
        SimulationResult fine = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_trbdf2_fine.ipes")
                .circuitModel(modelFactory.get())
                .solverType(solverType)
                .stepWidth(dtFine)
                .simulationDuration(duration)
                .signals(List.of(signalName))
                .build());
        assertTrue(fine.isSuccess(), fine.getErrorMessage());

        double eCoarse = l2ErrorOnGrid(extractSignal(coarse, signalName), dtCoarse, 1, exact);
        double eFine = l2ErrorOnGrid(extractSignal(fine, signalName), dtFine, 2, exact);
        return log2Ratio(eCoarse, eFine);
    }

    @Test
    @DisplayName("TR-BDF2 suppresses post-switch TRZ numerical ringing on a stiff transient")
    void trBdf2SuppressesPostSwitchRinging() {
        // Stiff RC step transient (tau = 1e-6 s, dt = 2e-5 s -> dt/tau = 20).
        // Under TRZ, R(z) -> -1 as z -> -inf, causing persistent sign-alternating ringing.
        // Under L-stable TR-BDF2, R(z) -> 0 as z -> -inf, rapidly damping the post-step oscillation.
        final double vSrc = 10.0;
        final double r = 1.0;
        final double c = 1.0e-6;
        final double dt = 2.0e-5;
        final double duration = 2.0e-4;
        final double[] dcParams = {SourceType.QUELLE_DC_NEW, vSrc};

        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationResult trzRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_ringing_trz.ipes")
                .circuitModel(buildRcCircuit(SourceType.QUELLE_DC_NEW, dcParams, r, c))
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(trzRes.isSuccess(), trzRes.getErrorMessage());

        SimulationResult trBdf2Res = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier1_ringing_trbdf2.ipes")
                .circuitModel(buildRcCircuit(SourceType.QUELLE_DC_NEW, dcParams, r, c))
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(trBdf2Res.isSuccess(), trBdf2Res.getErrorMessage());

        float[] vTrz = extractSignal(trzRes, "n_out");
        float[] vTrBdf2 = extractSignal(trBdf2Res, "n_out");
        assertEquals(vTrz.length, vTrBdf2.length);

        double maxErrTrz = 0.0;
        double maxErrTrBdf2 = 0.0;
        for (int i = 3; i < vTrz.length; i++) {
            maxErrTrz = Math.max(maxErrTrz, Math.abs(vTrz[i] - vSrc));
            maxErrTrBdf2 = Math.max(maxErrTrBdf2, Math.abs(vTrBdf2[i] - vSrc));
        }
        // Check sign-alternating ringing count after initial step
        int signFlipsTrz = 0;
        for (int i = 2; i < vTrz.length; i++) {
            if (Math.signum(vTrz[i] - vSrc) * Math.signum(vTrz[i - 1] - vSrc) < 0.0) {
                signFlipsTrz++;
            }
        }

        // TRZ rings persistently with alternating sign; L-stable TR-BDF2 damps the error by > 100x
        assertTrue(maxErrTrz > 0.4, "Expected TRZ ringing > 0.4 V, got " + maxErrTrz);
        assertTrue(signFlipsTrz >= 5, "Expected persistent TRZ sign flips >= 5, got " + signFlipsTrz);
        assertTrue(maxErrTrBdf2 < 0.01,
                "Expected TR-BDF2 L-stable damping < 0.01 V, got " + maxErrTrBdf2);
        assertTrue(maxErrTrBdf2 * 100.0 < maxErrTrz,
                String.format("Expected TR-BDF2 error (%.4e) < 0.01 * TRZ error (%.4e)",
                        maxErrTrBdf2, maxErrTrz));
    }
}
