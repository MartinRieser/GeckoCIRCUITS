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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tier-2 Reference Trajectory Verification.
 *
 * <p>Compares {@link HeadlessSimulationEngine} waveforms against independent
 * high-accuracy reference trajectories (exact analytical ODE oracles, classical
 * RK4 integrators on the switched terminal voltage waveform, and fine-step
 * self-convergence reference runs) using time-aligned L2 relative error
 * ({@code <= 0.5%}) and L&infin; relative error ({@code <= 2.0%}) across five
 * representative circuits:
 * <ol>
 *   <li>Buck converter in CCM ({@code iL(t)}, {@code vC(t)} vs RK4 ODE oracle)</li>
 *   <li>Boost converter transient &amp; steady state (fine-step convergence check
 *       against a 4&times;-refined {@code SOLVER_TRZ} run, not an independent oracle)</li>
 *   <li>Single-phase H-bridge SPWM into RL load vs RK4 ODE on switched bridge voltage</li>
 *   <li>Diode rectifier with RC load (fine-step convergence check against a
 *       5&times;-refined {@code SOLVER_TRBDF2} run, not an independent oracle)</li>
 *   <li>Underdamped RLC step response ({@code SOLVER_TRBDF2} vs exact damped sinusoid:
 *       L2 {@code < 0.2%}, L&infin; {@code < 0.5%})</li>
 * </ol>
 *
 * <p>Note: {@code .circuitFile("tier2_*.ipes")} strings are synthetic diagnostic
 * identifiers for the in-memory {@link CircuitModel} instances, not files on disk.
 */
class Tier2ReferenceTrajectoryTest {

    private static final double DEFAULT_L2_REL_LIMIT = 0.005;   // 0.5%
    private static final double DEFAULT_LINF_REL_LIMIT = 0.02;  // 2.0%
    private static final double RLC_L2_REL_LIMIT = 0.002;       // 0.2%
    private static final double RLC_LINF_REL_LIMIT = 0.005;     // 0.5%

    private static long nextId = 950_000L;

    private static CircuitModel.ComponentData comp(
            final CircuitTypCore type,
            final String name,
            final int x,
            final int y,
            final int orient,
            final double[] params,
            final String[] xLabels,
            final String[] yLabels) {
        final CircuitModel.ComponentData c =
                new CircuitModel.ComponentData(type.getTypeNumber(), name, x, y, orient);
        c.setUniqueObjectIdentifier(nextId++);
        c.setRawParameters(params);
        c.setTerminalXLabels(xLabels);
        c.setTerminalYLabels(yLabels);
        return c;
    }

    private static CircuitModel.ComponentData ctrlComp(
            final CircuitTypCore type,
            final String name,
            final int x,
            final int y,
            final double[] params,
            final String[] strParams,
            final String[] xLabels,
            final String[] yLabels) {
        final CircuitModel.ComponentData c =
                new CircuitModel.ComponentData(type.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(nextId++);
        if (params != null) {
            c.setRawParameters(params);
        }
        if (strParams != null) {
            c.setParameterStrings(strParams);
        }
        c.setTerminalXLabels(xLabels);
        c.setTerminalYLabels(yLabels);
        return c;
    }

    private static float[] extractSignal(final SimulationResult res, final String name) {
        final DataContainerGlobal dc = res.getDataContainer();
        for (int r = 0; r < dc.getRowLength(); r++) {
            if (name.equals(dc.getSignalName(r))) {
                final int len = dc.getMaximumTimeIndex(r) + 1;
                final float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    out[i] = dc.getValue(r, i);
                }
                return out;
            }
        }
        fail("Missing signal '" + name + "' in simulation result");
        return new float[0];
    }

    private record ErrorMetrics(double l2Rel, double linfRel) {
    }

    private static ErrorMetrics computeRelativeErrors(
            final float[] actual,
            final float[] ref,
            final int refStride) {
        final int n = Math.min(actual.length, (ref.length - 1) / refStride + 1);
        double errSq = 0.0;
        double refSq = 0.0;
        double maxErr = 0.0;
        double maxRef = 0.0;
        for (int i = 0; i < n; i++) {
            final double a = actual[i];
            final double r = ref[i * refStride];
            final double e = Math.abs(a - r);
            errSq += e * e;
            refSq += r * r;
            if (e > maxErr) {
                maxErr = e;
            }
            if (Math.abs(r) > maxRef) {
                maxRef = Math.abs(r);
            }
        }
        final double l2Rel = Math.sqrt(errSq / Math.max(refSq, 1e-30));
        final double linfRel = maxErr / Math.max(maxRef, 1e-12);
        return new ErrorMetrics(l2Rel, linfRel);
    }

