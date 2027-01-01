package gecko.rest.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Response DTO for circuit simulation results.
 * Contains simulation status, timestamps, and output signal data.
 */
public class SimulationResponse {

    public enum SimulationStatus {
        PENDING, RUNNING, PAUSED, COMPLETED, TIMED_OUT, FAILED
    }

    /**
     * Detailed breakdown of simulation progress.
     */
    public record ProgressDetails(
        double preCalcProgress,
        double mainSimProgress,
        double currentTime,
        double endTime,
        int currentStep,
        int totalSteps,
        Long estimatedRemainingMs
    ) {}

    /**
     * Reproducibility and solver provenance metadata attached to a simulation run.
     * All fields are nullable/optional for backward compatibility with older callers and deserializers.
     */
    public record SimulationMetadata(
        String circuitHash,
        String engineVersion,
        String jdkVersion,
        String solverType,
        Double dt,
        Double tEnd
    ) {}

    /**
     * Slim simulation status/metadata view returned when {@code includeResults=false}.
     * Omits the full waveform {@code results} map while exposing {@code signalNames}
     * and {@code sampleCount} so polling and list calls stay lightweight.
     */
    public record SimulationSummary(
        String simulationId,
        SimulationStatus status,
        Instant startTime,
        Instant endTime,
        String errorMessage,
        ProgressDetails progressDetails,
        List<String> warnings,
        boolean canContinue,
        Double simulatedTime,
        Double targetTime,
        long executionTimeMs,
        SimulationMetadata metadata,
        List<String> signalNames,
        int sampleCount
    ) {}

    private String simulationId;
    private volatile SimulationStatus status;
    private volatile Instant startTime;
    private volatile Instant endTime;
    private volatile Map<String, double[]> results;
    private volatile String errorMessage;
    private volatile ProgressDetails progressDetails;
    private volatile List<String> warnings = List.of();
    private volatile boolean canContinue;
    private volatile Double simulatedTime;
    private volatile Double targetTime;
    private volatile SimulationMetadata metadata;

    // Constructors
    public SimulationResponse() {
        this.results = Map.of();
        this.status = SimulationStatus.PENDING;
    }

    public SimulationResponse(String simulationId) {
        this();
        this.simulationId = simulationId;
    }

    // Getters and setters
    public String getSimulationId() {
        return simulationId;
    }

    public void setSimulationId(String simulationId) {
        this.simulationId = simulationId;
    }

    public SimulationStatus getStatus() {
        return status;
    }

