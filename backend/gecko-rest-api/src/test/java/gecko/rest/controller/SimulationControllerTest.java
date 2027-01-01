package gecko.rest.controller;

import gecko.rest.model.SimulationRequest;
import gecko.rest.model.SimulationResponse;
import gecko.rest.service.SimulationService;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit tests for SimulationController endpoints.
 * Uses MockMvc with a mocked SimulationService.
 */
@WebMvcTest(SimulationController.class)
@Import({GlobalExceptionHandler.class, gecko.rest.config.TestSecurityConfig.class})
class SimulationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private SimulationService simulationService;

    private String testSimulationId;
    private SimulationResponse testResponse;

    @BeforeEach
    void setUp() {
        testSimulationId = UUID.randomUUID().toString();
        testResponse = new SimulationResponse(testSimulationId);
        testResponse.setStatus(SimulationResponse.SimulationStatus.PENDING);
        testResponse.setStartTime(Instant.now());
    }

    @Test
    void submitSimulation_validRequest_returnsCreated() throws Exception {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, 1e-6);

        when(simulationService.submitSimulation(any(SimulationRequest.class)))
                .thenReturn(testResponse);

        mockMvc.perform(post("/api/v1/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.simulationId").value(testSimulationId))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void submitSimulation_missingCircuitFile_returnsBadRequest() throws Exception {
        SimulationRequest request = new SimulationRequest();
        request.setSimulationTime(0.02);
        request.setTimeStep(1e-6);

        mockMvc.perform(post("/api/v1/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void submitSimulation_negativeTimeStep_returnsBadRequest() throws Exception {
        SimulationRequest request = new SimulationRequest("test.ipes", 0.02, -1e-6);

        mockMvc.perform(post("/api/v1/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getSimulation_existingId_returnsOk() throws Exception {
        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}", testSimulationId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulationId").value(testSimulationId));
    }

    @Test
    void getSimulation_nonExistingId_returnsNotFound() throws Exception {
        when(simulationService.getSimulation("non-existing-id"))
                .thenReturn(null);

        mockMvc.perform(get("/api/v1/simulations/{id}", "non-existing-id")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void pauseSimulation_runningSimulation_returnsOk() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.PAUSED);
        when(simulationService.pauseSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(post("/api/v1/simulations/{id}/pause", testSimulationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));
    }

    @Test
    void pauseSimulation_nonExistingId_returnsNotFound() throws Exception {
        when(simulationService.pauseSimulation("non-existing-id"))
                .thenReturn(null);

        mockMvc.perform(post("/api/v1/simulations/{id}/pause", "non-existing-id"))
                .andExpect(status().isNotFound());
    }

    @Test
    void pauseSimulation_notRunning_throwsConflict() throws Exception {
        when(simulationService.pauseSimulation(testSimulationId))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "Simulation is not running"));

        mockMvc.perform(post("/api/v1/simulations/{id}/pause", testSimulationId))
                .andExpect(status().isConflict());
    }

    @Test
    void resumeSimulation_pausedSimulation_returnsOk() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);
        when(simulationService.resumeSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(post("/api/v1/simulations/{id}/resume", testSimulationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RUNNING"));
    }

    @Test
    void resumeSimulation_nonExistingId_returnsNotFound() throws Exception {
        when(simulationService.resumeSimulation("non-existing-id"))
                .thenReturn(null);

        mockMvc.perform(post("/api/v1/simulations/{id}/resume", "non-existing-id"))
                .andExpect(status().isNotFound());
    }

    @Test
    void resumeSimulation_notPaused_throwsConflict() throws Exception {
        when(simulationService.resumeSimulation(testSimulationId))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT, "Simulation is not paused"));

        mockMvc.perform(post("/api/v1/simulations/{id}/resume", testSimulationId))
                .andExpect(status().isConflict());
    }

    @Test
    void getSimulationResults_completedSimulation_returnsResults() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("V_out", new double[]{1.0, 2.0, 3.0});
        testResponse.addResult("time", new double[]{0.0, 1e-6, 2e-6});

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results", testSimulationId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.V_out").isArray())
                .andExpect(jsonPath("$.time").isArray());
    }

    @Test
    void getSimulationResults_pendingSimulation_returnsTooEarly() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.PENDING);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results", testSimulationId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isTooEarly());
    }

    @Test
    void getSignalData_existingSignal_returnsData() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        double[] signalData = new double[]{1.0, 2.0, 3.0, 4.0, 5.0};

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.getSignalData(testSimulationId, "V_out"))
                .thenReturn(signalData);

        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", testSimulationId, "V_out")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signalName").value("V_out"))
                .andExpect(jsonPath("$.dataPoints").value(5))
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void getSignalData_nonExistingSignal_returnsNotFound() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.getSignalData(testSimulationId, "nonexistent"))
                .thenReturn(null);

        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", testSimulationId, "nonexistent")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void getSignalData_nonCompletedSimulation_returnsTooEarly() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", testSimulationId, "V_out")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isTooEarly());
    }

    @Test
    void getSimulationProgress_runningSimulation_returnsProgress() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.getSimulationProgress(testSimulationId))
                .thenReturn(50.0);
        when(simulationService.isRunning(testSimulationId))
                .thenReturn(true);

        mockMvc.perform(get("/api/v1/simulations/{id}/progress", testSimulationId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulationId").value(testSimulationId))
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.progress").value(50.0))
                .andExpect(jsonPath("$.isRunning").value(true));
    }

    @Test
    void listSimulations_returnsAllSimulations() throws Exception {
        Map<String, SimulationResponse> allSimulations = new HashMap<>();
        allSimulations.put(testSimulationId, testResponse);

        Map<SimulationResponse.SimulationStatus, Long> stats = new HashMap<>();
        stats.put(SimulationResponse.SimulationStatus.PENDING, 1L);
        stats.put(SimulationResponse.SimulationStatus.COMPLETED, 0L);

        when(simulationService.getAllSimulations())
                .thenReturn(allSimulations);
        when(simulationService.getStatistics())
                .thenReturn(stats);

        mockMvc.perform(get("/api/v1/simulations")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.simulations").exists())
                .andExpect(jsonPath("$.statistics").exists());
    }

    @Test
    void listSimulations_withStatusFilter_returnsFilteredResults() throws Exception {
        Map<String, SimulationResponse> allSimulations = new HashMap<>();
        allSimulations.put(testSimulationId, testResponse);

        Map<SimulationResponse.SimulationStatus, Long> stats = new HashMap<>();
        stats.put(SimulationResponse.SimulationStatus.PENDING, 1L);

        when(simulationService.getAllSimulations())
                .thenReturn(allSimulations);
        when(simulationService.getStatistics())
                .thenReturn(stats);

        mockMvc.perform(get("/api/v1/simulations")
                        .param("status", "PENDING")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void cancelSimulation_runningSimulation_returnsOk() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);
        SimulationResponse cancelledResponse = new SimulationResponse(testSimulationId);
        cancelledResponse.setStatus(SimulationResponse.SimulationStatus.FAILED);
        cancelledResponse.setErrorMessage("Cancelled by user");

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.cancelSimulation(testSimulationId))
                .thenReturn(cancelledResponse);

        mockMvc.perform(delete("/api/v1/simulations/{id}", testSimulationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void cancelSimulation_pendingSimulation_returnsOk() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.PENDING);
        SimulationResponse cancelledResponse = new SimulationResponse(testSimulationId);
        cancelledResponse.setStatus(SimulationResponse.SimulationStatus.FAILED);
        cancelledResponse.setErrorMessage("Cancelled by user");

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.cancelSimulation(testSimulationId))
                .thenReturn(cancelledResponse);

        mockMvc.perform(delete("/api/v1/simulations/{id}", testSimulationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorMessage").value("Cancelled by user"));
    }

    @Test
    void cancelSimulation_completedSimulation_returnsConflict() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(delete("/api/v1/simulations/{id}", testSimulationId))
                .andExpect(status().isConflict());
    }

    @Test
    void exportResults_completedSimulation_returnsCsv() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("time", new double[]{0.0, 1e-6, 2e-6});
        testResponse.addResult("V_out", new double[]{0.0, 1.0, 2.0});

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(post("/api/v1/simulations/{id}/export", testSimulationId)
                        .param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"simulation_" + testSimulationId + ".csv\""));
    }

    @Test
    void exportResults_completedSimulation_ordersAndEscapesCsvHeaders() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        Map<String, double[]> results = new LinkedHashMap<>();
        results.put("sig,1", new double[]{3.0, 4.0});
        results.put("time", new double[]{0.0, 1.0});
        results.put("sig\"2", new double[]{5.0});
        testResponse.setResults(results);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        String expectedCsv = "time,\"sig\"\"2\",\"sig,1\"\n"
                + "0.0,5.0,3.0\n"
                + "1.0,,4.0\n";

        mockMvc.perform(post("/api/v1/simulations/{id}/export", testSimulationId)
                        .param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().string(expectedCsv));
    }

    @Test
    void exportResults_allowsTimedOutPartialWaveforms() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.TIMED_OUT);
        testResponse.addResult("time", new double[]{0.0, 0.001});
        testResponse.addResult("V_out", new double[]{0.0, 6.32});

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(post("/api/v1/simulations/{id}/export", testSimulationId)
                        .param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv"))
                .andExpect(content().string("time,V_out\n0.0,0.0\n0.001,6.32\n"));
    }

    @Test
    void deleteTimedOutSimulation_releasesRetainedEngineAndClearsCanContinue() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.TIMED_OUT);
        testResponse.setCanContinue(true);

        SimulationResponse released = new SimulationResponse(testSimulationId);
        released.setStatus(SimulationResponse.SimulationStatus.TIMED_OUT);
        released.setCanContinue(false);

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);
        when(simulationService.cancelSimulation(testSimulationId))
                .thenReturn(released);

        mockMvc.perform(delete("/api/v1/simulations/{id}", testSimulationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TIMED_OUT"))
                .andExpect(jsonPath("$.canContinue").value(false));
    }

    @Test
    void exportResults_invalidFormat_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/simulations/{id}/export", testSimulationId)
                        .param("format", "json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getSimulation_includeResultsFalse_omitsResultsAndExposesCounts() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("time", new double[]{0.0, 1e-6, 2e-6});
        testResponse.addResult("V_out", new double[]{0.0, 1.5, 3.0});
        testResponse.setMetadata(new SimulationResponse.SimulationMetadata(
                "deadbeef", "52-2026", "25", "SOLVER_BE", 1e-6, 2e-6));

        when(simulationService.getSimulation(testSimulationId))
                .thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}", testSimulationId)
                        .param("includeResults", "false")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulationId").value(testSimulationId))
                .andExpect(jsonPath("$.results").doesNotExist())
                .andExpect(jsonPath("$.sampleCount").value(3))
                .andExpect(jsonPath("$.signalNames[0]").value("time"))
                .andExpect(jsonPath("$.signalNames[1]").value("V_out"))
                .andExpect(jsonPath("$.metadata.circuitHash").value("deadbeef"));
    }

    @Test
    void listSimulations_omitsResultsByDefaultAndSupportsOptIn() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("time", new double[]{0.0, 1e-6});
        testResponse.addResult("V_out", new double[]{0.0, 5.0});

        Map<String, SimulationResponse> allSimulations = new HashMap<>();
        allSimulations.put(testSimulationId, testResponse);

        when(simulationService.getAllSimulations()).thenReturn(allSimulations);
        when(simulationService.getStatistics()).thenReturn(Map.of(SimulationResponse.SimulationStatus.COMPLETED, 1L));

        mockMvc.perform(get("/api/v1/simulations")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulations['" + testSimulationId + "'].results").doesNotExist())
                .andExpect(jsonPath("$.simulations['" + testSimulationId + "'].sampleCount").value(2))
                .andExpect(jsonPath("$.simulations['" + testSimulationId + "'].signalNames.length()").value(2));

        mockMvc.perform(get("/api/v1/simulations")
                        .param("includeResults", "true")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulations['" + testSimulationId + "'].results.V_out[1]").value(5.0));
    }

    @Test
    void getSimulationResultsBinary_decodesF32AndF64WithWindowAndDecimation() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        Map<String, double[]> results = new LinkedHashMap<>();
        results.put("V_out", new double[]{0.0, 1.0, 2.0, 3.0, 4.0});
        results.put("time", new double[]{0.0, 0.25, 0.5, 0.75, 1.0});
        results.put("I_L", new double[]{10.0, 11.0, 12.0, 13.0, 14.0});
        testResponse.setResults(results);

        when(simulationService.getSimulation(testSimulationId)).thenReturn(testResponse);

        // Default f32, all signals (time ordered first)
        byte[] bytes = mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("tStart", "0.25")
                        .param("tEnd", "1.0")
                        .param("maxPoints", "3")
                        .param("precision", "f32"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM))
                .andExpect(header().string("X-Gecko-Precision", "f32"))
                .andExpect(header().string("X-Gecko-Sample-Count", "3"))
                .andExpect(header().string("X-Gecko-Original-Sample-Count", "4"))
                .andReturn().getResponse().getContentAsByteArray();

        java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        byte[] magic = new byte[4];
        buf.get(magic);
        org.junit.jupiter.api.Assertions.assertEquals("GCKW", new String(magic, java.nio.charset.StandardCharsets.US_ASCII));
        org.junit.jupiter.api.Assertions.assertEquals(1, buf.getShort());
        org.junit.jupiter.api.Assertions.assertEquals(0, buf.get()); // f32
        org.junit.jupiter.api.Assertions.assertEquals(1, buf.get()); // decimated
        int sigCount = buf.getInt();
        int sampleCount = buf.getInt();
        int metaLen = buf.getInt();
        buf.getInt(); // reserved
        org.junit.jupiter.api.Assertions.assertEquals(3, sigCount);
        org.junit.jupiter.api.Assertions.assertEquals(3, sampleCount);
        int payloadOffset = 24 + metaLen + ((8 - ((24 + metaLen) % 8)) % 8);
        org.junit.jupiter.api.Assertions.assertEquals(0, payloadOffset % 8);
        buf.position(payloadOffset);
        float t0 = buf.getFloat();
        buf.getFloat();
        float tLast = buf.getFloat();
        org.junit.jupiter.api.Assertions.assertEquals(0.25f, t0, 1e-6f);
        org.junit.jupiter.api.Assertions.assertEquals(1.0f, tLast, 1e-6f);

        // f64 + explicit signal selection
        byte[] f64Bytes = mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("signals", "V_out")
                        .param("precision", "f64"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Gecko-Signal-Count", "1"))
                .andExpect(header().string("X-Gecko-Precision", "f64"))
                .andReturn().getResponse().getContentAsByteArray();

        java.nio.ByteBuffer f64Buf = java.nio.ByteBuffer.wrap(f64Bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        f64Buf.position(6);
        org.junit.jupiter.api.Assertions.assertEquals(1, f64Buf.get()); // f64
        f64Buf.position(16);
        int f64MetaLen = f64Buf.getInt();
        int f64PayloadOffset = 24 + f64MetaLen + ((8 - ((24 + f64MetaLen) % 8)) % 8);
        f64Buf.position(f64PayloadOffset);
        org.junit.jupiter.api.Assertions.assertEquals(0.0, f64Buf.getDouble(), 1e-12);
        org.junit.jupiter.api.Assertions.assertEquals(1.0, f64Buf.getDouble(), 1e-12);
        org.junit.jupiter.api.Assertions.assertEquals(2.0, f64Buf.getDouble(), 1e-12);
    }

    @Test
    void getSimulationResultsBinary_validatesStatusSignalsAndPrecision() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.PENDING);
        when(simulationService.getSimulation(testSimulationId)).thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId))
                .andExpect(status().isTooEarly());

        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("time", new double[]{0.0, 1.0});

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("precision", "f16"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("maxPoints", "0"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("tStart", "2.0")
                        .param("tEnd", "1.0"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("signals", "does_not_exist"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getSimulation_internalException_hidesExceptionDetails() throws Exception {
        String internalMessage = "db connection string leaked";
        when(simulationService.getSimulation(testSimulationId))
                .thenThrow(new RuntimeException(internalMessage));

        mockMvc.perform(get("/api/v1/simulations/{id}", testSimulationId)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(content().string(not(containsString(internalMessage))));
    }

    @Test
    void getSignalDataAndProgress_notFoundAndTooEarly_returnProblemDetail() throws Exception {
        when(simulationService.getSimulation("missing-id")).thenReturn(null);
        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", "missing-id", "V_out"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/v1/simulations/{id}/progress", "missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);
        when(simulationService.getSimulation(testSimulationId)).thenReturn(testResponse);
        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", testSimulationId, "V_out"))
                .andExpect(status().isTooEarly())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("TOO_EARLY"));

        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        mockMvc.perform(get("/api/v1/simulations/{id}/results/{signal}", testSimulationId, "no_such_signal"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void malformedParametersAndJson_returnProblemDetailBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("maxPoints", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.detail").value(containsString("maxPoints")))
                .andExpect(jsonPath("$.detail").value(containsString("abc")));

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("tStart", "foo"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.detail").value(containsString("tStart")))
                .andExpect(jsonPath("$.detail").value(containsString("foo")));

        mockMvc.perform(post("/api/v1/simulations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("MALFORMED_REQUEST_BODY"));
    }

    @Test
    void getSimulationResultsBinary_mixedValidAndUnknownSignals_returnsBadRequest() throws Exception {
        testResponse.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
        testResponse.addResult("time", new double[]{0.0, 1.0});
        testResponse.addResult("V_out", new double[]{5.0, 5.0});
        when(simulationService.getSimulation(testSimulationId)).thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId)
                        .param("signals", "time,unknown_sig"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("unknown_sig")));
    }

    @Test
    void notFoundAndTooEarly_returnProblemDetailBodies() throws Exception {
        when(simulationService.getSimulation("missing-id")).thenReturn(null);

        mockMvc.perform(get("/api/v1/simulations/{id}", "missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));

        mockMvc.perform(get("/api/v1/simulations/{id}/results", "missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", "missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));

        testResponse.setStatus(SimulationResponse.SimulationStatus.RUNNING);
        when(simulationService.getSimulation(testSimulationId)).thenReturn(testResponse);

        mockMvc.perform(get("/api/v1/simulations/{id}/results", testSimulationId))
                .andExpect(status().isTooEarly())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("TOO_EARLY"));

        mockMvc.perform(get("/api/v1/simulations/{id}/results/binary", testSimulationId))
                .andExpect(status().isTooEarly())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("TOO_EARLY"));
    }
}
