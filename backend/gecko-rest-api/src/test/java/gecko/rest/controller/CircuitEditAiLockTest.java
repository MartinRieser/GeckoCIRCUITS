package gecko.rest.controller;

import gecko.rest.model.circuit.CircuitChangeMessage;
import gecko.rest.model.circuit.CircuitLoadResponse;
import gecko.rest.model.circuit.ComponentCreateRequest;
import gecko.rest.service.CircuitEditService;
import gecko.rest.service.CircuitFileService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the human-priority AI edit lock endpoints and {@code X-Gecko-Client: mcp} guard.
 */
class CircuitEditAiLockTest {

    private static final String MINIMAL_IPES = """
            version 2013
            dt 1.0E-6
            T_Ende 0.001
            """;

    @Test
    void blocksMcpMutationsWhenLockedAndAllowsGuiEdits() {
        CircuitFileService fileService = new CircuitFileService();
        CircuitEditService editService = new CircuitEditService(fileService);
        CircuitEditController controller = new CircuitEditController(editService);

        String b64 = Base64.getEncoder().encodeToString(MINIMAL_IPES.getBytes(StandardCharsets.UTF_8));
        CircuitLoadResponse loaded = fileService.loadCircuit(b64, "lock_test.ipes");
        assertNotNull(loaded.circuitId());
        String cid = loaded.circuitId();

        assertEquals(false, controller.getAiLock(cid).get("locked"));
        long versionBeforeLock = editService.getEditorModel(cid).modelVersion();

        // Lock AI edits (session metadata only: must NOT bump modelVersion)
        Map<String, Object> lockedResp = controller.setAiLock(cid, Map.of("locked", true));
        assertEquals(true, lockedResp.get("locked"));
        assertEquals(true, controller.getAiLock(cid).get("locked"));
        assertEquals(versionBeforeLock, editService.getEditorModel(cid).modelVersion(),
                "Toggling AI lock must not increment circuit modelVersion");

        // MCP edit must fail with 423 LOCKED
        ComponentCreateRequest createReq = new ComponentCreateRequest("LK", 1, "R_mcp", 10, 10, 502, Map.of("param0", 100.0));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.createComponent(cid, "mcp", createReq));
        assertEquals(HttpStatus.LOCKED, ex.getStatusCode());

        // GUI edit (no X-Gecko-Client: mcp header) must succeed
        ResponseEntity<CircuitChangeMessage> guiResp = controller.createComponent(cid, null, createReq);
        assertEquals(HttpStatus.CREATED, guiResp.getStatusCode());
        assertNotNull(guiResp.getBody());

        // Unlock and verify MCP edit succeeds again without bumping modelVersion for the unlock itself
        long versionBeforeUnlock = editService.getEditorModel(cid).modelVersion();
        controller.setAiLock(cid, Map.of("locked", false));
        assertEquals(versionBeforeUnlock, editService.getEditorModel(cid).modelVersion(),
                "Unlocking AI lock must not increment circuit modelVersion");
        ComponentCreateRequest mcpReq2 = new ComponentCreateRequest("LK", 1, "R_mcp2", 14, 10, 502, Map.of("param0", 200.0));
        ResponseEntity<CircuitChangeMessage> mcpResp = controller.createComponent(cid, "mcp", mcpReq2);
        assertEquals(HttpStatus.CREATED, mcpResp.getStatusCode());
    }
}
