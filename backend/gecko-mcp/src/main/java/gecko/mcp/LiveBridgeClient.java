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
        String op = strOrNull(args, "operation");
        if (op == null || op.isBlank()) {
            throw new IllegalArgumentException("operation is required");
        }

        String cidEnc = enc(circuitId);
        Object payload = args.get("payload");
        Map<String, Object> bodyMap = payload instanceof Map<?, ?> pm ? toStringKeyMap(pm) : Map.of();

        HttpResult res = switch (op.toLowerCase(Locale.ROOT)) {
            case "get_model" -> send("GET", baseUrl + "/circuits/" + cidEnc + "/model", null);
            case "get_ai_lock" -> send("GET", baseUrl + "/circuits/" + cidEnc + "/ai-lock", null);
            case "create_component" -> send("POST", baseUrl + "/circuits/" + cidEnc + "/components", bodyMap);
            case "patch_component" -> {
                String name = requireField(args, bodyMap, "component_name", "name");
                Map<String, Object> patchBody = new LinkedHashMap<>(bodyMap);
                patchBody.remove("name");
                yield send("PATCH", baseUrl + "/circuits/" + cidEnc + "/components/" + enc(name), patchBody);
            }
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
            Map<String, Object> locked = new LinkedHashMap<>();
            locked.put("status", "LOCKED");
            locked.put("locked", true);
            locked.put("circuit_id", circuitId);
            locked.put("operation", op);
            locked.put("message", "AI edits are paused by the user in GeckoCIRCUITS GUI (Esc / Pause AI).");
            return locked;
        }
        if (!res.ok()) {
            return errorMap(res.status(), res.body());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("circuit_id", circuitId);
        out.put("operation", op);
        out.put("response", parseJson(res.body()));
        return out;
    }

    private record HttpResult(int status, String body) {
        boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private HttpResult send(String method, String url, Object jsonBody) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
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