    private static ErrorMetrics computeRelativeErrors(
            final float[] actual,
            final double[] ref) {
        final int n = Math.min(actual.length, ref.length);
        double errSq = 0.0;
        double refSq = 0.0;
        double maxErr = 0.0;
        double maxRef = 0.0;
        for (int i = 0; i < n; i++) {
            final double a = actual[i];
            final double r = ref[i];
            final double e = Math.abs(a - r);
            errSq += e * e;
            refSq += r * r;
            if (e > maxErr) {
                maxErr = e;
            }
            if (Math.abs(r) > maxRef) {
                maxRef = Math.abs(r);
            }
        }
        final double l2Rel = Math.sqrt(errSq / Math.max(refSq, 1e-30));
        final double linfRel = maxErr / Math.max(maxRef, 1e-12);
        return new ErrorMetrics(l2Rel, linfRel);
    }

    private static void assertWithinLimits(
            final String label,
            final ErrorMetrics m,
            final double l2Limit,
            final double linfLimit) {
        assertTrue(m.l2Rel() <= l2Limit,
                String.format(Locale.ROOT, "%s L2 rel error %.4f%% exceeds %.4f%%",
                        label, m.l2Rel() * 100.0, l2Limit * 100.0));
        assertTrue(m.linfRel() <= linfLimit,
                String.format(Locale.ROOT, "%s Linf rel error %.4f%% exceeds %.4f%%",
                        label, m.linfRel() * 100.0, linfLimit * 100.0));
    }

    private static double lerpSample(final float[] sig, final double dt, final double t) {
        final double pos = t / dt;
        final int idx = Math.max(0, Math.min(sig.length - 1, (int) Math.floor(pos)));
        if (idx >= sig.length - 1) {
            return sig[idx];
        }
        final double frac = pos - idx;
        return sig[idx] + frac * (sig[idx + 1] - sig[idx]);
    }

