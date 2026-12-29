package gecko.mcp;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests {@link LiveBridgeClient} against an embedded JDK HTTP server including
 * {@code X-Gecko-Client: mcp} propagation and HTTP 423 human-priority lockout handling.
 */
class LiveBridgeClientTest {

    @Test
    void listsCircuitsSendsMcpHeaderAndHandles423Lock() throws Exception {
        AtomicBoolean locked = new AtomicBoolean(false);
        AtomicReference<String> seenClientHeader = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/circuits", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            seenClientHeader.set(exchange.getRequestHeaders().getFirst("X-Gecko-Client"));

            String body;
            int status = 200;
            if ("GET".equals(method) && path.equals("/api/v1/circuits")) {
                body = "{\"circuits\":[{\"circuitId\":\"c1\",\"filename\":\"buck.ipes\"}]}";
            } else if ("GET".equals(method) && path.equals("/api/v1/circuits/c1/ai-lock")) {
                body = "{\"circuitId\":\"c1\",\"locked\":" + locked.get() + "}";
            } else if ("POST".equals(method) && path.equals("/api/v1/circuits/c1/components")) {
                if (locked.get()) {
                    status = 423;
                    body = "{\"message\":\"locked\"}";
                } else {
                    status = 201;
                    body = "{\"circuitId\":\"c1\",\"modelVersion\":2,\"operation\":\"createComponent\"}";
                }
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);

            Map<String, Object> listed = client.listCircuits(null);
            assertEquals("CONNECTED", listed.get("status"));
            assertEquals(1, listed.get("count"));

            Map<String, Object> okEdit = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "create_component",
                    "payload", Map.of("family", "LK", "type", 1, "x", 10, "y", 10)));
            assertEquals("SUCCESS", okEdit.get("status"));
            assertEquals("mcp", seenClientHeader.get());

            locked.set(true);
            Map<String, Object> lockedEdit = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "create_component",
                    "payload", Map.of("family", "LK", "type", 1, "x", 12, "y", 10)));
            assertEquals("LOCKED", lockedEdit.get("status"));
            assertEquals(Boolean.TRUE, lockedEdit.get("locked"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void supportsActiveAliasPatchScriptSimSettingsSimulateAndGetWaveforms() throws Exception {
        AtomicReference<String> lastPatchBody = new AtomicReference<>("");
        AtomicReference<String> lastSimSettingsBody = new AtomicReference<>("");
        AtomicInteger pollCount = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/circuits", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

            String body;
            int status = 200;
            if ("GET".equals(method) && path.equals("/api/v1/circuits")) {
                body = "{\"circuits\":["
                        + "{\"circuitId\":\"c-old\",\"filename\":\"a.ipes\",\"active\":false},"
                        + "{\"circuitId\":\"c-active\",\"filename\":\"b.ipes\",\"active\":true}]}";
            } else if ("GET".equals(method) && path.endsWith("/ai-lock")) {
                body = "{\"locked\":false}";
            } else if ("GET".equals(method) && path.equals("/api/v1/circuits/c-active/model")) {
                String existingCfg = "{\\\"inputPins\\\":[{\\\"alias\\\":\\\"u\\\",\\\"immediate\\\":false}],"
                        + "\\\"outputPins\\\":[{\\\"alias\\\":\\\"y\\\",\\\"immediate\\\":false}],"
                        + "\\\"tasks\\\":[{\\\"name\\\":\\\"sm\\\",\\\"triggerMode\\\":\\\"FIXED_FREQ\\\",\\\"freqHz\\\":100,\\\"code\\\":\\\"out.y=0;\\\"},"
                        + "{\\\"name\\\":\\\"old_task\\\",\\\"triggerMode\\\":\\\"EVERY_STEP\\\",\\\"code\\\":\\\"out.y=1;\\\"}],"
                        + "\\\"boxHalfWidth\\\":3,\\\"headerPath\\\":\\\"\\\",\\\"headerAutoSync\\\":false}";
                body = "{\"circuitId\":\"c-active\",\"components\":[{\"name\":\"CTRL_MCU\",\"type\":1016,"
                        + "\"parameters\":{\"blockConfig\":\"" + existingCfg + "\"}}]}";
            } else if ("PATCH".equals(method) && path.equals("/api/v1/circuits/c-active/components/CTRL_MCU")) {
                lastPatchBody.set(reqBody);
                body = "{\"circuitId\":\"c-active\",\"modelVersion\":5,\"operation\":\"patchComponent\","
                        + "\"compileError\":\"Unknown function 'typo' at line 1\"}";
            } else if ("PATCH".equals(method) && path.equals("/api/v1/circuits/c-active/sim-settings")) {
                lastSimSettingsBody.set(reqBody);
                body = "{\"circuitId\":\"c-active\",\"modelVersion\":6,\"operation\":\"patchSimSettings\"}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.createContext("/api/v1/simulations", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String body;
            int status = 200;
            if ("POST".equals(method) && path.equals("/api/v1/simulations")) {
                status = 201;
                body = "{\"simulationId\":\"sim-1\",\"status\":\"PENDING\"}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/sim-1")) {
                int n = pollCount.incrementAndGet();
                body = n >= 1
                        ? "{\"simulationId\":\"sim-1\",\"status\":\"COMPLETED\"}"
                        : "{\"simulationId\":\"sim-1\",\"status\":\"RUNNING\"}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/sim-1/results")) {
                body = "{\"time\":[0.0,0.01,0.02,0.03,0.04],"
                        + "\"i_u\":[0.0,1.0,2.0,1.0,0.0],"
                        + "\"v_dc\":[300.0,310.0,320.0,320.0,320.0]}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);

            // 1. patch_script via circuit_id="active"
            Map<String, Object> ps = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "patch_script",
                    "component_name", "CTRL_MCU",
                    "payload", Map.of(
                            "static_code", "double twice(double v) { return 2.0 * v; }",
                            "upsert_task", Map.of("name", "sm", "code", "out.y = twice(in.u);"),
                            "remove_task", "old_task")));
            assertEquals("SUCCESS", ps.get("status"));
            assertEquals("c-active", ps.get("circuit_id"));
            assertEquals("Unknown function 'typo' at line 1", ps.get("compile_error"));
            assertTrue(lastPatchBody.get().contains("twice"));
            assertFalse(lastPatchBody.get().contains("old_task"));

            // 2. patch_sim_settings
            Map<String, Object> ss = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "patch_sim_settings",
                    "payload", Map.of("dt", 1.0e-6, "t_end", 0.2)));
            assertEquals("SUCCESS", ss.get("status"));
            assertTrue(lastSimSettingsBody.get().contains("\"timeStep\":1.0E-6")
                    || lastSimSettingsBody.get().contains("\"timeStep\":1e-6")
                    || lastSimSettingsBody.get().contains("timeStep"));
            assertTrue(lastSimSettingsBody.get().contains("duration"));

            // 3. simulate
            Map<String, Object> sim = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "simulate",
                    "payload", Map.of("simulation_time", 0.04, "time_step", 0.01)));
            assertEquals("SUCCESS", sim.get("status"));
            assertEquals("sim-1", sim.get("simulation_id"));
            assertTrue(sim.get("metrics") instanceof Map<?, ?>);

            // 4. get_waveforms with slice + signal filter
            Map<String, Object> wf = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "get_waveforms",
                    "payload", Map.of(
                            "simulation_id", "sim-1",
                            "signals", List.of("i_u"),
                            "t_start", 0.01,
                            "t_end", 0.03,
                            "max_points", 10)));
            assertEquals("SUCCESS", wf.get("status"));
            assertEquals(3, wf.get("sample_count"));
            Map<?, ?> sigs = (Map<?, ?>) wf.get("signals");
            assertTrue(sigs.containsKey("i_u"));
            assertFalse(sigs.containsKey("v_dc"));
            assertArrayEquals(new double[]{1.0, 2.0, 1.0}, (double[]) sigs.get("i_u"), 1e-12);

            // 5. get_waveforms out-of-range time window returns empty arrays (no full-signal fallback)
            Map<String, Object> emptyWf = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "get_waveforms",
                    "payload", Map.of(
                            "simulation_id", "sim-1",
                            "signals", List.of("i_u"),
                            "t_start", 10.0,
                            "t_end", 20.0,
                            "max_points", 10)));
            assertEquals("SUCCESS", emptyWf.get("status"));
            assertEquals(0, emptyWf.get("sample_count"));
            assertEquals(0, ((double[]) emptyWf.get("time")).length);
            assertEquals(0, ((double[]) ((Map<?, ?>) emptyWf.get("signals")).get("i_u")).length);

            // 6. get_waveforms with max_points == 1 returns 1 sample cleanly
            Map<String, Object> onePtWf = client.executeLiveEdit(Map.of(
                    "circuit_id", "active",
                    "operation", "get_waveforms",
                    "payload", Map.of(
                            "simulation_id", "sim-1",
                            "signals", List.of("i_u"),
                            "max_points", 1)));
            assertEquals("SUCCESS", onePtWf.get("status"));
            assertEquals(1, onePtWf.get("sample_count"));
            assertEquals(1, ((double[]) ((Map<?, ?>) onePtWf.get("signals")).get("i_u")).length);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void patchScriptSeedsLegacySourceCodeWhenBlockConfigMissing() throws Exception {
        AtomicReference<String> lastPatchBody = new AtomicReference<>("");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/circuits", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String body;
            int status = 200;
            if ("GET".equals(method) && path.equals("/api/v1/circuits/leg/model")) {
                body = "{\"circuitId\":\"leg\",\"components\":[{\"name\":\"MCU\",\"type\":1016,"
                        + "\"parameters\":{\"sourceCode\":\"yOUT[0] = xIN[0] * 2.0;\"}}]}";
            } else if ("GET".equals(method) && path.equals("/api/v1/circuits/leg-empty/model")) {
                body = "{\"circuitId\":\"leg-empty\",\"components\":[{\"name\":\"MCU\",\"type\":1016,"
                        + "\"parameters\":{\"sourceCode\":\"yOUT[0] = xIN[0] * 3.0;\","
                        + "\"blockConfig\":\"{\\\"tasks\\\":[]}\"}}]}";
            } else if ("PATCH".equals(method) && path.equals("/api/v1/circuits/leg/components/MCU")) {
                lastPatchBody.set(reqBody);
                body = "{\"circuitId\":\"leg\",\"modelVersion\":2,\"operation\":\"patchComponent\"}";
            } else if ("PATCH".equals(method) && path.equals("/api/v1/circuits/leg-empty/components/MCU")) {
                lastPatchBody.set(reqBody);
                body = "{\"circuitId\":\"leg-empty\",\"modelVersion\":2,\"operation\":\"patchComponent\"}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);
            Map<String, Object> res = client.executeLiveEdit(Map.of(
                    "circuit_id", "leg",
                    "operation", "patch_script",
                    "component_name", "MCU",
                    "payload", Map.of("upsert_task", Map.of("name", "extra", "code", "out.y = 0;"))));
            assertEquals("SUCCESS", res.get("status"));
            assertTrue(lastPatchBody.get().contains("yOUT[0] = xIN[0] * 2.0;"),
                    "legacy sourceCode must be preserved as a seeded task");
            assertTrue(lastPatchBody.get().contains("extra"));

            Map<String, Object> resEmpty = client.executeLiveEdit(Map.of(
                    "circuit_id", "leg-empty",
                    "operation", "patch_script",
                    "component_name", "MCU",
                    "payload", Map.of("upsert_task", Map.of("name", "extra", "code", "out.y = 0;"))));
            assertEquals("SUCCESS", resEmpty.get("status"));
            assertTrue(lastPatchBody.get().contains("yOUT[0] = xIN[0] * 3.0;"),
                    "legacy sourceCode must also be preserved when blockConfig.tasks is empty");
            assertTrue(lastPatchBody.get().contains("extra"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void supportsDebugAndSignalAnalysisOperations() throws Exception {
        AtomicBoolean paused = new AtomicBoolean(true);
        AtomicReference<String> lastBpBody = new AtomicReference<>("");
        AtomicReference<String> lastFourierQuery = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/simulations", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String body;
            int status = 200;
            if ("POST".equals(method) && path.equals("/api/v1/simulations")) {
                status = 201;
                body = "{\"simulationId\":\"dbg-1\",\"status\":\"RUNNING\"}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/dbg-1")) {
                body = "{\"simulationId\":\"dbg-1\",\"status\":\"" + (paused.get() ? "RUNNING" : "COMPLETED") + "\"}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/dbg-1/debug/state")) {
                body = "{\"paused\":" + paused.get() + ",\"pause\":{\"block\":\"CTRL_MCU\",\"line\":12,\"variables\":{\"i_q\":1.2}}}";
            } else if ("POST".equals(method) && path.equals("/api/v1/simulations/dbg-1/debug/breakpoints")) {
                lastBpBody.set(reqBody);
                body = "{\"status\":\"ok\"}";
            } else if ("POST".equals(method) && path.equals("/api/v1/simulations/dbg-1/debug/step")) {
                paused.set(true);
                body = "{}";
            } else if ("POST".equals(method) && path.equals("/api/v1/simulations/dbg-1/debug/resume")) {
                paused.set(false);
                body = "{}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.createContext("/api/v1/analysis", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            String body;
            int status = 200;
            if (path.equals("/api/v1/analysis/fourier")) {
                lastFourierQuery.set(query != null ? query : "");
                body = "{\"harmonics\":12,\"cn\":[0.0,1.21,0.02]}";
            } else if (path.equals("/api/v1/analysis/characteristics")) {
                body = "{\"rms\":0.866,\"thd\":0.05,\"min\":-1.26,\"max\":1.26}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);

            // simulate with breakpoints stops cleanly in PAUSED state
            Map<String, Object> sim = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "simulate",
                    "payload", Map.of("breakpoints", Map.of("CTRL_MCU", List.of(12)))));
            assertEquals("PAUSED", sim.get("status"));
            assertEquals("dbg-1", sim.get("simulation_id"));
            assertTrue(sim.get("debug_state") instanceof Map<?, ?>);

            // debug_breakpoints
            Map<String, Object> bp = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "debug_breakpoints",
                    "payload", Map.of("simulation_id", "dbg-1", "breakpoints", Map.of("CTRL_MCU", List.of(15)))));
            assertEquals("SUCCESS", bp.get("status"));
            assertTrue(lastBpBody.get().contains("15"));

            // debug_step & debug_state
            Map<String, Object> step = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "debug_step",
                    "payload", Map.of("simulation_id", "dbg-1")));
            assertEquals("SUCCESS", step.get("status"));
            assertTrue(step.get("debug_state") instanceof Map<?, ?>);

            Map<String, Object> state = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "debug_state",
                    "payload", Map.of("simulation_id", "dbg-1")));
            assertEquals("SUCCESS", state.get("status"));

            // debug_resume
            Map<String, Object> resume = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "debug_resume",
                    "payload", Map.of("simulation_id", "dbg-1")));
            assertEquals("SUCCESS", resume.get("status"));
            assertFalse(paused.get());

            // analyze_fft
            Map<String, Object> fft = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "analyze_fft",
                    "payload", Map.of("simulation_id", "dbg-1", "signal", "i_u", "harmonics", 12, "t_start", 0.03, "t_end", 0.15)));
            assertEquals("SUCCESS", fft.get("status"));
            assertEquals("harmonics=12", lastFourierQuery.get());

            // analyze_metrics
            Map<String, Object> metrics = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "analyze_metrics",
                    "payload", Map.of("simulation_id", "dbg-1", "signal", "i_u", "t_start", 0.03, "t_end", 0.15)));
            assertEquals("SUCCESS", metrics.get("status"));
            assertEquals(0.866, ((Number) ((Map<?, ?>) metrics.get("response")).get("rms")).doubleValue(), 1e-6);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void forwardsSimulateOptionsAndCallsContinueSimulation() throws Exception {
        AtomicReference<String> lastSubmitBody = new AtomicReference<>("");
        AtomicReference<String> lastContinueBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/simulations", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String body;
            int status = 200;
            if ("POST".equals(method) && path.equals("/api/v1/simulations")) {
                lastSubmitBody.set(reqBody);
                status = 201;
                body = "{\"simulationId\":\"ext-1\",\"status\":\"COMPLETED\"}";
            } else if ("POST".equals(method) && path.equals("/api/v1/simulations/ext-1/continue")) {
                lastContinueBody.set(reqBody);
                body = "{\"simulationId\":\"ext-1\",\"status\":\"COMPLETED\"}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/ext-1/results")) {
                body = "{\"time\":[0.0,0.01,0.02],\"i_u\":[0.0,1.0,2.0]}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);
            Map<String, Object> sim = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "simulate",
                    "payload", Map.of(
                            "duration", 0.02,
                            "dt", 1e-6,
                            "max_points", 200000,
                            "record_start_time", 0.01,
                            "timeout_seconds", 30)));
            assertEquals("SUCCESS", sim.get("status"));
            assertTrue(lastSubmitBody.get().contains("\"maxPoints\":200000"));
            assertTrue(lastSubmitBody.get().contains("\"recordStartTime\":0.01"));
            assertTrue(lastSubmitBody.get().contains("\"timeoutSeconds\":30"));

            Map<String, Object> cont = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "continue_simulation",
                    "payload", Map.of(
                            "simulation_id", "ext-1",
                            "additional_time", 0.05,
                            "timeout_seconds", 15,
                            "breakpoints", Map.of("CTRL_MCU", List.of(12, 24)))));
            assertEquals("SUCCESS", cont.get("status"));
            assertTrue(lastContinueBody.get().contains("\"additionalTime\":0.05"));
            assertTrue(lastContinueBody.get().contains("\"timeoutSeconds\":15"));
            assertTrue(lastContinueBody.get().contains("\"breakpoints\":{\"CTRL_MCU\":[12,24]}"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void stopsPollingOnTimedOutAndAllowsResumeWithoutAdditionalTime() throws Exception {
        AtomicReference<String> lastContinueBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/simulations", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String body;
            int status = 200;
            if ("POST".equals(method) && path.equals("/api/v1/simulations")) {
                status = 201;
                body = "{\"simulationId\":\"to-1\",\"status\":\"TIMED_OUT\","
                        + "\"canContinue\":true,\"simulatedTime\":0.001,\"targetTime\":0.004,"
                        + "\"warnings\":[\"Paused at timeout\"]}";
            } else if ("POST".equals(method) && path.equals("/api/v1/simulations/to-1/continue")) {
                lastContinueBody.set(reqBody);
                body = "{\"simulationId\":\"to-1\",\"status\":\"COMPLETED\","
                        + "\"canContinue\":true,\"simulatedTime\":0.004,\"targetTime\":0.004}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/to-1/results")) {
                body = "{\"time\":[0.0,0.001],\"uOut\":[0.0,6.32]}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);
            Map<String, Object> sim = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "simulate",
                    "payload", Map.of("duration", 0.004, "dt", 1e-5)));
            assertEquals("TIMED_OUT", sim.get("status"));
            assertEquals(Boolean.TRUE, sim.get("can_continue"));
            assertEquals(0.001, ((Number) sim.get("simulated_time")).doubleValue(), 1e-12);
            assertEquals(0.004, ((Number) sim.get("target_time")).doubleValue(), 1e-12);

            Map<String, Object> resumed = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "continue_simulation",
                    "payload", Map.of("simulation_id", "to-1")));
            assertEquals("SUCCESS", resumed.get("status"));
            assertFalse(lastContinueBody.get().contains("additionalTime"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void executeDebugStepSettlesOnTimedOut() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port + "/api/v1";

        server.createContext("/api/v1/simulations", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String body;
            int status = 200;
            if ("POST".equals(method) && path.equals("/api/v1/simulations/dbg-to/debug/step")) {
                body = "{\"ok\":true}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/dbg-to/debug/state")) {
                body = "{\"paused\":false}";
            } else if ("GET".equals(method) && path.equals("/api/v1/simulations/dbg-to")) {
                body = "{\"simulationId\":\"dbg-to\",\"status\":\"TIMED_OUT\"}";
            } else {
                status = 404;
                body = "{}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.start();
        try {
            LiveBridgeClient client = new LiveBridgeClient(HttpClient.newHttpClient(), baseUrl);
            long start = System.currentTimeMillis();
            Map<String, Object> res = client.executeLiveEdit(Map.of(
                    "circuit_id", "c1",
                    "operation", "debug_step",
                    "payload", Map.of("simulation_id", "dbg-to")));
            long elapsed = System.currentTimeMillis() - start;
            assertEquals("SUCCESS", res.get("status"));
            assertTrue(elapsed < 5_000L, "Expected debug_step to settle immediately on TIMED_OUT, took " + elapsed + "ms");
        } finally {
            server.stop(0);
        }
    }
}
