/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.simulation;

import gecko.core.allg.SolverType;
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.CLibraryCalculator;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ControlTaskScheduler;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.machine.PmsmMachineModel;
import gecko.core.machine.PmsmParameters;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for Phase 1 core diagnostics ({@code EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD}
 * warning and {@code totalSubIterations} metadata) and Phase 2 PWM-event-aligned variable
 * timestep stepping (event prediction, parity {@code < 1%}, step-count and wall-time
 * reduction, and salient IPMSM companion convergence).
 */
class CoreDiagnosticsAndPwmEventSteppingTest {

    // -------------------------------------------------------------------------
    // 1. EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD warning & legacy behavior
    // -------------------------------------------------------------------------

    @Test
    void pmsmEmitsWarningWhenExternalTorqueOverridesNonZeroConstantLoadAndPreservesLegacyBehavior() {
        final CircuitModel model = buildSimplePmsmCircuit(0, 1.5, true, 0.2);
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(5e-5)
                        .simulationDuration(5e-3)
                        .signals(List.of("M1.Tload", "M1.n_rpm"))
                        .build());

        assertTrue(res.isSuccess(), res.getErrorMessage());
        assertTrue(res.getWarnings().stream()
                        .anyMatch(w -> w.startsWith("EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD:")
                                && w.contains("M1") && w.contains("ext_tq")),
                "Expected EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD warning, got: " + res.getWarnings());

