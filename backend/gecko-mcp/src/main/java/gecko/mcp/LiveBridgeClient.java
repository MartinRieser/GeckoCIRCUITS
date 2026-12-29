/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY
 *  WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 *  PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import gecko.core.simulation.SimulationLimits;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HTTP bridge enabling {@code gecko-mcp} to co-edit circuits live inside a running
 * GeckoCIRCUITS desktop / web session via {@code gecko-rest-api}. Always identifies
 * itself with {@code X-Gecko-Client: mcp} so human-priority AI lockouts (HTTP 423)
 * are strictly enforced.
 */
final class LiveBridgeClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String HEADER_CLIENT = "X-Gecko-Client";
    private static final String CLIENT_VALUE = "mcp";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration PROBE_TIMEOUT = Duration.ofMillis(1500);
    private static final List<String> DEFAULT_CANDIDATES = List.of(
            "http://127.0.0.1:8080/gecko/api/v1",
            "http://127.0.0.1:8080/api/v1"
    );

    private static final LiveBridgeClient DEFAULT_INSTANCE = new LiveBridgeClient(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
            null);

    private final HttpClient http;
    private final String fixedBaseUrl;

    LiveBridgeClient(HttpClient http, String fixedBaseUrl) {
        this.http = http;
        this.fixedBaseUrl = fixedBaseUrl != null ? stripTrailingSlash(fixedBaseUrl) : null;
    }

    static LiveBridgeClient defaultClient() {
        return DEFAULT_INSTANCE;
    }

    /** Resolves an active {@code gecko-rest-api} base URL, or returns {@code null} if offline. */
    String resolveBaseUrl(String explicitOverride) {
        if (explicitOverride != null && !explicitOverride.isBlank()) {
            return stripTrailingSlash(explicitOverride);
        }
        if (fixedBaseUrl != null && !fixedBaseUrl.isBlank()) {
            return fixedBaseUrl;
        }
        String envUrl = System.getenv("GECKO_REST_URL");
        if (envUrl != null && !envUrl.isBlank()) {
            return stripTrailingSlash(envUrl);
        }
        for (String candidate : DEFAULT_CANDIDATES) {
            if (isReachable(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isReachable(String baseUrl) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/circuits"))
                    .timeout(PROBE_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 500;
        } catch (Exception e) {
            return false;
        }
    }

    /** Lists all circuits currently loaded in the running GUI/REST session with AI lock state. */
    Map<String, Object> listCircuits(String baseUrlOverride) {
        String baseUrl = resolveBaseUrl(baseUrlOverride);
        if (baseUrl == null) {
            Map<String, Object> offline = new LinkedHashMap<>();
            offline.put("status", "OFFLINE");
            offline.put("message", "No running GeckoCIRCUITS REST/GUI server detected. Start the app or pass base_url / set GECKO_REST_URL.");
            offline.put("circuits", List.of());
            return offline;
        }

        HttpResult res = send("GET", baseUrl + "/circuits", null);
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }

        List<Map<String, Object>> enriched = new ArrayList<>();
        Object parsed = parseJson(res.body());
        List<?> rawList = extractCircuitList(parsed);
        for (Object item : rawList) {
            if (item instanceof Map<?, ?> m) {
                Map<String, Object> copy = new LinkedHashMap<>();
                m.forEach((k, v) -> copy.put(String.valueOf(k), v));
                String cid = copy.get("circuitId") != null ? String.valueOf(copy.get("circuitId")) : null;
                if (cid != null && !cid.isBlank()) {
                    HttpResult lockRes = send("GET", baseUrl + "/circuits/" + enc(cid) + "/ai-lock", null);
                    if (lockRes.ok() && parseJson(lockRes.body()) instanceof Map<?, ?> lockMap) {
                        copy.put("aiLocked", Boolean.TRUE.equals(lockMap.get("locked")));
                    }
                }
                enriched.add(copy);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "CONNECTED");
        out.put("base_url", baseUrl);
        out.put("count", enriched.size());
        out.put("circuits", enriched);
        return out;
    }

    /** Returns live session info for the {@code gecko://session/active} MCP resource. */
    Map<String, Object> getActiveSession(String baseUrlOverride) {
        Map<String, Object> list = listCircuits(baseUrlOverride);
        Map<String, Object> out = new LinkedHashMap<>(list);
        out.put("mode", "CONNECTED".equals(list.get("status")) ? "live_gui_bridge" : "headless_file");
        out.put("server_name", "gecko-circuits");
        return out;
    }

    /**
     * Executes one live edit or query against a loaded GUI circuit.
     * Returns HTTP 423 as {@code { status: "LOCKED", locked: true, message: ... }}.
     */
    Map<String, Object> executeLiveEdit(Map<String, Object> args) {
        String baseUrl = resolveBaseUrl(strOrNull(args, "base_url"));
        if (baseUrl == null) {
            Map<String, Object> offline = new LinkedHashMap<>();
            offline.put("status", "OFFLINE");
            offline.put("message", "No running GeckoCIRCUITS REST/GUI server detected. Use file-based tools or pass base_url.");
            return offline;
        }
        String circuitId = strOrNull(args, "circuit_id");
        if (circuitId == null || circuitId.isBlank()) {
            throw new IllegalArgumentException("circuit_id is required");
        }
        if ("active".equalsIgnoreCase(circuitId.trim())) {
            String resolved = resolveActiveCircuitId(baseUrl);
            if (resolved == null) {
                return errorMap(404, "No active circuit loaded in running GeckoCIRCUITS session.");
            }
            circuitId = resolved;
        }
        String op = strOrNull(args, "operation");
        if (op == null || op.isBlank()) {
            throw new IllegalArgumentException("operation is required");
        }

        String cidEnc = enc(circuitId);
        Object payload = args.get("payload");
        Map<String, Object> bodyMap = payload instanceof Map<?, ?> pm ? toStringKeyMap(pm) : Map.of();

        String opLower = op.toLowerCase(Locale.ROOT);
        if ("patch_script".equals(opLower)) {
            return executePatchScript(baseUrl, circuitId, args, bodyMap);
        }
        if ("simulate".equals(opLower)) {
            return executeSimulate(baseUrl, circuitId, bodyMap);
        }
        if ("continue_simulation".equals(opLower)) {
            return executeContinueSimulation(baseUrl, circuitId, bodyMap);
        }
        if ("get_waveforms".equals(opLower)) {
            return executeGetWaveforms(baseUrl, circuitId, bodyMap);
        }
        if ("debug_breakpoints".equals(opLower)) {
            return executeDebugBreakpoints(baseUrl, circuitId, bodyMap);
        }
        if ("debug_step".equals(opLower)) {
            return executeDebugStep(baseUrl, circuitId, bodyMap);
        }
        if ("debug_resume".equals(opLower)) {
            return executeDebugResume(baseUrl, circuitId, bodyMap);
        }
        if ("debug_state".equals(opLower)) {
            return executeDebugState(baseUrl, circuitId, bodyMap);
        }
        if ("analyze_fft".equals(opLower)) {
            return executeAnalyzeFft(baseUrl, circuitId, bodyMap);
        }
        if ("analyze_metrics".equals(opLower)) {
            return executeAnalyzeMetrics(baseUrl, circuitId, bodyMap);
        }

        HttpResult res = switch (opLower) {
            case "get_model" -> send("GET", baseUrl + "/circuits/" + cidEnc + "/model", null);
            case "get_ai_lock" -> send("GET", baseUrl + "/circuits/" + cidEnc + "/ai-lock", null);
            case "create_component" -> send("POST", baseUrl + "/circuits/" + cidEnc + "/components", bodyMap);
            case "patch_component" -> {
                String name = requireField(args, bodyMap, "component_name", "name");
                Map<String, Object> patchBody = new LinkedHashMap<>(bodyMap);
                patchBody.remove("name");
                yield send("PATCH", baseUrl + "/circuits/" + cidEnc + "/components/" + enc(name), patchBody);
            }
            case "patch_sim_settings" -> send("PATCH", baseUrl + "/circuits/" + cidEnc + "/sim-settings",
                    normalizeSimSettingsBody(bodyMap));
            case "delete_component" -> {
                String name = requireField(args, bodyMap, "component_name", "name");
                yield send("DELETE", baseUrl + "/circuits/" + cidEnc + "/components/" + enc(name), null);
            }
            case "create_connection" -> send("POST", baseUrl + "/circuits/" + cidEnc + "/connections", bodyMap);
            case "patch_connection" -> {
                int index = requireIndex(args, bodyMap);
                Map<String, Object> patchBody = new LinkedHashMap<>(bodyMap);
                patchBody.remove("index");
                yield send("PATCH", baseUrl + "/circuits/" + cidEnc + "/connections/" + index, patchBody);
            }
            case "delete_connection" -> {
                int index = requireIndex(args, bodyMap);
                yield send("DELETE", baseUrl + "/circuits/" + cidEnc + "/connections/" + index, null);
            }
            case "set_node_label" -> {
                String name = requireField(args, bodyMap, "component_name", "name");
                Map<String, Object> labelBody = new LinkedHashMap<>(bodyMap);
                labelBody.remove("name");
                yield send("PUT", baseUrl + "/circuits/" + cidEnc + "/nodes/" + enc(name), labelBody);
            }
            case "undo" -> send("POST", baseUrl + "/circuits/" + cidEnc + "/undo", Map.of());
            case "redo" -> send("POST", baseUrl + "/circuits/" + cidEnc + "/redo", Map.of());
            default -> throw new IllegalArgumentException("Unsupported live operation: " + op);
        };

        if (res.status() == 423) {
            return lockedMap(circuitId, op);
        }
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }

        Object parsedResp = parseJson(res.body());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("operation", op);
        if (parsedResp instanceof Map<?, ?> respMap && respMap.get("compileError") != null) {
            out.put("compile_error", respMap.get("compileError"));
        }
        out.put("response", parsedResp);
        return out;
    }

    private String resolveActiveCircuitId(String baseUrl) {
        Map<String, Object> list = listCircuits(baseUrl);
        if (!(list.get("circuits") instanceof List<?> circuits) || circuits.isEmpty()) {
            return null;
        }
        for (Object item : circuits) {
            if (item instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("active")) && m.get("circuitId") != null) {
                return String.valueOf(m.get("circuitId"));
            }
        }
        Object first = circuits.get(0);
        if (first instanceof Map<?, ?> m && m.get("circuitId") != null) {
            return String.valueOf(m.get("circuitId"));
        }
        return null;
    }

    private Map<String, Object> executePatchScript(String baseUrl, String circuitId,
                                                   Map<String, Object> args, Map<String, Object> bodyMap) {
        String name = requireField(args, bodyMap, "component_name", "name");
        String cidEnc = enc(circuitId);

        // Fetch current model to merge blockConfig cleanly without manual escaping
        HttpResult modelRes = send("GET", baseUrl + "/circuits/" + cidEnc + "/model", null);
        if (!modelRes.ok()) {
            return errorMap(modelRes.status(), modelRes.body());
        }
        Map<String, Object> compParams = findComponentParameters(parseJson(modelRes.body()), name);
        if (compParams == null) {
            return errorMap(404, "Component not found in circuit " + circuitId + ": " + name);
        }

        Map<String, Object> updatedParams = new LinkedHashMap<>();
        if (bodyMap.containsKey("source_code") || bodyMap.containsKey("sourceCode")) {
            Object v = bodyMap.containsKey("source_code") ? bodyMap.get("source_code") : bodyMap.get("sourceCode");
            updatedParams.put("sourceCode", v != null ? String.valueOf(v) : "");
        }
        if (bodyMap.containsKey("static_variables") || bodyMap.containsKey("staticVariables")) {
            Object v = bodyMap.containsKey("static_variables")
                    ? bodyMap.get("static_variables") : bodyMap.get("staticVariables");
            updatedParams.put("staticVariables", v != null ? String.valueOf(v) : "");
        }
        if (bodyMap.containsKey("static_code") || bodyMap.containsKey("staticCode")) {
            Object v = bodyMap.containsKey("static_code")
                    ? bodyMap.get("static_code") : bodyMap.get("staticCode");
            updatedParams.put("staticCode", v != null ? String.valueOf(v) : "");
        }

        boolean touchesTasks = bodyMap.containsKey("tasks")
                || bodyMap.containsKey("upsert_task")
                || bodyMap.containsKey("remove_task")
                || bodyMap.containsKey("blockConfig")
                || bodyMap.containsKey("block_config");
        if (touchesTasks) {
            Object existingCfgRaw = compParams.get("blockConfig");
            boolean explicitFullTasks = bodyMap.containsKey("tasks")
                    || bodyMap.containsKey("blockConfig")
                    || bodyMap.containsKey("block_config");
            Map<String, Object> blockConfig = parseBlockConfigMap(
                    bodyMap.containsKey("blockConfig") ? bodyMap.get("blockConfig")
                            : bodyMap.containsKey("block_config") ? bodyMap.get("block_config")
                            : existingCfgRaw);
            List<Map<String, Object>> tasks = extractTaskList(blockConfig.get("tasks"));

            // Preserve legacy single-script sourceCode when adding/removing tasks on a block with empty/no tasks
            if (!explicitFullTasks && tasks.isEmpty()) {
                Object legacySrc = compParams.get("sourceCode");
                if (legacySrc != null && !String.valueOf(legacySrc).isBlank()) {
                    Map<String, Object> seeded = new LinkedHashMap<>();
                    seeded.put("name", "step");
                    seeded.put("triggerMode", "EVERY_STEP");
                    seeded.put("code", String.valueOf(legacySrc));
                    tasks.add(normalizeTaskDefaults(seeded));
                }
            }

            if (bodyMap.get("tasks") instanceof List<?> replacement) {
                tasks = new ArrayList<>();
                for (Object item : replacement) {
                    if (item instanceof Map<?, ?> tm) {
                        tasks.add(normalizeTaskDefaults(toStringKeyMap(tm)));
                    }
                }
            }
            if (bodyMap.get("upsert_task") instanceof Map<?, ?> upsertRaw) {
                Map<String, Object> task = normalizeTaskDefaults(toStringKeyMap(upsertRaw));
                String targetName = String.valueOf(task.getOrDefault("name", "")).trim();
                boolean replaced = false;
                for (int i = 0; i < tasks.size(); i++) {
                    if (targetName.equalsIgnoreCase(String.valueOf(tasks.get(i).getOrDefault("name", "")).trim())) {
                        Map<String, Object> merged = new LinkedHashMap<>(tasks.get(i));
                        merged.putAll(toStringKeyMap(upsertRaw));
                        tasks.set(i, normalizeTaskDefaults(merged));
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) {
                    tasks.add(task);
                }
            }
            if (bodyMap.get("remove_task") != null) {
                String rm = String.valueOf(bodyMap.get("remove_task")).trim();
                tasks.removeIf(t -> rm.equalsIgnoreCase(String.valueOf(t.getOrDefault("name", "")).trim()));
            }

            blockConfig.put("tasks", tasks);
            blockConfig.putIfAbsent("inputPins", List.of());
            blockConfig.putIfAbsent("outputPins", List.of());
            blockConfig.putIfAbsent("boxHalfWidth", 2);
            blockConfig.putIfAbsent("headerPath", "");
            blockConfig.putIfAbsent("headerAutoSync", false);
            blockConfig.putIfAbsent("headerLanguage", "c");
            blockConfig.putIfAbsent("headerScalarType", "float");
            try {
                updatedParams.put("blockConfig", JSON.writeValueAsString(blockConfig));
            } catch (Exception e) {
                return errorMap(500, "Failed to serialize blockConfig: " + e.getMessage());
            }
            if (!updatedParams.containsKey("sourceCode") && tasks.size() == 1 && tasks.get(0).get("code") != null) {
                updatedParams.put("sourceCode", String.valueOf(tasks.get(0).get("code")));
            }
        }

        if (updatedParams.isEmpty()) {
            throw new IllegalArgumentException(
                    "patch_script requires at least one of: source_code, static_variables, static_code, tasks, upsert_task, remove_task");
        }

        Map<String, Object> patchBody = Map.of("parameters", updatedParams);
        HttpResult res = send("PATCH", baseUrl + "/circuits/" + cidEnc + "/components/" + enc(name), patchBody);
        if (res.status() == 423) {
            return lockedMap(circuitId, "patch_script");
        }
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Object parsedResp = parseJson(res.body());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("operation", "patch_script");
        out.put("component_name", name);
        out.put("updated_keys", new ArrayList<>(updatedParams.keySet()));
        if (parsedResp instanceof Map<?, ?> respMap && respMap.get("compileError") != null) {
            out.put("compile_error", respMap.get("compileError"));
        }
        out.put("response", parsedResp);
        return out;
    }

    private Map<String, Object> executeSimulate(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("circuitId", circuitId);
        Double simTime = firstDouble(bodyMap, "simulationTime", "simulation_time", "duration", "t_end");
        Double timeStep = firstDouble(bodyMap, "timeStep", "time_step", "dt");
        Double recordStart = firstDouble(bodyMap, "recordStartTime", "record_start_time");
        Double maxPtsD = firstDouble(bodyMap, "maxPoints", "max_points");
        Double timeoutD = firstDouble(bodyMap, "timeoutSeconds", "timeout_seconds");
        if (simTime != null) req.put("simulationTime", simTime);
        if (timeStep != null) req.put("timeStep", timeStep);
        if (recordStart != null) req.put("recordStartTime", recordStart);
        if (maxPtsD != null) req.put("maxPoints", maxPtsD.intValue());
        int timeoutSec = SimulationLimits.clampTimeoutSeconds(timeoutD != null ? timeoutD.intValue() : null);
        if (timeoutD != null) req.put("timeoutSeconds", timeoutSec);
        boolean hasBreakpoints = bodyMap.get("breakpoints") instanceof Map<?, ?> bpMap && !bpMap.isEmpty();
        if (hasBreakpoints) {
            req.put("breakpoints", bodyMap.get("breakpoints"));
        }

        HttpResult submitRes = send("POST", baseUrl + "/simulations", req);
        if (!submitRes.ok()) {
            return errorMap(submitRes.status(), submitRes.body());
        }
        Object submitParsed = parseJson(submitRes.body());
        if (!(submitParsed instanceof Map<?, ?> submitMap) || submitMap.get("simulationId") == null) {
            return errorMap(500, "Simulation submission did not return simulationId: " + submitRes.body());
        }
        String simId = String.valueOf(submitMap.get("simulationId"));
        return pollSimulationAndSummarize(baseUrl, circuitId, simId, submitMap, hasBreakpoints,
                timeoutSec * 1000L + SimulationLimits.POLL_GRACE_MS);
    }

    private Map<String, Object> executeContinueSimulation(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = requireSimId(bodyMap, "continue_simulation");
        Double addTime = firstDouble(bodyMap, "additionalTime", "additional_time", "dt_extend", "duration");
        if (addTime != null && (!Double.isFinite(addTime) || addTime <= 0.0)) {
            throw new IllegalArgumentException("payload.additional_time must be finite and > 0 when provided");
        }
        Double timeoutD = firstDouble(bodyMap, "timeoutSeconds", "timeout_seconds");
        int timeoutSec = SimulationLimits.clampTimeoutSeconds(timeoutD != null ? timeoutD.intValue() : null);
        Map<String, Object> req = new LinkedHashMap<>();
        if (addTime != null) {
            req.put("additionalTime", addTime);
        }
        if (timeoutD != null) req.put("timeoutSeconds", timeoutSec);
        boolean hasBreakpoints = bodyMap.get("breakpoints") instanceof Map<?, ?> bpMap && !bpMap.isEmpty();
        if (hasBreakpoints) {
            req.put("breakpoints", bodyMap.get("breakpoints"));
        }

        HttpResult submitRes = send("POST", baseUrl + "/simulations/" + enc(simId) + "/continue", req);
        if (!submitRes.ok()) {
            return errorMap(submitRes.status(), submitRes.body());
        }
        Map<?, ?> submitMap = parseJson(submitRes.body()) instanceof Map<?, ?> sm ? sm : Map.of("status", "RUNNING");
        return pollSimulationAndSummarize(baseUrl, circuitId, simId, submitMap, hasBreakpoints,
                timeoutSec * 1000L + SimulationLimits.POLL_GRACE_MS);
    }

    private Map<String, Object> pollSimulationAndSummarize(String baseUrl, String circuitId, String simId,
                                                           Map<?, ?> submitMap, boolean hasBreakpoints, long maxWaitMs) {
        // Poll until terminal state (or paused at breakpoint), bounding each HTTP call to remaining deadline
        long deadline = System.currentTimeMillis() + maxWaitMs;
        String status = String.valueOf(submitMap.get("status"));
        Map<?, ?> latest = submitMap;
        while (!"COMPLETED".equalsIgnoreCase(status)
                && !"TIMED_OUT".equalsIgnoreCase(status)
                && !"FAILED".equalsIgnoreCase(status)
                && !"PAUSED".equalsIgnoreCase(status)) {
            long remainingMs = deadline - System.currentTimeMillis();
            if (remainingMs <= 0L) {
                Map<String, Object> timeout = new LinkedHashMap<>();
                timeout.put("status", "TIMEOUT");
                timeout.put("circuit_id", circuitId);
                timeout.put("simulation_id", simId);
                timeout.put("last_status", status);
                return timeout;
            }
            try {
                Thread.sleep(Math.min(250L, remainingMs));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return errorMap(500, "Interrupted while polling simulation " + simId);
            }
            long remAfterSleep = deadline - System.currentTimeMillis();
            if (remAfterSleep <= 0L) {
                Map<String, Object> timeout = new LinkedHashMap<>();
                timeout.put("status", "TIMEOUT");
                timeout.put("circuit_id", circuitId);
                timeout.put("simulation_id", simId);
                timeout.put("last_status", status);
                return timeout;
            }
            long callTimeoutMs = Math.min(REQUEST_TIMEOUT.toMillis(), Math.max(1L, remAfterSleep));
            HttpResult pollRes = send("GET", baseUrl + "/simulations/" + enc(simId), null, Duration.ofMillis(callTimeoutMs));
            if (!pollRes.ok()) {
                return errorMap(pollRes.status(), pollRes.body());
            }
            if (parseJson(pollRes.body()) instanceof Map<?, ?> pm) {
                latest = pm;
                status = String.valueOf(pm.get("status"));
            }
            if (hasBreakpoints && !"COMPLETED".equalsIgnoreCase(status)
                    && !"TIMED_OUT".equalsIgnoreCase(status)
                    && !"FAILED".equalsIgnoreCase(status)) {
                HttpResult dbgRes = send("GET", baseUrl + "/simulations/" + enc(simId) + "/debug/state", null,
                        Duration.ofMillis(Math.min(REQUEST_TIMEOUT.toMillis(), Math.max(1L, deadline - System.currentTimeMillis()))));
                if (dbgRes.ok() && parseJson(dbgRes.body()) instanceof Map<?, ?> dbgMap
                        && Boolean.TRUE.equals(dbgMap.get("paused"))) {
                    Map<String, Object> pausedOut = new LinkedHashMap<>();
                    pausedOut.put("status", "PAUSED");
                    pausedOut.put("circuit_id", circuitId);
                    pausedOut.put("simulation_id", simId);
                    pausedOut.put("debug_state", dbgMap);
                    return pausedOut;
                }
            }
        }

        if ("PAUSED".equalsIgnoreCase(status)) {
            HttpResult dbgRes = send("GET", baseUrl + "/simulations/" + enc(simId) + "/debug/state", null);
            Map<String, Object> pausedOut = new LinkedHashMap<>();
            pausedOut.put("status", "PAUSED");
            pausedOut.put("circuit_id", circuitId);
            pausedOut.put("simulation_id", simId);
            pausedOut.put("debug_state", dbgRes.ok() ? parseJson(dbgRes.body()) : Map.of());
            return pausedOut;
        }

        if (!"COMPLETED".equalsIgnoreCase(status) && !"TIMED_OUT".equalsIgnoreCase(status)) {
            Map<String, Object> failed = new LinkedHashMap<>();
            failed.put("status", status);
            failed.put("circuit_id", circuitId);
            failed.put("simulation_id", simId);
            failed.put("error", latest.get("errorMessage") != null ? latest.get("errorMessage") : latest.get("message"));
            return failed;
        }

        HttpResult resultsRes = send("GET", baseUrl + "/simulations/" + enc(simId) + "/results", null);
        if (!resultsRes.ok()) {
            return errorMap(resultsRes.status(), resultsRes.body());
        }
        Map<String, Object> metrics = new LinkedHashMap<>();
        List<String> signalNames = new ArrayList<>();
        if (parseJson(resultsRes.body()) instanceof Map<?, ?> resMap) {
            for (Map.Entry<?, ?> entry : resMap.entrySet()) {
                String sig = String.valueOf(entry.getKey());
                signalNames.add(sig);
                if (entry.getValue() instanceof List<?> arr && !arr.isEmpty()) {
                    metrics.put(sig, computeStats(arr));
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "TIMED_OUT".equalsIgnoreCase(status) ? "TIMED_OUT" : "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        if (latest.containsKey("canContinue")) {
            out.put("can_continue", Boolean.TRUE.equals(latest.get("canContinue")));
        }
        if (latest.get("simulatedTime") != null) {
            out.put("simulated_time", latest.get("simulatedTime"));
        }
        if (latest.get("targetTime") != null) {
            out.put("target_time", latest.get("targetTime"));
        }
        if ("TIMED_OUT".equalsIgnoreCase(status) && latest.get("warnings") != null) {
            out.put("warnings", latest.get("warnings"));
        }
        out.put("signal_count", signalNames.size());
        out.put("signals", signalNames);
        out.put("metrics", metrics);
        return out;
    }

    private Map<String, Object> executeGetWaveforms(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = strOrNull(bodyMap, "simulation_id");
        if (simId == null || simId.isBlank()) {
            simId = strOrNull(bodyMap, "simulationId");
        }
        if (simId == null || simId.isBlank()) {
            throw new IllegalArgumentException("payload.simulation_id is required for get_waveforms");
        }

        HttpResult resultsRes = send("GET", baseUrl + "/simulations/" + enc(simId) + "/results", null);
        if (!resultsRes.ok()) {
            return errorMap(resultsRes.status(), resultsRes.body());
        }
        Object parsed = parseJson(resultsRes.body());
        if (!(parsed instanceof Map<?, ?> rawSignals)) {
            return errorMap(500, "Unexpected results format for simulation " + simId);
        }

        List<String> requestedSignals = null;
        if (bodyMap.get("signals") instanceof List<?> reqList && !reqList.isEmpty()) {
            requestedSignals = new ArrayList<>();
            for (Object o : reqList) {
                requestedSignals.add(String.valueOf(o));
            }
        }
        Double tStart = firstDouble(bodyMap, "t_start", "tStart");
        Double tEnd = firstDouble(bodyMap, "t_end", "tEnd");
        int maxPoints = 200;
        Object mpObj = bodyMap.get("max_points") != null ? bodyMap.get("max_points") : bodyMap.get("maxPoints");
        if (mpObj instanceof Number n && n.intValue() > 0) {
            maxPoints = Math.min(n.intValue(), 5000);
        }

        double[] timeArr = toDoubleArray(rawSignals.get("time"));
        boolean hasTime = timeArr.length > 0;
        int startIdx = 0;
        int endIdx = hasTime ? timeArr.length : -1;
        if (hasTime) {
            if (tStart != null) {
                while (startIdx < timeArr.length && timeArr[startIdx] < tStart) startIdx++;
            }
            if (tEnd != null) {
                endIdx = startIdx;
                while (endIdx < timeArr.length && timeArr[endIdx] <= tEnd) endIdx++;
            }
        }

        int sliceLen = hasTime && endIdx >= startIdx ? endIdx - startIdx : 0;
        int[] indices = sampleIndices(startIdx, sliceLen, maxPoints);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        if (hasTime) {
            out.put("time", sliceArray(timeArr, indices));
        }

        Map<String, double[]> slicedSignals = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawSignals.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if ("time".equals(key)) continue;
            if (requestedSignals != null && !requestedSignals.contains(key)) continue;
            double[] arr = toDoubleArray(entry.getValue());
            if (arr.length == 0) continue;
            if (!hasTime) {
                int[] fallback = sampleIndices(0, arr.length, maxPoints);
                slicedSignals.put(key, sliceArray(arr, fallback));
            } else {
                slicedSignals.put(key, sliceArray(arr, indices));
            }
        }
        out.put("signals", slicedSignals);
        out.put("sample_count", hasTime ? indices.length : (slicedSignals.isEmpty() ? 0 : slicedSignals.values().iterator().next().length));
        return out;
    }

    private Map<String, Object> executeDebugBreakpoints(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = requireSimId(bodyMap, "debug_breakpoints");
        Object bp = bodyMap.get("breakpoints");
        if (!(bp instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("payload.breakpoints map is required for debug_breakpoints");
        }
        HttpResult res = send("POST", baseUrl + "/simulations/" + enc(simId) + "/debug/breakpoints", bp);
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        out.put("operation", "debug_breakpoints");
        out.put("response", parseJson(res.body()));
        return out;
    }

    private Map<String, Object> executeDebugStep(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = requireSimId(bodyMap, "debug_step");
        HttpResult res = send("POST", baseUrl + "/simulations/" + enc(simId) + "/debug/step", Map.of());
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        // Poll briefly (up to 5s) until the step lands on paused or simulation finishes
        long deadline = System.currentTimeMillis() + 5_000L;
        Object debugState = Map.of();
        boolean settled = false;
        while (System.currentTimeMillis() < deadline) {
            long sleepRem = deadline - System.currentTimeMillis();
            if (sleepRem <= 0L) {
                break;
            }
            try {
                Thread.sleep(Math.min(50L, sleepRem));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return errorMap(500, "Interrupted while waiting for debug step on " + simId);
            }
            long remAfterSleep = deadline - System.currentTimeMillis();
            if (remAfterSleep <= 0L) {
                break;
            }
            HttpResult dbgRes = send("GET", baseUrl + "/simulations/" + enc(simId) + "/debug/state", null,
                    Duration.ofMillis(Math.min(REQUEST_TIMEOUT.toMillis(), Math.max(1L, remAfterSleep))));
            if (dbgRes.ok()) {
                debugState = parseJson(dbgRes.body());
                if (debugState instanceof Map<?, ?> dm && Boolean.TRUE.equals(dm.get("paused"))) {
                    settled = true;
                    break;
                }
            }
            long remForSt = deadline - System.currentTimeMillis();
            if (remForSt <= 0L) {
                break;
            }
            HttpResult stRes = send("GET", baseUrl + "/simulations/" + enc(simId), null,
                    Duration.ofMillis(Math.min(REQUEST_TIMEOUT.toMillis(), Math.max(1L, remForSt))));
            if (stRes.ok() && parseJson(stRes.body()) instanceof Map<?, ?> sm) {
                String st = String.valueOf(sm.get("status"));
                if ("COMPLETED".equalsIgnoreCase(st)
                        || "TIMED_OUT".equalsIgnoreCase(st)
                        || "FAILED".equalsIgnoreCase(st)) {
                    settled = true;
                    break;
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", settled ? "SUCCESS" : "TIMEOUT");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        out.put("operation", "debug_step");
        out.put("debug_state", debugState);
        return out;
    }

    private Map<String, Object> executeDebugResume(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = requireSimId(bodyMap, "debug_resume");
        HttpResult res = send("POST", baseUrl + "/simulations/" + enc(simId) + "/debug/resume", Map.of());
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        out.put("operation", "debug_resume");
        return out;
    }

    private Map<String, Object> executeDebugState(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        String simId = requireSimId(bodyMap, "debug_state");
        HttpResult res = send("GET", baseUrl + "/simulations/" + enc(simId) + "/debug/state", null);
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", simId);
        out.put("operation", "debug_state");
        out.put("debug_state", parseJson(res.body()));
        return out;
    }

    private Map<String, Object> executeAnalyzeFft(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        Map<String, Object> req = buildAnalysisRequest(bodyMap, "analyze_fft");
        int harmonics = 10;
        Object hObj = bodyMap.get("harmonics");
        if (hObj instanceof Number n && n.intValue() > 0) {
            harmonics = Math.min(n.intValue(), 500);
        }
        HttpResult res = send("POST", baseUrl + "/analysis/fourier?harmonics=" + harmonics, req);
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", req.get("simulationId"));
        out.put("signal", req.get("signalName"));
        out.put("harmonics", harmonics);
        out.put("operation", "analyze_fft");
        out.put("response", parseJson(res.body()));
        return out;
    }

    private Map<String, Object> executeAnalyzeMetrics(String baseUrl, String circuitId, Map<String, Object> bodyMap) {
        Map<String, Object> req = buildAnalysisRequest(bodyMap, "analyze_metrics");
        HttpResult res = send("POST", baseUrl + "/analysis/characteristics", req);
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("simulation_id", req.get("simulationId"));
        out.put("signal", req.get("signalName"));
        out.put("operation", "analyze_metrics");
        out.put("response", parseJson(res.body()));
        return out;
    }

    private static Map<String, Object> buildAnalysisRequest(Map<String, Object> bodyMap, String opName) {
        String simId = requireSimId(bodyMap, opName);
        String signal = strOrNull(bodyMap, "signal");
        if (signal == null || signal.isBlank()) signal = strOrNull(bodyMap, "signal_name");
        if (signal == null || signal.isBlank()) signal = strOrNull(bodyMap, "signalName");
        if (signal == null || signal.isBlank()) {
            throw new IllegalArgumentException("payload.signal (or signalName) is required for " + opName);
        }
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("simulationId", simId);
        req.put("signalName", signal);
        Double tStart = firstDouble(bodyMap, "t_start", "startTime", "start_time", "tStart");
        Double tEnd = firstDouble(bodyMap, "t_end", "endTime", "end_time", "tEnd");
        if (tStart != null) req.put("startTime", tStart);
        if (tEnd != null) req.put("endTime", tEnd);
        return req;
    }

    private static String requireSimId(Map<String, Object> bodyMap, String opName) {
        String simId = strOrNull(bodyMap, "simulation_id");
        if (simId == null || simId.isBlank()) simId = strOrNull(bodyMap, "simulationId");
        if (simId == null || simId.isBlank()) {
            throw new IllegalArgumentException("payload.simulation_id is required for " + opName);
        }
        return simId;
    }

    private static Map<String, Object> normalizeSimSettingsBody(Map<String, Object> bodyMap) {
        Map<String, Object> req = new LinkedHashMap<>();
        Double dt = firstDouble(bodyMap, "timeStep", "time_step", "dt");
        Double dur = firstDouble(bodyMap, "duration", "simulation_time", "t_end");
        String solver = strOrNull(bodyMap, "solverType");
        if (solver == null) solver = strOrNull(bodyMap, "solver_type");
        if (solver == null) solver = strOrNull(bodyMap, "solver");
        if (dt != null) req.put("timeStep", dt);
        if (dur != null) req.put("duration", dur);
        if (solver != null && !solver.isBlank()) req.put("solverType", solver);
        return req;
    }

    private static Map<String, Object> lockedMap(String circuitId, String op) {
        Map<String, Object> locked = new LinkedHashMap<>();
        locked.put("status", "LOCKED");
        locked.put("locked", true);
        locked.put("circuit_id", circuitId);
        locked.put("operation", op);
        locked.put("message", "AI edits are paused by the user in GeckoCIRCUITS GUI (Esc / Pause AI).");
        return locked;
    }

    private static Map<String, Object> findComponentParameters(Object modelObj, String componentName) {
        if (!(modelObj instanceof Map<?, ?> modelMap) || !(modelMap.get("components") instanceof List<?> comps)) {
            return null;
        }
        for (Object item : comps) {
            if (item instanceof Map<?, ?> cm && componentName.equals(String.valueOf(cm.get("name")))) {
                return cm.get("parameters") instanceof Map<?, ?> pm ? toStringKeyMap(pm) : new LinkedHashMap<>();
            }
        }
        return null;
    }

    private static Map<String, Object> parseBlockConfigMap(Object raw) {
        if (raw instanceof Map<?, ?> m) {
            return toStringKeyMap(m);
        }
        if (raw instanceof String s && !s.isBlank()) {
            Object parsed = parseJson(s);
            if (parsed instanceof Map<?, ?> m) {
                return toStringKeyMap(m);
            }
        }
        return new LinkedHashMap<>();
    }

    private static List<Map<String, Object>> extractTaskList(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    out.add(toStringKeyMap(m));
                }
            }
        }
        return out;
    }

    private static Map<String, Object> normalizeTaskDefaults(Map<String, Object> t) {
        Map<String, Object> out = new LinkedHashMap<>(t);
        out.putIfAbsent("name", "step");
        out.putIfAbsent("triggerMode", "EVERY_STEP");
        out.putIfAbsent("freqHz", 0);
        out.putIfAbsent("phaseOffsetSec", 0);
        out.putIfAbsent("triggerPin", 0);
        out.putIfAbsent("triggerSignal", "");
        out.putIfAbsent("edgeMode", "RISING");
        out.putIfAbsent("threshold", 0.5);
        out.putIfAbsent("pwmBlock", "");
        out.putIfAbsent("pwmEvent", "VALLEY");
        out.putIfAbsent("pwmPhase", 0);
        out.putIfAbsent("divider", 1);
        out.putIfAbsent("parentTask", "");
        out.putIfAbsent("pipelineDelay", 0);
        out.putIfAbsent("code", "");
        return out;
    }

    private static Map<String, Object> computeStats(List<?> values) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double sumSq = 0.0;
        double last = 0.0;
        int n = 0;
        for (Object o : values) {
            if (o instanceof Number num) {
                double v = num.doubleValue();
                if (v < min) min = v;
                if (v > max) max = v;
                sumSq += v * v;
                last = v;
                n++;
            }
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("sample_count", n);
        if (n > 0) {
            stats.put("min", min);
            stats.put("max", max);
            stats.put("rms", Math.sqrt(sumSq / n));
            stats.put("final", last);
        }
        return stats;
    }

    private static Double firstDouble(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object v = map.get(key);
            if (v instanceof Number n) return n.doubleValue();
            if (v instanceof String s && !s.isBlank()) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException e) {
                    System.getLogger(LiveBridgeClient.class.getName()).log(
                            System.Logger.Level.DEBUG,
                            () -> "Ignoring non-numeric live stat '" + key + "': " + s,
                            e);
                }
            }
        }
        return null;
    }

    private static double[] toDoubleArray(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return new double[0];
        }
        double[] out = new double[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            out[i] = o instanceof Number n ? n.doubleValue() : 0.0;
        }
        return out;
    }

    private static int[] sampleIndices(int startIdx, int length, int maxPoints) {
        if (length <= 0) {
            return new int[0];
        }
        if (maxPoints <= 1) {
            return new int[]{startIdx};
        }
        if (length <= maxPoints) {
            int[] idx = new int[length];
            for (int i = 0; i < length; i++) idx[i] = startIdx + i;
            return idx;
        }
        int[] idx = new int[maxPoints];
        double step = (double) (length - 1) / (maxPoints - 1);
        for (int i = 0; i < maxPoints; i++) {
            idx[i] = startIdx + (int) Math.round(i * step);
        }
        return idx;
    }

    private static double[] sliceArray(double[] src, int[] indices) {
        double[] out = new double[indices.length];
        for (int i = 0; i < indices.length; i++) {
            int idx = indices[i];
            out[i] = (idx >= 0 && idx < src.length) ? src[idx] : 0.0;
        }
        return out;
    }

    private record HttpResult(int status, String body) {
        boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private HttpResult send(String method, String url, Object jsonBody) {
        return send(method, url, jsonBody, REQUEST_TIMEOUT);
    }

    private HttpResult send(String method, String url, Object jsonBody, Duration timeout) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(timeout)
                    .header(HEADER_CLIENT, CLIENT_VALUE)
                    .header("Accept", "application/json");
            if (jsonBody != null) {
                String text = JSON.writeValueAsString(jsonBody);
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8));
            } else if ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else if ("DELETE".equals(method)) {
                builder.DELETE();
            } else {
                builder.GET();
            }
            HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new HttpResult(resp.statusCode(), resp.body() != null ? resp.body() : "");
        } catch (Exception e) {
            return new HttpResult(0, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private static List<?> extractCircuitList(Object parsed) {
        if (parsed instanceof List<?> list) {
            return list;
        }
        if (parsed instanceof Map<?, ?> m && m.get("circuits") instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    private static Object parseJson(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try {
            return JSON.readValue(text, new TypeReference<Object>() {});
        } catch (Exception e) {
            return text;
        }
    }

    private static Map<String, Object> errorMap(int status, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "ERROR");
        out.put("http_status", status);
        out.put("message", message);
        return out;
    }

    private static Map<String, Object> toStringKeyMap(Map<?, ?> raw) {
        Map<String, Object> copy = new LinkedHashMap<>();
        raw.forEach((k, v) -> copy.put(String.valueOf(k), v));
        return copy;
    }

    private static String requireField(Map<String, Object> args, Map<String, Object> body, String argKey, String bodyKey) {
        String val = strOrNull(args, argKey);
        if (val == null || val.isBlank()) {
            val = strOrNull(body, bodyKey);
        }
        if (val == null || val.isBlank()) {
            throw new IllegalArgumentException(argKey + " (or payload." + bodyKey + ") is required");
        }
        return val;
    }

    private static int requireIndex(Map<String, Object> args, Map<String, Object> body) {
        Object val = args.get("index") != null ? args.get("index") : body.get("index");
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s && !s.isBlank()) return Integer.parseInt(s);
        throw new IllegalArgumentException("wire index (index or payload.index) is required");
    }

    private static String strOrNull(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v != null ? String.valueOf(v) : null;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String enc(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
