package gecko.core.simulation;

import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HeadlessSimulationContinueAndWindowTest {

    private static CircuitModel buildRcModel() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData u = new CircuitModel.ComponentData(4, "U", 20, 14, 503);
        double[] uParams = new double[21];
        uParams[0] = 401.0;   // DC
        uParams[1] = 10.0;    // 10 V
        u.setRawParameters(uParams);
        model.addCircuitComponent(u);

        CircuitModel.ComponentData r = new CircuitModel.ComponentData(1, "R_1", 18, 9, 504);
        r.setRawParameters(new double[]{1000.0});
        model.addCircuitComponent(r);

        CircuitModel.ComponentData c = new CircuitModel.ComponentData(3, "C_1", 27, 15, 503);
        c.setRawParameters(new double[]{1e-6, 0.0}); // tau = 1 ms
        c.setTerminalXLabels(new String[]{"uOut"});
        model.addCircuitComponent(c);

        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{20, 12}, {20, 9}}));
        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{16, 9}, {16, 8}, {27, 8}, {27, 13}}));
        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{27, 17}, {20, 17}, {20, 16}}));
        return model;
    }

    @Test
    void recordStartTimeLogsOnlyFromConfiguredWindow() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationResult res = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildRcModel())
                        .stepWidth(1e-5)
                        .simulationDuration(0.004)
                        .recordStartTime(0.002)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(res.isSuccess(), "Simulation failed: " + res.getErrorMessage());
        double[] time = res.getTimeArray();
        assertTrue(time.length > 100, "Expected ~201 recorded samples, got " + time.length);
        assertTrue(time[0] >= 0.002 - 1e-9, "First recorded time should be >= recordStartTime, got " + time[0]);
        assertTrue(time[time.length - 1] >= 0.0039, "Last recorded time should reach ~0.004, got " + time[time.length - 1]);
    }

    @Test
    void continueSimulationExtendsCompletedRunWithoutResettingState() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            SimulationResult first = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(1e-5)
                            .simulationDuration(0.001) // 1 tau -> uOut ~ 6.32 V
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(first.isSuccess(), "First run failed: " + first.getErrorMessage());
            double[] t1 = first.getTimeArray();
            float[] v1 = first.getSignalData(0);
            double vAt1ms = v1[v1.length - 1];
            assertEquals(10.0 * (1.0 - Math.exp(-1.0)), vAt1ms, 0.25, "Expected ~6.32 V at 1 tau");

            SimulationResult second = engine.continueSimulation(0.004); // advance to 5 ms (~5 tau -> ~9.93 V)
            assertTrue(second.isSuccess(), "Continue run failed: " + second.getErrorMessage());
            double[] t2 = second.getTimeArray();
            float[] v2 = second.getSignalData(0);
            assertTrue(t2.length > t1.length, "Continued run must append new samples");
            assertTrue(t2[t2.length - 1] >= 0.0049, "Expected end time ~0.005, got " + t2[t2.length - 1]);
            // Value immediately after continuation must stay continuous (not reset to 0)
            assertTrue(v2[t1.length] >= vAt1ms - 0.1,
                    "Continuation must not reset capacitor voltage: before=" + vAt1ms + " after=" + v2[t1.length]);
            assertEquals(10.0, v2[v2.length - 1], 0.3, "Expected capacitor near 10 V after 5 tau");
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void repeatedContinuationsDoNotDriftTargetEndTime() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            SimulationResult r1 = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.001)
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(r1.isSuccess());
            assertEquals(0.001, engine.getTargetDuration(), 1e-12);

            SimulationResult r2 = engine.continueSimulation(0.001);
            assertTrue(r2.isSuccess());
            assertEquals(0.002, engine.getTargetDuration(), 1e-12);

            SimulationResult r3 = engine.continueSimulation(0.001);
            assertTrue(r3.isSuccess());
            assertEquals(0.003, engine.getTargetDuration(), 1e-12);
            double[] t3 = r3.getTimeArray();
            // Must not accumulate extra dt per continue (0.003 + 3*dt would fail)
            assertTrue(t3[t3.length - 1] <= 0.003 + dt * 0.5,
                    "Accumulated drift detected: lastTime=" + t3[t3.length - 1]);
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void continueSimulationEnforcesMaxTotalRecordedRows() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            SimulationResult r1 = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(1e-5)
                            .simulationDuration(0.001) // ~101 rows
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(r1.isSuccess());

            int cap = 150;
            SimulationResult r2 = engine.continueSimulation(0.004, cap);
            assertTrue(r2.isSuccess());
            assertTrue(r2.getTimeArray().length <= cap,
                    "Total recorded rows must not exceed cap=" + cap + ", got " + r2.getTimeArray().length);
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void recordStartTimeWorksWithLoggingIntervalAndAdaptiveStepping() {
        HeadlessSimulationEngine fixedEngine = new HeadlessSimulationEngine();
        SimulationResult fixedRes = fixedEngine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildRcModel())
                        .stepWidth(1e-5)
                        .simulationDuration(0.004)
                        .recordStartTime(0.002)
                        .dataLoggingInterval(2)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(fixedRes.isSuccess());
        assertTrue(fixedRes.getTimeArray()[0] >= 0.002 - 1e-9);
        assertTrue(fixedRes.getTimeArray().length <= 105);

        HeadlessSimulationEngine adaptiveEngine = new HeadlessSimulationEngine();
        SimulationResult adaptiveRes = adaptiveEngine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildRcModel())
                        .stepWidth(1e-5)
                        .simulationDuration(0.004)
                        .recordStartTime(0.002)
                        .adaptiveStepSize(true)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(adaptiveRes.isSuccess());
        assertTrue(adaptiveRes.getTimeArray().length > 50);
        assertTrue(adaptiveRes.getTimeArray()[0] >= 0.002 - 1e-9);
    }

    @Test
    void continueSimulationRejectsSubStepAndCompactsWhenCapReached() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            SimulationResult r1 = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.001) // ~101 rows
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(r1.isSuccess());
            int rows = engine.getRecordedRowCount();
            assertTrue(rows >= 100);

            SimulationResult subStep = engine.continueSimulation(dt * 0.5);
            assertFalse(subStep.isSuccess());
            assertTrue(subStep.getErrorMessage().contains("time step"),
                    "Expected sub-step error, got: " + subStep.getErrorMessage());

            SimulationResult capReached = engine.continueSimulation(0.001, rows);
            assertTrue(capReached.isSuccess(),
                    "Continuation at row cap should dynamically compact instead of failing: "
                            + capReached.getErrorMessage());
            double[] t = capReached.getTimeArray();
            assertTrue(t.length <= rows, "Compacted rows must stay <= cap=" + rows + ", got " + t.length);
            assertTrue(t[t.length - 1] >= 0.0019, "Expected end time ~0.002, got " + t[t.length - 1]);
            for (int i = 1; i < t.length; i++) {
                assertTrue(t[i] > t[i - 1], "Timestamps must remain strictly increasing at index " + i);
            }
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void repeatedContinuationsBeyondCapHaveNoLimitAndExactTimestamps() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            SimulationResult r = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.001)
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(r.isSuccess());

            int cap = 60;
            for (int i = 0; i < 5; i++) {
                r = engine.continueSimulation(0.001, cap);
                assertTrue(r.isSuccess(), "Continuation #" + (i + 1) + " failed: " + r.getErrorMessage());
                double[] t = r.getTimeArray();
                assertTrue(t.length <= cap, "Expected rows <= " + cap + ", got " + t.length);
                assertTrue(t.length > 0);
                for (int j = 1; j < t.length; j++) {
                    assertTrue(t[j] > t[j - 1],
                            "Timestamps must be strictly increasing after continue #" + (i + 1));
                }
            }
            assertEquals(0.006, engine.getTargetDuration(), 1e-12);
            double[] finalTime = r.getTimeArray();
            assertTrue(finalTime[finalTime.length - 1] >= 0.0055,
                    "Expected compacted waveform to span near 0.006, got " + finalTime[finalTime.length - 1]);
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void timeoutPreservesStateAndAllowsResumeToTargetAndFurtherContinue() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            engine.setProgressListener((t, end, step) -> {
                if (step >= 1000) {
                    engine.requestTimeoutStop();
                }
            });
            SimulationResult timedOut = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.02)
                            .signals(List.of("uOut"))
                            .build());
            assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());
            assertTrue(engine.hasActiveSession());
            assertFalse(engine.isSessionCompletedToTarget());
            assertTrue(timedOut.getTimeArray().length > 500);
            assertTrue(engine.getSimulatedTime() < 0.015);
            assertTrue(engine.getRemainingTimeToTarget() > 0.005);

            engine.setProgressListener(null);
            SimulationResult resumed = engine.resumeSimulationToTarget();
            assertTrue(resumed.isSuccess(), "Resume failed: " + resumed.getErrorMessage());
            assertTrue(engine.isSessionCompletedToTarget());
            assertEquals(0.02, engine.getTargetDuration(), 1e-12);
            float[] vResumed = resumed.getSignalData(0);
            assertEquals(10.0, vResumed[vResumed.length - 1], 0.1);

            SimulationResult extended = engine.continueSimulation(0.002);
            assertTrue(extended.isSuccess(), "Continue after resume failed: " + extended.getErrorMessage());
            assertEquals(0.022, engine.getTargetDuration(), 1e-12);
            double[] tExt = extended.getTimeArray();
            assertTrue(tExt[tExt.length - 1] >= 0.0219);
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void timeoutFollowedByDirectContinueExtendsFromReachedTime() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            engine.setProgressListener((t, end, step) -> {
                if (step >= 1000) {
                    engine.requestTimeoutStop();
                }
            });
            SimulationResult timedOut = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.02)
                            .signals(List.of("uOut"))
                            .build());
            assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());
            double reached = timedOut.getSimulatedTime();
            assertTrue(reached > 0.005 && reached < 0.015);

            engine.setProgressListener(null);
            SimulationResult continued = engine.continueSimulation(0.001);
            assertTrue(continued.isSuccess(), "Direct continue after timeout failed: " + continued.getErrorMessage());
            assertEquals(reached + 0.001, engine.getTargetDuration(), 1e-12);
            double[] tCont = continued.getTimeArray();
            assertTrue(tCont[tCont.length - 1] >= reached + 0.0009);
            assertTrue(tCont[tCont.length - 1] <= reached + 0.001 + dt);
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void adaptiveSteppingTimeoutAndResumeDoesNotDuplicateRows() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-5;
            engine.setProgressListener((t, end, step) -> {
                if (step >= 1000) {
                    engine.requestTimeoutStop();
                }
            });
            SimulationResult timedOut = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(0.02)
                            .adaptiveStepSize(true)
                            .signals(List.of("uOut"))
                            .build());
            assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());

            engine.setProgressListener(null);
            SimulationResult resumed = engine.resumeSimulationToTarget();
            assertTrue(resumed.isSuccess(), "Adaptive resume failed: " + resumed.getErrorMessage());
            double[] t = resumed.getTimeArray();
            assertTrue(t.length > 1900, "Expected full adaptive grid, got " + t.length);
            assertTrue(t[t.length - 1] >= 0.01999);
            for (int i = 1; i < t.length; i++) {
                assertTrue(t[i] > t[i - 1],
                        "Duplicate or non-monotonic timestamp at index " + i + ": " + t[i - 1] + " -> " + t[i]);
            }
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void continueSimulationRejectsMaxRowsOfOne() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            SimulationResult first = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(1e-5)
                            .simulationDuration(0.001)
                            .signals(List.of("uOut"))
                            .build());
            assertTrue(first.isSuccess(), "Initial run failed: " + first.getErrorMessage());

            SimulationResult badContinue = engine.continueSimulation(0.001, 1L);
            assertFalse(badContinue.isSuccess());
            assertEquals("maxTotalRecordedRows must be <= 0 (unbounded) or >= 2", badContinue.getErrorMessage());

            // Also verify resumeSimulationToTarget rejects maxTotalRecordedRows == 1
            engine.setProgressListener((t, end, step) -> {
                if (step >= 1000) {
                    engine.requestTimeoutStop();
                }
            });
            SimulationResult timedOut = engine.continueSimulation(0.02, 0L);
            assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());
            engine.setProgressListener(null);

            SimulationResult badResume = engine.resumeSimulationToTarget(1L);
            assertFalse(badResume.isSuccess());
            assertEquals("maxTotalRecordedRows must be <= 0 (unbounded) or >= 2", badResume.getErrorMessage());
        } finally {
            engine.closeSession();
        }
    }

    @Test
    void completedSimulatedTimeMatchesTargetWithoutDtOvershoot() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        double dt = 1e-5;
        double duration = 0.001;
        SimulationResult res = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildRcModel())
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(res.isSuccess(), "Run failed: " + res.getErrorMessage());
        double[] time = res.getTimeArray();
        assertEquals(time[time.length - 1], res.getSimulatedTime(), 1e-12,
                "Completed simulatedTime must match last completed step time without +dt overshoot");
        assertTrue(res.getSimulatedTime() <= duration + 1e-12,
                "Completed simulatedTime must not exceed targetDuration: " + res.getSimulatedTime());
    }

    @Test
    void largeExpectedStepCountBeyondIntMaxDoesNotThrow() {
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        try {
            double dt = 1e-12;
            double duration = 3e-3; // 3e9 steps > Integer.MAX_VALUE
            engine.setProgressListener((t, end, step) -> {
                if (step >= 10) {
                    engine.requestTimeoutStop();
                }
            });
            SimulationResult res = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitModel(buildRcModel())
                            .stepWidth(dt)
                            .simulationDuration(duration)
                            .dataLoggingInterval(1_000_000)
                            .signals(List.of("uOut"))
                            .build());
            assertEquals(SimulationResult.Status.TIMEOUT, res.getStatus(),
                    "Expected TIMEOUT (not exception/failure) for > Integer.MAX_VALUE steps, got: "
                            + res.getStatus() + " (" + res.getErrorMessage() + ")");
        } finally {
            engine.closeSession();
        }
    }
}
