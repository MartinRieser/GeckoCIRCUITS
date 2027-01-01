package gecko.rest.controller;

import gecko.rest.model.SimulationRequest;
import gecko.rest.model.SimulationResponse;
import gecko.rest.service.SimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import gecko.rest.model.BatchSimulationRequest;
import gecko.rest.model.BatchSimulationResponse;
import gecko.rest.model.BatchJobStatus;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;


/**
 * REST endpoints for circuit simulation.
 * Provides API for submitting simulations and retrieving results.
 *
 * Uses HeadlessSimulationEngine via SimulationService for actual
 * circuit simulation without any GUI dependencies.
 */
@RestController
@RequestMapping("/api/v1/simulations")
@Tag(name = "Simulations", description = "Circuit simulation endpoints")
public class SimulationController {

    /** Magic bytes identifying the GeckoCIRCUITS little-endian waveform wire format. */
    static final byte[] BINARY_MAGIC = new byte[]{'G', 'C', 'K', 'W'};
    static final short BINARY_FORMAT_VERSION = 1;
    static final int BINARY_FIXED_HEADER_BYTES = 24;
    static final byte BINARY_PRECISION_F32 = 0;
    static final byte BINARY_PRECISION_F64 = 1;
    static final byte BINARY_FLAG_DECIMATED = 1;

    private static final ObjectMapper BINARY_HEADER_JSON = new JsonMapper();

    private final SimulationService simulationService;

    public SimulationController(SimulationService simulationService) {
        this.simulationService = simulationService;
    }

    /**
     * Submit a new circuit simulation.
     *
     * @param request Simulation request with circuit file and parameters
     * @return Created simulation response with ID
     */
    @PostMapping
    @Operation(summary = "Submit simulation", description = "Submit a new circuit simulation job")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Simulation submitted successfully",
                    content = @Content(schema = @Schema(implementation = SimulationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters")
    })
    public ResponseEntity<SimulationResponse> submitSimulation(
            @Valid @RequestBody SimulationRequest request) {

        boolean hasInlineCircuit = !isBlank(request.getCircuitId()) || !isBlank(request.getBase64Circuit());
        if (isBlank(request.getCircuitId()) && isBlank(request.getBase64Circuit())
                && isBlank(request.getCircuitFile())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "One of circuitId, base64Circuit or circuitFile must be provided");
        }
        if (!hasInlineCircuit && (request.getSimulationTime() == null || request.getTimeStep() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "simulationTime and timeStep are required when using circuitFile");
        }

