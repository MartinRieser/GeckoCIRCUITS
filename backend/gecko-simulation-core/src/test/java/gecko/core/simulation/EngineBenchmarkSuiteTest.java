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
import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.ConstantCalculator;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.math.LUDecomposition;
import gecko.core.simulation.solver.sparse.SparseLU;
import gecko.core.simulation.solver.sparse.SparseMatrix;
import gecko.core.simulation.solver.sparse.TripletMatrixAccumulator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opt-in headless engine benchmark suite tagged {@code @Tag("bench")}.
 *
 * <p>Excluded from the default {@code mvn test} lifecycle. Execute with:
 * {@code mvn -o test -Pbench -pl backend/gecko-simulation-core}.
 *
 * <p>Uses warmup + timed {@link System#nanoTime()} iterations with zero external
 * benchmark dependencies and asserts only functional sanity (finite waveforms,
 * positive throughput) to avoid brittle wall-clock CI failures.
 */
@Tag("bench")
class EngineBenchmarkSuiteTest {

    private static final double NANOS_PER_MS = 1.0e6;
    private static final double NANOS_PER_SEC = 1.0e9;

    private record BenchRow(String name, long ops, double wallMs, double opsPerSec, String detail) {
    }

    private static long nextId = 500_000L;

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

    private static void assertAllFinite(final SimulationResult res, final String label) {
        assertTrue(res.isSuccess(), label + " failed: " + res.getErrorMessage());
        assertTrue(res.getSignalNames().length > 0, label + " produced no signals");
        for (int s = 0; s < res.getSignalNames().length; s++) {
            final float[] data = res.getSignalData(s);
            assertTrue(data.length > 10, label + " signal " + res.getSignalNames()[s] + " too short");
            for (float v : data) {
                assertTrue(Float.isFinite(v), label + " non-finite value in " + res.getSignalNames()[s]);
            }
        }
    }

    private static void printSummaryTable(final List<BenchRow> rows) {
        System.out.println();
        System.out.println("=====================================================================================================");
        System.out.println(" GeckoCIRCUITS Engine Benchmark Suite (-Pbench, System.nanoTime, no JMH)");
        System.out.println("=====================================================================================================");
        System.out.printf(Locale.ROOT, "%-42s %10s %10s %14s  %s%n",
                "Benchmark", "Ops/Steps", "Wall (ms)", "Ops/sec", "Detail");
        System.out.println("-----------------------------------------------------------------------------------------------------");
        for (BenchRow row : rows) {
            System.out.printf(Locale.ROOT, "%-42s %10d %10.2f %14.1f  %s%n",
                    row.name(), row.ops(), row.wallMs(), row.opsPerSec(), row.detail());
        }
        System.out.println("=====================================================================================================");
        System.out.println();
    }

    /**
     * Builds a 20 kHz synchronous-rectified/diode Buck converter (Vin=24V, D=0.5, L=200uH, C=100uF, R=5Ohm).
     */
    private static CircuitModel buildBuck20kHzModel() {
        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "Vin", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, 24.0}, new String[]{"n_in"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S1", 25, 30, ComponentTerminals.WEST_EAST,
                new double[]{1e6, 0.01, 1e6}, new String[]{"n_in"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_D, "D1", 35, 50, ComponentTerminals.SOUTH_NORTH,
                new double[]{1e6, 0.5, 0.01, 1e6}, new String[]{"0"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "L1", 50, 30, ComponentTerminals.WEST_EAST,
                new double[]{200e-6, 0.0}, new String[]{"n_sw"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 65, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{100e-6, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 80, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{5.0}, new String[]{"n_out"}, new String[]{"0"}));

        // 20 kHz PWM: duty = 0.5 -> triangular carrier [0, 1] vs 0.5
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_CONSTANT, "C_d", 10, 100,
                new double[]{0.5}, null, new String[0], new String[]{"duty"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Tri", 10, 120,
                new double[]{403, 0.5, 20_000.0, 0.5, 0.0, 0.5},
                null, new String[0], new String[]{"tri"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GE, "Cmp", 30, 110,
                new double[0], null, new String[]{"duty", "tri"}, new String[]{"g1"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "Gate1", 50, 110,
                new double[0], new String[]{"/S1"}, new String[]{"g1"}, new String[0]));
        return m;
    }

    /**
     * Builds an N-node RC/resistive ladder driven by a DC step source.
     */
    private static CircuitModel buildRcLadderModel(final int nodes) {
        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "U1", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, 10.0}, new String[]{"n0"}, new String[]{"0"}));
        for (int i = 0; i < nodes; i++) {
            final String left = "n" + i;
            final String right = "n" + (i + 1);
            m.addCircuitComponent(comp(CircuitTypCore.LK_R, "R" + i, 20 + i * 2, 30, ComponentTerminals.WEST_EAST,
                    new double[]{10.0}, new String[]{left}, new String[]{right}));
            m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C" + i, 20 + i * 2, 50, ComponentTerminals.NORTH_SOUTH,
                    new double[]{10e-6, 0.0}, new String[]{right}, new String[]{"0"}));
        }
        return m;
    }

    /**
     * Builds a switched RLC transient circuit for TR-BDF2 vs TRZ comparison.
     */
    private static CircuitModel buildSwitchedRlcModel() {
        final CircuitModel m = new CircuitModel();
        m.addCircuitComponent(comp(CircuitTypCore.LK_U, "U1", 10, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{SourceType.QUELLE_DC_NEW, 48.0}, new String[]{"n_in"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_S, "S1", 25, 30, ComponentTerminals.WEST_EAST,
                new double[]{1e6, 0.01, 1e6}, new String[]{"n_in"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_D, "D1", 35, 50, ComponentTerminals.SOUTH_NORTH,
                new double[]{1e6, 0.7, 0.01, 1e6}, new String[]{"0"}, new String[]{"n_sw"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "R1", 45, 30, ComponentTerminals.WEST_EAST,
                new double[]{1.0}, new String[]{"n_sw"}, new String[]{"n_rl"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_L, "L1", 60, 30, ComponentTerminals.WEST_EAST,
                new double[]{50e-6, 0.0}, new String[]{"n_rl"}, new String[]{"n_out"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_C, "C1", 75, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{20e-6, 0.0}, new String[]{"n_out"}, new String[]{"0"}));
        m.addCircuitComponent(comp(CircuitTypCore.LK_R, "Rload", 90, 50, ComponentTerminals.NORTH_SOUTH,
                new double[]{10.0}, new String[]{"n_out"}, new String[]{"0"}));

        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_CONSTANT, "C_d", 10, 100,
                new double[]{0.5}, null, new String[0], new String[]{"duty"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_SIGNAL, "Tri", 10, 120,
                new double[]{403, 0.5, 50_000.0, 0.5, 0.0, 0.5},
                null, new String[0], new String[]{"tri"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GE, "Cmp", 30, 110,
                new double[0], null, new String[]{"duty", "tri"}, new String[]{"g1"}));
        m.addControlComponent(ctrlComp(CircuitTypCore.CTRL_GATE, "Gate1", 50, 110,
                new double[0], new String[]{"/S1"}, new String[]{"g1"}, new String[0]));
        return m;
    }

    /**
     * Builds a diagonally dominant sparse tridiagonal/banded matrix of order {@code n}.
     */
    private static void fillBandedLadderMatrix(final double[] flat, final TripletMatrixAccumulator triplets, final int n) {
        triplets.reset();
        for (int i = 0; i < n; i++) {
            final double diag = 4.0 + 0.01 * (i % 7);
            flat[i * n + i] = diag;
            triplets.add(i, i, diag);
            if (i + 1 < n) {
                flat[i * n + (i + 1)] = -1.0;
                flat[(i + 1) * n + i] = -1.0;
                triplets.add(i, i + 1, -1.0);
                triplets.add(i + 1, i, -1.0);
            }
            if (i + 10 < n) {
                flat[i * n + (i + 10)] = -0.2;
                flat[(i + 10) * n + i] = -0.2;
                triplets.add(i, i + 10, -0.2);
                triplets.add(i + 10, i, -0.2);
            }
        }
    }

    @Test
    @DisplayName("Engine benchmark suite: Buck, Sparse ladder, TR-BDF2 vs TRZ, Script VM, Dense vs Sparse LU")
    void runBenchmarkSuite() throws Exception {
        final List<BenchRow> rows = new ArrayList<>();
        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();

        // (a) Dense switched Buck converter (20 kHz, fixed step)
        final double buckDt = 2.0e-7;
        final double buckDur = 2.0e-3; // 10,000 steps (40 switching cycles)
        final long buckSteps = Math.round(buckDur / buckDt);
        final SimulationConfig buckCfg = SimulationConfig.builder()
                .circuitFile("bench_buck_20khz.ipes")
                .circuitModel(buildBuck20kHzModel())
                .solverType(SolverType.SOLVER_BE)
                .matrixSolverKind(MatrixSolverKind.DENSE)
                .matrixACacheEnabled(true)
                .stepWidth(buckDt)
                .simulationDuration(buckDur)
                .signals(List.of("n_out", "I(L1)"))
                .build();
        // Warmup
        assertAllFinite(engine.runSimulation(buckCfg), "buck-warmup");
        final int buckIters = 3;
        long buckTotalNanos = 0L;
        long lastHits = 0L;
        long lastMisses = 0L;
        for (int i = 0; i < buckIters; i++) {
            final long t0 = System.nanoTime();
            final SimulationResult res = engine.runSimulation(buckCfg);
            buckTotalNanos += System.nanoTime() - t0;
            assertAllFinite(res, "buck-" + i);
            lastHits = ((Number) res.getMetadata().getOrDefault("luFactorizationCacheHits", 0L)).longValue();
            lastMisses = ((Number) res.getMetadata().getOrDefault("luFactorizationCacheMisses", 0L)).longValue();
        }
        final double buckHitRate = (lastHits + lastMisses) > 0
                ? (100.0 * lastHits / (lastHits + lastMisses)) : 0.0;
        final double buckWallMs = (buckTotalNanos / (double) buckIters) / NANOS_PER_MS;
        final double buckStepsPerSec = buckSteps / ((buckTotalNanos / (double) buckIters) / NANOS_PER_SEC);
        assertTrue(buckStepsPerSec > 0.0);
        rows.add(new BenchRow("a) Buck 20kHz (Dense, cached)", buckSteps, buckWallMs, buckStepsPerSec,
                String.format(Locale.ROOT, "luCacheHitRate=%.2f%% (%d/%d)",
                        buckHitRate, lastHits, lastHits + lastMisses)));

        // (b) Sparse RC/resistive ladder (N = 120 nodes, SparseLU AMD ordering)
        final int ladderNodes = 120;
        final double ladderDt = 1.0e-5;
        final double ladderDur = 5.0e-3; // 500 steps
        final long ladderSteps = Math.round(ladderDur / ladderDt);
        final SimulationConfig ladderCfg = SimulationConfig.builder()
                .circuitFile("bench_rc_ladder_120.ipes")
                .circuitModel(buildRcLadderModel(ladderNodes))
                .solverType(SolverType.SOLVER_BE)
                .matrixSolverKind(MatrixSolverKind.SPARSE)
                .stepWidth(ladderDt)
                .simulationDuration(ladderDur)
                .signals(List.of("n" + ladderNodes))
                .build();
        assertAllFinite(engine.runSimulation(ladderCfg), "ladder-warmup");
        final int ladderIters = 3;
        long ladderTotalNanos = 0L;
        for (int i = 0; i < ladderIters; i++) {
            final long t0 = System.nanoTime();
            final SimulationResult res = engine.runSimulation(ladderCfg);
            ladderTotalNanos += System.nanoTime() - t0;
            assertAllFinite(res, "ladder-" + i);
            assertEquals("SparseMatrixSolver", res.getMetadata().get("matrixSolver"));
        }
        final double ladderWallMs = (ladderTotalNanos / (double) ladderIters) / NANOS_PER_MS;
        final double ladderStepsPerSec = ladderSteps / ((ladderTotalNanos / (double) ladderIters) / NANOS_PER_SEC);
        assertTrue(ladderStepsPerSec > 0.0);
        rows.add(new BenchRow("b) Sparse RC Ladder (N=120, AMD)", ladderSteps, ladderWallMs, ladderStepsPerSec,
                "SparseMatrixSolver"));

        // (c) SOLVER_TRBDF2 vs SOLVER_TRZ switched RLC transient
        final double rlcDt = 2.0e-7;
        final double rlcDur = 1.0e-3; // 5,000 steps
        final long rlcSteps = Math.round(rlcDur / rlcDt);
        for (SolverType solver : new SolverType[]{SolverType.SOLVER_TRZ, SolverType.SOLVER_TRBDF2}) {
            final SimulationConfig rlcCfg = SimulationConfig.builder()
                    .circuitFile("bench_rlc_" + solver.name() + ".ipes")
                    .circuitModel(buildSwitchedRlcModel())
                    .solverType(solver)
                    .stepWidth(rlcDt)
                    .simulationDuration(rlcDur)
                    .signals(List.of("n_out", "I(L1)"))
                    .build();
            assertAllFinite(engine.runSimulation(rlcCfg), "rlc-warmup-" + solver);
            final int rlcIters = 3;
            long totalNanos = 0L;
            for (int i = 0; i < rlcIters; i++) {
                final long t0 = System.nanoTime();
                final SimulationResult res = engine.runSimulation(rlcCfg);
                totalNanos += System.nanoTime() - t0;
                assertAllFinite(res, "rlc-" + solver + "-" + i);
            }
            final double wallMs = (totalNanos / (double) rlcIters) / NANOS_PER_MS;
            final double stepsPerSec = rlcSteps / ((totalNanos / (double) rlcIters) / NANOS_PER_SEC);
            assertTrue(stepsPerSec > 0.0);
            rows.add(new BenchRow("c) Switched RLC (" + solver + ")", rlcSteps, wallMs, stepsPerSec,
                    "dt=200ns, 50kHz"));
        }

        // (d) ScriptBlockCalculator (ScriptBytecodeVm) expression-heavy loop
        final String script = """
                acc = 0.0;
                for (i = 1; i <= 8; i++) {
                    acc = acc + sin(xIN[0] * i + t * 100.0) * 0.5 + xIN[1] / (i + 1.0);
                }
                yOUT[0] = acc * 0.125 + cos(xIN[0]);
                """;
        final ScriptBlockCalculator scriptCalc = new ScriptBlockCalculator(2, 1, script, "acc = 0.0;", "");
        scriptCalc.setInputSignal(0, new ConstantCalculator(0.75), 0);
        scriptCalc.setInputSignal(1, new ConstantCalculator(3.14), 0);
        scriptCalc.initializeAtSimulationStart(1.0e-5);
        final int scriptWarmup = 5_000;
        final int scriptSteps = 20_000;
        for (int i = 0; i < scriptWarmup; i++) {
            AbstractControlCalculatable.setTime(i * 1.0e-5);
            scriptCalc.calculateYOUT(1.0e-5);
        }
        double scriptChecksum = 0.0;
        final long s0 = System.nanoTime();
        for (int i = 0; i < scriptSteps; i++) {
            AbstractControlCalculatable.setTime(i * 1.0e-5);
            scriptCalc.calculateYOUT(1.0e-5);
            scriptChecksum += scriptCalc._outputSignal[0][0];
        }
        final long scriptNanos = System.nanoTime() - s0;
        assertTrue(Double.isFinite(scriptChecksum), "Script VM output must be finite");
        final double scriptWallMs = scriptNanos / NANOS_PER_MS;
        final double scriptStepsPerSec = scriptSteps / (scriptNanos / NANOS_PER_SEC);
        assertTrue(scriptStepsPerSec > 0.0);
        rows.add(new BenchRow("d) ScriptBlockCalculator (8-iter loop)", scriptSteps, scriptWallMs, scriptStepsPerSec,
                String.format(Locale.ROOT, "checksum=%.3e", scriptChecksum)));

        // (e) Dense flat LUDecomposition.fromFlatRowMajor vs SparseLU factorization microbenchmark
        final int matN = 120;
        final double[] flatA = new double[matN * matN];
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(matN);
        fillBandedLadderMatrix(flatA, triplets, matN);
        final SparseMatrix sparseA = SparseMatrix.fromTriplets(matN, triplets);
        final int[] colPerm = SparseLU.computeColumnOrdering(sparseA);
        final double[] rhs = new double[matN];
        final double[] xDense = new double[matN];
        final double[] xSparse = new double[matN];
        for (int i = 0; i < matN; i++) {
            rhs[i] = 1.0 + 0.1 * i;
        }
        // Warmup
        for (int i = 0; i < 20; i++) {
            final LUDecomposition lu = LUDecomposition.fromFlatRowMajor(flatA, matN);
            lu.solveVector(rhs, xDense);
            final SparseLU slu = SparseLU.factorize(sparseA, colPerm);
            slu.solve(rhs, xSparse);
        }
        final int luIters = 200;
        double denseChecksum = 0.0;
        final long d0 = System.nanoTime();
        for (int i = 0; i < luIters; i++) {
            final LUDecomposition lu = LUDecomposition.fromFlatRowMajor(flatA, matN);
            lu.solveVector(rhs, xDense);
            denseChecksum += xDense[0];
        }
        final long denseNanos = System.nanoTime() - d0;
        assertTrue(Double.isFinite(denseChecksum));
        rows.add(new BenchRow("e1) Dense LU fromFlatRowMajor (N=120)", luIters,
                denseNanos / NANOS_PER_MS, luIters / (denseNanos / NANOS_PER_SEC),
                String.format(Locale.ROOT, "x[0]=%.6f", xDense[0])));

        double sparseChecksum = 0.0;
        final long sp0 = System.nanoTime();
        for (int i = 0; i < luIters; i++) {
            final SparseLU slu = SparseLU.factorize(sparseA, colPerm);
            slu.solve(rhs, xSparse);
            sparseChecksum += xSparse[0];
        }
        final long sparseNanos = System.nanoTime() - sp0;
        assertTrue(Double.isFinite(sparseChecksum));
        assertEquals(xDense[0], xSparse[0], 1e-10, "Dense and Sparse LU solutions must agree");
        rows.add(new BenchRow("e2) SparseLU factorize+solve (N=120)", luIters,
                sparseNanos / NANOS_PER_MS, luIters / (sparseNanos / NANOS_PER_SEC),
                String.format(Locale.ROOT, "x[0]=%.6f (AMD)", xSparse[0])));

        printSummaryTable(rows);
    }
}
