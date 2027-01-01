package gecko.rest.service;

import gecko.core.allg.SolverType;
import gecko.core.control.calculators.ScriptDebugSnapshot;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationLimits;
import gecko.core.simulation.SimulationProgress;
import gecko.core.simulation.SimulationResult;
import gecko.rest.model.SimulationRequest;
import gecko.rest.model.SimulationResponse;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import gecko.rest.model.BatchSimulationRequest;
import gecko.rest.model.BatchSimulationResponse;
import gecko.rest.model.BatchJobStatus;


/**
 * Service layer for simulation operations.
 * Handles business logic for circuit simulations using HeadlessSimulationEngine.
 *
 * This service integrates with the gecko-simulation-core module to run
 * actual circuit simulations without any GUI dependencies.
 */
@Service
public class SimulationService {

    private static final Logger logger = LoggerFactory.getLogger(SimulationService.class);

    /** Upper bound of stored result rows - larger runs record every Nth step
     *  to keep the data container within heap and the JSON response payload
     *  within safe HTTP/browser parsing limits (~2-5 MB). */
    static final long MAX_RECORDED_ROWS = SimulationLimits.DEFAULT_MAX_RECORDED_ROWS;
    static final int MAX_RETAINED_ENGINES = 3;
    static final String CANCELLED_BY_USER = "Cancelled by user";

    /** Upper bound of completed/failed simulation results kept in memory. */
    private static final int MAX_STORED_SIMULATIONS = 10;

    private record RetainedEngine(HeadlessSimulationEngine engine, long maxPoints) {}

