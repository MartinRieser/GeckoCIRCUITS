/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.simulation;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.allg.SolverType;
import gecko.core.thermal.ThermalCoupling;
import gecko.core.thermal.ThermalRCModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that caching unchanged Matrix A builds/factorizations produces
 * bit-for-bit identical waveforms to rebuilding Matrix A on every solve.
 */
class MatrixACachingEquivalenceTest {

    private static Path resolveExample(String fileName) {
        Path direct = Path.of("examples", fileName);
        if (Files.exists(direct)) {
            return direct.toAbsolutePath().normalize();
        }
        Path fromModule = Path.of("..", "..", "examples", fileName);
        assertTrue(Files.exists(fromModule), "Could not locate example: " + fileName);
        return fromModule.toAbsolutePath().normalize();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "buck.ipes",
            "closed_loop_buck.ipes",
            "flyback.ipes",
            "hbridge_inverter_thermal.ipes",
            "opamp_active_filter_limiter.ipes",
            "nonlin_rel_four_curves.ipes",
            "asm_open_loop_vf_inverter.ipes",
            "emc_saturable_buck_thermal.ipes"
    })
    void cachedAndUncachedMatrixAProduceIdenticalWaveforms(String exampleFile) throws Exception {
        Path path = resolveExample(exampleFile);
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        double dt = model.getTimeStep() > 0.0 ? model.getTimeStep() : 1e-6;
        double duration = Math.min(model.getSimulationDuration(), Math.max(dt * 300.0, 2e-3));

        SimulationResult cached = assertBitExactEquivalence(() -> SimulationConfig.builder()
                .circuitFile(path.toString())
                .stepWidth(dt)
                .simulationDuration(duration), exampleFile);
        if (exampleFile.equals("buck.ipes")
                || exampleFile.equals("closed_loop_buck.ipes")) {
            Object hits = cached.getMetadata().get("luFactorizationCacheHits");
            assertInstanceOf(Number.class, hits, exampleFile + " should report LU cache hits");
            assertTrue(((Number) hits).longValue() > 0L,
                    exampleFile + " should hit switching-state LU cache, got " + hits);
        }
    }

    @Test
    void cachedAndUncachedMatchInSparseSolverMode() throws Exception {
        Path path = resolveExample("buck.ipes");
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        double dt = model.getTimeStep() > 0.0 ? model.getTimeStep() : 1e-6;
        double duration = Math.min(model.getSimulationDuration(), 300.0 * dt);

        SimulationResult cached = assertBitExactEquivalence(() -> SimulationConfig.builder()
                .circuitFile(path.toString())
                .stepWidth(dt)
                .simulationDuration(duration)
                .matrixSolverKind(MatrixSolverKind.SPARSE), "buck.ipes (sparse)");
        Object hits = cached.getMetadata().get("luFactorizationCacheHits");
        assertInstanceOf(Number.class, hits);
        assertTrue(((Number) hits).longValue() > 0L, "Expected sparse LU cache hits > 0, got " + hits);
    }

    @Test
    void cachedAndUncachedMatchInAdaptiveMode() throws Exception {
        Path path = resolveExample("buck.ipes");
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        double dt = model.getTimeStep() > 0.0 ? model.getTimeStep() : 1e-6;
        double duration = Math.min(model.getSimulationDuration(), 300.0 * dt);

        assertBitExactEquivalence(() -> SimulationConfig.builder()
                .circuitFile(path.toString())
                .stepWidth(dt)
                .simulationDuration(duration)
                .adaptiveStepSize(true), "buck.ipes (adaptive)");
    }

    @Test
    void cachedAndUncachedMatchInShockleyNewtonRaphsonMode() throws Exception {
        Path path = resolveExample("buck.ipes");
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        double dt = model.getTimeStep() > 0.0 ? model.getTimeStep() : 1e-6;
        double duration = Math.min(model.getSimulationDuration(), 300.0 * dt);

        assertBitExactEquivalence(() -> SimulationConfig.builder()
                .circuitFile(path.toString())
                .stepWidth(dt)
                .simulationDuration(duration)
                .semiconductorModel(SemiconductorModelKind.SHOCKLEY_NEWTON_RAPHSON),
                "buck.ipes (shockley_nr)");
    }

    @Test
    void cachedAndUncachedMatchWithThermalResistorSelfHeating() {
        SimulationResult cached = assertBitExactEquivalence(() -> {
            ThermalRCModel thermal = ThermalRCModel.cauer(
                    new double[]{10.0}, new double[]{1e-3}, 25.0);
            return SimulationConfig.builder()
                    .circuitModel(buildThermalDividerModel())
                    .stepWidth(1e-4)
                    .simulationDuration(0.1)
                    .solverType(SolverType.SOLVER_BE)
                    .signals(List.of("uMid"))
                    .enableThermalDomain(true)
                    .thermalCoupling(ThermalCoupling.forResistor("R2", thermal, 3.9e-3));
        }, "thermal resistor self-heating");

        float[] uMid = cached.getSignalData(0);
        assertTrue(uMid.length > 10, "Expected multiple logged samples for uMid");
        double drift = Math.abs(uMid[uMid.length - 1] - uMid[0]);
        assertTrue(drift > 0.1,
                "Expected thermal feedback to drift R2 divider voltage > 0.1 V, got " + drift);
    }

    private static CircuitModel buildThermalDividerModel() {
        final double supplyVoltage = 10.0;
        final double resistance = 10.0;
        final CircuitModel model = new CircuitModel();

        final CircuitModel.ComponentData u = new CircuitModel.ComponentData(4, "U", 20, 14, 503);
        final double[] uParams = new double[21];
        uParams[0] = 401.0;
        uParams[1] = supplyVoltage;
        u.setRawParameters(uParams);
        model.addCircuitComponent(u);

        final CircuitModel.ComponentData r1 = new CircuitModel.ComponentData(1, "R1", 18, 9, 504);
        r1.setRawParameters(new double[]{resistance});
        model.addCircuitComponent(r1);

        final CircuitModel.ComponentData r2 = new CircuitModel.ComponentData(1, "R2", 12, 9, 504);
        r2.setRawParameters(new double[]{resistance});
        r2.setTerminalXLabels(new String[]{"uMid"});
        model.addCircuitComponent(r2);

        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{20, 12}, {20, 11}, {20, 10}, {20, 9}}));
        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{16, 9}, {15, 9}, {14, 9}}));
        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{10, 9}, {10, 10}, {10, 11}, {10, 12}, {10, 13}, {10, 14}, {10, 15},
                        {10, 16}, {11, 16}, {12, 16}, {13, 16}, {14, 16}, {15, 16}, {16, 16},
                        {17, 16}, {18, 16}, {19, 16}, {20, 16}}));
        return model;
    }

    private static SimulationResult assertBitExactEquivalence(
            Supplier<SimulationConfig.Builder> builderSupplier, String label) {
        SimulationResult uncached = new HeadlessSimulationEngine()
                .runSimulation(builderSupplier.get().matrixACacheEnabled(false).build());
        assertTrue(uncached.isSuccess(), () -> label + " uncached failed: " + uncached.getErrorMessage());

        SimulationResult cached = new HeadlessSimulationEngine()
                .runSimulation(builderSupplier.get().matrixACacheEnabled(true).build());
        assertTrue(cached.isSuccess(), () -> label + " cached failed: " + cached.getErrorMessage());

        assertArrayEquals(uncached.getTimeArray(), cached.getTimeArray(),
                label + ": time grid mismatch");
        assertArrayEquals(uncached.getSignalNames(), cached.getSignalNames(),
                label + ": signal names mismatch");
        for (int s = 0; s < uncached.getSignalNames().length; s++) {
            assertArrayEquals(uncached.getSignalData(s), cached.getSignalData(s),
                    label + ": waveform mismatch for signal '" + uncached.getSignalNames()[s] + "'");
        }
        return cached;
    }
}
