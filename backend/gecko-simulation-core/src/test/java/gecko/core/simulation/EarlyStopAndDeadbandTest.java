/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.simulation;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.CapacitorParameters;
import gecko.core.circuit.parameters.ResistorParameters;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.io.CircuitModel;
import gecko.core.thermal.ThermalCoupling;
import gecko.core.thermal.ThermalRCModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EarlyStopAndDeadbandTest {

    private static CircuitModel rcChargingCircuit(double vdc, double rOhm, double cFarad) {
        CircuitModel model = new CircuitModel();

        CircuitModel.ComponentData v = new CircuitModel.ComponentData(CircuitTypCore.LK_U.getTypeNumber(), "V1", 0, 0, 503);
        v.setUniqueObjectIdentifier(1L);
        double[] vp = new double[25];
        vp[SourceParameters.INDEX_SOURCE_TYPE] = 401;
        vp[SourceParameters.INDEX_VALUE_DC] = vdc;
        v.setRawParameters(vp);
        v.setTerminalXLabels(new String[]{"vin"});
        v.setTerminalYLabels(new String[]{"0"});
        model.addCircuitComponent(v);

        CircuitModel.ComponentData r = new CircuitModel.ComponentData(CircuitTypCore.LK_R.getTypeNumber(), "R1", 10, 0, 502);
        r.setUniqueObjectIdentifier(2L);
        double[] rp = new double[40];
        rp[ResistorParameters.INDEX_RESISTANCE] = rOhm;
        r.setRawParameters(rp);
        r.setTerminalXLabels(new String[]{"vin"});
        r.setTerminalYLabels(new String[]{"vc"});
        model.addCircuitComponent(r);

        CircuitModel.ComponentData c = new CircuitModel.ComponentData(CircuitTypCore.LK_C.getTypeNumber(), "C1", 20, 0, 503);
        c.setUniqueObjectIdentifier(3L);
        double[] cp = new double[15];
        cp[CapacitorParameters.INDEX_CAPACITANCE] = cFarad;
        cp[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = 0.0;
        c.setRawParameters(cp);
        c.setTerminalXLabels(new String[]{"vc"});
        c.setTerminalYLabels(new String[]{"0"});
        model.addCircuitComponent(c);

        return model;
    }

    @Test
    void earlyStopTriggersBeforeDurationEvenWhenSignalNotRecorded() {
        CircuitModel model = rcChargingCircuit(10.0, 1000.0, 1e-6); // tau = 1 ms
        EarlyStopCondition cond = new EarlyStopCondition(
                "vc", EarlyStopCondition.Operator.GE, 6.32, 0.0, 0.1e-3, 0.2e-3, "vc_reached_tau");
        SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(1e-5)
                .simulationDuration(10e-3)
                .signals(List.of("vin")) // intentionally omit vc
                .earlyStopCondition(cond)
                .build();

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());
        assertEquals(Boolean.TRUE, res.getMetadata().get("earlyStopped"));
        double stopTime = ((Number) res.getMetadata().get("earlyStopTime")).doubleValue();
        String reason = String.valueOf(res.getMetadata().get("earlyStopReason"));
        assertTrue(stopTime > 0.9e-3 && stopTime < 1.3e-3,
                "Expected stop near 1.1 ms, got " + stopTime + " reason=" + reason);
        assertEquals("vc", res.getMetadata().get("earlyStopSignal"));
        assertTrue(res.getMetadata().get("earlyStopReason").toString().contains("vc_reached_tau"));
        assertTrue(res.getTotalTimeSteps() < 200, "Simulation must terminate early, steps=" + res.getTotalTimeSteps());
    }

    @Test
    void earlyStopWithinBandAndHoldWorkWithAdaptiveStepping() {
        CircuitModel model = rcChargingCircuit(10.0, 1000.0, 1e-6); // tau = 1 ms
        EarlyStopCondition cond = new EarlyStopCondition(
                "vc", EarlyStopCondition.Operator.WITHIN_BAND, 10.0, 0.5, 0.2e-3, 0.0, "vc_settled");
        SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(20e-3)
                .adaptiveStepSize(true)
                .signals(List.of("vc"))
                .earlyStopCondition(cond)
                .build();

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(cfg);
        assertTrue(res.isSuccess(), res.getErrorMessage());
        assertEquals(Boolean.TRUE, res.getMetadata().get("earlyStopped"));
        double stopTime = ((Number) res.getMetadata().get("earlyStopTime")).doubleValue();
        assertTrue(stopTime < 5e-3, "Adaptive run should stop well before 20 ms, got " + stopTime);
        double[] t = res.getTimeArray();
        assertTrue(t[t.length - 1] <= stopTime + 1e-4,
                "Adaptive tail fill must not backfill rows past earlyStopTime");
    }

    @Test
    void matrixAParameterDeadbandSuppressesMicroInvalidationsForSlowThermalDrift() {
        // Without deadband (default 0.0), tiny R(T) drift invalidates Matrix A every step
        CircuitModel mExact = rcChargingCircuit(10.0, 100.0, 1e-5);
        ThermalRCModel thExact = ThermalRCModel.foster(new double[]{1.0}, new double[]{0.5}, 25.0);
        SimulationResult rExact = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(mExact)
                .stepWidth(1e-5)
                .simulationDuration(1e-3)
                .enableThermalDomain(true)
                .thermalCoupling(ThermalCoupling.forResistor("R1", thExact, 0.004))
                .signals(List.of("vc", "Tj_R1"))
                .build());
        assertTrue(rExact.isSuccess(), rExact.getErrorMessage());
        assertFalse(rExact.getMetadata().containsKey("matrixAParameterDeadband"));

        // With deadband=1e-4, slow temperature drift reuses cached Matrix A between threshold crossings
        CircuitModel mBand = rcChargingCircuit(10.0, 100.0, 1e-5);
        ThermalRCModel thBand = ThermalRCModel.foster(new double[]{1.0}, new double[]{0.5}, 25.0);
        SimulationResult rBand = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(mBand)
                .stepWidth(1e-5)
                .simulationDuration(1e-3)
                .enableThermalDomain(true)
                .thermalCoupling(ThermalCoupling.forResistor("R1", thBand, 0.004))
                .matrixAParameterDeadband(1e-4)
                .signals(List.of("vc", "Tj_R1"))
                .build());
        assertTrue(rBand.isSuccess(), rBand.getErrorMessage());
        assertEquals(1e-4, ((Number) rBand.getMetadata().get("matrixAParameterDeadband")).doubleValue(), 1e-12);

        float[] vcExact = rExact.getSignalData(0);
        float[] vcBand = rBand.getSignalData(0);
        assertEquals(vcExact[vcExact.length - 1], vcBand[vcBand.length - 1], 0.05f,
                "Deadband 1e-4 must preserve waveform accuracy");
    }

    @Test
    void continueSimulationAfterEarlyStopAdvancesCleanlyWithoutDuplicates() {
        CircuitModel model = rcChargingCircuit(10.0, 1000.0, 1e-6); // tau = 1 ms
        EarlyStopCondition cond = new EarlyStopCondition(
                "vc", EarlyStopCondition.Operator.GE, 5.0, 0.0, 0.05e-3, 0.0, "vc_hit_5v");
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationConfig cfg = SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(1e-5)
                .simulationDuration(5e-3)
                .signals(List.of("vc"))
                .earlyStopCondition(cond)
                .build();
        engine.setRetainSessionAfterRun(true);
        SimulationResult r1 = engine.runSimulation(cfg);
        assertTrue(r1.isSuccess(), r1.getErrorMessage());
        assertEquals(Boolean.TRUE, r1.getMetadata().get("earlyStopped"));
        double tStop = ((Number) r1.getMetadata().get("earlyStopTime")).doubleValue();

        SimulationResult r2 = engine.continueSimulation(0.5e-3, 0L);
        assertTrue(r2.isSuccess(), r2.getErrorMessage());
        assertEquals(Boolean.FALSE, r2.getMetadata().get("earlyStopped"),
                "Disarmed watcher must not immediately re-trigger on continuation");
        double[] t = r2.getTimeArray();
        assertTrue(t[t.length - 1] > tStop + 0.4e-3, "Continuation must advance past tStop");
        for (int i = 1; i < t.length; i++) {
            assertTrue(t[i] > t[i - 1], "Timestamps must be strictly increasing at index " + i);
        }
    }

    @Test
    void validationRejectsNegativeAbsThresholdAndDeadbandGeOne() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new EarlyStopCondition("vc", EarlyStopCondition.Operator.ABS_GE, -1.0, 0.0, 0.0, 0.0, "bad"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new EarlyStopCondition("vc", EarlyStopCondition.Operator.ABS_LE, -0.1, 0.0, 0.0, 0.0, "bad"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                SimulationConfig.builder().matrixAParameterDeadband(1.0));
    }
}