    private final Map<String, SimulationResponse> simulationStore = new ConcurrentHashMap<>();
    private final Map<String, HeadlessSimulationEngine> runningEngines = new ConcurrentHashMap<>();
    /** Guarded by {@code synchronized (completedEngines)}. Never acquire {@code response} monitor while holding this lock. */
    private final Map<String, RetainedEngine> completedEngines = new LinkedHashMap<>();
    private final Map<String, List<SseEmitter>> progressEmitters = new ConcurrentHashMap<>();
    private final Map<String, BatchSimulationResponse> batchStore = new ConcurrentHashMap<>();
    private final Map<String, ScriptDebugSession> debugSessions = new ConcurrentHashMap<>();
    private final ExecutorService executorService = Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() - 1)
    );

    // Optional: injected when the WebSocket infrastructure is available (i.e. not in @WebMvcTest slice)
    @Autowired(required = false)
    private WebSocketProgressService webSocketProgressService;

    private final CircuitFileService circuitFileService;

    @Value("${app.version:unknown}")
    private String engineVersion = "unknown";

    @Autowired
    public SimulationService(CircuitFileService circuitFileService) {
        this.circuitFileService = circuitFileService;
    }

    /**
     * Register an SSE emitter to receive progress events for a simulation.
     *
     * @param simulationId the simulation ID
     * @param timeoutMs the timeout in milliseconds for the SSE connection
     * @return an SseEmitter for streaming progress, or null if simulation not found
     */
    public SseEmitter registerProgressStream(String simulationId, long timeoutMs) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return null;
        }

        SseEmitter emitter = new SseEmitter(timeoutMs);
        progressEmitters.computeIfAbsent(simulationId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        // Clean up when client disconnects or times out
        emitter.onCompletion(() -> removeEmitter(simulationId, emitter));
        emitter.onTimeout(() -> removeEmitter(simulationId, emitter));
        emitter.onError(e -> removeEmitter(simulationId, emitter));

        // If already completed/timed out/failed, send final event immediately
        SimulationResponse.SimulationStatus status = response.getStatus();
        if (status == SimulationResponse.SimulationStatus.COMPLETED ||
            status == SimulationResponse.SimulationStatus.TIMED_OUT ||
            status == SimulationResponse.SimulationStatus.FAILED) {
            try {
                emitter.send(SseEmitter.event()
                    .name("status")
                    .data("{\"status\":\"" + status + "\",\"simulationId\":\"" + simulationId + "\"}"));
                emitter.complete();
            } catch (Exception ignored) {
                // Client already gone
            }
        }

        return emitter;
    }

    /**
     * Removes an emitter from the list for a simulation.
     */
    private void removeEmitter(String simulationId, SseEmitter emitter) {
        List<SseEmitter> emitters = progressEmitters.get(simulationId);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                progressEmitters.remove(simulationId);
            }
        }
    }

    /**
     * Broadcast a progress update to all registered SSE emitters for a simulation.
     */
    public void broadcastProgress(String simulationId, double progress, double currentTime, double endTime) {
        // SSE broadcast
        List<SseEmitter> emitters = progressEmitters.get(simulationId);
        if (emitters != null && !emitters.isEmpty()) {
            String data = String.format(Locale.ROOT,
                "{\"progress\":%.3f,\"currentTime\":%.6f,\"endTime\":%.6f,\"simulationId\":\"%s\"}",
                progress, currentTime, endTime, simulationId
            );
            List<SseEmitter> dead = new ArrayList<>();
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().name("progress").data(data));
                } catch (Exception e) {
                    dead.add(emitter);
                }
            }
            dead.forEach(e -> removeEmitter(simulationId, e));
        }

        // WebSocket broadcast (optional — only when WebSocket infra is available)
        if (webSocketProgressService != null) {
            SimulationResponse resp = simulationStore.get(simulationId);
            int step = resp != null && resp.getProgressDetails() != null ? resp.getProgressDetails().currentStep() : 0;
            int total = resp != null && resp.getProgressDetails() != null ? resp.getProgressDetails().totalSteps() : 0;
            webSocketProgressService.broadcastProgress(simulationId, progress, currentTime, endTime, step, total, "RUNNING");
        }
    }

    /**
     * Complete all SSE emitters and broadcast WebSocket completion when a simulation finishes.
     */
    public void completeProgressStreams(String simulationId, boolean success) {
        List<SseEmitter> emitters = progressEmitters.remove(simulationId);
        if (emitters != null) {
            String event = success ? "complete" : "error";
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().name(event).data("{\"simulationId\":\"" + simulationId + "\"}"));
                    emitter.complete();
                } catch (Exception ignored) {
                    // Client already gone
                }
            }
        }

        // WebSocket completion broadcast
        if (webSocketProgressService != null) {
            SimulationResponse resp = simulationStore.get(simulationId);
            if (resp != null && resp.getStatus() == SimulationResponse.SimulationStatus.TIMED_OUT) {
                double simT = resp.getSimulatedTime() != null ? resp.getSimulatedTime() : 0.0;
                double targetT = resp.getTargetTime() != null ? resp.getTargetTime() : 0.0;
                double pct = targetT > 0.0 ? Math.max(0.0, Math.min(100.0, (simT / targetT) * 100.0)) : 0.0;
                webSocketProgressService.broadcastTimeout(simulationId, pct, simT, targetT);
            } else {
                String error = resp != null ? resp.getErrorMessage() : null;
                webSocketProgressService.broadcastCompletion(simulationId, success, error);
            }
        }
    }

    private void evictOldSimulationsIfNeeded() {
        if (simulationStore.size() < MAX_STORED_SIMULATIONS) {
            return;
        }
        simulationStore.values().stream()
                .filter(r -> r.getStatus() == SimulationResponse.SimulationStatus.COMPLETED
                        || r.getStatus() == SimulationResponse.SimulationStatus.TIMED_OUT
                        || r.getStatus() == SimulationResponse.SimulationStatus.FAILED)
                .min(Comparator.comparing(r -> r.getStartTime() != null ? r.getStartTime() : Instant.EPOCH))
                .ifPresent(oldest -> {
                    String oldId = oldest.getSimulationId();
                    simulationStore.remove(oldId);
                    RetainedEngine retained = removeCompletedEngine(oldId);
                    if (retained != null) {
                        retained.engine().closeSession();
                    }
                    logger.info("Evicted old simulation result {} from memory", oldest.getSimulationId());
                });
    }

    /**
     * Submit a new simulation job.
     * The simulation runs asynchronously and results are stored when complete.
     *
     * @param request Simulation request parameters
     * @return Created simulation response with ID for tracking
     */
    public SimulationResponse submitSimulation(SimulationRequest request) {
        evictOldSimulationsIfNeeded();
        String simulationId = UUID.randomUUID().toString();
        SimulationResponse response = new SimulationResponse(simulationId);
        response.setStatus(SimulationResponse.SimulationStatus.PENDING);
        response.setStartTime(Instant.now());
        response.setMetadata(buildInitialMetadata(request));

        simulationStore.put(simulationId, response);
        SimulationResponse submittedSnapshot = response.snapshot();

        // Start simulation asynchronously
        executorService.submit(() -> runSimulation(simulationId, request));

        logger.info("Submitted simulation {} for circuit: {}", simulationId, request.getCircuitFile());
        return submittedSnapshot;
    }

    /**
     * Runs the simulation using HeadlessSimulationEngine.
     */
    private void runSimulation(String simulationId, SimulationRequest request) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return;
        }

        if (!markRunning(response)) {
            logger.info("Skipping simulation {} because status is {}", simulationId, response.getStatus());
            return;
        }

        HeadlessSimulationEngine engine = null;
        try {
            SimulationConfig config = buildSimulationConfig(request);

            // Validate solver settings and guard only against arithmetic overflow.
            double stepWidth = config.getSolverSettings().getStepWidth();
            double duration = config.getSolverSettings().getSimulationDuration();
            refreshMetadata(response, config.getSolverSettings().getSolverType().name(), stepWidth, duration);
            if (!Double.isFinite(stepWidth) || !Double.isFinite(duration) || stepWidth <= 0 || duration <= 0) {
                applyFailureResult(response, "Invalid solver settings: dt and duration must be finite and > 0");
                completeProgressStreams(simulationId, false);
                return;
            }
            if (duration / stepWidth > SimulationLimits.MAX_STEP_ARITHMETIC) {
                applyFailureResult(response, "Simulation rejected: duration / dt overflows simulation step arithmetic");
                completeProgressStreams(simulationId, false);
                return;
            }

            if ("legacy".equalsIgnoreCase(request.getBackend())) {
                applyFailureResult(response, "The classic GeckoCIRCUITS Swing backend has been retired in v1.0.0; please use the headless engine (backend=core)");
                completeProgressStreams(simulationId, false);
                return;
            }

            // Create and run the simulation engine
            engine = new HeadlessSimulationEngine();
            final HeadlessSimulationEngine simEngine = engine;
            simEngine.setRetainSessionAfterRun(true);
            runningEngines.put(simulationId, simEngine);

            // Script debug session: breakpoint/step hook blocking the engine
            // thread; released via the REST debug endpoints or cancellation
            ScriptDebugSession debugSession = new ScriptDebugSession(request.getBreakpoints(),
                    snapshot -> broadcastDebugPause(simulationId, snapshot), simEngine::isCancelRequested);
            debugSessions.put(simulationId, debugSession);
            simEngine.setScriptDebugHook(debugSession);

            // Wall-clock backstop (configurable via timeoutSeconds, paused time excluded).
            final long budgetMs = resolveTimeoutMs(request.getTimeoutSeconds());
            final long deadline = System.currentTimeMillis() + budgetMs;
            simEngine.setProgressListener((currentTime, endTime, currentStep) -> {
                long pausedMs = simEngine.getPausedWallTimeMs() + debugSession.getTotalPausedTimeMs();
                if (System.currentTimeMillis() > deadline + pausedMs) {
                    simEngine.requestTimeoutStop();
                }
                double progress = endTime > 0 ? currentTime / endTime : 0;
                broadcastProgress(simulationId, progress, currentTime, endTime);
                if (logger.isDebugEnabled()) {
                    logger.debug("Simulation {} progress: {}%", simulationId,
                            String.format(Locale.ROOT, "%.1f", progress * 100));
                }
            });

            logger.info("Starting simulation {} with dt={}, duration={}",
                    simulationId, request.getTimeStep(), request.getSimulationTime());

            // Run the simulation
            long effectiveMaxPoints = SimulationLimits.clampMaxPoints(request.getMaxPoints());
            SimulationResult result = engine.runSimulation(config);

            // Process results
            if (result.getStatus() == SimulationResult.Status.TIMEOUT) {
                engine.setScriptDebugHook(null);
                double reached = result.getSimulatedTime();
                double target = engine.getTargetDuration();
                String timeoutWarning = formatTimeoutWarning(budgetMs, reached, target);
                if (applyTimedOutResult(response, result, timeoutWarning)) {
                    retainCompletedEngine(simulationId, engine, effectiveMaxPoints);
                    completeProgressStreams(simulationId, true);
                    logger.info("Simulation {} paused at timeout ({} s) at t={} / {}",
                            simulationId, budgetMs / 1000, reached, target);
                } else {
                    engine.closeSession();
                    completeProgressStreams(simulationId, false);
                }
                return;
            }
            if (result.isSuccess() && isAllNonFinite(result)) {
                result = SimulationResult.failed("All recorded signals are undefined (NaN/Inf)"
                        + " - the circuit produced no valid solution"
                        + " (check grounding and component values)");
            }
            if (result.isSuccess()) {
                // Always detach the old debug hook before retaining so no stale session can deadlock continuation
                engine.setScriptDebugHook(null);
                if (applySuccessfulResult(response, result)) {
                    retainCompletedEngine(simulationId, engine, effectiveMaxPoints);
                    completeProgressStreams(simulationId, true);
                    logger.info("Simulation {} completed: {} steps in {} ms",
                            simulationId, result.getTotalTimeSteps(), result.getExecutionTimeMs());
                } else {
                    engine.closeSession();
                    completeProgressStreams(simulationId, false);
                    logger.info("Simulation {} completed after cancellation request; keeping cancelled status",
                            simulationId);
                }
            } else {
                engine.setScriptDebugHook(null);
                engine.closeSession();
                if (applyFailureResult(response, result.getErrorMessage(), result)) {
                    completeProgressStreams(simulationId, false);
                    logger.error("Simulation {} failed: {}", simulationId, result.getErrorMessage());
                }
            }

        } catch (Throwable e) {
            // Throwable on purpose: an OutOfMemoryError from a huge data
            // container must fail the run visibly - executorService.submit
            // would otherwise swallow it and leave a zombie RUNNING record.
            if (engine != null) {
                engine.setScriptDebugHook(null);
                engine.closeSession();
            }
            String message = e instanceof OutOfMemoryError
                    ? "ran out of memory - reduce the duration or increase the time step (dt)"
                    : String.valueOf(e.getMessage());
            if (applyFailureResult(response, "Simulation error: " + message)) {
                completeProgressStreams(simulationId, false);
                logger.error("Simulation {} threw exception", simulationId, e);
            }
        } finally {
            runningEngines.remove(simulationId);
            debugSessions.remove(simulationId);
        }
    }



    /**
     * Get simulation by ID.
     * If simulation is running, includes detailed progress information.
     *
     * @param simulationId Simulation identifier
     * @return Simulation response or null if not found
     */
    public SimulationResponse getSimulation(String simulationId) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response != null && (response.getStatus() == SimulationResponse.SimulationStatus.RUNNING
                || response.getStatus() == SimulationResponse.SimulationStatus.PAUSED)) {
            // Populate progress details if simulation is running
            HeadlessSimulationEngine engine = runningEngines.get(simulationId);
            if (engine != null) {
                SimulationProgress detailed = engine.getDetailedProgress();
                if (detailed != null) {
                    response.setProgressDetails(new SimulationResponse.ProgressDetails(
                        detailed.getPreCalcProgress(),
                        detailed.getMainSimProgress(),
                        detailed.getCurrentTime(),
                        detailed.getEndTime(),
                        detailed.getCurrentStep(),
                        detailed.getTotalSteps(),
                        detailed.getEstimatedRemainingMs()
                    ));
                }
            }
        }
        return response;
    }

    /**
     * Get all simulations.
     *
     * @return Map of all simulations by ID
     */
    public Map<String, SimulationResponse> getAllSimulations() {
        return new ConcurrentHashMap<>(simulationStore);
    }

    /**
     * Pause a running simulation. The engine halts at the next time step.
     *
     * @param simulationId Simulation identifier
     * @return Updated simulation response, or null if unknown
     * @throws ResponseStatusException 409 if the simulation is not running
     */
    public SimulationResponse pauseSimulation(String simulationId) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return null;
        }
        HeadlessSimulationEngine engine = runningEngines.get(simulationId);
        if (engine == null || !engine.pause()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Simulation is not running: " + simulationId);
        }
        synchronized (response) {
            if (response.getStatus() == SimulationResponse.SimulationStatus.RUNNING) {
                response.setStatus(SimulationResponse.SimulationStatus.PAUSED);
            }
        }
        logger.info("Paused simulation {}", simulationId);
        return response;
    }

    private static long resolveTimeoutMs(Integer timeoutSeconds) {
        return SimulationLimits.clampTimeoutSeconds(timeoutSeconds) * 1000L;
    }

    private void retainCompletedEngine(String simulationId, HeadlessSimulationEngine engine, long maxPoints) {
        List<Map.Entry<String, RetainedEngine>> evicted = new ArrayList<>();
        synchronized (completedEngines) {
            completedEngines.remove(simulationId);
            completedEngines.put(simulationId, new RetainedEngine(engine, maxPoints));
            while (completedEngines.size() > MAX_RETAINED_ENGINES) {
                var it = completedEngines.entrySet().iterator();
                if (it.hasNext()) {
                    var oldest = it.next();
                    it.remove();
                    evicted.add(Map.entry(oldest.getKey(), oldest.getValue()));
                }
            }
        }
        for (Map.Entry<String, RetainedEngine> entry : evicted) {
            SimulationResponse evictedResp = simulationStore.get(entry.getKey());
            if (evictedResp != null) {
                evictedResp.setCanContinue(false);
            }
            entry.getValue().engine().closeSession();
        }
    }

    private RetainedEngine removeCompletedEngine(String simulationId) {
        synchronized (completedEngines) {
            return completedEngines.remove(simulationId);
        }
    }

    private void closeAllCompletedEngines() {
        List<HeadlessSimulationEngine> toClose = new ArrayList<>();
        synchronized (completedEngines) {
            for (RetainedEngine retained : completedEngines.values()) {
                toClose.add(retained.engine());
            }
            completedEngines.clear();
        }
        for (HeadlessSimulationEngine eng : toClose) {
            eng.setScriptDebugHook(null);
            eng.closeSession();
        }
    }

    /**
     * Continues a completed or timed-out simulation by {@code additionalTime} seconds using its
     * retained live engine state (capacitors, inductors, machines, script variables).
     */
    public SimulationResponse continueSimulation(String simulationId, double additionalTime, Integer timeoutSeconds) {
        return continueSimulation(simulationId, Double.valueOf(additionalTime), timeoutSeconds, null);
    }

    /**
     * Continues a completed or timed-out simulation using its retained live engine state.
     * When {@code additionalTime} is {@code null}, resumes a {@code TIMED_OUT} simulation
     * toward its existing target duration.
     */
    public SimulationResponse continueSimulation(String simulationId, Double additionalTime,
                                                 Integer timeoutSeconds,
                                                 Map<String, List<Integer>> breakpoints) {
        if (additionalTime != null && (!Double.isFinite(additionalTime) || additionalTime <= 0.0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "additionalTime must be finite and > 0");
        }
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return null;
        }
        RetainedEngine retained = removeCompletedEngine(simulationId);
        if (retained == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Simulation has no retained state to continue: " + simulationId);
        }
        HeadlessSimulationEngine engine = retained.engine();
        double dt = engine.getStepWidth();
        if (additionalTime != null) {
            if (dt > 0.0 && additionalTime < dt) {
                throw retainAndReject(simulationId, retained, HttpStatus.BAD_REQUEST,
                        "additionalTime must be >= time step (" + dt + " s)");
            }
            double anchor = engine.isSessionCompletedToTarget()
                    ? engine.getTargetDuration()
                    : engine.getSimulatedTime();
            double newTarget = anchor + additionalTime;
            if (!Double.isFinite(newTarget) || (dt > 0.0 && newTarget / dt > SimulationLimits.MAX_STEP_ARITHMETIC)) {
                throw retainAndReject(simulationId, retained, HttpStatus.BAD_REQUEST,
                        "Continuation rejected: additionalTime overflows simulation step arithmetic");
            }
        }

        final SimulationResponse acceptedSnapshot;
        synchronized (response) {
            SimulationResponse.SimulationStatus status = response.getStatus();
            if (!response.isCanContinue()) {
                engine.setScriptDebugHook(null);
                engine.closeSession();
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Simulation retained state was released: " + simulationId);
            }
            if (additionalTime == null) {
                if (status != SimulationResponse.SimulationStatus.TIMED_OUT) {
                    throw retainAndReject(simulationId, retained, HttpStatus.BAD_REQUEST,
                            "additionalTime is required when continuing a COMPLETED simulation");
                }
            } else if (status != SimulationResponse.SimulationStatus.COMPLETED
                    && status != SimulationResponse.SimulationStatus.TIMED_OUT) {
                throw retainAndReject(simulationId, retained, HttpStatus.CONFLICT,
                        "Simulation is not completed or timed out: " + simulationId);
            }
            response.setStatus(SimulationResponse.SimulationStatus.RUNNING);
            response.setErrorMessage(null);
            response.setCanContinue(false);
            runningEngines.put(simulationId, engine);
            acceptedSnapshot = response.snapshot();
        }

        try {
            executorService.submit(() -> runContinuation(simulationId, response, retained, additionalTime, timeoutSeconds, breakpoints));
        } catch (RuntimeException ex) {
            runningEngines.remove(simulationId);
            engine.setScriptDebugHook(null);
            engine.closeSession();
            synchronized (response) {
                response.setStatus(SimulationResponse.SimulationStatus.FAILED);
                response.setCanContinue(false);
                response.setErrorMessage("Continuation could not be scheduled: "
                        + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
            }
            throw ex;
        }
        return acceptedSnapshot;
    }

    private ResponseStatusException retainAndReject(String simulationId, RetainedEngine retained,
                                                    HttpStatus status, String message) {
        retainCompletedEngine(simulationId, retained.engine(), retained.maxPoints());
        return new ResponseStatusException(status, message);
    }

    private void runContinuation(String simulationId, SimulationResponse response,
                                 RetainedEngine retained, Double additionalTime,
                                 Integer timeoutSeconds, Map<String, List<Integer>> breakpoints) {
        final HeadlessSimulationEngine engine = retained.engine();
        if (isCancelled(response)) {
            engine.setScriptDebugHook(null);
            engine.closeSession();
            runningEngines.remove(simulationId);
            debugSessions.remove(simulationId);
            completeProgressStreams(simulationId, false);
            return;
        }
        final double progressAnchor = engine.isSessionCompletedToTarget()
                ? engine.getTargetDuration()
                : engine.getSimulatedTime();
        final double span = additionalTime != null ? additionalTime : engine.getRemainingTimeToTarget();
        runningEngines.put(simulationId, engine);
        // Fresh debug session so continuation supports live breakpoints without reusing a stale session
        ScriptDebugSession debugSession = new ScriptDebugSession(breakpoints,
                snapshot -> broadcastDebugPause(simulationId, snapshot), engine::isCancelRequested);
        debugSessions.put(simulationId, debugSession);
        engine.setScriptDebugHook(debugSession);

        final long budgetMs = resolveTimeoutMs(timeoutSeconds);
        final long deadline = System.currentTimeMillis() + budgetMs;
        engine.setProgressListener((currentTime, endTime, currentStep) -> {
            long pausedMs = engine.getPausedWallTimeMs() + debugSession.getTotalPausedTimeMs();
            if (System.currentTimeMillis() > deadline + pausedMs) {
                engine.requestTimeoutStop();
            }
            double progress = span > 0
                    ? Math.max(0.0, Math.min(1.0, (currentTime - progressAnchor) / span))
                    : 1.0;
            broadcastProgress(simulationId, progress, currentTime, endTime);
        });

        try {
            SimulationResult result = additionalTime != null
                    ? engine.continueSimulation(additionalTime, retained.maxPoints())
                    : engine.resumeSimulationToTarget(retained.maxPoints());
            if (result.getStatus() == SimulationResult.Status.TIMEOUT) {
                engine.setScriptDebugHook(null);
                double reached = result.getSimulatedTime();
                double target = engine.getTargetDuration();
                String timeoutWarning = formatTimeoutWarning(budgetMs, reached, target);
                if (applyTimedOutResult(response, result, timeoutWarning)) {
                    retainCompletedEngine(simulationId, engine, retained.maxPoints());
                    completeProgressStreams(simulationId, true);
                    logger.info("Simulation {} continuation paused at timeout ({} s) at t={} / {}",
                            simulationId, budgetMs / 1000, reached, target);
                } else {
                    engine.closeSession();
                    completeProgressStreams(simulationId, false);
                }
                return;
            }
            if (result.isSuccess() && isAllNonFinite(result)) {
                result = SimulationResult.failed("All recorded signals are undefined (NaN/Inf)"
                        + " - the circuit produced no valid solution");
            }
            if (result.isSuccess()) {
                engine.setScriptDebugHook(null);
                if (applySuccessfulResult(response, result)) {
                    retainCompletedEngine(simulationId, engine, retained.maxPoints());
                    completeProgressStreams(simulationId, true);
                    logger.info("Simulation {} continued ({}): {} total steps",
                            simulationId, additionalTime != null ? "+" + additionalTime + " s" : "resume", result.getTotalTimeSteps());
                } else {
                    engine.closeSession();
                    completeProgressStreams(simulationId, false);
                }
            } else {
                engine.setScriptDebugHook(null);
                engine.closeSession();
                if (applyFailureResult(response, result.getErrorMessage(), result)) {
                    completeProgressStreams(simulationId, false);
                }
            }
        } catch (Throwable e) {
            engine.setScriptDebugHook(null);
            engine.closeSession();
            String message = e instanceof OutOfMemoryError
                    ? "ran out of memory - reduce maxPoints or additionalTime"
                    : (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            if (applyFailureResult(response, "Simulation continuation error: " + message)) {
                completeProgressStreams(simulationId, false);
            }
        } finally {
            runningEngines.remove(simulationId);
            debugSessions.remove(simulationId);
        }
    }

    /**
     * Resumes a paused simulation.
     *
     * @param simulationId Simulation identifier
     * @return Updated simulation response, or null if unknown
     * @throws ResponseStatusException 409 if the simulation is not paused
     */
    public SimulationResponse resumeSimulation(String simulationId) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return null;
        }
        HeadlessSimulationEngine engine = runningEngines.get(simulationId);
        if (engine == null || !engine.resume()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Simulation is not paused: " + simulationId);
        }
        synchronized (response) {
            if (response.getStatus() == SimulationResponse.SimulationStatus.PAUSED) {
                response.setStatus(SimulationResponse.SimulationStatus.RUNNING);
            }
        }
        logger.info("Resumed simulation {}", simulationId);
        return response;
    }

    /**
     * Cancel a pending or running simulation.
     *
     * @param simulationId Simulation identifier
     * @return Updated simulation response
     */
    public SimulationResponse cancelSimulation(String simulationId) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response != null) {
            boolean wasTimedOut;
            synchronized (response) {
                wasTimedOut = response.getStatus() == SimulationResponse.SimulationStatus.TIMED_OUT;
                if (wasTimedOut) {
                    response.setCanContinue(false);
                }
            }
            if (wasTimedOut) {
                RetainedEngine retained = removeCompletedEngine(simulationId);
                if (retained != null) {
                    retained.engine().setScriptDebugHook(null);
                    retained.engine().closeSession();
                    logger.info("Released retained TIMED_OUT engine for simulation {}", simulationId);
                }
                return response;
            }
        }

        // Try to cancel the running engine
        HeadlessSimulationEngine engine = runningEngines.get(simulationId);
        if (engine != null) {
            engine.cancel();
            logger.info("Cancellation requested for simulation {}", simulationId);
        }

        if (response != null) {
            markCancelled(response);
        }
        return response;
    }

    // ========== Script Debugging ==========

    /** Serializes debug snapshots for the 'debug' SSE event payload. */
    private static final tools.jackson.databind.ObjectMapper DEBUG_SNAPSHOT_JSON =
            new tools.jackson.databind.json.JsonMapper();

    /**
     * Replaces the script breakpoints of a running simulation's debug session.
     *
     * @param simulationId simulation identifier
     * @param linesByBlock block name to 1-based breakpoint source lines
     * @throws ResponseStatusException 404 if the simulation is unknown,
     *         409 if no debuggable simulation is running
     */
    public void setScriptBreakpoints(String simulationId, Map<String, List<Integer>> linesByBlock) {
        ScriptDebugSession session = requireDebugSession(simulationId);
        session.setBreakpoints(linesByBlock);
        logger.info("Updated script breakpoints for simulation {}: {}", simulationId, linesByBlock);
    }

    /**
     * Releases a simulation paused at a script breakpoint.
     *
     * @param simulationId simulation identifier
     * @param step true to execute exactly one more statement of the paused
     *        block and pause again, false to run to the next breakpoint
     * @throws ResponseStatusException 404/409 when the simulation is unknown
     *         or not paused at a script breakpoint
     */
    public void debugResume(String simulationId, boolean step) {
        ScriptDebugSession session = requireDebugSession(simulationId);
        if (!session.isPaused() || !session.release(step)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Simulation is not paused at a script breakpoint: " + simulationId);
        }
        logger.info("{} script debug for simulation {}", step ? "Stepped" : "Resumed", simulationId);
    }

    /**
     * Gets the current script debug state: whether the run is paused at a
     * breakpoint (with the pause snapshot) and a watch snapshot of every
     * script block.
     *
     * @param simulationId simulation identifier
     * @return map with {@code paused}, optional {@code pausedAt}, and {@code blocks}
     * @throws ResponseStatusException 404 if the simulation is unknown
     */
    public Map<String, Object> getScriptDebugState(String simulationId) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        ScriptDebugSession session = debugSessions.get(simulationId);
        HeadlessSimulationEngine engine = runningEngines.get(simulationId);
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("simulationId", simulationId);
        ScriptDebugSnapshot paused = session != null ? session.pausedSnapshot() : null;
        state.put("paused", paused != null);
        if (paused != null) {
            state.put("pausedAt", paused);
        }
        state.put("blocks", engine != null ? engine.getScriptBlockSnapshots() : List.of());
        return state;
    }

    private ScriptDebugSession requireDebugSession(String simulationId) {
        if (simulationStore.get(simulationId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation not found: " + simulationId);
        }
        ScriptDebugSession session = debugSessions.get(simulationId);
        if (session == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No debuggable simulation is running: " + simulationId);
        }
        return session;
    }

    /**
     * Broadcasts a 'debug' SSE event carrying the snapshot of a script
     * breakpoint pause. Called on the simulation thread while it is blocked
     * in the debug hook.
     *
     * @param simulationId simulation identifier
     * @param snapshot pause snapshot of the script block
     */
    public void broadcastDebugPause(String simulationId, ScriptDebugSnapshot snapshot) {
        List<SseEmitter> emitters = progressEmitters.get(simulationId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        String data;
        try {
            data = DEBUG_SNAPSHOT_JSON.writeValueAsString(snapshot);
        } catch (Exception e) {
            logger.warn("Failed to serialize script debug snapshot: {}", e.getMessage());
            return;
        }
        List<SseEmitter> dead = new ArrayList<>();
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("debug").data(data));
            } catch (Exception e) {
                dead.add(emitter);
            }
        }
        dead.forEach(e -> removeEmitter(simulationId, e));
    }

    /**
     * Get simulation progress.
     *
     * @param simulationId Simulation identifier
     * @return Progress as a percentage (0-100), or -1 if simulation is unknown
     */
    public double getSimulationProgress(String simulationId) {
        HeadlessSimulationEngine engine = runningEngines.get(simulationId);
        if (engine != null) {
            return engine.getProgress() * 100.0;
        }
        SimulationResponse response = simulationStore.get(simulationId);
        if (response == null) {
            return -1;
        }
        if (response.getStatus() == SimulationResponse.SimulationStatus.COMPLETED) {
            return 100.0;
        }
        if (response.getStatus() == SimulationResponse.SimulationStatus.TIMED_OUT) {
            double simT = response.getSimulatedTime() != null ? response.getSimulatedTime() : 0.0;
            double targetT = response.getTargetTime() != null ? response.getTargetTime() : 0.0;
            return targetT > 0.0 ? Math.max(0.0, Math.min(99.9, (simT / targetT) * 100.0)) : 0.0;
        }
        return 0.0;
    }

    /**
     * Get specific signal data from a completed simulation.
     *
     * @param simulationId Simulation identifier
     * @param signalName Name of the signal
     * @return Signal data array or null if not found
     */
    public double[] getSignalData(String simulationId, String signalName) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response != null) {
            return response.getResult(signalName);
        }
        return null;
    }

    /**
     * Update simulation status.
     *
     * @param simulationId Simulation identifier
     * @param status New status
     */
    public void updateStatus(String simulationId, SimulationResponse.SimulationStatus status) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response != null) {
            synchronized (response) {
                response.setStatus(status);
                if (status == SimulationResponse.SimulationStatus.COMPLETED ||
                        status == SimulationResponse.SimulationStatus.TIMED_OUT ||
                        status == SimulationResponse.SimulationStatus.FAILED) {
                    response.setEndTime(Instant.now());
                }
            }
        }
    }

    /**
     * Add results to a completed simulation.
     *
     * @param simulationId Simulation identifier
     * @param signalName Name of the signal
     * @param signalData Array of signal values
     */
    public void addResults(String simulationId, String signalName, double[] signalData) {
        SimulationResponse response = simulationStore.get(simulationId);
        if (response != null) {
            response.addResult(signalName, signalData);
        }
    }

    /**
     * Clear all simulation data (for testing/cleanup).
     */
    public void clearAll() {
        // Cancel all running simulations
        for (HeadlessSimulationEngine engine : runningEngines.values()) {
            engine.cancel();
        }
        runningEngines.clear();
        closeAllCompletedEngines();
        simulationStore.clear();
        progressEmitters.clear();
        batchStore.clear();
    }

    /**
     * Get count of simulations by status.
     *
     * @return Map of status to count
     */
    public Map<SimulationResponse.SimulationStatus, Long> getStatistics() {
        Map<SimulationResponse.SimulationStatus, Long> stats = new ConcurrentHashMap<>();
        for (SimulationResponse.SimulationStatus status : SimulationResponse.SimulationStatus.values()) {
            stats.put(status, simulationStore.values().stream()
                    .filter(r -> r.getStatus() == status)
                    .count());
        }
        return stats;
    }

    /**
     * Check if a simulation is currently running.
     *
     * @param simulationId Simulation identifier
     * @return true if simulation is running
     */
    public boolean isRunning(String simulationId) {
        return runningEngines.containsKey(simulationId);
    }

    @PreDestroy
    public void shutdown() {
        closeAllCompletedEngines();
        executorService.shutdownNow();
    }

    /**
     * True when a successful result carries no finite sample at all - the
     * circuit "completed" without producing a valid solution (typical for
     * control-domain circuits the headless engine cannot solve yet).
     */
    private static boolean isAllNonFinite(SimulationResult result) {
        DataContainerGlobal container = result.getDataContainer();
        if (container == null) {
            return false;
        }
        boolean anySample = false;
        for (int row = 0; row < container.getRowLength(); row++) {
            int maxColumn = container.getMaximumTimeIndex(row);
            for (int column = 0; column <= maxColumn; column++) {
                if (Float.isFinite(container.getValue(row, column))) {
                    return false;
                }
                anySample = true;
            }
        }
        return anySample;
    }

    SimulationConfig buildSimulationConfig(SimulationRequest request) {
        CircuitModel circuitModel = resolveCircuitModel(request);

        // Fall back to the times stored in the circuit when the request omits them
        double duration = request.getSimulationTime() != null
                ? request.getSimulationTime()
                : circuitModel != null ? circuitModel.getSimulationDuration() : 0;
        double timeStep = request.getTimeStep() != null
                ? request.getTimeStep()
                : circuitModel != null ? circuitModel.getTimeStep() : 0;

        double recordStartTime = request.getRecordStartTime() != null
                ? Math.max(0.0, request.getRecordStartTime()) : 0.0;
        if (duration > 0.0 && recordStartTime >= duration) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "recordStartTime (" + recordStartTime + ") must be less than simulation duration (" + duration + ")");
        }
        long effectiveMaxPoints = SimulationLimits.clampMaxPoints(request.getMaxPoints());

        SimulationConfig.Builder builder = SimulationConfig.builder()
                .circuitFile(request.getCircuitFile())
                .circuitModel(circuitModel)
                .stepWidth(timeStep)
                .simulationDuration(duration)
                .recordStartTime(recordStartTime)
                .solverType(parseSolverType(request.getSolverType()));

        // Bound result memory across the recorded window [recordStartTime..duration].
        double recordWindow = Math.max(0.0, duration - recordStartTime);
        long totalSteps = timeStep > 0 && recordWindow > 0
                ? Math.round(recordWindow / timeStep) + 1L : 0;
        if (totalSteps > effectiveMaxPoints) {
            int interval = (int) Math.ceil((double) totalSteps / effectiveMaxPoints);
            builder.dataLoggingInterval(Math.max(1, interval));
        }

        if (request.getParameters() != null) {
            builder.withParameters(request.getParameters());
        }
        if (request.getSignals() != null && !request.getSignals().isEmpty()) {
            builder.signals(request.getSignals());
        }

        return builder.build();
    }

    /**
     * Resolves the circuit source of a request into an in-memory model.
     * Priority: circuitId (circuit store) > base64Circuit (inline content).
     * Returns null for the plain circuitFile path variant — the engine loads it lazily.
     */
    private CircuitModel resolveCircuitModel(SimulationRequest request) {
        if (request.getCircuitId() != null && !request.getCircuitId().isBlank()) {
            CircuitModel model = circuitFileService.getModel(request.getCircuitId());
            if (model == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Circuit not found: " + request.getCircuitId());
            }
            return model;
        }
        if (request.getBase64Circuit() != null && !request.getBase64Circuit().isBlank()) {
            byte[] content;
            try {
                content = Base64.getDecoder().decode(request.getBase64Circuit());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Invalid base64 encoding of base64Circuit: " + e.getMessage());
            }
            try {
                return new CircuitFileParser().parse(new ByteArrayInputStream(content), "inline.ipes");
            } catch (IOException | CircuitFileParser.CircuitParseException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Failed to parse base64Circuit: " + e.getMessage());
            }
        }
        return null;
    }

    /**
     * Parse solver type string to SolverType enum.
     * Supports: "backward-euler", "be", "trapezoidal", "trz", "gear-shichman", "gear", "gs", "tr-bdf2", "trbdf2", "3"
     * Defaults to SOLVER_BE if string is null or unrecognized.
     *
     * @param solverTypeStr solver type string (case-insensitive)
     * @return parsed SolverType
     */
    SolverType parseSolverType(String solverTypeStr) {
        if (solverTypeStr == null) {
            return SolverType.SOLVER_BE;
        }
        return switch (solverTypeStr.toLowerCase().trim()) {
            case "trapezoidal", "trz" -> SolverType.SOLVER_TRZ;
            case "gear-shichman", "gear", "gs" -> SolverType.SOLVER_GS;
            case "tr-bdf2", "trbdf2", "3" -> SolverType.SOLVER_TRBDF2;
            default -> SolverType.SOLVER_BE;
        };
    }

    boolean markRunning(SimulationResponse response) {
        synchronized (response) {
            if (response.getStatus() != SimulationResponse.SimulationStatus.PENDING) {
                return false;
            }
            response.setStatus(SimulationResponse.SimulationStatus.RUNNING);
            return true;
        }
    }

    boolean markCancelled(SimulationResponse response) {
        synchronized (response) {
            if (response.getStatus() == SimulationResponse.SimulationStatus.FAILED
                    && isBlank(response.getErrorMessage())) {
                response.setErrorMessage(CANCELLED_BY_USER);
                response.setCanContinue(false);
                response.setEndTime(Instant.now());
                return true;
            }
            if (response.getStatus() != SimulationResponse.SimulationStatus.PENDING
                    && response.getStatus() != SimulationResponse.SimulationStatus.RUNNING) {
                return false;
            }
            response.setStatus(SimulationResponse.SimulationStatus.FAILED);
            response.setErrorMessage(CANCELLED_BY_USER);
            response.setCanContinue(false);
            response.setEndTime(Instant.now());
            return true;
        }
    }

    private static String formatTimeoutWarning(long budgetMs, double reached, double target) {
        return String.format(Locale.ROOT,
                "Simulation paused at timeout (%d s) after reaching t = %.6g / %.6g. Resume or +Continue to keep going.",
                budgetMs / 1000L, reached, target);
    }

    private static void copyResultWaveforms(SimulationResponse response, SimulationResult result) {
        Map<String, double[]> nextResults = new LinkedHashMap<>();
        String[] signalNames = result.getSignalNames();
        for (int i = 0; i < signalNames.length; i++) {
            float[] floatData = result.getSignalData(i);
            if (floatData == null) {
                continue;
            }
            double[] doubleData = new double[floatData.length];
            for (int j = 0; j < floatData.length; j++) {
                doubleData[j] = floatData[j];
            }
            nextResults.put(signalNames[i], doubleData);
        }
        nextResults.put("time", result.getTimeArray());
        response.setResults(nextResults);
    }

    boolean applySuccessfulResult(SimulationResponse response, SimulationResult result) {
        synchronized (response) {
            if (isCancelled(response)) {
                return false;
            }

            // Publish all fields before flipping volatile status (happens-before for lock-free GET readers).
            copyResultWaveforms(response, result);
            response.setErrorMessage(null);
            response.setWarnings(result.getWarnings());
            response.setSimulatedTime(result.getSimulatedTime());
            Object targetMeta = result.getMetadata().get("targetDuration");
            double resolvedTarget = targetMeta instanceof Number n ? n.doubleValue() : result.getSimulatedTime();
            response.setTargetTime(resolvedTarget);
            refreshMetadata(response, effectiveSolverTypeName(result, null), null, resolvedTarget);
            response.setCanContinue(true);
            response.setEndTime(Instant.now());
            response.setStatus(SimulationResponse.SimulationStatus.COMPLETED);
            return true;
        }
    }

    boolean applyTimedOutResult(SimulationResponse response, SimulationResult result, String warningMessage) {
        if (result == null || result.getStatus() != SimulationResult.Status.TIMEOUT
                || result.getDataContainer() == null) {
            return false;
        }
        synchronized (response) {
            if (isCancelled(response)) {
                return false;
            }

            // Publish all fields before flipping volatile status (happens-before for lock-free GET readers).
            copyResultWaveforms(response, result);
            response.setErrorMessage(null);
            List<String> warnings = new ArrayList<>();
            if (result.getWarnings() != null) {
                warnings.addAll(result.getWarnings());
            }
            if (warningMessage != null && !warningMessage.isBlank()) {
                warnings.add(warningMessage);
            }
            response.setWarnings(warnings);
            response.setSimulatedTime(result.getSimulatedTime());
            Object targetMeta = result.getMetadata().get("targetDuration");
            double resolvedTarget = targetMeta instanceof Number n ? n.doubleValue() : result.getSimulatedTime();
            response.setTargetTime(resolvedTarget);
            refreshMetadata(response, effectiveSolverTypeName(result, null), null, resolvedTarget);
            response.setCanContinue(true);
            response.setEndTime(Instant.now());
            response.setStatus(SimulationResponse.SimulationStatus.TIMED_OUT);
            return true;
        }
    }

    boolean applyFailureResult(SimulationResponse response, String errorMessage) {
        return applyFailureResult(response, errorMessage, null);
    }

    /**
     * Failed runs can still carry engine warnings collected before the failure
     * (dropped couplers, skipped elements) — losing them would hide the reason
     * a circuit misbehaved on top of failing.
     */
    boolean applyFailureResult(SimulationResponse response, String errorMessage,
                               SimulationResult partialResult) {
        synchronized (response) {
            if (isCancelled(response)) {
                return false;
            }
            response.setErrorMessage(errorMessage);
            response.setCanContinue(false);
            if (partialResult != null && partialResult.getWarnings() != null
                    && !partialResult.getWarnings().isEmpty()) {
                response.setWarnings(partialResult.getWarnings());
            }
            response.setEndTime(Instant.now());
            response.setStatus(SimulationResponse.SimulationStatus.FAILED);
            return true;
        }
    }

    private static boolean isCancelled(SimulationResponse response) {
        return response.getStatus() == SimulationResponse.SimulationStatus.FAILED
                && CANCELLED_BY_USER.equals(response.getErrorMessage());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private SimulationResponse.SimulationMetadata buildInitialMetadata(SimulationRequest request) {
        String circuitHash = computeCircuitHash(request);
        String jdkVersion = System.getProperty("java.version");
        String solverType = parseSolverType(request.getSolverType()).name();
        return new SimulationResponse.SimulationMetadata(
                circuitHash,
                engineVersion != null ? engineVersion : "unknown",
                jdkVersion,
                solverType,
                request.getTimeStep(),
                request.getSimulationTime()
        );
    }

    /**
     * Resolves the effective solver reported by the engine result metadata
     * (for example when TR-BDF2 was pinned to GS for electrical machines) back
     * to the canonical enum name used by {@link SimulationResponse.SimulationMetadata}.
     */
    private static String effectiveSolverTypeName(SimulationResult result, String fallback) {
        if (result != null && result.getMetadata() != null) {
            Object solver = result.getMetadata().get("solver");
            if (solver instanceof String text && !text.isBlank()) {
                for (SolverType type : SolverType.values()) {
                    if (type.name().equalsIgnoreCase(text) || type.toString().equalsIgnoreCase(text)) {
                        return type.name();
                    }
                }
            }
        }
        return fallback;
    }

    private void refreshMetadata(SimulationResponse response, String solverType, Double dt, Double tEnd) {
        SimulationResponse.SimulationMetadata existing = response.getMetadata();
        if (existing == null) {
            response.setMetadata(new SimulationResponse.SimulationMetadata(
                    null,
                    engineVersion != null ? engineVersion : "unknown",
                    System.getProperty("java.version"),
                    solverType,
                    dt,
                    tEnd
            ));
            return;
        }
        response.setMetadata(new SimulationResponse.SimulationMetadata(
                existing.circuitHash(),
                existing.engineVersion(),
                existing.jdkVersion(),
                solverType != null ? solverType : existing.solverType(),
                dt != null ? dt : existing.dt(),
                tEnd != null ? tEnd : existing.tEnd()
        ));
    }

    private String computeCircuitHash(SimulationRequest request) {
        try {
            if (!isBlank(request.getCircuitId())) {
                String raw = circuitFileService.getRawCircuit(request.getCircuitId());
                if (raw != null && !raw.isEmpty()) {
                    return sha256Hex(raw.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (!isBlank(request.getBase64Circuit())) {
                byte[] decoded = Base64.getDecoder().decode(request.getBase64Circuit());
                return sha256Hex(decoded);
            }
            if (!isBlank(request.getCircuitFile())) {
                Path path = Path.of(request.getCircuitFile());
                if (Files.isRegularFile(path)) {
                    return sha256Hex(Files.readAllBytes(path));
                }
            }
        } catch (IOException | RuntimeException e) {
            logger.debug("Skipping circuit hash computation: {}", e.getMessage());
        }
        return null;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable in JDK", e);
        }
    }

    /**
     * Submit a batch of simulations. Returns a BatchSimulationResponse with all simulation IDs.
     *
     * @param batchRequest Batch simulation request with parameter variations
     * @return BatchSimulationResponse with batchId and list of simulation IDs
     */
    public BatchSimulationResponse submitBatch(BatchSimulationRequest batchRequest) {
        List<Map<String, Double>> parameterSets = expandParameterSets(batchRequest);
        List<String> simulationIds = new ArrayList<>();

        BatchSimulationRequest.SimulationSettings settings = batchRequest.getSimulationSettings();
        double simTime = settings != null && settings.getSimulationTime() != null ? settings.getSimulationTime() : 0.02;
        double timeStep = settings != null && settings.getTimeStep() != null ? settings.getTimeStep() : 1e-6;
        String solverType = settings != null ? settings.getSolverType() : null;

        for (Map<String, Double> params : parameterSets) {
            SimulationRequest req = new SimulationRequest(batchRequest.getCircuitFile(), simTime, timeStep);
            req.setParameters(params);
            if (solverType != null) {
                req.setSolverType(solverType);
            }
            SimulationResponse resp = submitSimulation(req);
            simulationIds.add(resp.getSimulationId());
        }

        String batchId = UUID.randomUUID().toString();
        BatchSimulationResponse batchResponse = new BatchSimulationResponse(batchId, simulationIds,
                batchRequest.getMaxConcurrent() != null ? batchRequest.getMaxConcurrent() : 4);
        
        // Store batch for later retrieval
        batchStore.put(batchId, batchResponse);
        logger.info("Submitted batch {} with {} simulations", batchId, simulationIds.size());
        
        return batchResponse;
    }

    /**
     * Get batch status by batch ID.
     * Returns null if batch not found.
     *
     * @param batchId Batch identifier
     * @return BatchJobStatus with aggregated status for all simulations in batch, or null if not found
     */
    public BatchJobStatus getBatchStatus(String batchId) {
        BatchSimulationResponse batch = batchStore.get(batchId);
        if (batch == null) {
            return null;
        }

        BatchJobStatus status = new BatchJobStatus();
        status.setBatchId(batchId);
        status.setTotal(batch.getTotalSimulations());
        status.setSubmittedAt(batch.getSubmittedAt());

        int completed = 0;
        int failed = 0;
        int running = 0;
        int pending = 0;
        List<String> failedIds = new ArrayList<>();
        Map<String, String> simStatuses = new ConcurrentHashMap<>();

        for (String simId : batch.getSimulationIds()) {
            SimulationResponse sim = getSimulation(simId);
            if (sim != null) {
                SimulationResponse.SimulationStatus simStatus = sim.getStatus();
                simStatuses.put(simId, simStatus.toString());

                switch (simStatus) {
                    case COMPLETED -> completed++;
                    case FAILED, TIMED_OUT -> {
                        failed++;
                        failedIds.add(simId);
                    }
                    case RUNNING, PAUSED -> running++;
                    case PENDING -> pending++;
                }
            }
        }

        status.setCompleted(completed);
        status.setFailed(failed);
        status.setRunning(running);
        status.setPending(pending);
        status.setOverallProgress((completed + failed) * 100.0 / status.getTotal());
        status.setDone((completed + failed) == status.getTotal());
        status.setSimulationStatuses(simStatuses);
        status.setFailedIds(failedIds.isEmpty() ? null : failedIds);

        return status;
    }

    /**
     * Get batch by ID.
     * Returns null if batch not found.
     *
     * @param batchId Batch identifier
     * @return BatchSimulationResponse or null if not found
     */
    public BatchSimulationResponse getBatch(String batchId) {
        return batchStore.get(batchId);
    }

    /**
     * Cancel all simulations in a batch.
     * Returns false if batch not found.
     *
     * @param batchId Batch identifier
     * @return true if batch was found and cancellation was requested
     */
    public boolean cancelBatch(String batchId) {
        BatchSimulationResponse batch = batchStore.get(batchId);
        if (batch == null) {
            return false;
        }

        for (String simId : batch.getSimulationIds()) {
            cancelSimulation(simId);
        }
        logger.info("Cancelled all {} simulations in batch {}", batch.getSimulationIds().size(), batchId);
        return true;
    }

    private List<Map<String, Double>> expandParameterSets(BatchSimulationRequest req) {
        // Explicit list takes priority
        if (req.getParameterSets() != null && !req.getParameterSets().isEmpty()) {
            return req.getParameterSets();
        }
        // Linear sweep
        if (req.getLinearSweep() != null) {
            BatchSimulationRequest.LinearSweep sweep = req.getLinearSweep();
            List<Map<String, Double>> sets = new ArrayList<>();
            int n = sweep.getPoints();
            for (int i = 0; i < n; i++) {
                double val = sweep.getStartValue() + i * (sweep.getEndValue() - sweep.getStartValue()) / (n - 1);
                Map<String, Double> params = new HashMap<>();
                if (sweep.getFixedParameters() != null) {
                    params.putAll(sweep.getFixedParameters());
                }
                params.put(sweep.getParameterPath(), val);
                sets.add(params);
            }
            return sets;
        }
        // Log sweep
        if (req.getLogSweep() != null) {
            BatchSimulationRequest.LogSweep sweep = req.getLogSweep();
            List<Map<String, Double>> sets = new ArrayList<>();
            int n = sweep.getPoints();
            double logStart = Math.log10(sweep.getStartValue());
            double logEnd = Math.log10(sweep.getEndValue());
            for (int i = 0; i < n; i++) {
                double logVal = logStart + i * (logEnd - logStart) / (n - 1);
                double val = Math.pow(10, logVal);
                Map<String, Double> params = new HashMap<>();
                if (sweep.getFixedParameters() != null) {
                    params.putAll(sweep.getFixedParameters());
                }
                params.put(sweep.getParameterPath(), val);
                sets.add(params);
            }
            return sets;
        }
        return Collections.emptyList();
    }

}
