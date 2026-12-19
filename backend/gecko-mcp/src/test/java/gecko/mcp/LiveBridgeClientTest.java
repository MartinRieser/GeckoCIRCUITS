package gecko.mcp;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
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
}