    @Test
    @DisplayName("1. Buck converter CCM: iL(t) and vC(t) match independent RK4 ODE oracle")
    void buckConverterCcmMatchesRk4Oracle() {
        final double vIn = 24.0;
        final double duty = 0.5;
        final double fSw = 20_000.0;
        final double rOn = 0.01;
        final double l = 500e-6;
        final double c = 100e-6;
        final double rLoad = 5.0;
        final double dt = 2.0e-7;
        final double duration = 2.0e-3; // 40 switching cycles

        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "Vin", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, vIn}, new String[]{"n_in"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S1", 25, 30, ComponentTerminals.WEST_EAST,
                new double[]{1e6, rOn, 1e6}, new String[]{"n_in"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_D, "D1", 35, 50, ComponentTerminals.SOUTH_NORTH,
                new double[]{1e6, 0.0, rOn, 1e6}, new String[]{"0"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "L1", 50, 30, ComponentTerminals.WEST_EAST,
                new double[]{l, 0.0}, new String[]{"n_sw"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 65, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 80, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{rLoad}, new String[]{"n_out"}, new String[]{"0"}));

        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_CONSTANT, "C_d", 10, 100,
                new double[]{duty}, null, new String[0], new String[]{"duty"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Tri", 10, 120,
                new double[]{403, 0.5, fSw, 0.5, 0.0, 0.5},
                null, new String[0], new String[]{"tri"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GE, "Cmp", 30, 110,
                new double[0], null, new String[]{"duty", "tri"}, new String[]{"g1"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "Gate1", 50, 110,
                new double[0], new String[]{"/S1"}, new String[]{"g1"}, new String[0]));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_buck_ccm.ipes")
                .circuitModel(m)
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_sw", "n_out", "I(L1)"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] vSw = extractSignal(res, "n_sw");
        final float[] vC = extractSignal(res, "n_out");
        final float[] iL = extractSignal(res, "I(L1)");

        // Independent 4th-order Runge-Kutta integrator on the switched node voltage v_sw(t)
        // State: diL/dt = (v_sw(t) - vC) / L, dvC/dt = (iL - vC / Rload) / C
        final int n = vC.length;
        final double[] rkIl = new double[n];
        final double[] rkVc = new double[n];
        double curIl = 0.0;
        double curVc = 0.0;
        rkIl[0] = curIl;
        rkVc[0] = curVc;
        final int subSteps = 8;
        final double h = dt / subSteps;
        for (int i = 0; i < n - 1; i++) {
            double t = i * dt;
            for (int s = 0; s < subSteps; s++) {
                final double v1 = lerpSample(vSw, dt, t);
                final double v2 = lerpSample(vSw, dt, t + 0.5 * h);
                final double v4 = lerpSample(vSw, dt, t + h);

                final double k1i = (v1 - curVc) / l;
                final double k1v = (curIl - curVc / rLoad) / c;

                final double i2 = curIl + 0.5 * h * k1i;
                final double c2 = curVc + 0.5 * h * k1v;
                final double k2i = (v2 - c2) / l;
                final double k2v = (i2 - c2 / rLoad) / c;

                final double i3 = curIl + 0.5 * h * k2i;
                final double c3 = curVc + 0.5 * h * k2v;
                final double k3i = (v2 - c3) / l;
                final double k3v = (i3 - c3 / rLoad) / c;

                final double i4 = curIl + h * k3i;
                final double c4 = curVc + h * k3v;
                final double k4i = (v4 - c4) / l;
                final double k4v = (i4 - c4 / rLoad) / c;

                curIl += (h / 6.0) * (k1i + 2.0 * k2i + 2.0 * k3i + k4i);
                curVc += (h / 6.0) * (k1v + 2.0 * k2v + 2.0 * k3v + k4v);
                t += h;
            }
            rkIl[i + 1] = curIl;
            rkVc[i + 1] = curVc;
        }

        assertWithinLimits("Buck CCM iL(t)", computeRelativeErrors(iL, rkIl),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
        assertWithinLimits("Buck CCM vC(t)", computeRelativeErrors(vC, rkVc),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
    }

    @Test
    @DisplayName("2. Boost converter transient & steady state matches fine-step reference oracle")
    void boostConverterMatchesFineStepOracle() {
        final double vIn = 12.0;
        final double duty = 0.5;
        final double fSw = 50_000.0;
        final double dtTest = 2.0e-7;
        final int refine = 4;
        final double dtRef = dtTest / refine;
        final double duration = 3.0e-3;

        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        final SimulationResult testRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_boost_test.ipes")
                .circuitModel(buildBoostModel(vIn, duty, fSw))
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dtTest)
                .simulationDuration(duration)
                .signals(List.of("n_out", "I(L1)"))
                .build());
        assertTrue(testRes.isSuccess(), testRes.getErrorMessage());

        final SimulationResult refRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_boost_ref.ipes")
                .circuitModel(buildBoostModel(vIn, duty, fSw))
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dtRef)
                .simulationDuration(duration)
                .signals(List.of("n_out", "I(L1)"))
                .build());
        assertTrue(refRes.isSuccess(), refRes.getErrorMessage());

        assertWithinLimits("Boost vC(t)",
                computeRelativeErrors(extractSignal(testRes, "n_out"), extractSignal(refRes, "n_out"), refine),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
        assertWithinLimits("Boost iL(t)",
                computeRelativeErrors(extractSignal(testRes, "I(L1)"), extractSignal(refRes, "I(L1)"), refine),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
    }

    private static CircuitModel buildBoostModel(final double vIn, final double duty, final double fSw) {
        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "Vin", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, vIn}, new String[]{"n_in"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "L1", 25, 30, ComponentTerminals.WEST_EAST,
                new double[]{200e-6, 0.0}, new String[]{"n_in"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S1", 40, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{1e6, 0.02, 1e6}, new String[]{"n_sw"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_D, "D1", 55, 30, ComponentTerminals.WEST_EAST,
                new double[]{1e6, 0.5, 0.02, 1e6}, new String[]{"n_sw"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 70, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{50e-6, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 85, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{20.0}, new String[]{"n_out"}, new String[]{"0"}));

        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_CONSTANT, "C_d", 10, 100,
                new double[]{duty}, null, new String[0], new String[]{"duty"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Tri", 10, 120,
                new double[]{403, 0.5, fSw, 0.5, 0.0, 0.5},
                null, new String[0], new String[]{"tri"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GE, "Cmp", 30, 110,
                new double[0], null, new String[]{"duty", "tri"}, new String[]{"g1"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "Gate1", 50, 110,
                new double[0], new String[]{"/S1"}, new String[]{"g1"}, new String[0]));
        return m;
    }

    @Test
    @DisplayName("3. Single-phase H-bridge SPWM into RL load matches RK4 ODE oracle")
    void hBridgeSpwmRlMatchesRk4Oracle() {
        final double vDc = 100.0;
        final double rLoad = 10.0;
        final double lLoad = 5.0e-3;
        final double fMod = 100.0;
        final double fCar = 4_000.0;
        final double modIdx = 0.8;
        final double dt = 2.0e-6;
        final double duration = 10.0e-3; // 1 fundamental period

        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "Vdc", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, vDc}, new String[]{"dc_p"}, new String[]{"0"}));

        // 4 ideal switches forming full H-bridge
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S1", 30, 20, ComponentTerminals.NORTH_SOUTH,
                new double[]{1e6, 0.01, 1e6}, new String[]{"dc_p"}, new String[]{"a"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S2", 30, 60, ComponentTerminals.NORTH_SOUTH,
                new double[]{1e6, 0.01, 1e6}, new String[]{"a"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S3", 70, 20, ComponentTerminals.NORTH_SOUTH,
                new double[]{1e6, 0.01, 1e6}, new String[]{"dc_p"}, new String[]{"b"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S4", 70, 60, ComponentTerminals.NORTH_SOUTH,
                new double[]{1e6, 0.01, 1e6}, new String[]{"b"}, new String[]{"0"}));

        // RL load between legs a and b
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 45, 40, ComponentTerminals.WEST_EAST,
                new double[]{rLoad}, new String[]{"a"}, new String[]{"mid"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "Lload", 55, 40, ComponentTerminals.WEST_EAST,
                new double[]{lLoad, 0.0}, new String[]{"mid"}, new String[]{"b"}));

        // Bipolar SPWM: sine reference vs triangle carrier
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Mod", 10, 100,
                new double[]{402, modIdx, fMod, 0.0, 0.0, 0.5},
                null, new String[0], new String[]{"mod"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Car", 10, 120,
                new double[]{403, 1.0, fCar, 0.0, 0.0, 0.5},
                null, new String[0], new String[]{"car"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GE, "CmpP", 30, 100,
                new double[0], null, new String[]{"mod", "car"}, new String[]{"g_hi"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_NOT, "Inv", 30, 120,
                new double[0], null, new String[]{"g_hi"}, new String[]{"g_lo"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "G1", 55, 95,
                new double[0], new String[]{"/S1"}, new String[]{"g_hi"}, new String[0]));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "G4", 55, 110,
                new double[0], new String[]{"/S4"}, new String[]{"g_hi"}, new String[0]));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "G2", 55, 125,
                new double[0], new String[]{"/S2"}, new String[]{"g_lo"}, new String[0]));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "G3", 55, 140,
                new double[0], new String[]{"/S3"}, new String[]{"g_lo"}, new String[0]));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_hbridge_spwm.ipes")
                .circuitModel(m)
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("a", "b", "I(Lload)"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] va = extractSignal(res, "a");
        final float[] vb = extractSignal(res, "b");
        final float[] iLoad = extractSignal(res, "I(Lload)");
        final float[] vab = new float[va.length];
        for (int i = 0; i < va.length; i++) {
            vab[i] = va[i] - vb[i];
        }

        // RK4 integration of L * di/dt + R * i = v_ab(t)
        final int n = vab.length;
        final double[] rkI = new double[n];
        double curI = 0.0;
        rkI[0] = curI;
        final int subSteps = 8;
        final double h = dt / subSteps;
        for (int i = 0; i < n - 1; i++) {
            double t = i * dt;
            for (int s = 0; s < subSteps; s++) {
                final double v1 = lerpSample(vab, dt, t);
                final double v2 = lerpSample(vab, dt, t + 0.5 * h);
                final double v4 = lerpSample(vab, dt, t + h);

                final double k1 = (v1 - rLoad * curI) / lLoad;
                final double k2 = (v2 - rLoad * (curI + 0.5 * h * k1)) / lLoad;
                final double k3 = (v2 - rLoad * (curI + 0.5 * h * k2)) / lLoad;
                final double k4 = (v4 - rLoad * (curI + h * k3)) / lLoad;
                curI += (h / 6.0) * (k1 + 2.0 * k2 + 2.0 * k3 + k4);
                t += h;
            }
            rkI[i + 1] = curI;
        }

        assertWithinLimits("H-Bridge SPWM iLoad(t)", computeRelativeErrors(iLoad, rkI),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
    }

    @Test
    @DisplayName("4. Diode rectifier with RC load matches fine-step reference oracle")
    void diodeRectifierRcMatchesFineStepOracle() {
        final double amp = 20.0;
        final double freq = 500.0;
        final double dtTest = 5.0e-6;
        final int refine = 5;
        final double dtRef = dtTest / refine;
        final double duration = 6.0e-3; // 3 full cycles

        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        final SimulationResult testRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_diode_rc_test.ipes")
                .circuitModel(buildDiodeRectifierRcModel(amp, freq))
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dtTest)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(testRes.isSuccess(), testRes.getErrorMessage());

        final SimulationResult refRes = engine.runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_diode_rc_ref.ipes")
                .circuitModel(buildDiodeRectifierRcModel(amp, freq))
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dtRef)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(refRes.isSuccess(), refRes.getErrorMessage());

        assertWithinLimits("Diode Rectifier RC vOut(t)",
                computeRelativeErrors(extractSignal(testRes, "n_out"), extractSignal(refRes, "n_out"), refine),
                DEFAULT_L2_REL_LIMIT, DEFAULT_LINF_REL_LIMIT);
    }

    private static CircuitModel buildDiodeRectifierRcModel(final double amp, final double freq) {
        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "Vac", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_SIN_NEW, amp, freq, 0.0, 0.0, 0.0},
                new String[]{"n_ac"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rs", 25, 30, ComponentTerminals.WEST_EAST,
                new double[]{1.0}, new String[]{"n_ac"}, new String[]{"n_d"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_D, "D1", 40, 30, ComponentTerminals.WEST_EAST,
                new double[]{1e6, 0.7, 0.05, 1e6}, new String[]{"n_d"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 60, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{220e-6, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 75, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{50.0}, new String[]{"n_out"}, new String[]{"0"}));
        return m;
    }

    @Test
    @DisplayName("5. Underdamped RLC step response (SOLVER_TRBDF2) matches exact damped sinusoid (L2 < 0.2%, Linf < 0.5%)")
    void underdampedRlcStepMatchesExactAnalyticalSolution() {
        final double v0 = 10.0;
        final double r = 2.0;
        final double l = 1.0e-3;
        final double c = 10.0e-6;
        final double alpha = r / (2.0 * l);
        final double omega0Sq = 1.0 / (l * c);
        final double omegaD = Math.sqrt(omega0Sq - alpha * alpha);
        final double dt = 1.0e-6;
        final double duration = 2.5e-3;

        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "U1", 10, 50, ComponentTerminals.WEST_EAST,
                new double[]{SourceType.QUELLE_DC_NEW, v0}, new String[]{"n_in"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "R1", 25, 50, ComponentTerminals.WEST_EAST,
                new double[]{r}, new String[]{"n_in"}, new String[]{"n_rl"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "L1", 40, 50, ComponentTerminals.WEST_EAST,
                new double[]{l, 0.0}, new String[]{"n_rl"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 55, 50, ComponentTerminals.WEST_EAST,
                new double[]{c, 0.0}, new String[]{"n_out"}, new String[]{"0"}));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitFile("tier2_rlc_step_trbdf2.ipes")
                .circuitModel(m)
                .solverType(SolverType.SOLVER_TRBDF2)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(List.of("n_out"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] vC = extractSignal(res, "n_out");
        final DoubleUnaryOperator exact = t -> v0 * (1.0 - Math.exp(-alpha * t)
                * (Math.cos(omegaD * t) + (alpha / omegaD) * Math.sin(omegaD * t)));
        final double[] ref = new double[vC.length];
        for (int i = 0; i < vC.length; i++) {
            ref[i] = exact.applyAsDouble(i * dt);
        }

        assertWithinLimits("Underdamped RLC step (TR-BDF2)", computeRelativeErrors(vC, ref),
                RLC_L2_REL_LIMIT, RLC_LINF_REL_LIMIT);
    }
}