        SimulationResponse response = simulationService.submitSimulation(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Get simulation status and optionally results.
     *
     * @param simulationId ID of the simulation
     * @param includeResults When {@code true} (default for backward compatibility),
     *                       returns the full snapshot including waveform arrays.
     *                       When {@code false}, returns a slim {@link SimulationResponse.SimulationSummary}
     *                       with {@code signalNames} and {@code sampleCount} only.
     * @return Simulation response or slim summary
     */
    @GetMapping("/{simulationId}")
    @Operation(summary = "Get simulation", description = "Retrieve status and optionally results of a simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Simulation found",
                    content = @Content(schema = @Schema(implementation = SimulationResponse.class))),
            @ApiResponse(responseCode = "404", description = "Simulation not found")
    })
    public ResponseEntity<Object> getSimulation(
            @Parameter(description = "Simulation ID", example = "123e4567-e89b-12d3-a456-426614174000")
            @PathVariable String simulationId,
            @Parameter(description = "Include full waveform results arrays (default true)")
            @RequestParam(defaultValue = "true") boolean includeResults) {

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        return ResponseEntity.ok(includeResults ? response.snapshot() : response.toSummary());
    }

    /**
     * Get all results from a completed simulation.
     *
     * @param simulationId ID of the simulation
     * @return Map of signal names to their data arrays
     */
    @GetMapping("/{simulationId}/results")
    @Operation(summary = "Get simulation results", description = "Retrieve all signal data from a completed simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Results retrieved"),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "425", description = "Simulation not yet complete")
    })
    public ResponseEntity<Map<String, double[]>> getSimulationResults(
            @Parameter(description = "Simulation ID")
            @PathVariable String simulationId) {

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }

        if (response.getStatus() != SimulationResponse.SimulationStatus.COMPLETED
                && response.getStatus() != SimulationResponse.SimulationStatus.TIMED_OUT) {
            throw new ResponseStatusException(HttpStatus.TOO_EARLY, "Simulation is not yet complete: " + simulationId);
        }

        return ResponseEntity.ok(response.getResultsReadOnly());
    }

    /**
     * Get simulation results in compact little-endian binary format ({@code GCKW} v1).
     *
     * <p>Wire layout (little-endian):
     * <ul>
     *   <li>Bytes 0..3: ASCII magic {@code "GCKW"}</li>
     *   <li>Bytes 4..5: uint16 format version ({@code 1})</li>
     *   <li>Byte 6: uint8 precision ({@code 0 = float32}, {@code 1 = float64})</li>
     *   <li>Byte 7: uint8 flags (bit 0 = endpoint-preserving stride decimated)</li>
     *   <li>Bytes 8..11: uint32 {@code signalCount}</li>
     *   <li>Bytes 12..15: uint32 {@code sampleCount} (samples per column)</li>
     *   <li>Bytes 16..19: uint32 UTF-8 JSON metadata byte length {@code M}</li>
     *   <li>Bytes 20..23: uint32 reserved ({@code 0})</li>
     *   <li>Bytes 24..24+M-1: UTF-8 JSON manifest ({@code signals}, {@code sampleCount},
     *       {@code originalSampleCount}, {@code decimated}, {@code precision})</li>
     *   <li>Padding zeros to the next 8-byte boundary</li>
     *   <li>Column-major sample arrays: {@code signalCount * sampleCount} values of f32/f64</li>
     * </ul>
     */
    @GetMapping(value = "/{simulationId}/results/binary", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @Operation(summary = "Get binary simulation results",
            description = "Retrieve simulation waveforms in GCKW v1 little-endian binary format with optional windowing and decimation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Binary waveform payload"),
            @ApiResponse(responseCode = "400", description = "Invalid query parameters"),
            @ApiResponse(responseCode = "404", description = "Simulation or requested signals not found"),
            @ApiResponse(responseCode = "425", description = "Simulation not yet complete")
    })
    public ResponseEntity<byte[]> getSimulationResultsBinary(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId,
            @Parameter(description = "Comma-separated signal names (default: all, time first)")
            @RequestParam(required = false) String signals,
            @Parameter(description = "Optional inclusive start time filter in seconds")
            @RequestParam(required = false) Double tStart,
            @Parameter(description = "Optional inclusive end time filter in seconds")
            @RequestParam(required = false) Double tEnd,
            @Parameter(description = "Optional maximum samples per signal (endpoint-preserving stride decimation)")
            @RequestParam(required = false) Integer maxPoints,
            @Parameter(description = "Sample precision: f32 (default) or f64")
            @RequestParam(defaultValue = "f32") String precision) {

        boolean isF64 = switch (precision.toLowerCase(Locale.ROOT).trim()) {
            case "f32" -> false;
            case "f64" -> true;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "precision must be 'f32' or 'f64'");
        };
        if (maxPoints != null && maxPoints <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxPoints must be > 0");
        }
        if (tStart != null && !Double.isFinite(tStart)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tStart must be finite");
        }
        if (tEnd != null && !Double.isFinite(tEnd)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tEnd must be finite");
        }
        if (tStart != null && tEnd != null && tStart > tEnd) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tStart must be <= tEnd");
        }

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        if (response.getStatus() != SimulationResponse.SimulationStatus.COMPLETED
                && response.getStatus() != SimulationResponse.SimulationStatus.TIMED_OUT) {
            throw new ResponseStatusException(HttpStatus.TOO_EARLY, "Simulation is not yet complete: " + simulationId);
        }

        Map<String, double[]> results = response.getResultsReadOnly();
        List<String> selectedSignals = selectBinarySignals(results, signals);
        if (signals != null && !signals.isBlank() && selectedSignals.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No matching signals found for: " + signals);
        }

        int rawSampleCount = 0;
        for (String name : selectedSignals) {
            double[] arr = results.get(name);
            if (arr != null && arr.length > rawSampleCount) {
                rawSampleCount = arr.length;
            }
        }

        int startIdx = 0;
        int endIdxExclusive = rawSampleCount;
        double[] timeArr = results.get("time");
        if (timeArr != null && timeArr.length > 0 && (tStart != null || tEnd != null)) {
            int limit = Math.min(rawSampleCount, timeArr.length);
            int first = limit;
            int last = -1;
            for (int i = 0; i < limit; i++) {
                double t = timeArr[i];
                if (!Double.isFinite(t)) {
                    continue;
                }
                if (tStart != null && t < tStart) {
                    continue;
                }
                if (tEnd != null && t > tEnd) {
                    continue;
                }
                if (i < first) {
                    first = i;
                }
                last = i;
            }
            if (last < first) {
                startIdx = 0;
                endIdxExclusive = 0;
            } else {
                startIdx = first;
                endIdxExclusive = last + 1;
            }
        }

        int windowedCount = Math.max(0, endIdxExclusive - startIdx);
        boolean decimated = maxPoints != null && windowedCount > maxPoints;
        int[] indices = buildSampleIndices(startIdx, endIdxExclusive, maxPoints);
        int outputSampleCount = indices.length;

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("signals", selectedSignals);
        manifest.put("sampleCount", outputSampleCount);
        manifest.put("originalSampleCount", windowedCount);
        manifest.put("decimated", decimated);
        manifest.put("precision", isF64 ? "f64" : "f32");

        byte[] metaBytes;
        try {
            metaBytes = BINARY_HEADER_JSON.writeValueAsString(manifest).getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to encode binary waveform manifest", e);
        }

        int unpaddedEnd = BINARY_FIXED_HEADER_BYTES + metaBytes.length;
        int padding = (8 - (unpaddedEnd % 8)) % 8;
        int payloadOffset = unpaddedEnd + padding;
        int bytesPerSample = isF64 ? 8 : 4;
        long totalSize = (long) payloadOffset
                + (long) selectedSignals.size() * outputSampleCount * bytesPerSample;
        if (totalSize > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE,
                    "Binary waveform payload exceeds maximum buffer size; specify maxPoints or filter signals");
        }

        ByteBuffer buffer = ByteBuffer.allocate((int) totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(BINARY_MAGIC);
        buffer.putShort(BINARY_FORMAT_VERSION);
        buffer.put(isF64 ? BINARY_PRECISION_F64 : BINARY_PRECISION_F32);
        buffer.put(decimated ? BINARY_FLAG_DECIMATED : (byte) 0);
        buffer.putInt(selectedSignals.size());
        buffer.putInt(outputSampleCount);
        buffer.putInt(metaBytes.length);
        buffer.putInt(0);
        buffer.put(metaBytes);
        for (int p = 0; p < padding; p++) {
            buffer.put((byte) 0);
        }

        for (String name : selectedSignals) {
            double[] arr = results.get(name);
            int len = arr != null ? arr.length : 0;
            if (isF64) {
                for (int idx : indices) {
                    buffer.putDouble(idx < len ? arr[idx] : Double.NaN);
                }
            } else {
                for (int idx : indices) {
                    buffer.putFloat(idx < len ? (float) arr[idx] : Float.NaN);
                }
            }
        }

        byte[] payload = buffer.array();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(payload.length)
                .header("X-Gecko-Signal-Count", String.valueOf(selectedSignals.size()))
                .header("X-Gecko-Sample-Count", String.valueOf(outputSampleCount))
                .header("X-Gecko-Original-Sample-Count", String.valueOf(windowedCount))
                .header("X-Gecko-Precision", isF64 ? "f64" : "f32")
                .body(payload);
    }

    private static List<String> selectBinarySignals(Map<String, double[]> results, String signalsParam) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        if (signalsParam == null || signalsParam.isBlank()) {
            List<String> names = new ArrayList<>(results.keySet());
            names.sort(Comparator.comparing((String col) -> !"time".equals(col))
                    .thenComparing(Comparator.naturalOrder()));
            return names;
        }
        Set<String> unique = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        Arrays.stream(signalsParam.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .forEach(name -> {
                    if (results.containsKey(name)) {
                        unique.add(name);
                    } else {
                        unknown.add(name);
                    }
                });
        if (!unique.isEmpty() && !unknown.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unknown signal(s): " + String.join(", ", unknown));
        }
        return new ArrayList<>(unique);
    }

    private static int[] buildSampleIndices(int startIdx, int endIdxExclusive, Integer maxPoints) {
        int count = Math.max(0, endIdxExclusive - startIdx);
        if (count == 0) {
            return new int[0];
        }
        if (maxPoints == null || count <= maxPoints) {
            int[] all = new int[count];
            for (int i = 0; i < count; i++) {
                all[i] = startIdx + i;
            }
            return all;
        }
        if (maxPoints == 1) {
            return new int[]{startIdx};
        }
        int[] out = new int[maxPoints];
        double span = (double) (count - 1);
        int denom = maxPoints - 1;
        for (int i = 0; i < maxPoints; i++) {
            out[i] = startIdx + (int) Math.round((i * span) / denom);
        }
        out[0] = startIdx;
        out[maxPoints - 1] = endIdxExclusive - 1;
        return out;
    }

    /**
     * Get specific signal data from a completed simulation.
     *
     * @param simulationId ID of the simulation
     * @param signalName Name of the signal to retrieve
     * @return Signal data array
     */
    @GetMapping("/{simulationId}/results/{signalName}")
    @Operation(summary = "Get signal data", description = "Retrieve specific signal data from a simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Signal data retrieved"),
            @ApiResponse(responseCode = "425", description = "Simulation not yet complete"),
            @ApiResponse(responseCode = "404", description = "Simulation or signal not found")
    })
    public ResponseEntity<Map<String, Object>> getSignalData(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId,
            @Parameter(description = "Signal name") @PathVariable String signalName) {

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }

        if (response.getStatus() != SimulationResponse.SimulationStatus.COMPLETED
                && response.getStatus() != SimulationResponse.SimulationStatus.TIMED_OUT) {
            throw new ResponseStatusException(HttpStatus.TOO_EARLY, "Simulation is not yet complete: " + simulationId);
        }

        double[] data = simulationService.getSignalData(simulationId, signalName);
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Signal not found: " + signalName + " in simulation " + simulationId);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("signalName", signalName);
        result.put("dataPoints", data.length);
        result.put("data", data);
        return ResponseEntity.ok(result);
    }

    /**
     * Get simulation progress.
     *
     * @param simulationId ID of the simulation
     * @return Progress information
     */
    @GetMapping("/{simulationId}/progress")
    @Operation(summary = "Get simulation progress", description = "Get progress percentage for a running simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Progress retrieved"),
            @ApiResponse(responseCode = "404", description = "Simulation not found")
    })
    public ResponseEntity<Map<String, Object>> getSimulationProgress(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId) {

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("simulationId", simulationId);
        result.put("status", response.getStatus().toString());
        result.put("progress", simulationService.getSimulationProgress(simulationId));
        result.put("isRunning", simulationService.isRunning(simulationId));
        return ResponseEntity.ok(result);
    }

    /**
     * Stream simulation progress via Server-Sent Events (SSE).
     * Opens a persistent connection that streams progress updates in real-time.
     *
     * @param simulationId ID of the simulation
     * @param timeoutMs SSE connection timeout in milliseconds (default: 300000 = 5 minutes)
     * @return SSE emitter for streaming progress events
     */
    @GetMapping(value = "/{simulationId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Stream simulation progress",
               description = "Real-time Server-Sent Events stream. Events: 'progress', 'status', 'complete', 'error'")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "SSE stream established"),
            @ApiResponse(responseCode = "404", description = "Simulation not found")
    })
    public ResponseEntity<SseEmitter> streamProgress(
            @Parameter(description = "Simulation ID", example = "123e4567-e89b-12d3-a456-426614174000")
            @PathVariable String simulationId,
            @Parameter(description = "SSE connection timeout in milliseconds")
            @RequestParam(defaultValue = "300000") long timeoutMs) {

        SseEmitter emitter = simulationService.registerProgressStream(simulationId, timeoutMs);
        if (emitter == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        return ResponseEntity.ok(emitter);
    }

    /**
     * List all simulations (with optional status filter).
     * Omits full waveform {@code results} arrays by default for fast, lightweight listings.
     *
     * @param status Optional status filter
     * @param includeResults Include full waveform arrays (default {@code false})
     * @return Map of all simulations
     */
    @GetMapping
    @Operation(summary = "List simulations", description = "List all simulations with optional status filter")
    @ApiResponse(responseCode = "200", description = "List of simulations")
    public ResponseEntity<Map<String, Object>> listSimulations(
            @Parameter(description = "Filter by status", example = "COMPLETED")
            @RequestParam(required = false) String status,
            @Parameter(description = "Include full waveform results arrays (default false)")
            @RequestParam(defaultValue = "false") boolean includeResults) {

        Map<String, Object> response = new HashMap<>();
        Map<String, SimulationResponse> allSimulations = simulationService.getAllSimulations();
        Map<String, Object> filtered = new HashMap<>();

        allSimulations.forEach((key, value) -> {
            if (status == null || status.isEmpty()
                    || value.getStatus().toString().equalsIgnoreCase(status)) {
                filtered.put(key, includeResults ? value.snapshot() : value.toSummary());
            }
        });

        response.put("total", allSimulations.size());
        response.put("count", filtered.size());
        response.put("simulations", filtered);
        response.put("statistics", simulationService.getStatistics());
        return ResponseEntity.ok(response);
    }

    /**
     * Cancel a pending/running simulation.
     *
     * @param simulationId ID of the simulation to cancel
     * @return Cancelled simulation response
     */
    @DeleteMapping("/{simulationId}")
    @Operation(summary = "Cancel or release simulation",
            description = "Cancel a pending or running simulation, or release the retained engine state of a TIMED_OUT simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Simulation cancelled or timed-out engine released"),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "409", description = "Simulation already completed or failed")
    })
    public ResponseEntity<SimulationResponse> cancelSimulation(
            @Parameter(description = "Simulation ID")
            @PathVariable String simulationId) {

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }

        // Only allow cancellation of pending/running simulations or explicit release of timed-out sessions
        if (response.getStatus() == SimulationResponse.SimulationStatus.COMPLETED ||
                response.getStatus() == SimulationResponse.SimulationStatus.FAILED) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }

        response = simulationService.cancelSimulation(simulationId);
        return ResponseEntity.ok(response);
    }

    /**
     * Pause a running simulation.
     *
     * @param simulationId ID of the simulation to pause
     * @return Paused simulation response
     */
    @PostMapping("/{simulationId}/pause")
    @Operation(summary = "Pause simulation", description = "Pause a running simulation at the next time step")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Simulation paused",
                    content = @Content(schema = @Schema(implementation = SimulationResponse.class))),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "409", description = "Simulation not running")
    })
    public ResponseEntity<SimulationResponse> pauseSimulation(
            @Parameter(description = "Simulation ID")
            @PathVariable String simulationId) {

        SimulationResponse response = simulationService.pauseSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Resume a paused simulation.
     *
     * @param simulationId ID of the simulation to resume
     * @return Running simulation response
     */
    @PostMapping("/{simulationId}/resume")
    @Operation(summary = "Resume simulation", description = "Resume a paused simulation")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Simulation resumed",
                    content = @Content(schema = @Schema(implementation = SimulationResponse.class))),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "409", description = "Simulation not paused")
    })
    public ResponseEntity<SimulationResponse> resumeSimulation(
            @Parameter(description = "Simulation ID")
            @PathVariable String simulationId) {

        SimulationResponse response = simulationService.resumeSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Continue a completed simulation by an additional time span, preserving
     * all circuit, machine, thermal, magnetic, and script-block state.
     */
    @PostMapping("/{simulationId}/continue")
    @Operation(summary = "Continue completed simulation",
            description = "Extend a completed simulation by additionalTime seconds from its retained final state")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Continuation started",
                    content = @Content(schema = @Schema(implementation = SimulationResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid additionalTime"),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "409", description = "Simulation has no retained state or is not completed")
    })
    public ResponseEntity<SimulationResponse> continueSimulation(
            @Parameter(description = "Simulation ID")
            @PathVariable String simulationId,
            @RequestBody(required = false) Map<String, Object> body) {

        Double additionalTime = null;
        Integer timeoutSec = null;
        Map<String, List<Integer>> breakpoints = null;
        if (body != null) {
            Object addObj = body.get("additionalTime") != null ? body.get("additionalTime") : body.get("additional_time");
            if (addObj != null) {
                if (!(addObj instanceof Number n)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "additionalTime must be a positive number");
                }
                additionalTime = n.doubleValue();
            }
            timeoutSec = body.get("timeoutSeconds") instanceof Number tn
                    ? tn.intValue()
                    : (body.get("timeout_seconds") instanceof Number tn2 ? tn2.intValue() : null);

            if (body.get("breakpoints") instanceof Map<?, ?> rawBp) {
                breakpoints = new HashMap<>();
                for (Map.Entry<?, ?> entry : rawBp.entrySet()) {
                    if (entry.getKey() instanceof String key && entry.getValue() instanceof List<?> rawLines) {
                        List<Integer> lines = new ArrayList<>();
                        for (Object lineObj : rawLines) {
                            if (lineObj instanceof Number ln) {
                                lines.add(ln.intValue());
                            }
                        }
                        if (!lines.isEmpty()) {
                            breakpoints.put(key, lines);
                        }
                    }
                }
            }
        }

        SimulationResponse response = simulationService.continueSimulation(
                simulationId, additionalTime, timeoutSec, breakpoints);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Replace the script debug breakpoints of a running simulation.
     * Body: map of script block (component) name to breakpoint source lines,
     * e.g. {@code {"CTRL_SCRIPT": [1, 4]}}.
     *
     * @param simulationId ID of the running simulation
     * @param breakpoints block name to 1-based source lines
     * @return OK when applied
     */
    @PostMapping("/{simulationId}/debug/breakpoints")
    @Operation(summary = "Set script breakpoints",
            description = "Replace the breakpoint lines per script block of a running simulation")
    @ApiResponse(responseCode = "200", description = "Breakpoints applied")
    @ApiResponse(responseCode = "404", description = "Simulation not found")
    @ApiResponse(responseCode = "409", description = "No debuggable simulation running")
    public ResponseEntity<Map<String, Object>> setScriptBreakpoints(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId,
            @RequestBody Map<String, List<Integer>> breakpoints) {

        simulationService.setScriptBreakpoints(simulationId, breakpoints);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    /**
     * Release a simulation paused at a script breakpoint, running to the
     * next breakpoint or the end of the run.
     *
     * @param simulationId ID of the paused simulation
     * @return OK when released
     */
    @PostMapping("/{simulationId}/debug/resume")
    @Operation(summary = "Resume from script breakpoint",
            description = "Continue a simulation paused at a script breakpoint until the next breakpoint")
    @ApiResponse(responseCode = "200", description = "Released")
    @ApiResponse(responseCode = "404", description = "Simulation not found")
    @ApiResponse(responseCode = "409", description = "Not paused at a script breakpoint")
    public ResponseEntity<Void> debugResume(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId) {

        simulationService.debugResume(simulationId, false);
        return ResponseEntity.ok().build();
    }

    /**
     * Step a simulation paused at a script breakpoint by exactly one
     * statement of the paused block, then pause again.
     *
     * @param simulationId ID of the paused simulation
     * @return OK when the step was accepted
     */
    @PostMapping("/{simulationId}/debug/step")
    @Operation(summary = "Step one script statement",
            description = "Execute one statement of the paused script block, then pause again")
    @ApiResponse(responseCode = "200", description = "Step accepted")
    @ApiResponse(responseCode = "404", description = "Simulation not found")
    @ApiResponse(responseCode = "409", description = "Not paused at a script breakpoint")
    public ResponseEntity<Void> debugStep(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId) {

        simulationService.debugResume(simulationId, true);
        return ResponseEntity.ok().build();
    }

    /**
     * Get the script debug state: whether the run is paused at a breakpoint
     * (including the pause snapshot with all variable values) and a watch
     * snapshot of every script block.
     *
     * @param simulationId ID of the simulation
     * @return Debug state with paused flag and per-block snapshots
     */
    @GetMapping("/{simulationId}/debug/state")
    @Operation(summary = "Get script debug state",
            description = "Paused-at-breakpoint snapshot plus a live watch snapshot of every script block")
    @ApiResponse(responseCode = "200", description = "Debug state retrieved")
    @ApiResponse(responseCode = "404", description = "Simulation not found")
    public ResponseEntity<Map<String, Object>> getScriptDebugState(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId) {

        return ResponseEntity.ok(simulationService.getScriptDebugState(simulationId));
    }

    /**
     * Export simulation results as CSV.
     *
     * @param simulationId ID of the simulation
     * @return CSV formatted string
     */
    @PostMapping("/{simulationId}/export")
    @Operation(summary = "Export results", description = "Export simulation results in CSV format")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "CSV export generated"),
            @ApiResponse(responseCode = "400", description = "Invalid export format"),
            @ApiResponse(responseCode = "404", description = "Simulation not found"),
            @ApiResponse(responseCode = "425", description = "Simulation not yet complete")
    })
    public ResponseEntity<String> exportResults(
            @Parameter(description = "Simulation ID") @PathVariable String simulationId,
            @Parameter(description = "Export format") @RequestParam(defaultValue = "csv") String format) {

        if (!"csv".equalsIgnoreCase(format)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported export format '" + format + "'; expected 'csv'");
        }

        SimulationResponse response = simulationService.getSimulation(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }

        if (response.getStatus() != SimulationResponse.SimulationStatus.COMPLETED
                && response.getStatus() != SimulationResponse.SimulationStatus.TIMED_OUT) {
            throw new ResponseStatusException(HttpStatus.TOO_EARLY, "Simulation is not yet complete: " + simulationId);
        }

        // Generate CSV
        StringBuilder csv = new StringBuilder();
        Map<String, double[]> results = response.getResults();
        List<String> columns = new ArrayList<>(results.keySet());
        columns.sort(Comparator.comparing((String column) -> !"time".equals(column))
                .thenComparing(Comparator.naturalOrder()));

        // Header row
        csv.append(columns.stream()
                        .map(SimulationController::escapeCsvHeaderValue)
                        .reduce((left, right) -> left + "," + right)
                        .orElse(""))
                .append("\n");

        // Data rows
        int maxLength = results.values().stream()
                .mapToInt(arr -> arr.length)
                .max()
                .orElse(0);

        for (int i = 0; i < maxLength; i++) {
            StringBuilder row = new StringBuilder();
            boolean first = true;
            for (String key : columns) {
                if (!first) row.append(",");
                double[] data = results.get(key);
                if (i < data.length) {
                    row.append(data[i]);
                }
                first = false;
            }
            csv.append(row).append("\n");
        }

        return ResponseEntity.ok()
                .header("Content-Type", "text/csv")
                .header("Content-Disposition", "attachment; filename=\"simulation_" + simulationId + ".csv\"")
                .body(csv.toString());
    }

    private static String escapeCsvHeaderValue(String headerValue) {
        if (headerValue == null) {
            return "";
        }
        if (headerValue.contains(",")
                || headerValue.contains("\"")
                || headerValue.contains("\n")
                || headerValue.contains("\r")) {
            return "\"" + headerValue.replace("\"", "\"\"") + "\"";
        }
        return headerValue;
    }

    /**
     * Submit a batch of simulations with parameter variations.
     *
     * @param batchRequest Batch request with explicit parameter sets or sweep configuration
     * @return Batch response with batchId and list of submitted simulation IDs
     */
    @PostMapping("/batch")
    @Operation(summary = "Submit a batch of simulations",
            description = "Submit multiple simulations with parameter variations (explicit sets, linear sweep, or log sweep)")
    @ApiResponse(responseCode = "201", description = "Batch submitted successfully")
    @ApiResponse(responseCode = "400", description = "Invalid request")
    public ResponseEntity<BatchSimulationResponse> submitBatch(
            @Valid @RequestBody BatchSimulationRequest batchRequest) {
        BatchSimulationResponse response = simulationService.submitBatch(batchRequest);
        return ResponseEntity.status(201).body(response);
    }

    /**
     * Get batch job status.
     * Returns status summary for all simulations in a batch.
     *
     * @param batchId Batch identifier
     * @return Batch status with progress information
     */
    @GetMapping("/batch/{batchId}")
    @Operation(summary = "Get batch job status",
            description = "Returns status summary for all simulations in a batch")
    @ApiResponse(responseCode = "200", description = "Batch status retrieved")
    @ApiResponse(responseCode = "404", description = "Batch not found")
    public ResponseEntity<BatchJobStatus> getBatchStatus(@PathVariable String batchId) {
        BatchJobStatus status = simulationService.getBatchStatus(batchId);
        if (status == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found: " + batchId);
        }
        return ResponseEntity.ok(status);
    }

    /**
     * Cancel all simulations in a batch.
     *
     * @param batchId Batch identifier
     * @return No content response
     */
    @DeleteMapping("/batch/{batchId}")
    @Operation(summary = "Cancel all simulations in a batch")
    @ApiResponse(responseCode = "204", description = "Batch cancelled")
    @ApiResponse(responseCode = "404", description = "Batch not found")
    public ResponseEntity<Void> cancelBatch(@PathVariable String batchId) {
        BatchSimulationResponse batch = simulationService.getBatch(batchId);
        if (batch == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found: " + batchId);
        }
        simulationService.cancelBatch(batchId);
        return ResponseEntity.noContent().build();
    }

}
