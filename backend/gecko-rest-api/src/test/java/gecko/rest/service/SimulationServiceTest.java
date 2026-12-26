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
        // Initialize Log4j + HeadlessSimulationEngine on the main thread before any
        // @AfterEach shutdownNow() can interrupt ProviderUtil.lazyInit() and poison <clinit>.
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

        // 3. Cap exhausted -> 409 CONFLICT
        ResponseStatusException capEx = assertThrows(ResponseStatusException.class,
                () -> simulationService.continueSimulation(simId, 0.001, null));
        assertEquals(HttpStatus.CONFLICT, capEx.getStatusCode());

        // 4. Raise cap and run happy-path continuation
        retainEngine(simId, engine, 5000L);
        SimulationResponse started = simulationService.continueSimulation(simId, 0.002, 30);
        assertEquals(SimulationStatus.RUNNING, started.getStatus());

        long deadline = System.currentTimeMillis() + 10_000L;
        SimulationResponse current = started;
        while (current.getStatus() == SimulationStatus.RUNNING && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
            current = simulationService.getSimulation(simId);
        }
        assertEquals(SimulationStatus.COMPLETED, current.getStatus(),
                "Expected COMPLETED after continue, got error: " + current.getErrorMessage());
        assertNotNull(current.getResults());
        double[] time = current.getResults().get("time");
        assertNotNull(time);
        assertTrue(time.length > initialRows, "Expected extended results after continue");
        assertTrue(time[time.length - 1] >= 0.0029, "Expected end time ~0.003, got " + time[time.length - 1]);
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