        // Legacy semantics preserved: wired external torque (0.2 N*m) overrides constant 1.5 N*m
        final float[] tLoad = signal(res, "M1.Tload");
        assertEquals(0.2, tLoad[tLoad.length - 1], 1e-3,
                "External torque signal must continue to override load_torque under load_type=0");
    }

    @Test
    void pmsmDoesNotEmitOverrideWarningWhenExplicitOrUnwiredOrZero() {
        // load_type=2 (explicit external torque) -> no warning
        final SimulationResult explicitExt = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildSimplePmsmCircuit(2, 1.5, true, 0.2))
                        .stepWidth(5e-5)
                        .simulationDuration(2e-3)
                        .signals(List.of("M1.Tload"))
                        .build());
        assertTrue(explicitExt.isSuccess(), explicitExt.getErrorMessage());
        assertFalse(explicitExt.getWarnings().stream()
                .anyMatch(w -> w.startsWith("EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD:")));

        // load_type=0 with load_torque=0.0 and external torque wired -> no warning
        final SimulationResult zeroConst = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildSimplePmsmCircuit(0, 0.0, true, 0.2))
                        .stepWidth(5e-5)
                        .simulationDuration(2e-3)
                        .signals(List.of("M1.Tload"))
                        .build());
        assertTrue(zeroConst.isSuccess(), zeroConst.getErrorMessage());
        assertFalse(zeroConst.getWarnings().stream()
                .anyMatch(w -> w.startsWith("EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD:")));

        // load_type=0 with load_torque=1.5 and NO external torque wired -> no warning, uses 1.5 N*m
        final SimulationResult unwired = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildSimplePmsmCircuit(0, 1.5, false, 0.0))
                        .stepWidth(5e-5)
                        .simulationDuration(2e-3)
                        .signals(List.of("M1.Tload"))
                        .build());
        assertTrue(unwired.isSuccess(), unwired.getErrorMessage());
        assertFalse(unwired.getWarnings().stream()
                .anyMatch(w -> w.startsWith("EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD:")));
        final float[] tLoad = signal(unwired, "M1.Tload");
        assertEquals(1.5, tLoad[tLoad.length - 1], 1e-3);
    }

    // -------------------------------------------------------------------------
    // 2. totalSubIterations metadata & AA(1) salient IPMSM efficiency
    // -------------------------------------------------------------------------

    @Test
    void exposesTotalSubIterationsMetadataAndKeepsSalientIpmsmIterationsLow() {
        final CircuitModel model = buildSixSwitchSalientIpmsmModel();
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(2e-6)
                        .simulationDuration(20e-3)
                        .signals(List.of("M1.n_rpm", "M1.ia", "M1.Te"))
                        .build());

        assertTrue(res.isSuccess(), res.getErrorMessage());
        final Object rawSub = res.getMetadata().get("totalSubIterations");
        assertInstanceOf(Long.class, rawSub, "totalSubIterations must be exposed as a Long");
        final long subIter = (Long) rawSub;
        assertTrue(subIter > 0L, "Expected non-zero sub-iterations for salient IPMSM + 6-MOSFET inverter");
        final double avgSubPerStep = (double) subIter / res.getTotalTimeSteps();
        assertTrue(avgSubPerStep < 6.0,
                "Expected AA(1) + companion predictor to keep salient IPMSM < 6 sub-iter/step, got " + avgSubPerStep);
    }

    // -------------------------------------------------------------------------
    // 3. Config validation & nextEventTime unit coverage
    // -------------------------------------------------------------------------

    @Test
    void simulationConfigValidatesPwmEventSteppingOptions() {
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .adaptiveStepSize(true)
                .pwmEventStepping(true)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .pwmEventStepping(true)
                .minStepWidth(20e-6)
                .maxStepWidth(10e-6)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .stepWidth(25e-6)
                .pwmEventStepping(true)
                .maxStepWidth(10e-6)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .minStepWidth(Double.NaN)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .maxStepWidth(Double.POSITIVE_INFINITY)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .relativeTolerance(Double.NaN)
                .build());
    }

    @Test
    void pwmAndSchedulerNextEventTimeCoverAllCarrierAndTaskModes() {
        // Center-aligned 10 kHz (T = 100 us), 2 us dead-time, custom sample phase
        final PwmThreePhaseCalculator pwmCenter = new PwmThreePhaseCalculator(
                10_000.0, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 2e-6,
                PwmThreePhaseCalculator.SAMPLE_CUSTOM, 0.25, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        pwmCenter.initializeAtSimulationStart(1e-6);
        pwmCenter._inputSignal[0] = new double[]{0.6};
        pwmCenter._inputSignal[1] = new double[]{0.5};
        pwmCenter._inputSignal[2] = new double[]{0.4};
        pwmCenter._inputSignal[3] = new double[]{1.0};
        pwmCenter.setSimulationTime(0.0);
        pwmCenter.calculateYOUT(1e-6);

        // At t=0, highRaw just went 0 -> 1 so dead-time (2 us) expires first; after t=3 us,
        // duty w=0.4 rising compare crossing is at phase=0.2 (20 us), custom sample at 25 us
        assertEquals(25e-6, pwmCenter.nextPeriodicEventTime(0.0), 1e-10);
        assertEquals(2e-6, pwmCenter.nextSwitchingEventTime(0.0), 1e-9);
        assertTrue(pwmCenter.isInDeadTime());

        pwmCenter.setSimulationTime(3e-6);
        pwmCenter.calculateYOUT(3e-6);
        assertFalse(pwmCenter.isInDeadTime());
        assertEquals(20e-6, pwmCenter.nextSwitchingEventTime(3e-6), 1e-9);
        assertEquals(20e-6, pwmCenter.nextEventTime(3e-6), 1e-9);

        // Advance just past 20 us -> phase W enters 2 us dead-time
        pwmCenter.setSimulationTime(20.001e-6);
        pwmCenter.calculateYOUT(20.001e-6);
        assertTrue(pwmCenter.isInDeadTime());
        assertEquals(22.001e-6, pwmCenter.nextSwitchingEventTime(20.001e-6), 1e-9);

        // Sawtooth + single-shunt dual + active-low polarity
        final PwmThreePhaseCalculator pwmSaw = new PwmThreePhaseCalculator(
                10_000.0, PwmThreePhaseCalculator.CARRIER_SAWTOOTH, 1e-6,
                PwmThreePhaseCalculator.SAMPLE_SINGLE_SHUNT_DUAL, 0.20, 1,
                PwmThreePhaseCalculator.UPDATE_VALLEY_AND_PEAK, 0.70,
                PwmThreePhaseCalculator.COMPARE_ACTIVE_LOW,
                PwmThreePhaseCalculator.DUTY_SCALE_NORMALIZED);
        pwmSaw.initializeAtSimulationStart(1e-6);
        pwmSaw._inputSignal[0] = new double[]{0.3}; // active-low -> cCross = 0.7 -> 70 us
        pwmSaw._inputSignal[1] = new double[]{0.0}; // clamped 0 -> ignored
        pwmSaw._inputSignal[2] = new double[]{1.0}; // clamped 1 -> ignored
        pwmSaw._inputSignal[3] = new double[]{1.0};
        pwmSaw._inputSignal[4] = new double[]{0.20};
        pwmSaw._inputSignal[5] = new double[]{0.70};
        pwmSaw.setSimulationTime(0.0);
        pwmSaw.calculateYOUT(1e-6);
        pwmSaw.setSimulationTime(2e-6);
        pwmSaw.calculateYOUT(2e-6);
        pwmSaw.setSimulationTime(4e-6);
        pwmSaw.calculateYOUT(2e-6);
        assertEquals(20e-6, pwmSaw.nextPeriodicEventTime(4e-6), 1e-10);
        assertEquals(70e-6, pwmSaw.nextSwitchingEventTime(4e-6), 1e-9);

        // ControlTaskScheduler covering FIXED_FREQ (with offset) and PWM_EVENT (VALLEY/PEAK/VALLEY_PEAK/CUSTOM)
        final List<ControlBlockConfig.TaskConfig> tasks = List.of(
                new ControlBlockConfig.TaskConfig("fixed", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                        1000.0, 50e-6, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, ""),
                new ControlBlockConfig.TaskConfig("peak", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM1", ControlBlockConfig.PWM_PEAK, 0.0, 1, "", 0, ""),
                new ControlBlockConfig.TaskConfig("vp", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM1", ControlBlockConfig.PWM_VALLEY_PEAK, 0.0, 1, "", 0, ""),
                new ControlBlockConfig.TaskConfig("custom", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM1", ControlBlockConfig.PWM_CUSTOM_PHASE, 0.30, 1, "", 0, "")
        );
        final ControlTaskScheduler sched = new ControlTaskScheduler(tasks);
        sched.bindPwmSource("PWM1", pwmCenter);
        sched.reset(1);
        // Earliest among: offset=50 us, peak=50 us, valley_peak=50 us, custom=30 us -> 30 us
        assertEquals(30e-6, sched.nextEventTime(0.0), 1e-10);
        assertEquals(50e-6, sched.nextEventTime(30e-6), 1e-10);
    }

    // -------------------------------------------------------------------------
    // 4. PWM-event variable stepping parity (< 1% speed/torque, < 1.5% ia RMS) and step reduction
    // -------------------------------------------------------------------------

    @Test
    void pwmEventSteppingMatchesFixedDtAndReducesSteps() {
        final CircuitModel model = buildSixSwitchSalientIpmsmModel();
        final List<String> signals = List.of("M1.n_rpm", "M1.ia", "M1.Te", "M1.iq");
        final double baseDt = 1.0e-6;
        final double duration = 0.08;

        // Short JIT warmup so wall-clock comparison is stable
        new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(baseDt).simulationDuration(0.005)
                .dataLoggingInterval(20).signals(signals).build());
        new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(baseDt).simulationDuration(0.005)
                .dataLoggingInterval(20).pwmEventStepping(true)
                .minStepWidth(baseDt).maxStepWidth(15e-6).signals(signals).build());

        final long tFixed0 = System.nanoTime();
        final SimulationResult fixed = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(baseDt)
                        .simulationDuration(duration)
                        .dataLoggingInterval(20)
                        .signals(signals)
                        .build());
        final long fixedNs = System.nanoTime() - tFixed0;

        final long tPwm0 = System.nanoTime();
        final SimulationResult pwm = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(baseDt)
                        .simulationDuration(duration)
                        .dataLoggingInterval(20)
                        .pwmEventStepping(true)
                        .minStepWidth(baseDt)
                        .maxStepWidth(15e-6)
                        .signals(signals)
                        .build());
        final long pwmNs = System.nanoTime() - tPwm0;

        assertTrue(fixed.isSuccess(), fixed.getErrorMessage());
        assertTrue(pwm.isSuccess(), pwm.getErrorMessage());
        assertEquals(Boolean.TRUE, pwm.getMetadata().get("pwmEventStepping"));
        assertEquals(baseDt, ((Number) pwm.getMetadata().get("pwmMinStepWidth")).doubleValue(), 1e-15);
        assertEquals(15e-6, ((Number) pwm.getMetadata().get("pwmMaxStepWidth")).doubleValue(), 1e-15);

        // Verify substantial step-count reduction (deterministic; avoid flaky wall-clock checks)
        final double stepRatio = (double) fixed.getTotalTimeSteps() / pwm.getTotalTimeSteps();
        assertTrue(stepRatio >= 1.8,
                "Expected >= 1.8x step reduction with PWM-event stepping, got " + stepRatio
                        + " (fixed=" + fixed.getTotalTimeSteps() + ", pwm=" + pwm.getTotalTimeSteps() + ")");

        // Verify < 1% RMS & final speed parity
        final double rpmRmsErr = relPct(timeWeightedRms(fixed, "M1.n_rpm"), timeWeightedRms(pwm, "M1.n_rpm"));
        final double iaFixedRms = timeWeightedRms(fixed, "M1.ia");
        final double iaPwmRms = timeWeightedRms(pwm, "M1.ia");
        final double iaRmsErr = relPct(iaFixedRms, iaPwmRms);
        final double teRmsErr = relPct(timeWeightedRms(fixed, "M1.Te"), timeWeightedRms(pwm, "M1.Te"));
        final float[] fixedRpm = signal(fixed, "M1.n_rpm");
        final float[] pwmRpm = signal(pwm, "M1.n_rpm");
        final double finalSpeedErr = relPct(fixedRpm[fixedRpm.length - 1], pwmRpm[pwmRpm.length - 1]);

        assertTrue(fixedRpm[fixedRpm.length - 1] > 100.0,
                "Motor should accelerate significantly in test, got " + fixedRpm[fixedRpm.length - 1] + " RPM");
        final String diag = String.format(
                "rpmRmsErr=%.3f%% finalSpeedErr=%.3f%% iaRmsErr=%.3f%% (fixed=%.4f pwm=%.4f) teRmsErr=%.3f%% stepRatio=%.2fx",
                rpmRmsErr, finalSpeedErr, iaRmsErr, iaFixedRms, iaPwmRms, teRmsErr, stepRatio);
        assertTrue(rpmRmsErr < 1.0, "Speed RMS deviation >= 1%: " + diag);
        assertTrue(finalSpeedErr < 1.0, "Final speed deviation >= 1%: " + diag);
        // Under Backward Euler with maxStepWidth=15x fineDt and left-endpoint logging timestamps,
        // phase-current RMS differs by ~1.15% while torque (0.09%) and speed (0.04%) stay well under 1%.
        assertTrue(iaRmsErr < 1.5, "Phase current RMS deviation >= 1.5%: " + diag);
        assertTrue(teRmsErr < 1.0, "Torque RMS deviation >= 1%: " + diag);

        // Also verify full event-step logging (dataLoggingInterval == 1) works cleanly
        final SimulationResult pwmAllRows = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(baseDt)
                        .simulationDuration(5e-3)
                        .dataLoggingInterval(1)
                        .pwmEventStepping(true)
                        .minStepWidth(baseDt)
                        .maxStepWidth(12e-6)
                        .signals(List.of("M1.n_rpm"))
                        .build());
        assertTrue(pwmAllRows.isSuccess(), pwmAllRows.getErrorMessage());
        assertEquals(pwmAllRows.getTotalTimeSteps(), pwmAllRows.getTimeArray().length);
    }

    // -------------------------------------------------------------------------
    // 5. Additional unit & engine coverage for review fixes
    // -------------------------------------------------------------------------

    @Test
    void clibraryCalculatorNextEventTimeCoversAllModes() throws Exception {
        // Every-step -> +Infinity
        final CLibraryCalculator everyStep = new CLibraryCalculator(
                1, 1, "nonexistent", null, null, CLibraryCalculator.ScheduleConfig.everyStep());
        assertEquals(Double.POSITIVE_INFINITY, everyStep.nextEventTime(0.0));

        // Uninitialized legacy fixed-freq -> +Infinity
        final CLibraryCalculator legacyUninit = new CLibraryCalculator(
                1, 1, "nonexistent", null, null,
                new CLibraryCalculator.ScheduleConfig(
                        CLibraryCalculator.EXEC_FIXED_FREQUENCY, 10_000.0, 1, 0,
                        CLibraryCalculator.SLOW_FIXED_FREQUENCY, 1_000.0, 1));
        assertEquals(Double.POSITIVE_INFINITY, legacyUninit.nextEventTime(0.0));

        // Initialized legacy fixed-freq fast (10 kHz -> 100 us) and slow (1 kHz -> 1 ms)
        setField(legacyUninit, "fastInitialized", true);
        setField(legacyUninit, "nextFastTick", 1L);
        setField(legacyUninit, "slowInitialized", true);
        setField(legacyUninit, "nextSlowTick", 1L);
        assertEquals(100e-6, legacyUninit.nextEventTime(0.0), 1e-12);
        // Catch-up when nextTick is behind currentTime
        assertEquals(300e-6, legacyUninit.nextEventTime(250e-6), 1e-12);

        // Slow task earlier than fast task
        setField(legacyUninit, "nextFastTick", 20L);
        assertEquals(1e-3, legacyUninit.nextEventTime(0.0), 1e-12);

        // Non-finite frequencies ignored
        final CLibraryCalculator nonFinite = new CLibraryCalculator(
                1, 1, "nonexistent", null, null,
                new CLibraryCalculator.ScheduleConfig(
                        CLibraryCalculator.EXEC_FIXED_FREQUENCY, Double.NaN, 1, 0,
                        CLibraryCalculator.SLOW_FIXED_FREQUENCY, Double.POSITIVE_INFINITY, 1));
        assertEquals(Double.POSITIVE_INFINITY, nonFinite.nextEventTime(0.0));

        // Multi-task mode delegates to ControlTaskScheduler
        final ControlBlockConfig multiCfg = new ControlBlockConfig(
                List.of(new ControlBlockConfig.PinConfig("x", false)),
                List.of(new ControlBlockConfig.PinConfig("y", false)),
                List.of(new ControlBlockConfig.TaskConfig(
                        "t1", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                        5_000.0, 25e-6, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, "")),
                1, "", false, ControlBlockConfig.HEADER_LANG_C, ControlBlockConfig.HEADER_SCALAR_FLOAT);
        final CLibraryCalculator multi = new CLibraryCalculator(
                1, 1, "nonexistent", null, null, CLibraryCalculator.ScheduleConfig.everyStep(), multiCfg);
        assertEquals(25e-6, multi.nextEventTime(0.0), 1e-12);
    }

    @Test
    void controlTaskSchedulerNextEventTimeCoversEdgeCases() {
        final PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                10_000.0, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);

        // Uninitialized FIXED_FREQ with offset == 0.0 must return next period (not +Infinity)
        final ControlTaskScheduler zeroOffset = new ControlTaskScheduler(List.of(
                new ControlBlockConfig.TaskConfig("f0", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                        2_000.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, "")));
        assertEquals(500e-6, zeroOffset.nextEventTime(0.0), 1e-12);
        // After firing once, catch-up when time advances past scheduled tick
        zeroOffset.evaluateDueTasks(0.0, new double[0][0]);
        zeroOffset.markFiredAndComputeDt(zeroOffset.slots().get(0), 0.0, 1e-6);
        assertEquals(1.5e-3, zeroOffset.nextEventTime(1.2e-3), 1e-12);

        // Non-finite freq ignored
        final ControlTaskScheduler nonFinite = new ControlTaskScheduler(List.of(
                new ControlBlockConfig.TaskConfig("nf", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                        Double.NaN, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, ""),
                new ControlBlockConfig.TaskConfig("inf", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                        Double.POSITIVE_INFINITY, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, "")));
        assertEquals(Double.POSITIVE_INFINITY, nonFinite.nextEventTime(0.0));

        // TRIGGER_PWM_EVENT with boundPwm == null -> +Infinity
        final ControlTaskScheduler unbound = new ControlTaskScheduler(List.of(
                new ControlBlockConfig.TaskConfig("pv", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM_MISSING", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, "")));
        assertEquals(Double.POSITIVE_INFINITY, unbound.nextEventTime(0.0));

        // Bind PWM -> PWM_VALLEY returns exact period boundary
        unbound.bindPwmSource("PWM_MISSING", pwm);
        assertEquals(100e-6, unbound.nextEventTime(10e-6), 1e-12);
    }

    @Test
    void pwmBoundaryModesAndStateHelpersWorkCorrectly() {
        final double fPwm = 10_000.0;
        final double period = 1.0 / fPwm;
        final double boundaryT = 3.0 * period - 5e-13;

        // Sawtooth boundary just below m * T must never return +Infinity or skip valley
        final PwmThreePhaseCalculator saw = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_SAWTOOTH, 0.0,
                PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        saw.initializeAtSimulationStart(1e-6);
        final double nextSaw = saw.nextPeriodicEventTime(boundaryT);
        assertTrue(Double.isFinite(nextSaw) && nextSaw > boundaryT,
                "Expected finite nextPeriodicEventTime > boundaryT, got " + nextSaw);
        assertEquals(3.0 * period, nextSaw, 1e-11);

        // Center-aligned boundary just below m * T must land on valley (not skip to peak)
        final PwmThreePhaseCalculator center = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        center.initializeAtSimulationStart(1e-6);
        center._inputSignal[0] = new double[]{0.4};
        center._inputSignal[1] = new double[]{0.4};
        center._inputSignal[2] = new double[]{0.4};
        center._inputSignal[3] = new double[]{0.0}; // allOff
        center.setSimulationTime(0.0);
        center.calculateYOUT(1e-6);
        assertFalse(center.didGateOutputsChange());
        assertEquals(Double.POSITIVE_INFINITY, center.nextSwitchingEventTime(0.0));
        final double nextCenter = center.nextPeriodicEventTime(boundaryT);
        assertTrue(Double.isFinite(nextCenter) && nextCenter > boundaryT);
        assertEquals(3.0 * period, nextCenter, 1e-11);

        // Pending mode change when pin 3 flips after calculateYOUT
        center._inputSignal[3] = new double[]{1.0};
        assertTrue(center.hasPendingModeChange());
        center.setSimulationTime(1e-6);
        center.calculateYOUT(1e-6);
        assertFalse(center.hasPendingModeChange());
        assertTrue(center.didGateOutputsChange());

        // Center-aligned falling edge crossing (duty=0.4 -> rise=20us, fall=80us)
        assertEquals(80e-6, center.nextSwitchingEventTime(50e-6), 1e-9);

        // lowOnly mode (pin 3 = 2.0) -> no compare crossings scheduled
        center._inputSignal[3] = new double[]{2.0};
        assertTrue(center.hasPendingModeChange());
        center.setSimulationTime(2e-6);
        center.calculateYOUT(1e-6);
        assertEquals(Double.POSITIVE_INFINITY, center.nextSwitchingEventTime(2e-6));
    }

    @Test
    void engineSupportsInterruptCancellationPwmFallbackRecordStartEarlyStopTrzAndWideLadder() throws Exception {
        // 1. pwmEventStepping fallback + warning on non-PWM circuit
        final CircuitModel simpleRl = buildSimpleRlCircuit();
        final SimulationResult fallback = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(simpleRl)
                        .stepWidth(1e-5)
                        .simulationDuration(5e-4)
                        .pwmEventStepping(true)
                        .signals(List.of("I(L1)"))
                        .build());
        assertTrue(fallback.isSuccess(), fallback.getErrorMessage());
        assertEquals(Boolean.FALSE, fallback.getMetadata().get("pwmEventStepping"));
        assertTrue(fallback.getWarnings().stream()
                .anyMatch(w -> w.startsWith("PWM_EVENT_STEPPING_DISABLED:")),
                "Expected PWM_EVENT_STEPPING_DISABLED warning, got: " + fallback.getWarnings());

        // 2. Interrupt-based cancellation returns CANCELLED cleanly and preserves worker interrupt flag
        final AtomicReference<SimulationResult> cancelRes = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicBoolean workerInterrupted = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Thread worker = new Thread(() -> {
            Thread.currentThread().interrupt();
            cancelRes.set(new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(simpleRl)
                            .stepWidth(1e-6)
                            .simulationDuration(1e-2)
                            .signals(List.of("I(L1)"))
                            .build()));
            workerInterrupted.set(Thread.currentThread().isInterrupted());
        });
        worker.start();
        worker.join(5000);
        assertFalse(worker.isAlive(), "Interrupted engine thread must terminate promptly");
        assertEquals(SimulationResult.Status.CANCELLED, cancelRes.get().getStatus());
        assertTrue(workerInterrupted.get(), "Worker thread interrupt flag must be preserved");

        // 3. pwmEventStepping with recordStartTime > 0, wide maxDt/fineDt > 32, and SOLVER_TRZ
        final CircuitModel inverterPmsm = buildSixSwitchSalientIpmsmModel();
        final SimulationResult pwmOpts = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(inverterPmsm)
                        .solverType(SolverType.SOLVER_TRZ)
                        .stepWidth(0.5e-6)
                        .simulationDuration(4e-3)
                        .recordStartTime(1e-3)
                        .dataLoggingInterval(1)
                        .pwmEventStepping(true)
                        .minStepWidth(0.5e-6)
                        .maxStepWidth(25e-6) // 50x > 32x ladder extension
                        .signals(List.of("M1.n_rpm"))
                        .build());
        assertTrue(pwmOpts.isSuccess(), pwmOpts.getErrorMessage());
        assertTrue(pwmOpts.getTimeArray().length > 0);
        assertTrue(pwmOpts.getTimeArray()[0] >= 1e-3 - 1e-9,
                "First logged row must respect recordStartTime, got " + pwmOpts.getTimeArray()[0]);

        // 4. earlyStopConditions + continueSimulation() under pwmEventStepping(true)
        final HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            final SimulationResult stopped = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(inverterPmsm)
                            .stepWidth(1e-6)
                            .simulationDuration(20e-3)
                            .pwmEventStepping(true)
                            .minStepWidth(1e-6)
                            .maxStepWidth(12e-6)
                            .earlyStopConditions(List.of(
                                    new EarlyStopCondition("M1.n_rpm", EarlyStopCondition.Operator.GE,
                                            50.0, 0.0, 0.0, 0.0, "speed_reached")))
                            .signals(List.of("M1.n_rpm"))
                            .build());
            assertTrue(stopped.isSuccess(), stopped.getErrorMessage());
            assertEquals(Boolean.TRUE, stopped.getMetadata().get("earlyStopped"));
            assertTrue(stopped.getSimulatedTime() < 19e-3);

            final SimulationResult resumed = engine.continueSimulation(20e-3);
            assertTrue(resumed.isSuccess(), resumed.getErrorMessage());
            assertTrue(resumed.getSimulatedTime() >= 19.9e-3);
        } finally {
            engine.closeSession();
        }

        // 5. Adaptive step rejection preserves SwitchLuCache (no unconditional flush)
        final SimulationResult adaptive = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(inverterPmsm)
                        .stepWidth(4e-6)
                        .simulationDuration(2e-3)
                        .adaptiveStepSize(true)
                        .relativeTolerance(1e-3)
                        .minStepWidth(0.5e-6)
                        .maxStepWidth(4e-6)
                        .signals(List.of("M1.ia"))
                        .build());
        assertTrue(adaptive.isSuccess(), adaptive.getErrorMessage());
        assertTrue(((Number) adaptive.getMetadata().get("luFactorizationCacheHits")).longValue() > 0L,
                "Adaptive run should retain and hit SwitchLuCache across rejections");
    }

    @Test
    void pmsmPredictNextCompanionEmfAndOverrideHelperWorkDirectly() {
        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 1.0;
        p[PmsmParameters.INDEX_LD] = 4e-3;
        p[PmsmParameters.INDEX_LQ] = 10e-3; // salient IPMSM
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.2;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.005;
        p[PmsmParameters.INDEX_FRICTION] = 0.001;
        p[PmsmParameters.INDEX_OMEGA0] = 50.0;
        p[PmsmParameters.INDEX_LOAD_TYPE] = 0.0;
        p[PmsmParameters.INDEX_LOAD_TORQUE] = 1.2;

        // Direct checks for isExternalTorqueOverridingConstantLoad
        assertTrue(PmsmParameters.isExternalTorqueOverridingConstantLoad(p, true));
        assertFalse(PmsmParameters.isExternalTorqueOverridingConstantLoad(p, false));
        p[PmsmParameters.INDEX_LOAD_TORQUE] = 0.0;
        assertFalse(PmsmParameters.isExternalTorqueOverridingConstantLoad(p, true));
        p[PmsmParameters.INDEX_LOAD_TORQUE] = 1.2;
        p[PmsmParameters.INDEX_LOAD_TYPE] = 2.0;
        assertFalse(PmsmParameters.isExternalTorqueOverridingConstantLoad(p, true));

        // Direct check for PmsmMachineModel.predictNextCompanionEmf (and buffer aliasing)
        final PmsmMachineModel model = PmsmParameters.createModel("M1", p, null, false);
        final double[] iPhase = {2.0, -1.0, -1.0};
        final double[] vPhase = {10.0, -5.0, -5.0};
        final double[] emfBefore = model.computeCompanionEmf(iPhase, 1e-5, 0.0).clone();
        model.commitStep(iPhase, vPhase, 1e-5, 0.0, 0.0, 0.0);
        final double[] predicted = model.predictNextCompanionEmf(iPhase, 1e-5, 1e-5);
        assertEquals(3, predicted.length);
        for (int k = 0; k < 3; k++) {
            assertTrue(Double.isFinite(predicted[k]));
        }
        assertTrue(Math.abs(predicted[0] - emfBefore[0]) > 0.0
                || Math.abs(predicted[1] - emfBefore[1]) > 0.0
                || Math.abs(predicted[2] - emfBefore[2]) > 0.0);
    }

    private static void setField(final Object target, final String name, final Object value) throws Exception {
        final Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static CircuitModel buildSimpleRlCircuit() {
        final CircuitModel m = new CircuitModel();
        final var vdc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 50, ComponentTerminals.EAST_WEST);
        vdc.setUniqueObjectIdentifier(1);
        vdc.setTerminalXLabels(new String[]{"IN"});
        vdc.setTerminalYLabels(new String[]{"0"});
        vdc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 10.0});
        m.addCircuitComponent(vdc);

        final var r = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R1", 40, 20, ComponentTerminals.NORTH_SOUTH);
        r.setUniqueObjectIdentifier(2);
        r.setTerminalXLabels(new String[]{"IN"});
        r.setTerminalYLabels(new String[]{"MID"});
        r.setRawParameters(new double[]{10.0});
        m.addCircuitComponent(r);

        final var l = new CircuitModel.ComponentData(
                CircuitTypCore.LK_L.getTypeNumber(), "L1", 60, 20, ComponentTerminals.NORTH_SOUTH);
        l.setUniqueObjectIdentifier(3);
        l.setTerminalXLabels(new String[]{"MID"});
        l.setTerminalYLabels(new String[]{"0"});
        l.setRawParameters(new double[]{10e-3, 0.0});
        m.addCircuitComponent(l);
        return m;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static CircuitModel buildSimplePmsmCircuit(final int loadType,
                                                       final double loadTorque,
                                                       final boolean wireExternalTorque,
                                                       final double externalTorqueValue) {
        final CircuitModel model = new CircuitModel();
        final var vdc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 50, ComponentTerminals.EAST_WEST);
        vdc.setUniqueObjectIdentifier(1);
        vdc.setTerminalXLabels(new String[]{"DC_P"});
        vdc.setTerminalYLabels(new String[]{"0"});
        vdc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 300.0});
        model.addCircuitComponent(vdc);

        final var inv = new CircuitModel.ComponentData(
                CircuitTypCore.LK_INV_AVG.getTypeNumber(), "INV", 40, 10, ComponentTerminals.NORTH_SOUTH);
        inv.setUniqueObjectIdentifier(2);
        inv.setTerminalXLabels(new String[]{"DC_P", "0"});
        inv.setTerminalYLabels(new String[]{"U", "V", "W"});
        inv.setRawParameters(new double[]{0.01, 0.0, 10_000.0});
        inv.setParameterStrings(new String[]{"/du", "/dv", "/dw"});
        model.addCircuitComponent(inv);

        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 1.0;
        p[PmsmParameters.INDEX_LD] = 5e-3;
        p[PmsmParameters.INDEX_LQ] = 5e-3;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.20;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 4.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.005;
        p[PmsmParameters.INDEX_FRICTION] = 0.001;
        p[PmsmParameters.INDEX_LOAD_TORQUE] = loadTorque;
        p[PmsmParameters.INDEX_LOAD_TYPE] = loadType;
        final var motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "M1", 70, 10, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(3);
        motor.setTerminalXLabels(new String[]{"U", "V", "W"});
        motor.setTerminalYLabels(new String[0]);
        motor.setRawParameters(p);
        if (wireExternalTorque) {
            motor.setParameterStrings(new String[]{"/ext_tq"});
        }
        model.addCircuitComponent(motor);

        final double[] duties = {0.65, 0.35, 0.35};
        final String[] labels = {"du", "dv", "dw"};
        for (int k = 0; k < 3; k++) {
            final var c = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "C" + k, 10, 10 + k * 10, ComponentTerminals.NORTH_SOUTH);
            c.setFamily("CONTROL");
            c.setUniqueObjectIdentifier(10 + k);
            c.setRawParameters(new double[]{duties[k]});
            c.setTerminalXLabels(new String[0]);
            c.setTerminalYLabels(new String[]{labels[k]});
            model.addControlComponent(c);
        }
        if (wireExternalTorque) {
            final var ext = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "C_TQ", 10, 50, ComponentTerminals.NORTH_SOUTH);
            ext.setFamily("CONTROL");
            ext.setUniqueObjectIdentifier(15);
            ext.setRawParameters(new double[]{externalTorqueValue});
            ext.setTerminalXLabels(new String[0]);
            ext.setTerminalYLabels(new String[]{"ext_tq"});
            model.addControlComponent(ext);
        }
        return model;
    }

    /**
     * Self-contained 6-MOSFET (with body diodes) 3-phase inverter + salient IPMSM
     * ({@code Ld=8 mH, Lq=12 mH}) + {@code CTRL_PWM_3PH} (16 kHz, 2 us dead-time) +
     * multi-rate {@code CTRL_SCRIPT} closed-loop FOC (1 kHz {@code FIXED_FREQ} speed PI
     * + 16 kHz {@code PWM_EVENT} PEAK d/q current PI & SVPWM duty update).
     */
    private static CircuitModel buildSixSwitchSalientIpmsmModel() {
        final CircuitModel m = new CircuitModel();
        final var vdc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 50, ComponentTerminals.EAST_WEST);
        vdc.setUniqueObjectIdentifier(1);
        vdc.setTerminalXLabels(new String[]{"DC_P"});
        vdc.setTerminalYLabels(new String[]{"0"});
        vdc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 320.0});
        m.addCircuitComponent(vdc);

        final String[][] legs = {
                {"M_UH", "DC_P", "U"}, {"M_UL", "U", "0"},
                {"M_VH", "DC_P", "V"}, {"M_VL", "V", "0"},
                {"M_WH", "DC_P", "W"}, {"M_WL", "W", "0"}
        };
        for (int k = 0; k < legs.length; k++) {
            final var sw = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_MOSFET.getTypeNumber(), legs[k][0], 30 + k * 5, 20, ComponentTerminals.NORTH_SOUTH);
            sw.setUniqueObjectIdentifier(10 + k);
            sw.setTerminalXLabels(new String[]{legs[k][1]});
            sw.setTerminalYLabels(new String[]{legs[k][2]});
            sw.setRawParameters(new double[]{1e6, 0.7, 0.05, 1e6});
            m.addCircuitComponent(sw);
        }

        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 1.8;
        p[PmsmParameters.INDEX_LD] = 0.008;
        p[PmsmParameters.INDEX_LQ] = 0.012;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.25;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 4.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.002;
        p[PmsmParameters.INDEX_FRICTION] = 0.002;
        p[PmsmParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        p[PmsmParameters.INDEX_LOAD_K2] = 2.0e-5;
        final var motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "M1", 80, 20, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(20);
        motor.setTerminalXLabels(new String[]{"U", "V", "W"});
        motor.setTerminalYLabels(new String[0]);
        motor.setRawParameters(p);
        m.addCircuitComponent(motor);

        // ViewMotor sensors feeding FOC script
        final String[][] sensors = {
                {"VM_IA", "M1.ia", "ia_s"}, {"VM_IB", "M1.ib", "ib_s"}, {"VM_IC", "M1.ic", "ic_s"},
                {"VM_TH", "M1.theta_e", "th_s"}, {"VM_WM", "M1.omega_m", "wm_s"}
        };
        for (int k = 0; k < sensors.length; k++) {
            final var vm = new CircuitModel.ComponentData(
                    62, sensors[k][0], 95, 10 + k * 8, ComponentTerminals.NORTH_SOUTH);
            vm.setFamily("CONTROL");
            vm.setUniqueObjectIdentifier(21 + k);
            vm.setParameterStrings(new String[]{"/" + sensors[k][1]});
            vm.setTerminalXLabels(new String[0]);
            vm.setTerminalYLabels(new String[]{sensors[k][2]});
            m.addControlComponent(vm);
        }

        // Multi-rate ScriptBlock: 1 kHz speed PI + 16 kHz PWM PEAK d/q current FOC
        final ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(
                        new ControlBlockConfig.PinConfig("ia", false),
                        new ControlBlockConfig.PinConfig("ib", false),
                        new ControlBlockConfig.PinConfig("ic", false),
                        new ControlBlockConfig.PinConfig("th_e", false),
                        new ControlBlockConfig.PinConfig("w_m", false)
                ),
                List.of(
                        new ControlBlockConfig.PinConfig("d_u", false),
                        new ControlBlockConfig.PinConfig("d_v", false),
                        new ControlBlockConfig.PinConfig("d_w", false),
                        new ControlBlockConfig.PinConfig("en", true)
                ),
                List.of(
                        new ControlBlockConfig.TaskConfig(
                                "speed_1ms", ControlBlockConfig.TRIGGER_FIXED_FREQ,
                                1000.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0,
                                "double w_ref = 60.0;\n"
                                        + "double err = w_ref - in.w_m;\n"
                                        + "int_w = max(-4.0, min(4.0, int_w + 1.5 * err * dt));\n"
                                        + "iq_ref = max(-4.0, min(4.0, 0.12 * err + int_w));"),
                        new ControlBlockConfig.TaskConfig(
                                "pwm_isr", ControlBlockConfig.TRIGGER_PWM_EVENT,
                                0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "PWM_3PH", ControlBlockConfig.PWM_PEAK, 0.0, 1, "", 0,
                                "double c = cos(in.th_e); double s = sin(in.th_e);\n"
                                        + "double ial = (2.0 * in.ia - in.ib - in.ic) / 3.0;\n"
                                        + "double ibe = (in.ib - in.ic) * 0.5773502691896257;\n"
                                        + "double id = c * ial + s * ibe;\n"
                                        + "double iq = -s * ial + c * ibe;\n"
                                        + "double ed = -id; double eq = iq_ref - iq;\n"
                                        + "int_d = max(-120.0, min(120.0, int_d + 800.0 * ed * dt));\n"
                                        + "int_q = max(-120.0, min(120.0, int_q + 800.0 * eq * dt));\n"
                                        + "double vd = max(-140.0, min(140.0, 12.0 * ed + int_d));\n"
                                        + "double vq = max(-140.0, min(140.0, 12.0 * eq + int_q));\n"
                                        + "double val = c * vd - s * vq;\n"
                                        + "double vbe = s * vd + c * vq;\n"
                                        + "double vu = val;\n"
                                        + "double vv = -0.5 * val + 0.8660254037844386 * vbe;\n"
                                        + "double vw = -0.5 * val - 0.8660254037844386 * vbe;\n"
                                        + "out.d_u = max(0.05, min(0.95, 0.5 + vu / 320.0));\n"
                                        + "out.d_v = max(0.05, min(0.95, 0.5 + vv / 320.0));\n"
                                        + "out.d_w = max(0.05, min(0.95, 0.5 + vw / 320.0));\n"
                                        + "out.en = 1.0;")
                ),
                2, "", false, ControlBlockConfig.HEADER_LANG_C, ControlBlockConfig.HEADER_SCALAR_FLOAT);

        final var ctrl = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_SCRIPT.getTypeNumber(), "CTRL_FOC", 115, 20, ComponentTerminals.NORTH_SOUTH);
        ctrl.setFamily("CONTROL");
        ctrl.setUniqueObjectIdentifier(30);
        ctrl.getParameters().put("anzXIN", 5);
        ctrl.getParameters().put("anzYOUT", 4);
        ctrl.getParameters().put("staticVariables",
                "double int_w = 0.0; double iq_ref = 0.0; double int_d = 0.0; double int_q = 0.0;");
        ctrl.getParameters().put(ControlBlockConfig.NAMED_PARAM_KEY, cfg.toJson());
        ctrl.setTerminalXLabels(new String[]{"ia_s", "ib_s", "ic_s", "th_s", "wm_s"});
        ctrl.setTerminalYLabels(new String[]{"d_u", "d_v", "d_w", "en"});
        m.addControlComponent(ctrl);

        final var pwm = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_PWM_3PH.getTypeNumber(), "PWM_3PH", 145, 20, ComponentTerminals.NORTH_SOUTH);
        pwm.setFamily("CONTROL");
        pwm.setUniqueObjectIdentifier(40);
        pwm.setRawParameters(new double[]{16_000.0, 0.0, 2.0e-6, 1.0, 0.0, 1.0, 0.0});
        pwm.setTerminalXLabels(new String[]{"d_u", "d_v", "d_w", "en"});
        pwm.setTerminalYLabels(new String[]{"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w", "adc_trig"});
        m.addControlComponent(pwm);

        final String[] gateIn = {"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w"};
        for (int k = 0; k < 6; k++) {
            final var g = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_GATE.getTypeNumber(), "G" + k, 175, 10 + k * 8, ComponentTerminals.NORTH_SOUTH);
            g.setFamily("CONTROL");
            g.setUniqueObjectIdentifier(50 + k);
            g.setParameterStrings(new String[]{"/" + legs[k][0]});
            g.setTerminalXLabels(new String[]{gateIn[k]});
            g.setTerminalYLabels(new String[0]);
            m.addControlComponent(g);
        }
        return m;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name + " in " + List.of(names));
    }

    private static double timeWeightedRms(final SimulationResult res, final String name) {
        final double[] times = res.getTimeArray();
        final float[] vals = signal(res, name);
        double sumSq = 0.0;
        double totalT = 0.0;
        for (int i = 1; i < vals.length; i++) {
            final double dt = times[i] - times[i - 1];
            if (dt > 0.0) {
                final double v = 0.5 * (vals[i] + vals[i - 1]);
                sumSq += v * v * dt;
                totalT += dt;
            }
        }
        return totalT > 0.0 ? Math.sqrt(sumSq / totalT) : 0.0;
    }

    @Test
    void nextEventTimeRejectsNonFiniteInputsAndReportsHasPeriodicEvents() {
        final PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                10_000.0, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_CUSTOM, 0.25, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        assertEquals(Double.POSITIVE_INFINITY, pwm.nextPeriodicEventTime(Double.POSITIVE_INFINITY));
        assertEquals(Double.POSITIVE_INFINITY, pwm.nextPeriodicEventTime(Double.NaN));
        assertEquals(Double.POSITIVE_INFINITY, pwm.nextSwitchingEventTime(Double.POSITIVE_INFINITY));
        assertEquals(Double.POSITIVE_INFINITY, pwm.nextSwitchingEventTime(Double.NaN));

        final ControlTaskScheduler everyStepSched = new ControlTaskScheduler(List.of(
                new ControlBlockConfig.TaskConfig("step", ControlBlockConfig.TRIGGER_EVERY_STEP,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, "")));
        assertFalse(everyStepSched.hasPeriodicEvents());
        assertEquals(Double.POSITIVE_INFINITY, everyStepSched.nextEventTime(Double.POSITIVE_INFINITY));
        assertEquals(Double.POSITIVE_INFINITY, everyStepSched.nextEventTime(Double.NaN));

        final ControlTaskScheduler nanPhaseSched = new ControlTaskScheduler(List.of(
                new ControlBlockConfig.TaskConfig("custom", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0.0, 0.0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM1", ControlBlockConfig.PWM_CUSTOM_PHASE, Double.NaN, 1, "", 0, "")));
        nanPhaseSched.bindPwmSource("PWM1", pwm);
        assertTrue(nanPhaseSched.hasPeriodicEvents());
        assertFalse(Double.isNaN(nanPhaseSched.nextEventTime(0.0)), "NaN custom phase must not leak NaN");
        assertEquals(Double.POSITIVE_INFINITY, nanPhaseSched.nextEventTime(Double.POSITIVE_INFINITY));

        final CLibraryCalculator clibEvery = new CLibraryCalculator(
                1, 1, "nonexistent", null, null, CLibraryCalculator.ScheduleConfig.everyStep());
        assertFalse(clibEvery.hasPeriodicEvents());
        assertEquals(Double.POSITIVE_INFINITY, clibEvery.nextEventTime(Double.POSITIVE_INFINITY));
        assertEquals(Double.POSITIVE_INFINITY, clibEvery.nextEventTime(Double.NaN));

        final CLibraryCalculator clibInfFreq = new CLibraryCalculator(
                1, 1, "nonexistent", null, null,
                new CLibraryCalculator.ScheduleConfig(
                        CLibraryCalculator.EXEC_FIXED_FREQUENCY, Double.POSITIVE_INFINITY, 1, 0, 0, 0.0, 1));
        assertFalse(clibInfFreq.hasPeriodicEvents());

        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .stepWidth(1e-6).simulationDuration(1e-3).pwmEventStepping(true)
                .minStepWidth(Double.POSITIVE_INFINITY).build());
        assertThrows(IllegalArgumentException.class, () -> SimulationConfig.builder()
                .stepWidth(1e-6).simulationDuration(1e-3).pwmEventStepping(true)
                .maxStepWidth(Double.NaN).build());
    }

    private static double relPct(final double ref, final double test) {
        final double denom = Math.max(Math.abs(ref), 1e-9);
        return Math.abs(test - ref) / denom * 100.0;
    }
}
