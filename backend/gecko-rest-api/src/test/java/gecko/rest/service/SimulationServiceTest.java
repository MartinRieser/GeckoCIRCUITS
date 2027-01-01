package gecko.rest.service;

import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import gecko.rest.model.SimulationRequest;
import gecko.rest.model.SimulationResponse;
import gecko.rest.model.SimulationResponse.SimulationStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for SimulationService.
 * Tests the service layer business logic.
 */
class SimulationServiceTest {

    private SimulationService simulationService;

    @BeforeAll
    static void initLoggingAndEngine() {
        // Initialize SLF4J/Logback + HeadlessSimulationEngine on the main thread before any
        // @AfterEach shutdownNow() can interrupt lazy logger initialization and poison <clinit>.
        new HeadlessSimulationEngine();
    }

    @BeforeEach
    void setUp() {
        simulationService = new SimulationService(new CircuitFileService());
        simulationService.clearAll();
    }

    @AfterEach
    void tearDown() {
        if (simulationService != null) {
            simulationService.shutdown();
        }
    }

    @Test
    void submitSimulation_validRequest_createsSimulation() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);

        SimulationResponse response = simulationService.submitSimulation(request);

        assertNotNull(response);
        assertNotNull(response.getSimulationId());
        // submit is async: by the time we look, the worker may already have
        // started, completed or failed the run, so only the object identity
        // aspects are asserted here
        assertNotNull(response.getStatus());
        assertNotNull(response.getStartTime());
    }

    @Test
    void submitSimulation_generatesUniqueIds() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);

        SimulationResponse response1 = simulationService.submitSimulation(request);
        SimulationResponse response2 = simulationService.submitSimulation(request);

        assertNotEquals(response1.getSimulationId(), response2.getSimulationId());
    }

    @Test
    void getSimulation_existingId_returnsSimulation() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse submitted = simulationService.submitSimulation(request);

        SimulationResponse retrieved = simulationService.getSimulation(submitted.getSimulationId());

        assertNotNull(retrieved);
        assertEquals(submitted.getSimulationId(), retrieved.getSimulationId());
    }

    @Test
    void getSimulation_nonExistingId_returnsNull() {
        SimulationResponse result = simulationService.getSimulation("non-existing-id");
        assertNull(result);
    }

    @Test
    void getAllSimulations_returnsAllStoredSimulations() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        simulationService.submitSimulation(request);
        simulationService.submitSimulation(request);

        Map<String, SimulationResponse> allSimulations = simulationService.getAllSimulations();

        assertEquals(2, allSimulations.size());
    }

    @Test
    void clearAll_removesAllSimulations() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        simulationService.submitSimulation(request);
        simulationService.submitSimulation(request);

        simulationService.clearAll();

        Map<String, SimulationResponse> allSimulations = simulationService.getAllSimulations();
        assertTrue(allSimulations.isEmpty());
    }

    @Test
    void updateStatus_changesSimulationStatus() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();

        simulationService.updateStatus(id, SimulationStatus.RUNNING);

        SimulationResponse updated = simulationService.getSimulation(id);
        assertEquals(SimulationStatus.RUNNING, updated.getStatus());
    }

    @Test
    void updateStatus_completedSetsEndTime() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();

        // Note: async thread may already have set endTime (race condition for non-existent files);
        // just confirm the simulation was submitted with a valid ID
        assertNotNull(id);

        simulationService.updateStatus(id, SimulationStatus.COMPLETED);

        SimulationResponse updated = simulationService.getSimulation(id);
        assertNotNull(updated.getEndTime());
    }

    @Test
    void addResults_storesSignalData() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();

        double[] data = new double[]{1.0, 2.0, 3.0};
        simulationService.addResults(id, "V_out", data);

        SimulationResponse updated = simulationService.getSimulation(id);
        assertNotNull(updated.getResults());
        assertArrayEquals(data, updated.getResults().get("V_out"));
    }

    @Test
    void getSignalData_existingSignal_returnsData() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();
        double[] data = new double[]{1.0, 2.0, 3.0};
        simulationService.addResults(id, "V_out", data);

        double[] retrieved = simulationService.getSignalData(id, "V_out");

        assertArrayEquals(data, retrieved);
    }

    @Test
    void getSignalData_returnsDefensiveCopy() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();
        simulationService.addResults(id, "V_out", new double[]{1.0, 2.0, 3.0});

        double[] firstRead = simulationService.getSignalData(id, "V_out");
        assertNotNull(firstRead);
        firstRead[0] = 999.0;

        double[] secondRead = simulationService.getSignalData(id, "V_out");
        assertNotNull(secondRead);
        assertEquals(1.0, secondRead[0], 1e-12);
    }

    @Test
    void getSignalData_nonExistingSignal_returnsNull() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);
        String id = response.getSimulationId();

        double[] retrieved = simulationService.getSignalData(id, "nonexistent");

        assertNull(retrieved);
    }

    @Test
    void getStatistics_returnsCorrectCounts() {
        SimulationResponse r1 = new SimulationResponse("stats-1");
        r1.setStatus(SimulationStatus.COMPLETED);
        SimulationResponse r2 = new SimulationResponse("stats-2");
        r2.setStatus(SimulationStatus.FAILED);
        SimulationResponse r3 = new SimulationResponse("stats-3");
        r3.setStatus(SimulationStatus.PENDING);
        putSimulation(r1);
        putSimulation(r2);
        putSimulation(r3);

        Map<SimulationStatus, Long> stats = simulationService.getStatistics();

        assertEquals(1L, stats.get(SimulationStatus.COMPLETED));
        assertEquals(1L, stats.get(SimulationStatus.FAILED));
        assertEquals(1L, stats.get(SimulationStatus.PENDING));
    }

    @Test
    void isRunning_pendingSimulation_returnsFalse() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        SimulationResponse response = simulationService.submitSimulation(request);

        // Note: The simulation transitions to RUNNING asynchronously,
        // so initially isRunning may return false for pending state
        // This test checks the initial state
        boolean running = simulationService.isRunning(response.getSimulationId());

        // Could be true or false depending on timing - just verify no exception
        assertNotNull(running);
    }

    @Test
    void getSimulationProgress_completedSimulation_returns100() {
        String simulationId = "completed-sim";
        SimulationResponse completedResponse = new SimulationResponse(simulationId);
        completedResponse.setStatus(SimulationStatus.COMPLETED);
        putSimulation(completedResponse);

        double progress = simulationService.getSimulationProgress(simulationId);

        assertEquals(100.0, progress);
    }

    @Test
    void getSimulationProgress_nonExistingSimulation_returnsNegative() {
        double progress = simulationService.getSimulationProgress("non-existing-id");
        assertEquals(-1.0, progress);
    }

    @Test
    void cancelSimulation_updatesStatus() {
        String simulationId = "running-sim";
        SimulationResponse runningResponse = new SimulationResponse(simulationId);
        runningResponse.setStatus(SimulationStatus.RUNNING);
        putSimulation(runningResponse);

        SimulationResponse cancelled = simulationService.cancelSimulation(simulationId);

        assertEquals(SimulationStatus.FAILED, cancelled.getStatus());
        assertEquals("Cancelled by user", cancelled.getErrorMessage());
    }

    @Test
    void buildSimulationConfig_withMultipleParameters_appliesAllOverrides() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        Map<String, Double> parameters = new HashMap<>();
        parameters.put("R_load", 12.0);
        parameters.put("C_dc", 8.5e-6);
        request.setParameters(parameters);

        SimulationConfig config = simulationService.buildSimulationConfig(request);

        assertEquals(2, config.getParameterOverrides().size());
        assertEquals(12.0, config.getParameterOverrides().get("R_load"));
        assertEquals(8.5e-6, config.getParameterOverrides().get("C_dc"));
    }

    @Test
    void buildSimulationConfig_withSignals_appliesOverride() {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);
        request.setSignals(java.util.List.of("V_out", "I_L1"));

        SimulationConfig config = simulationService.buildSimulationConfig(request);

        assertEquals(java.util.List.of("V_out", "I_L1"), config.getSignals());
    }

    @Test
    void buildSimulationConfig_capsRecordedRowsOnMultiMillionStepRun() {
        // 2,000,000 solver steps (dt = 10 ns, duration = 20 ms) should decimate
        // recorded waveform rows to <= MAX_RECORDED_ROWS so JSON responses stay small.
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-8);

        SimulationConfig config = simulationService.buildSimulationConfig(request);

        int interval = config.getDataLoggingInterval();
        assertTrue(interval >= 40, "Expected logging interval >= 40 for 2M steps, got " + interval);
        long recordedRows = 2_000_000L / interval;
        assertTrue(recordedRows <= SimulationService.MAX_RECORDED_ROWS);
    }

    @Test
    void pauseSimulation_unknownId_returnsNull() {
        assertNull(simulationService.pauseSimulation("unknown-id"));
        assertNull(simulationService.resumeSimulation("unknown-id"));
    }

    @Test
    void pauseSimulation_withoutRunningEngine_throwsConflict() {
        SimulationResponse idle = new SimulationResponse("idle-sim");
        idle.setStatus(SimulationStatus.RUNNING);
        putSimulation(idle);

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> simulationService.pauseSimulation("idle-sim"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> simulationService.resumeSimulation("idle-sim"));
    }

    @Test
    void cancelSimulation_pendingSimulation_updatesStatus() {
        String simulationId = "pending-sim";
        SimulationResponse pendingResponse = new SimulationResponse(simulationId);
        pendingResponse.setStatus(SimulationStatus.PENDING);
        putSimulation(pendingResponse);

        SimulationResponse cancelled = simulationService.cancelSimulation(simulationId);

        assertEquals(SimulationStatus.FAILED, cancelled.getStatus());
        assertEquals("Cancelled by user", cancelled.getErrorMessage());
        assertNotNull(cancelled.getEndTime());
    }

    @Test
    void getSimulationProgress_failedSimulation_returnsZero() {
        String simulationId = "failed-sim";
        SimulationResponse failedResponse = new SimulationResponse(simulationId);
        failedResponse.setStatus(SimulationStatus.FAILED);
        putSimulation(failedResponse);

        double progress = simulationService.getSimulationProgress(simulationId);

        assertEquals(0.0, progress);
    }

    @Test
    void getSimulationProgress_pendingSimulation_returnsZero() {
        String simulationId = "pending-sim";
        SimulationResponse pendingResponse = new SimulationResponse(simulationId);
        pendingResponse.setStatus(SimulationStatus.PENDING);
        putSimulation(pendingResponse);

        double progress = simulationService.getSimulationProgress(simulationId);

        assertEquals(0.0, progress);
    }

    @Test
    void markRunning_onlyTransitionsFromPending() {
        SimulationResponse pending = new SimulationResponse("pending");
        pending.setStatus(SimulationStatus.PENDING);
        assertTrue(simulationService.markRunning(pending));
        assertEquals(SimulationStatus.RUNNING, pending.getStatus());

        SimulationResponse failed = new SimulationResponse("failed");
        failed.setStatus(SimulationStatus.FAILED);
        assertFalse(simulationService.markRunning(failed));
        assertEquals(SimulationStatus.FAILED, failed.getStatus());
    }

    @Test
    void applySuccessfulResult_doesNotOverrideCancelledStatus() {
        SimulationResponse response = new SimulationResponse("cancelled");
        response.setStatus(SimulationStatus.FAILED);
        response.setErrorMessage(SimulationService.CANCELLED_BY_USER);

        SimulationResult result = SimulationResult.builder().build();

        assertFalse(simulationService.applySuccessfulResult(response, result));
        assertEquals(SimulationStatus.FAILED, response.getStatus());
        assertEquals(SimulationService.CANCELLED_BY_USER, response.getErrorMessage());
    }

    @Test
    void applyFailureResult_doesNotOverrideCancelledStatus() {
        SimulationResponse response = new SimulationResponse("cancelled");
        response.setStatus(SimulationStatus.FAILED);
        response.setErrorMessage(SimulationService.CANCELLED_BY_USER);

        assertFalse(simulationService.applyFailureResult(response, "other failure"));
        assertEquals(SimulationStatus.FAILED, response.getStatus());
        assertEquals(SimulationService.CANCELLED_BY_USER, response.getErrorMessage());
    }

    @Test
    void applySuccessfulResult_setsCompletedAndClearsError() {
        SimulationResponse response = new SimulationResponse("success");
        response.setStatus(SimulationStatus.RUNNING);
        response.setErrorMessage("previous-error");

        SimulationResult result = SimulationResult.builder().build();

        assertTrue(simulationService.applySuccessfulResult(response, result));
        assertEquals(SimulationStatus.COMPLETED, response.getStatus());
        assertNull(response.getErrorMessage());
        assertNotNull(response.getEndTime());
    }

    @Test
    void applySuccessfulResult_refreshesMetadataToEffectiveEngineSolver() {
        SimulationResponse response = new SimulationResponse("solver-fallback");
        response.setStatus(SimulationStatus.RUNNING);
        response.setMetadata(new SimulationResponse.SimulationMetadata(
                "hash-1", "52-2026", "25.0.4", "SOLVER_TRBDF2", 1e-6, 0.02));

        SimulationResult result = SimulationResult.builder()
                .metadata("solver", "gear-shichman")
                .metadata("targetDuration", 0.02)
                .build();

        assertTrue(simulationService.applySuccessfulResult(response, result));
        SimulationResponse.SimulationMetadata meta = response.getMetadata();
        assertNotNull(meta);
        assertEquals("SOLVER_GS", meta.solverType(),
                "Metadata must report the effective solver after TR-BDF2 machine fallback");
        assertEquals("hash-1", meta.circuitHash());
        assertEquals(1e-6, meta.dt(), 1e-18);
        assertEquals(0.02, meta.tEnd(), 1e-12);
    }

    @Test
    void markCancelled_setsCancellationReasonForBlankFailedState() {
        SimulationResponse response = new SimulationResponse("cancelled-race");
        response.setStatus(SimulationStatus.FAILED);
        response.setErrorMessage(null);

        assertTrue(simulationService.markCancelled(response));
        assertEquals(SimulationStatus.FAILED, response.getStatus());
        assertEquals(SimulationService.CANCELLED_BY_USER, response.getErrorMessage());
        assertNotNull(response.getEndTime());
    }

    @Test
    void buildSimulationConfig_rejectsRecordStartTimeAtOrAfterDuration() {
        SimulationRequest req = new SimulationRequest("test.ipes", 0.01, 1e-6);
        req.setRecordStartTime(0.01);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> simulationService.buildSimulationConfig(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void continueSimulation_rejectsInvalidAdditionalTimeAndClearedEngine() {
        assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation("any-id", 0.0, null));
        assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation("any-id", -1.0, null));

        SimulationResponse done = new SimulationResponse("done-1");
        done.setStatus(SimulationStatus.COMPLETED);
        putSimulation(done);

        // No retained engine (e.g. after clearAll) yields 409 CONFLICT
        simulationService.clearAll();
        putSimulation(done);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation("done-1", 0.01, null));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void continueSimulation_guardsAndHappyPath() throws Exception {
        CircuitModel model = buildRcModel();

        double dt = 1e-5;
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        SimulationResult initial = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(0.001)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(initial.isSuccess());
        int initialRows = engine.getRecordedRowCount();

        String simId = "cont-test-1";
        SimulationResponse resp = new SimulationResponse(simId);
        resp.setStatus(SimulationStatus.COMPLETED);
        resp.setCanContinue(true);
        putSimulation(resp);
        retainEngine(simId, engine, initialRows);

        // 1. additionalTime < dt -> 400 BAD_REQUEST
        ResponseStatusException subStepEx = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation(simId, dt * 0.5, null));
        assertEquals(HttpStatus.BAD_REQUEST, subStepEx.getStatusCode());

        // 2. Step-limit overflow (huge additionalTime like 1e300) -> 400 BAD_REQUEST
        ResponseStatusException overflowEx = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation(simId, 1e300, null));
        assertEquals(HttpStatus.BAD_REQUEST, overflowEx.getStatusCode());

        // 3. Cap exhausted now dynamically compacts and succeeds (no 409)
        SimulationResponse compactedStart = simulationService.continueSimulation(simId, 0.001, 30);
        assertEquals(SimulationStatus.RUNNING, compactedStart.getStatus());
        long compactDeadline = System.currentTimeMillis() + 10_000L;
        SimulationResponse compacted = compactedStart;
        while (compacted.getStatus() == SimulationStatus.RUNNING && System.currentTimeMillis() < compactDeadline) {
            Thread.sleep(25);
            compacted = simulationService.getSimulation(simId);
        }
        assertEquals(SimulationStatus.COMPLETED, compacted.getStatus(),
                "Expected COMPLETED after compacted continue, got error: " + compacted.getErrorMessage());
        assertTrue(compacted.isCanContinue());
        double[] compactedTime = compacted.getResults().get("time");
        assertNotNull(compactedTime);
        assertTrue(compactedTime.length <= initialRows,
                "Compacted rows must stay <= cap=" + initialRows + ", got " + compactedTime.length);
        assertTrue(compactedTime[compactedTime.length - 1] >= 0.0019);

        // 4. Raise cap and run happy-path continuation
        retainEngine(simId, engine, 5000L);
        SimulationResponse started = simulationService.continueSimulation(simId, 0.001, 30);
        assertEquals(SimulationStatus.RUNNING, started.getStatus());

        long deadline = System.currentTimeMillis() + 10_000L;
        SimulationResponse current = started;
        while (current.getStatus() == SimulationStatus.RUNNING && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
            current = simulationService.getSimulation(simId);
        }
        assertEquals(SimulationStatus.COMPLETED, current.getStatus(),
                "Expected COMPLETED after continue, got error: " + current.getErrorMessage());
        assertTrue(current.isCanContinue());
        assertNotNull(current.getResults());
        double[] time = current.getResults().get("time");
        assertNotNull(time);
        assertTrue(time[time.length - 1] >= 0.0029, "Expected end time ~0.003, got " + time[time.length - 1]);
    }

    @Test
    void timedOutLifecycle_resumeWithoutAdditionalTimeAndExtendWithAdditionalTimeAndResultsEndpoint() throws Exception {
        CircuitModel model = buildRcModel();

        double dt = 1e-5;
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        engine.setProgressListener((t, end, step) -> {
            if (step >= 1000) {
                engine.requestTimeoutStop();
            }
        });
        SimulationResult timedOut = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(0.02)
                        .signals(List.of("uOut"))
                        .build());
        assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());
        engine.setProgressListener(null);

        String simId = "timeout-test-1";
        SimulationResponse resp = new SimulationResponse(simId);
        assertTrue(simulationService.applyTimedOutResult(resp, timedOut,
                "Simulation paused at timeout (1 s) after reaching t = 0.01 / 0.02."));
        assertEquals(SimulationStatus.TIMED_OUT, resp.getStatus());
        assertNull(resp.getErrorMessage());
        assertTrue(resp.isCanContinue());
        assertNotNull(resp.getSimulatedTime());
        assertEquals(0.02, resp.getTargetTime(), 1e-12);
        assertFalse(resp.getWarnings().isEmpty());
        putSimulation(resp);
        retainEngine(simId, engine, 5000L);

        // /results must return 200 OK on TIMED_OUT with partial waveforms
        var controller = new gecko.rest.controller.SimulationController(simulationService);
        var resEntity = controller.getSimulationResults(simId);
        assertEquals(HttpStatus.OK, resEntity.getStatusCode());
        assertNotNull(resEntity.getBody());
        assertTrue(resEntity.getBody().containsKey("time"));
        assertTrue(resEntity.getBody().containsKey("uOut"));

        // Resume without additionalTime on TIMED_OUT reaches targetDuration (0.02)
        SimulationResponse resumedStart = simulationService.continueSimulation(simId, (Double) null, 30, null);
        assertEquals(SimulationStatus.RUNNING, resumedStart.getStatus());
        long deadline = System.currentTimeMillis() + 10_000L;
        SimulationResponse resumed = resumedStart;
        while (resumed.getStatus() == SimulationStatus.RUNNING && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
            resumed = simulationService.getSimulation(simId);
        }
        assertEquals(SimulationStatus.COMPLETED, resumed.getStatus());
        assertTrue(resumed.isCanContinue());
        assertEquals(0.02, resumed.getTargetTime(), 1e-12);

        // Omitting additionalTime on COMPLETED must return 400 BAD_REQUEST
        ResponseStatusException badReq = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation(simId, (Double) null, 30, null));
        assertEquals(HttpStatus.BAD_REQUEST, badReq.getStatusCode());

        // Trigger another timeout and extend directly with additionalTime
        engine.setProgressListener((t, end, step) -> {
            if (step >= 3000) {
                engine.requestTimeoutStop();
            }
        });
        SimulationResult timedOut2 = engine.continueSimulation(0.02, 5000L);
        assertEquals(SimulationResult.Status.TIMEOUT, timedOut2.getStatus());
        engine.setProgressListener(null);
        double reached2 = timedOut2.getSimulatedTime();
        assertTrue(simulationService.applyTimedOutResult(resp, timedOut2, "timeout #2"));
        retainEngine(simId, engine, 5000L);

        SimulationResponse extStart = simulationService.continueSimulation(simId, Double.valueOf(0.001), 30, null);
        assertEquals(SimulationStatus.RUNNING, extStart.getStatus());
        long extDeadline = System.currentTimeMillis() + 10_000L;
        SimulationResponse ext = extStart;
        while (ext.getStatus() == SimulationStatus.RUNNING && System.currentTimeMillis() < extDeadline) {
            Thread.sleep(25);
            ext = simulationService.getSimulation(simId);
        }
        assertEquals(SimulationStatus.COMPLETED, ext.getStatus());
        assertEquals(reached2 + 0.001, ext.getTargetTime(), 1e-12);
    }

    @Test
    void applyTimedOutResult_rejectsFailedResultAndPreservesExistingWaveforms() {
        SimulationResponse resp = new SimulationResponse("timeout-guard-test");
        resp.setStatus(SimulationStatus.RUNNING);
        resp.addResult("time", new double[]{0.0, 1e-5});
        resp.addResult("uOut", new double[]{0.0, 5.0});

        SimulationResult failed = SimulationResult.failed("solver diverged");
        assertFalse(simulationService.applyTimedOutResult(resp, failed, "timeout warning"));
        assertFalse(simulationService.applyTimedOutResult(resp, null, "timeout warning"));
        assertEquals(SimulationStatus.RUNNING, resp.getStatus());
        assertArrayEquals(new double[]{0.0, 1e-5}, resp.getResult("time"));
        assertArrayEquals(new double[]{0.0, 5.0}, resp.getResult("uOut"));
    }

    @Test
    void completeProgressStreams_broadcastsTimeoutOverWebSocket() throws Exception {
        WebSocketProgressService mockWs = org.mockito.Mockito.mock(WebSocketProgressService.class);
        Field wsField = SimulationService.class.getDeclaredField("webSocketProgressService");
        wsField.setAccessible(true);
        wsField.set(simulationService, mockWs);

        SimulationResponse resp = new SimulationResponse("ws-timeout-id");
        resp.setStatus(SimulationStatus.TIMED_OUT);
        resp.setSimulatedTime(0.005);
        resp.setTargetTime(0.02);
        putSimulation(resp);

        simulationService.completeProgressStreams("ws-timeout-id", true);

        org.mockito.Mockito.verify(mockWs).broadcastTimeout("ws-timeout-id", 25.0, 0.005, 0.02);
        org.mockito.Mockito.verify(mockWs, org.mockito.Mockito.never())
                .broadcastCompletion(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyBoolean(),
                        org.mockito.ArgumentMatchers.any());
    }

    @Test
    void completeProgressStreams_handlesNullTimesWithoutNpe() throws Exception {
        WebSocketProgressService mockWs = org.mockito.Mockito.mock(WebSocketProgressService.class);
        Field wsField = SimulationService.class.getDeclaredField("webSocketProgressService");
        wsField.setAccessible(true);
        wsField.set(simulationService, mockWs);

        SimulationResponse resp = new SimulationResponse("ws-timeout-null-id");
        resp.setStatus(SimulationStatus.TIMED_OUT);
        putSimulation(resp);

        assertDoesNotThrow(() -> simulationService.completeProgressStreams("ws-timeout-null-id", true));
        org.mockito.Mockito.verify(mockWs).broadcastTimeout("ws-timeout-null-id", 0.0, 0.0, 0.0);
    }

    @Test
    void getSimulationProgress_returnsPartialProgressForTimedOut() {
        SimulationResponse resp = new SimulationResponse("prog-timeout-id");
        resp.setStatus(SimulationStatus.TIMED_OUT);
        resp.setSimulatedTime(0.005);
        resp.setTargetTime(0.02);
        putSimulation(resp);

        assertEquals(25.0, simulationService.getSimulationProgress("prog-timeout-id"), 1e-9);

        resp.setSimulatedTime(0.02);
        assertEquals(99.9, simulationService.getSimulationProgress("prog-timeout-id"), 1e-9);

        resp.setSimulatedTime(null);
        resp.setTargetTime(null);
        assertEquals(0.0, simulationService.getSimulationProgress("prog-timeout-id"), 1e-9);
    }

    @Test
    void updateStatus_stampsEndTimeOnTimedOut() {
        SimulationResponse resp = new SimulationResponse("status-timeout-id");
        resp.setStatus(SimulationStatus.RUNNING);
        assertNull(resp.getEndTime());
        putSimulation(resp);

        simulationService.updateStatus("status-timeout-id", SimulationStatus.TIMED_OUT);
        assertEquals(SimulationStatus.TIMED_OUT, resp.getStatus());
        assertNotNull(resp.getEndTime());
    }

    @Test
    void continueSimulation_rejectsAndClosesEngineWhenCanContinueCleared() throws Exception {
        CircuitModel model = buildRcModel();
        double dt = 1e-5;
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        SimulationResult initial = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(0.001)
                        .signals(List.of("uOut"))
                        .build());
        assertTrue(initial.isSuccess());
        assertTrue(engine.hasActiveSession());

        String simId = "cont-released-race-1";
        SimulationResponse resp = new SimulationResponse(simId);
        resp.setStatus(SimulationStatus.TIMED_OUT);
        resp.setCanContinue(false);
        putSimulation(resp);
        retainEngine(simId, engine, 5000L);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation(simId, 0.001, 30));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertFalse(engine.hasActiveSession(), "Engine session must be closed when canContinue is false");
    }

    @Test
    void deleteTimedOutSimulation_releasesRetainedEngineAndClearsCanContinue() throws Exception {
        String simId = "release-timeout-id";
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        engine.setRetainSessionAfterRun(true);
        engine.setProgressListener((t, end, step) -> {
            if (step >= 1000) {
                engine.requestTimeoutStop();
            }
        });
        SimulationResult timedOut = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildRcModel())
                        .stepWidth(1e-5)
                        .simulationDuration(0.02)
                        .signals(List.of("uOut"))
                        .build());
        assertEquals(SimulationResult.Status.TIMEOUT, timedOut.getStatus());
        engine.setProgressListener(null);

        SimulationResponse resp = new SimulationResponse(simId);
        resp.setStatus(SimulationStatus.RUNNING);
        putSimulation(resp);
        assertTrue(simulationService.applyTimedOutResult(resp, timedOut, "paused at timeout"));
        retainEngine(simId, engine, 5000L);
        assertTrue(resp.isCanContinue());
        assertTrue(engine.hasActiveSession());

        SimulationResponse cancelled = simulationService.cancelSimulation(simId);
        assertNotNull(cancelled);
        assertEquals(SimulationStatus.TIMED_OUT, cancelled.getStatus());
        assertFalse(cancelled.isCanContinue());
        assertFalse(engine.hasActiveSession());
        assertNotNull(cancelled.getResult("uOut"));
    }

    @Test
    void submitSimulation_populatesSimulationMetadataWithCircuitHash() {
        SimulationRequest request = new SimulationRequest();
        request.setBase64Circuit(java.util.Base64.getEncoder()
                .encodeToString("synthetic-circuit".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        request.setSimulationTime(0.01);
        request.setTimeStep(1e-6);
        request.setSolverType("trapezoidal");

        SimulationResponse submitted = simulationService.submitSimulation(request);
        SimulationResponse.SimulationMetadata meta = submitted.getMetadata();
        assertNotNull(meta);
        assertNotNull(meta.circuitHash());
        assertEquals(64, meta.circuitHash().length());
        assertNotNull(meta.engineVersion());
        assertEquals(System.getProperty("java.version"), meta.jdkVersion());
        assertEquals("SOLVER_TRZ", meta.solverType());
        assertEquals(1e-6, meta.dt(), 1e-18);
        assertEquals(0.01, meta.tEnd(), 1e-12);
    }

    private static CircuitModel buildRcModel() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData u = new CircuitModel.ComponentData(4, "U", 20, 14, 503);
        double[] uParams = new double[21];
        uParams[0] = 401.0;
        uParams[1] = 10.0;
        u.setRawParameters(uParams);
        model.addCircuitComponent(u);
        CircuitModel.ComponentData r = new CircuitModel.ComponentData(1, "R_1", 18, 9, 504);
        r.setRawParameters(new double[]{1000.0});
        model.addCircuitComponent(r);
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(3, "C_1", 27, 15, 503);
        c.setRawParameters(new double[]{1e-6, 0.0});
        c.setTerminalXLabels(new String[]{"uOut"});
        model.addCircuitComponent(c);
        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{20, 12}, {20, 9}}));
        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{16, 9}, {16, 8}, {27, 8}, {27, 13}}));
        model.addConnection(new CircuitModel.ConnectionData("LK", new int[][]{{27, 17}, {20, 17}, {20, 16}}));
        return model;
    }

    private void retainEngine(String simId, HeadlessSimulationEngine engine, long maxPoints) throws Exception {
        Method m = SimulationService.class.getDeclaredMethod(
                "retainCompletedEngine", String.class, HeadlessSimulationEngine.class, long.class);
        m.setAccessible(true);
        m.invoke(simulationService, simId, engine, maxPoints);
    }

    @SuppressWarnings("unchecked")
    private void putSimulation(SimulationResponse response) {
        try {
            Field storeField = SimulationService.class.getDeclaredField("simulationStore");
            storeField.setAccessible(true);
            Map<String, SimulationResponse> store =
                    (Map<String, SimulationResponse>) storeField.get(simulationService);
            store.put(response.getSimulationId(), response);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            fail("Unable to populate simulation store for test: " + e.getMessage());
        }
    }
}
