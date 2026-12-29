package gecko.rest.model;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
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

    private String simulationId;
    private volatile SimulationStatus status;
    private volatile Instant startTime;
    private volatile Instant endTime;
    private volatile Map<String, double[]> results;
    private volatile String errorMessage;
    private volatile ProgressDetails progressDetails;
    private volatile java.util.List<String> warnings = java.util.List.of();
    private volatile boolean canContinue;
    private volatile Double simulatedTime;
    private volatile Double targetTime;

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
        return copy;
    }

    public Map<String, double[]> getResults() {
        Map<String, double[]> snapshot = this.results;
        return Collections.unmodifiableMap(copyResults(snapshot));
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
                '}';
    }

    private static Map<String, double[]> copyResults(Map<String, double[]> source) {
        Map<String, double[]> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key,
                value == null ? new double[0] : Arrays.copyOf(value, value.length)));
        return copy;
    }
}