    public void setStatus(SimulationStatus status) {
        this.status = status;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public void setStartTime(Instant startTime) {
        this.startTime = startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public void setEndTime(Instant endTime) {
        this.endTime = endTime;
    }

    /** Returns a consistent point-in-time copy reusing the immutable results snapshot map. */
    public synchronized SimulationResponse snapshot() {
        SimulationResponse copy = new SimulationResponse(this.simulationId);
        copy.status = this.status;
        copy.startTime = this.startTime;
        copy.endTime = this.endTime;
        copy.results = this.results;
        copy.errorMessage = this.errorMessage;
        copy.progressDetails = this.progressDetails;
        copy.warnings = this.warnings;
        copy.canContinue = this.canContinue;
        copy.simulatedTime = this.simulatedTime;
        copy.targetTime = this.targetTime;
        copy.metadata = this.metadata;
        return copy;
    }

    /** Returns a consistent slim snapshot omitting waveform arrays. */
    public synchronized SimulationSummary toSummary() {
        return new SimulationSummary(
                this.simulationId,
                this.status,
                this.startTime,
                this.endTime,
                this.errorMessage,
                this.progressDetails,
                this.warnings,
                this.canContinue,
                this.simulatedTime,
                this.targetTime,
                getExecutionTimeMs(),
                this.metadata,
                getSignalNames(),
                getSampleCount()
        );
    }

    /**
     * Returns an unmodifiable map containing defensive clones of each signal array.
     * Mutating any returned array will not affect the stored snapshot or concurrent readers.
     */
    public Map<String, double[]> getResults() {
        Map<String, double[]> snapshot = this.results;
        if (snapshot == null || snapshot.isEmpty()) {
            return Map.of();
        }
        Map<String, double[]> copy = new LinkedHashMap<>(snapshot.size());
        snapshot.forEach((key, value) ->
                copy.put(key, value == null ? new double[0] : Arrays.copyOf(value, value.length)));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Internal zero-copy read-only snapshot; callers must never mutate arrays.
     */
    @JsonIgnore
    public Map<String, double[]> getResultsReadOnly() {
        return this.results;
    }

    public void setResults(Map<String, double[]> nextResults) {
        synchronized (this) {
            if (nextResults == null || nextResults.isEmpty()) {
                this.results = Map.of();
                return;
            }
            Map<String, double[]> copy = new LinkedHashMap<>();
            nextResults.forEach((key, value) -> {
                if (key != null) {
                    copy.put(key, value == null ? new double[0] : Arrays.copyOf(value, value.length));
                }
            });
            this.results = Collections.unmodifiableMap(copy);
        }
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public ProgressDetails getProgressDetails() {
        return progressDetails;
    }

    public void setProgressDetails(ProgressDetails progressDetails) {
        this.progressDetails = progressDetails;
    }

    /** Non-fatal engine warnings (skipped component types, etc.). */
    public java.util.List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(java.util.List<String> warnings) {
        this.warnings = warnings == null ? java.util.List.of() : java.util.List.copyOf(warnings);
    }

    /** Whether a live engine session is retained and can be resumed or continued. */
    public boolean isCanContinue() {
        return canContinue;
    }

    public void setCanContinue(boolean canContinue) {
        this.canContinue = canContinue;
    }

    /** Actual simulation time reached so far in seconds. */
    public Double getSimulatedTime() {
        return simulatedTime;
    }

    public void setSimulatedTime(Double simulatedTime) {
        this.simulatedTime = simulatedTime;
    }

    /** Target simulation end time in seconds. */
    public Double getTargetTime() {
        return targetTime;
    }

    public void setTargetTime(Double targetTime) {
        this.targetTime = targetTime;
    }

    /** Reproducibility and solver provenance metadata (may be null for legacy entries). */
    public SimulationMetadata getMetadata() {
        return metadata;
    }

    public void setMetadata(SimulationMetadata metadata) {
        this.metadata = metadata;
    }

    /** Signal names currently stored in the results snapshot, preserving insertion order. */
    public List<String> getSignalNames() {
        Map<String, double[]> snapshot = this.results;
        if (snapshot == null || snapshot.isEmpty()) {
            return List.of();
        }
        return List.copyOf(snapshot.keySet());
    }

    /** Maximum sample count across stored signals, or 0 when no results exist yet. */
    public int getSampleCount() {
        Map<String, double[]> snapshot = this.results;
        if (snapshot == null || snapshot.isEmpty()) {
            return 0;
        }
        int max = 0;
        for (double[] data : snapshot.values()) {
            if (data != null && data.length > max) {
                max = data.length;
            }
        }
        return max;
    }

    public void addResult(String signalName, double[] signalData) {
        if (signalName == null) {
            return;
        }
        synchronized (this) {
            Map<String, double[]> updated = new LinkedHashMap<>(this.results);
            updated.put(signalName, signalData == null ? new double[0] : Arrays.copyOf(signalData, signalData.length));
            this.results = Collections.unmodifiableMap(updated);
        }
    }

    public double[] getResult(String signalName) {
        Map<String, double[]> snapshot = this.results;
        double[] data = snapshot.get(signalName);
        if (data == null) {
            return null;
        }
        return Arrays.copyOf(data, data.length);
    }

    public long getExecutionTimeMs() {
        if (startTime != null && endTime != null) {
            return java.time.Duration.between(startTime, endTime).toMillis();
        }
        return -1;
    }

    @Override
    public String toString() {
        return "SimulationResponse{" +
                "simulationId='" + simulationId + '\'' +
                ", status=" + status +
                ", startTime=" + startTime +
                ", endTime=" + endTime +
                ", resultsCount=" + (results != null ? results.size() : 0) +
                ", errorMessage='" + errorMessage + '\'' +
                ", progressDetails=" + progressDetails +
                ", metadata=" + metadata +
                '}';
    }
}
