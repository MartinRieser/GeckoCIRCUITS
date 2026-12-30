package gecko.rest.service;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;
import gecko.rest.model.circuit.CatalogResponse;
import gecko.rest.model.circuit.CircuitChangeMessage;
import gecko.rest.model.circuit.ComponentCreateRequest;
import gecko.rest.model.circuit.SimSettingsPatchRequest;
import gecko.rest.model.circuit.ComponentInfo;
import gecko.rest.model.circuit.ComponentPatchRequest;
import gecko.rest.model.circuit.ConnectionCreateRequest;
import gecko.rest.model.circuit.ConnectionPatchRequest;
import gecko.rest.model.circuit.EditorModelResponse;
import gecko.rest.model.circuit.GraphRegisterDto;
import gecko.rest.model.circuit.NodeLabelRequest;
import gecko.rest.model.circuit.WireInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CircuitEditService, using the real CircuitFileService
 * with the .ipes test fixture.
 */
class CircuitEditServiceTest {

    private CircuitFileService circuitFileService;
    private CircuitEditService service;
    private String circuitId;

    @BeforeEach
    void setUp() throws IOException {
        circuitFileService = new CircuitFileService();
        service = new CircuitEditService(circuitFileService);

        byte[] ipes = Files.readAllBytes(Paths.get("src/test/resources/test-circuit.ipes"));
        circuitId = circuitFileService
                .loadCircuit(java.util.Base64.getEncoder().encodeToString(ipes), "test-circuit.ipes")
                .circuitId();
    }

    private CircuitModel model() {
        return circuitFileService.getModel(circuitId);
    }

    private static ComponentInfo payloadComponent(CircuitChangeMessage message) {
        return (ComponentInfo) message.payload();
    }

    private static WireInfo payloadWire(CircuitChangeMessage message) {
        return (WireInfo) message.payload();
    }

    // ========== Create ==========

    @Test
    void createComponent_autoNameAndSnap() {
        CircuitChangeMessage result = service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, null, 100, 50, null, null));

        assertEquals("createComponent", result.operation());
        assertEquals(1, result.modelVersion());
        ComponentInfo info = payloadComponent(result);
        assertEquals(1, info.type());
        assertEquals("LK", info.domain());
        assertNotNull(info.name());
        // coordinates are grid units and stay as provided
        assertArrayEquals(new int[]{100, 50}, info.position());
        assertEquals(503, info.orientation(), "default orientation is NORTH_SOUTH (503)");

        assertTrue(model().getCircuitComponents().stream()
                .anyMatch(c -> c.getName().equals(info.name())));
    }

    @Test
    void createComponent_seedsClassicDefaults() {
        // resistor: classic default 1 kOhm, usable in simulation without manual editing
        CircuitChangeMessage r = service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_def", 16, 16, null, null));
        assertEquals(Map.of("param0", 1000.0, "resistance", 1000.0),
                payloadComponent(r).parameters());
        assertArrayEquals(new double[]{1000.0}, findByName("R_def").getRawParameters(), 1e-12);

        // voltage source: classic layout [0]=401 (DC), [1]=10 V, [2]=50 Hz
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 4, "U_def", 16, 16, null, null));
        CircuitModel.ComponentData source = findByName("U_def");
        assertEquals(401.0, source.getRawParameters()[0], 1e-12);
        assertEquals(10.0, source.getRawParameters()[1], 1e-12);
        assertEquals(50.0, source.getRawParameters()[2], 1e-12);

        // explicit parameters override the defaults
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_ovr", 16, 16, null, Map.of("param0", 47.0)));
        assertArrayEquals(new double[]{47.0}, findByName("R_ovr").getRawParameters(), 1e-12);
    }

    @Test
    void createComponent_customNameAndParameters() {
        CircuitChangeMessage result = service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_test", 32, 32, 502, Map.of("param0", 47.5)));

        ComponentInfo info = payloadComponent(result);
        assertEquals("R_test", info.name());
        assertEquals(502, info.orientation());

        CircuitModel.ComponentData created = findByName("R_test");
        assertArrayEquals(new double[]{47.5}, created.getRawParameters(), 1e-12);
        assertEquals(47.5, created.getParameters().get("param0"));
    }

    @Test
    void createComponent_duplicateCustomName_conflict() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "dup", 16, 16, null, null));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.createComponent(circuitId,
                        new ComponentCreateRequest("LK", 1, "dup", 16, 16, null, null)));
        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void createComponent_invalidInputs() {
        assertThrows(ResponseStatusException.class, () -> service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 999, null, 16, 16, null, null)), "unknown type");
        assertThrows(ResponseStatusException.class, () -> service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 46, null, 16, 16, null, null)), "thermal type in LK family");
        assertThrows(ResponseStatusException.class, () -> service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 101, null, 16, 16, null, null)), "CONTROL not supported");
        assertThrows(ResponseStatusException.class, () -> service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R9", 16, 16, 2, null)), "orientation out of range");
        assertThrows(ResponseStatusException.class, () -> service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R9", 16, 16, null, Map.of("resistance", 10.0))),
                "non-index parameter key");
    }

    @Test
    void createComponent_thermalFamily() {
        CircuitChangeMessage result = service.createComponent(circuitId,
                new ComponentCreateRequest("THERM", 46, "RTH1", 16, 16, null, null));
        assertEquals("THERM", payloadComponent(result).domain());
        assertTrue(model().getThermalComponents().stream()
                .anyMatch(c -> c.getName().equals("RTH1")));
    }

    @Test
    void createComponent_unknownCircuit_404() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.createComponent("no-such", new ComponentCreateRequest("LK", 1, null, 16, 16, null, null)));
        assertEquals(404, ex.getStatusCode().value());
    }

    // ========== Patch ==========

    @Test
    void patchComponent_moveRotateRenameAndParams() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Rp", 32, 32, 503, Map.of("param0", 10.0)));

        CircuitChangeMessage result = service.patchComponent(circuitId, "Rp",
                new ComponentPatchRequest(80, 40, 504, "Rp_new", Map.of("param0", 20.0)));

        ComponentInfo info = payloadComponent(result);
        assertEquals("Rp_new", info.name());
        assertEquals(504, info.orientation());
        assertArrayEquals(new int[]{80, 40}, info.position());

        CircuitModel.ComponentData patched = findByName("Rp_new");
        assertEquals(20.0, patched.getRawParameters()[0], 1e-12);
    }

    @Test
    void patchComponent_renameConflict_409() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "A", 16, 16, null, null));
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "B", 16, 16, null, null));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.patchComponent(circuitId, "A", new ComponentPatchRequest(null, null, null, "B", null)));
        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void thermalComponentsCreateAndPatchLikeLkComponents() {
        // P1 parity: the thermal domain must be editable through the same
        // REST paths as the electrical domain (classic UI parity)
        CircuitChangeMessage created = service.createComponent(circuitId,
                new ComponentCreateRequest("THERM", 46, "RTH1", 20, 40, 503, null));
        assertEquals("createComponent", created.operation());

        CircuitChangeMessage patched = service.patchComponent(circuitId, "RTH1",
                new ComponentPatchRequest(22, 42, null, null, null));
        assertEquals("patchComponent", patched.operation());
    }

    @Test
    void patchComponent_unknown_404() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.patchComponent(circuitId, "ghost", new ComponentPatchRequest(16, 16, null, null, null)));
        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    void patchComponent_moveShiftsWirePointsOnItsTerminals() {
        // LK resistor at (30,30), orientation 503 (NORTH_SOUTH):
        // terminals at (30,28) input and (30,32) output
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Rw", 30, 30, 503, null));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{30, 28}, {20, 28}}, "attached"));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{5, 5}, {6, 6}}, "detached"));

        service.patchComponent(circuitId, "Rw", new ComponentPatchRequest(40, 30, null, null, null));

        assertArrayEquals(new int[][]{{40, 28}, {20, 28}}, wireByLabel("attached").getPoints(),
                "wire point on the input terminal must shift with the component");
        assertArrayEquals(new int[][]{{5, 5}, {6, 6}}, wireByLabel("detached").getPoints(),
                "unrelated wire points must stay untouched");
    }

    @Test
    void patchComponent_moveShiftsAllTerminalsOfMultiInputScope() {
        // regression: the Multi-Scope example's SCOPE.2 has three inputs whose
        // pins are spread perpendicular to the flow direction; moving the scope
        // used to shift only wires sitting on the single center terminal
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1003, "SCOPE.X", 34, 5, 503, null));
        service.setNodeLabel(circuitId, "SCOPE.X",
                new NodeLabelRequest(0, "x", "v_in"));
        service.setNodeLabel(circuitId, "SCOPE.X",
                new NodeLabelRequest(1, "x", "v_out"));
        // pins of a 2-input scope at (34,5), NORTH_SOUTH: (32,4) and (32,6)
        service.createConnection(circuitId,
                new ConnectionCreateRequest("CONTROL", new int[][]{{26, 4}, {32, 4}}, "v_in"));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("CONTROL", new int[][]{{26, 6}, {32, 6}}, "v_out"));

        service.patchComponent(circuitId, "SCOPE.X",
                new ComponentPatchRequest(38, 5, null, null, null));

        assertArrayEquals(new int[][]{{26, 4}, {36, 4}},
                wireByLabel("v_in").getPoints(),
                "upper input wire must follow the spread terminal");
        assertArrayEquals(new int[][]{{26, 6}, {36, 6}},
                wireByLabel("v_out").getPoints(),
                "lower input wire must follow the spread terminal");
    }

    @Test
    void patchComponent_undoRedoRestoresAndReappliesWirePoints() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Ru2", 30, 30, 503, null));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{30, 32}, {30, 40}}, "out"));

        service.patchComponent(circuitId, "Ru2", new ComponentPatchRequest(30, 36, null, null, null));
        assertArrayEquals(new int[][]{{30, 38}, {30, 40}}, wireByLabel("out").getPoints());

        service.undo(circuitId);
        assertArrayEquals(new int[][]{{30, 32}, {30, 40}}, wireByLabel("out").getPoints(),
                "undo must restore the wire point to its pre-move coordinates");

        service.redo(circuitId);
        assertArrayEquals(new int[][]{{30, 38}, {30, 40}}, wireByLabel("out").getPoints(),
                "redo must re-apply the wire shift");
    }

    @Test
    void patchComponent_rotationShiftsWirePointsOnItsTerminals() {
        // LK resistor at (30,30), orientation 503 (NORTH_SOUTH):
        // terminals at (30,28) input and (30,32) output
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_rot", 30, 30, 503, null));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{20, 28}, {30, 28}}, "w_in"));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{30, 32}, {40, 32}}, "w_out"));

        // Rotate to WEST_EAST (502): terminals become (28,30) input and (32,30) output
        service.patchComponent(circuitId, "R_rot", new ComponentPatchRequest(null, null, 502, null, null));

        assertArrayEquals(new int[][]{{20, 28}, {28, 30}}, wireByLabel("w_in").getPoints(),
                "wire on input terminal must follow rotation to (28,30)");
        assertArrayEquals(new int[][]{{32, 30}, {40, 32}}, wireByLabel("w_out").getPoints(),
                "wire on output terminal must follow rotation to (32,30)");

        // Undo restores pre-rotation positions
        service.undo(circuitId);
        assertArrayEquals(new int[][]{{20, 28}, {30, 28}}, wireByLabel("w_in").getPoints(),
                "undo must restore input wire to (30,28)");
        assertArrayEquals(new int[][]{{30, 32}, {40, 32}}, wireByLabel("w_out").getPoints(),
                "undo must restore output wire to (30,32)");

        // Redo re-applies rotation positions
        service.redo(circuitId);
        assertArrayEquals(new int[][]{{20, 28}, {28, 30}}, wireByLabel("w_in").getPoints(),
                "redo must re-apply input wire to (28,30)");
        assertArrayEquals(new int[][]{{32, 30}, {40, 32}}, wireByLabel("w_out").getPoints(),
                "redo must re-apply output wire to (32,30)");
    }

    @Test
    void patchComponent_moveShiftsSingleTerminalControlWires() {
        // catalog signal source (1004) at (8,14), orientation 503: single
        // output terminal at (10,14) — control terminals flow horizontally
        // for NORTH_SOUTH (classic TerminalRelativePosition); scope (1003)
        // at (24,14): single input terminal at (22,14). Legacy CONTROL
        // numbers enter the model only through .ipes files; their geometry
        // is covered by ComponentTerminalsTest in gecko-simulation-core.
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1004, "Sig1", 8, 14, 503, null));
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1003, "Scope1", 24, 14, 503, null));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("CONTROL", new int[][]{{10, 14}, {22, 14}}, "ctrl"));

        service.patchComponent(circuitId, "Sig1", new ComponentPatchRequest(12, 14, null, null, null));
        assertArrayEquals(new int[][]{{14, 14}, {22, 14}}, wireByLabel("ctrl").getPoints(),
                "signal source must move the wire point on its output terminal");

        service.patchComponent(circuitId, "Scope1", new ComponentPatchRequest(28, 14, null, null, null));
        assertArrayEquals(new int[][]{{14, 14}, {26, 14}}, wireByLabel("ctrl").getPoints(),
                "scope must move the wire point on its input terminal");
    }

    // ========== Delete + Undo/Redo ==========

    @Test
    void deleteAndUndoRestore() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rdel", 16, 16, null, null));

        service.deleteComponent(circuitId, "Rdel");
        assertNull(findByNameOrNull("Rdel"));

        CircuitChangeMessage undone = service.undo(circuitId);
        assertEquals("undo", undone.operation());
        assertNotNull(findByNameOrNull("Rdel"), "undo must restore the component with all fields");
    }

    @Test
    void undoRestoresFullStateAfterPatch() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Ru", 32, 32, 503, Map.of("param0", 11.0)));
        service.patchComponent(circuitId, "Ru", new ComponentPatchRequest(64, 64, 501, null, Map.of("param0", 99.0)));

        service.undo(circuitId);

        CircuitModel.ComponentData comp = findByName("Ru");
        assertArrayEquals(new int[]{32, 32}, comp.getPosition());
        assertEquals(503, comp.getOrientation());
        assertEquals(11.0, comp.getRawParameters()[0], 1e-12);
    }

    @Test
    void undoDeleteOfLoadedFixtureComponent_restoresEverything() {
        CircuitModel.ComponentData original = model().getCircuitComponents().get(0);
        String name = original.getName();
        int[] pos = original.getPosition().clone();
        String[] labels = original.getTerminalXLabels().clone();

        service.deleteComponent(circuitId, name);
        service.undo(circuitId);

        CircuitModel.ComponentData restored = findByName(name);
        assertArrayEquals(pos, restored.getPosition());
        assertArrayEquals(labels, restored.getTerminalXLabels());
        assertEquals(original.getUniqueObjectIdentifier(), restored.getUniqueObjectIdentifier());
    }

    @Test
    void redoReappliesEdit() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rrd", 16, 16, null, null));
        service.undo(circuitId);
        assertNull(findByNameOrNull("Rrd"));

        CircuitChangeMessage redone = service.redo(circuitId);
        assertEquals("redo", redone.operation());
        assertNotNull(findByNameOrNull("Rrd"));
    }

    @Test
    void newEditClearsRedoStack() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "R1x", 16, 16, null, null));
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "R2x", 16, 16, null, null));
        service.undo(circuitId); // undo R2x
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "R3x", 16, 16, null, null));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.redo(circuitId));
        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void undoWithoutHistory_409() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.undo(circuitId));
        assertEquals(409, ex.getStatusCode().value());
    }

    @Test
    void versionIncrementsPerMutation() {
        long v0 = 0;
        CircuitChangeMessage c1 = service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Rv", 16, 16, null, null));
        CircuitChangeMessage c2 = service.patchComponent(circuitId, "Rv", new ComponentPatchRequest(32, 32, null, null, null));
        CircuitChangeMessage c3 = service.undo(circuitId);

        assertEquals(v0 + 1, c1.modelVersion());
        assertEquals(v0 + 2, c2.modelVersion());
        assertEquals(v0 + 3, c3.modelVersion());
    }

    // ========== Connections ==========

    @Test
    void connectionCrud() {
        int before = model().getConnections().size();

        CircuitChangeMessage created = service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{100, 200}, {150, 200}, {150, 260}}, "w1"));
        WireInfo wire = payloadWire(created);
        assertEquals(before, wire.index());
        assertEquals("w1", wire.label());
        assertEquals(100, wire.points()[0][0]);
        assertEquals(260, wire.points()[2][1]);
        assertEquals(before + 1, model().getConnections().size());

        CircuitChangeMessage patched = service.patchConnection(circuitId, wire.index(),
                new ConnectionPatchRequest(new int[][]{{96, 200}, {160, 210}}, "w1b"));
        assertEquals("w1b", payloadWire(patched).label());
        assertArrayEquals(new int[]{160, 210}, payloadWire(patched).points()[1]);

        service.deleteConnection(circuitId, wire.index());
        assertEquals(before, model().getConnections().size());

        service.undo(circuitId);
        assertEquals(before + 1, model().getConnections().size());
        assertEquals("w1b", model().getConnections().get(wire.index()).getLabel());
    }

    @Test
    void deleteConnection_clearsResidualTerminalLabelsAndUndoRestores() {
        // Place R_wire at (20, 20) WEST_EAST (502)
        // Terminal X is at (18, 20), Terminal Y is at (22, 20)
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_wire", 20, 20, 502, null));
        CircuitModel.ComponentData r = findByName("R_wire");
        r.setTerminalXLabels(new String[]{"netA"});
        r.setRawTerminalXLabels(new String[]{"netA"});
        r.setTerminalYLabels(new String[]{"netB"});
        r.setRawTerminalYLabels(new String[]{"netB"});

        // Connect wire1 to (18, 20) and wire2 to (22, 20)
        CircuitChangeMessage w1Msg = service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{10, 20}, {18, 20}}, "w1"));
        int w1Idx = payloadWire(w1Msg).index();

        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{22, 20}, {30, 20}}, "w2"));

        // Delete wire1
        service.deleteConnection(circuitId, w1Idx);

        // Terminal X at (18, 20) is now disconnected, so its residual label must be cleared
        assertEquals(0, r.getTerminalXLabels().length, "Terminal X label must be cleared on disconnect");
        assertEquals(0, r.getRawTerminalXLabels().length, "Raw Terminal X label must be cleared on disconnect");
        // Terminal Y at (22, 20) is still connected to wire2, so its label remains
        assertArrayEquals(new String[]{"netB"}, r.getTerminalYLabels());

        // Undo restores wire1 and the terminal label
        service.undo(circuitId);
        assertArrayEquals(new String[]{"netA"}, r.getTerminalXLabels(), "Undo must restore terminal X label");
        assertArrayEquals(new String[]{"netA"}, r.getRawTerminalXLabels(), "Undo must restore raw terminal X label");

        // Redo deletes wire1 and clears the terminal label again
        service.redo(circuitId);
        assertEquals(0, r.getTerminalXLabels().length, "Redo must re-clear terminal X label");
        assertEquals(0, r.getRawTerminalXLabels().length, "Redo must re-clear raw terminal X label");
    }

    @Test
    void deleteConnection_midWireTerminalLabelsCleared() {
        // Place R_mid at (20, 20) NORTH_SOUTH (503)
        // Terminal X is at (20, 18), Terminal Y is at (20, 22)
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_mid", 20, 20, 503, null));
        CircuitModel.ComponentData r = findByName("R_mid");
        r.setTerminalXLabels(new String[]{"tapNet"});
        r.setRawTerminalXLabels(new String[]{"tapNet"});

        // Wire spans horizontally from (0, 18) to (40, 18) -- R_mid.X at (20, 18) is in the MIDDLE!
        CircuitChangeMessage wMsg = service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{0, 18}, {40, 18}}, "longWire"));
        int wIdx = payloadWire(wMsg).index();

        // Delete the wire
        service.deleteConnection(circuitId, wIdx);

        // Terminal X in the middle of the wire must have its residual label cleared
        assertEquals(0, r.getTerminalXLabels().length, "Mid-wire terminal label must be cleared on wire deletion");
        assertEquals(0, r.getRawTerminalXLabels().length, "Mid-wire raw terminal label must be cleared on wire deletion");
    }

    @Test
    void patchConnection_clearsResidualLabelsOfDisconnectedTerminalsAndUndoRestores() {
        // Place R_patch at (20, 20) WEST_EAST (502)
        // Terminal X is at (18, 20), Terminal Y is at (22, 20)
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "R_patch", 20, 20, 502, null));
        CircuitModel.ComponentData r = findByName("R_patch");
        r.setTerminalXLabels(new String[]{"netPatch"});
        r.setRawTerminalXLabels(new String[]{"netPatch"});

        // Wire connects from (10, 20) to (18, 20)
        CircuitChangeMessage wMsg = service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{10, 20}, {18, 20}}, "wPatch"));
        int wIdx = payloadWire(wMsg).index();

        // Patch connection: reroute wire from (10, 20) to (10, 30) -- away from (18, 20)!
        service.patchConnection(circuitId, wIdx,
                new ConnectionPatchRequest(new int[][]{{10, 20}, {10, 30}}, "wPatch"));

        // Terminal X at (18, 20) was disconnected by the reroute, so its label must be cleared
        assertEquals(0, r.getTerminalXLabels().length, "Rerouted wire must clear disconnected terminal label");
        assertEquals(0, r.getRawTerminalXLabels().length, "Rerouted wire must clear disconnected raw terminal label");

        // Undo restores original wire and terminal label
        service.undo(circuitId);
        assertArrayEquals(new String[]{"netPatch"}, r.getTerminalXLabels(), "Undo must restore terminal label");
        assertArrayEquals(new String[]{"netPatch"}, r.getRawTerminalXLabels(), "Undo must restore raw terminal label");

        // Redo re-reroutes wire and clears label again
        service.redo(circuitId);
        assertEquals(0, r.getTerminalXLabels().length, "Redo must re-clear disconnected terminal label");
    }

    @Test
    void createConnection_invalidInputs() {
        assertThrows(ResponseStatusException.class, () -> service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{16, 16}}, null)), "single point");
        assertThrows(ResponseStatusException.class, () -> service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{16, 16}, null}, null)), "null point");
        assertThrows(ResponseStatusException.class, () -> service.createConnection(circuitId,
                new ConnectionCreateRequest("RELUCTANCE", new int[][]{{16, 16}, {32, 32}}, null)), "bad type");
    }

    @Test
    void connectionIndexBounds_404() {
        int count = model().getConnections().size();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.patchConnection(circuitId, count, new ConnectionPatchRequest(null, "x")));
        assertEquals(404, ex.getStatusCode().value());
    }

    // ========== Node labels ==========

    @Test
    void setNodeLabel_growsArraysAndUndoRestores() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rnl", 16, 16, null, null));

        CircuitChangeMessage result = service.setNodeLabel(circuitId, "Rnl",
                new NodeLabelRequest(0, "x", "dc_plus"));
        assertEquals("setNodeLabel", result.operation());

        CircuitModel.ComponentData comp = findByName("Rnl");
        assertEquals("dc_plus", comp.getTerminalXLabels()[0]);

        service.setNodeLabel(circuitId, "Rnl", new NodeLabelRequest(0, "y", "gnd"));
        assertEquals("gnd", comp.getTerminalYLabels()[0]);

        service.undo(circuitId); // undo the y-side label
        assertEquals(0, comp.getTerminalYLabels().length, "undo restores the original empty array");
        assertEquals("dc_plus", comp.getTerminalXLabels()[0], "x side untouched by y-side undo");
    }

    @Test
    void setNodeLabel_invalidSide_400() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rnl2", 16, 16, null, null));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.setNodeLabel(circuitId, "Rnl2", new NodeLabelRequest(0, "z", "x")));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void setNodeLabel_removeShrinksArraysAndUndoRedoRestores() {
        // three-channel scope: removing the middle channel shifts the last down
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1003, "SCOPE.R", 34, 5, 503, null));
        service.setNodeLabel(circuitId, "SCOPE.R", new NodeLabelRequest(0, "x", "u1"));
        service.setNodeLabel(circuitId, "SCOPE.R", new NodeLabelRequest(1, "x", "u2"));
        service.setNodeLabel(circuitId, "SCOPE.R", new NodeLabelRequest(2, "x", "u3"));

        CircuitChangeMessage result = service.setNodeLabel(circuitId, "SCOPE.R",
                new NodeLabelRequest(1, "x", null, true));
        assertEquals("removeNodeLabel", result.operation());

        CircuitModel.ComponentData comp = findByName("SCOPE.R");
        assertArrayEquals(new String[]{"u1", "u3"}, comp.getTerminalXLabels());
        assertArrayEquals(new String[]{"u1", "u3"}, comp.getRawTerminalXLabels());

        service.undo(circuitId);
        assertArrayEquals(new String[]{"u1", "u2", "u3"}, comp.getTerminalXLabels(),
                "undo restores the full channel list");
        service.redo(circuitId);
        assertArrayEquals(new String[]{"u1", "u3"}, comp.getTerminalXLabels(),
                "redo re-applies the removal");
    }

    @Test
    void setNodeLabel_removeValidation() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rrm", 16, 16, null, null));

        ResponseStatusException outOfRange = assertThrows(ResponseStatusException.class,
                () -> service.setNodeLabel(circuitId, "Rrm", new NodeLabelRequest(3, "x", null, true)));
        assertEquals(400, outOfRange.getStatusCode().value());

        service.setNodeLabel(circuitId, "Rrm", new NodeLabelRequest(0, "x", "n1"));
        ResponseStatusException lastLabel = assertThrows(ResponseStatusException.class,
                () -> service.setNodeLabel(circuitId, "Rrm", new NodeLabelRequest(0, "x", null, true)));
        assertEquals(400, lastLabel.getStatusCode().value());
        assertEquals("n1", findByName("Rrm").getTerminalXLabels()[0],
                "a rejected removal leaves the label intact");
    }

    // ========== Serializability after mutations (P1 acceptance) ==========

    @Test
    void everyMutationLeavesModelSerializable() throws Exception {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 1, "Rser", 16, 16, 502, Map.of("param0", 123.0)));
        service.patchComponent(circuitId, "Rser", new ComponentPatchRequest(48, 48, null, null, null));
        service.setNodeLabel(circuitId, "Rser", new NodeLabelRequest(0, "x", "n1"));
        service.setNodeLabel(circuitId, "Rser", new NodeLabelRequest(0, "y", "n2"));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{16, 16}, {48, 48}}, null));
        service.deleteComponent(circuitId, "U.1");
        service.undo(circuitId);

        byte[] bytes = CircuitFileWriter.write(model());
        CircuitModel reparsed = new CircuitFileParser().parse(new ByteArrayInputStream(bytes), "rt.ipes");

        assertNotNull(reparsed);
        Optional<CircuitModel.ComponentData> rser = reparsed.getAllComponents().stream()
                .filter(c -> "Rser".equals(c.getName())).findFirst();
        assertTrue(rser.isPresent(), "edited component must survive save/load");
        assertArrayEquals(new int[]{48, 48}, rser.get().getPosition());
        assertEquals(502, rser.get().getOrientation());
        assertEquals("n1", rser.get().getTerminalXLabels()[0]);
        assertEquals("n2", rser.get().getTerminalYLabels()[0]);
        assertEquals(123.0, rser.get().getRawParameters()[0], 1e-12);
    }

    @Test
    void rotationCycleMatchesGuiOrder() {
        // GUI: NORTH_SOUTH -> EAST_WEST -> SOUTH_NORTH -> WEST_EAST
        assertEquals(504, CircuitEditService.rotateOrientation(503));
        assertEquals(501, CircuitEditService.rotateOrientation(504));
        assertEquals(502, CircuitEditService.rotateOrientation(501));
        assertEquals(503, CircuitEditService.rotateOrientation(502));
    }

    // ========== Editor snapshot ==========

    @Test
    void editorModelContainsComponentsWiresAndVersion() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rem", 16, 16, null, null));
        service.setNodeLabel(circuitId, "Rem", new NodeLabelRequest(0, "x", "n1"));
        service.createConnection(circuitId,
                new ConnectionCreateRequest("LK", new int[][]{{14, 14}, {16, 14}}, null));

        EditorModelResponse snapshot = service.getEditorModel(circuitId);

        assertEquals(circuitId, snapshot.circuitId());
        assertEquals(3, snapshot.modelVersion());
        assertTrue(snapshot.dpix() > 0);
        EditorModelResponse.Component em = snapshot.components().stream()
                .filter(c -> "Rem".equals(c.name())).findFirst().orElseThrow();
        assertEquals("LK", em.family());
        assertEquals("n1", em.inputLabels()[0]);

        assertFalse(snapshot.connections().isEmpty());
        EditorModelResponse.Wire lastWire = snapshot.connections().get(snapshot.connections().size() - 1);
        assertEquals("LK", lastWire.type());
        assertEquals(2, lastWire.points().length);
        assertEquals(snapshot.connections().size() - 1, lastWire.index(), "wire index matches list position");
    }

    @Test
    void editorModel_unknownCircuit_404() {
        assertThrows(ResponseStatusException.class, () -> service.getEditorModel("no-such"));
    }

    @Test
    void editorModelCarriesSimulationDefaultsAndDerivedSignals() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rdef", 16, 16, null, null));
        service.setNodeLabel(circuitId, "Rdef", new NodeLabelRequest(0, "x", "dc_link"));
        service.setNodeLabel(circuitId, "Rdef", new NodeLabelRequest(0, "y", "gnd"));

        EditorModelResponse.SimulationDefaults defaults = service.getEditorModel(circuitId)
                .simulationDefaults();

        assertThat(defaults).isNotNull();
        assertThat(defaults.timeStep()).isGreaterThan(0);
        assertThat(defaults.duration()).isGreaterThan(0);
        assertThat(defaults.solverType()).isIn("backward-euler", "trapezoidal", "gear-shichman");
        // fixture has no dataContainerSignals: derived from node labels, ground excluded
        assertThat(defaults.signals()).contains("dc_link").doesNotContain("gnd");
    }

    @Test
    void coupledComponentExposedInEditorModelAndPatchable() {
        service.createComponent(circuitId, new ComponentCreateRequest("CONTROL", 6, "GATE.X", 10, 10, null, null));
        service.patchComponent(circuitId, "GATE.X", new ComponentPatchRequest(null, null, null, null,
                Map.of("coupledComponent", "S.1")));

        EditorModelResponse snapshot = service.getEditorModel(circuitId);
        EditorModelResponse.Component gateComp = snapshot.components().stream()
                .filter(c -> "GATE.X".equals(c.name())).findFirst().orElseThrow();
        assertEquals("S.1", gateComp.parameters().get("coupledComponent"));

        CircuitModel.ComponentData raw = findByName("GATE.X");
        assertTrue(raw.getParameterStrings().length > 0);
        assertEquals("S.1", raw.getParameterStrings()[0]);
    }

    @Test
    void voltmeterNodeAAndNodeBPatchableAndExposedInEditorModel() {
        service.createComponent(circuitId, new ComponentCreateRequest("CONTROL", 1, "VOLT.TEST", 15, 15, null, null));
        service.patchComponent(circuitId, "VOLT.TEST", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeA", "z1", "nodeB", "0")));

        EditorModelResponse snapshot = service.getEditorModel(circuitId);
        EditorModelResponse.Component voltComp = snapshot.components().stream()
                .filter(c -> "VOLT.TEST".equals(c.name())).findFirst().orElseThrow();
        assertEquals("z1", voltComp.parameters().get("nodeA"));
        assertEquals("0", voltComp.parameters().get("nodeB"));

        CircuitModel.ComponentData raw = findByName("VOLT.TEST");
        assertTrue(raw.getParameterStrings().length >= 2);
        assertEquals("z1", raw.getParameterStrings()[0]);
        assertEquals("0", raw.getParameterStrings()[1]);
    }

    @Test
    void voltmeterPartialNodePatchKeepsOtherNode() {
        // Regression: clearing one node field to retype it must not wipe the
        // other node — the inspector patches one field at a time, and blanking
        // nodeA flipped the voltmeter back into across-component mode.
        service.createComponent(circuitId, new ComponentCreateRequest("CONTROL", 1, "VOLT.PART", 15, 15, null, null));
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeA", "z1", "nodeB", "0")));

        // User deletes the '0' in the Negative Node field
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeB", "")));
        CircuitModel.ComponentData raw = findByName("VOLT.PART");
        assertEquals("z1", raw.getParameters().get("nodeA"), "clearing nodeB must keep nodeA");
        assertEquals("", raw.getParameters().get("nodeB"));
        assertEquals("z1", raw.getParameterStrings()[0]);
        assertEquals("", raw.getParameterStrings()[1]);

        // User types the new negative node name
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeB", "mid")));
        assertEquals("z1", raw.getParameters().get("nodeA"));
        assertEquals("mid", raw.getParameters().get("nodeB"));
        assertEquals("mid", raw.getParameterStrings()[1]);

        // Same guarantee for the positive node field
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeA", "")));
        assertEquals("", raw.getParameters().get("nodeA"));
        assertEquals("mid", raw.getParameters().get("nodeB"));

        // A redundant clear-coupling patch while in node mode must not
        // clobber the positive node parked in parameterStrings[0].
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("nodeA", "z2")));
        service.patchComponent(circuitId, "VOLT.PART", new ComponentPatchRequest(null, null, null, null,
                Map.of("coupledComponent", "")));
        assertEquals("z2", raw.getParameters().get("nodeA"));
        assertEquals("mid", raw.getParameters().get("nodeB"));
        assertEquals("z2", raw.getParameterStrings()[0]);
    }

    @Test
    void patchComponent_capacitorInitialVoltageSyncsLegacySlots() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 3, "C_test", 20, 20, null, null));
        CircuitModel.ComponentData comp = findByName("C_test");
        // Preload old simulation cache slots as if loaded from a previous run
        comp.setRawParameters(new double[]{1e-4, 5.0, 1.2, 5.0, 5.0, 0.0});

        // Patch initial voltage (param1) to 0.0
        service.patchComponent(circuitId, "C_test",
                new ComponentPatchRequest(null, null, null, null, Map.of("param1", 0.0)));

        double[] raw = comp.getRawParameters();
        assertEquals(0.0, raw[1], 1e-12, "param1 should be 0.0");
        assertEquals(0.0, raw[2], 1e-12, "current cache slot 2 should be cleared to 0.0");
        assertEquals(0.0, raw[3], 1e-12, "voltage cache slot 3 should be set to 0.0");
        assertEquals(0.0, raw[4], 1e-12, "node X cache slot 4 should be set to 0.0");
        assertEquals(0.0, raw[5], 1e-12, "node Y cache slot 5 should be cleared to 0.0");
    }

    @Test
    void patchComponent_inductorInitialCurrentSyncsLegacySlots() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 2, "L_test", 20, 20, null, null));
        CircuitModel.ComponentData comp = findByName("L_test");
        // Preload old simulation cache slot 2
        comp.setRawParameters(new double[]{1e-3, 4.25, 4.25});

        // Patch initial current (param1) to 0.0
        service.patchComponent(circuitId, "L_test",
                new ComponentPatchRequest(null, null, null, null, Map.of("param1", 0.0)));

        double[] raw = comp.getRawParameters();
        assertEquals(0.0, raw[1], 1e-12, "param1 should be 0.0");
        assertEquals(0.0, raw[2], 1e-12, "current cache slot 2 should be synchronized to 0.0");
    }

    // ========== Catalog ==========

    @Test
    void catalogContainsElectricalAndThermalTypes() {
        CatalogResponse catalog = service.getCatalog();

        assertTrue(catalog.types().stream().anyMatch(t -> t.type() == 1 && "LK_R".equals(t.name()) && "LK".equals(t.family())));
        assertTrue(catalog.types().stream().anyMatch(t -> t.type() == 46 && "THERM".equals(t.family())));
        assertTrue(catalog.types().stream().noneMatch(t -> "LK_TERMINAL".equals(t.name())), "terminals excluded");
    }

    // ========== Reference lifecycle (rename / delete / uid reuse) ==========

    @Test
    void renameRemapsCoupledNameReferences() {
        service.createComponent(circuitId, new ComponentCreateRequest("CONTROL", 6, "GATE.X", 10, 10, null, null));
        service.patchComponent(circuitId, "GATE.X", new ComponentPatchRequest(null, null, null, null,
                Map.of("coupledComponent", "S.1")));
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 7, "S.1", 20, 10, null, null));

        service.patchComponent(circuitId, "S.1", new ComponentPatchRequest(null, null, null, "S.9", null));

        CircuitModel.ComponentData gate = findByName("GATE.X");
        assertEquals("S.9", gate.getParameters().get("coupledComponent"),
                "rename must retarget the gate's coupledComponent");
        assertEquals("S.9", gate.getParameterStrings()[0],
                "rename must retarget the name slot the simulator reads");

        service.undo(circuitId);
        assertEquals("S.1", findByName("GATE.X").getParameters().get("coupledComponent"),
                "undo must restore the reference");
        service.redo(circuitId);
        assertEquals("S.9", findByName("GATE.X").getParameters().get("coupledComponent"),
                "redo must re-apply the remap");
    }

    @Test
    void deleteClearsCoupledNameReferences() {
        service.createComponent(circuitId, new ComponentCreateRequest("CONTROL", 6, "GATE.X", 10, 10, null, null));
        service.patchComponent(circuitId, "GATE.X", new ComponentPatchRequest(null, null, null, null,
                Map.of("coupledComponent", "S.1")));
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 7, "S.1", 20, 10, null, null));

        service.deleteComponent(circuitId, "S.1");

        CircuitModel.ComponentData gate = findByName("GATE.X");
        assertEquals("", gate.getParameters().get("coupledComponent"),
                "deleting the target must clear the name reference");
        assertEquals("NIX_NIX_NIX", gate.getParameterStrings()[0]);

        service.undo(circuitId);
        assertEquals("S.1", findByName("GATE.X").getParameters().get("coupledComponent"),
                "undo must restore both the component and the reference");
        assertNotNull(findByNameOrNull("S.1"), "undo must restore the deleted component");
    }

    @Test
    void deleteClearsMutualCouplerUidSlots() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 12, "Lp", 20, 10, null, null));
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 12, "Ls", 26, 10, null, null));
        long lpUid = findByName("Lp").getUniqueObjectIdentifier();
        long lsUid = findByName("Ls").getUniqueObjectIdentifier();
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 9, "K", 23, 7, null, null));
        service.patchComponent(circuitId, "K", new ComponentPatchRequest(null, null, null, null,
                Map.of("param0", 0.999, "param1", (double) lpUid, "param2", (double) lsUid)));

        CircuitModel.ComponentData coupler = findByName("K");
        assertEquals(lpUid, (long) coupler.getRawParameters()[1]);
        assertEquals(lsUid, (long) coupler.getRawParameters()[2]);

        service.deleteComponent(circuitId, "Lp");
        coupler = findByName("K");
        assertEquals(0.0, coupler.getRawParameters()[1],
                "deleting a coupled inductor must clear the coupler's uid slot");

        service.undo(circuitId);
        coupler = findByName("K");
        assertEquals(lpUid, (long) coupler.getRawParameters()[1],
                "undo must restore the coupler reference");
    }

    @Test
    void uidNeverReusedAfterDelete() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rtmp", 16, 16, null, null));
        long firstUid = findByName("Rtmp").getUniqueObjectIdentifier();
        service.deleteComponent(circuitId, "Rtmp");
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "Rnew", 16, 16, null, null));
        long secondUid = findByName("Rnew").getUniqueObjectIdentifier();
        assertNotEquals(firstUid, secondUid,
                "a deleted component's uid must never be handed to a new component");
    }

    @Test
    void avgInverterDutySignalNotExposedOrClobberedAsCoupledComponent() {
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 54, "INV", 14, 8, null, null));
        CircuitModel.ComponentData inv = findByName("INV");
        inv.setParameterStrings(new String[]{"d_u", "d_v", "d_w", "0"});

        EditorModelResponse snapshot = service.getEditorModel(circuitId);
        EditorModelResponse.Component invDto = snapshot.components().stream()
                .filter(c -> "INV".equals(c.name())).findFirst().orElseThrow();
        assertEquals("d_u", invDto.parameters().get("dutySignalU"));
        assertNull(invDto.parameters().get("coupledComponent"),
                "LK_INV_AVG dutySignalU must not be exposed as coupledComponent");

        // Renaming or deleting an unrelated component named "d_u" must not touch INV's signal slot
        service.createComponent(circuitId, new ComponentCreateRequest("LK", 1, "d_u", 30, 10, null, null));
        service.patchComponent(circuitId, "d_u", new ComponentPatchRequest(null, null, null, "R_renamed", null));
        assertEquals("d_u", findByName("INV").getParameterStrings()[0]);

        service.deleteComponent(circuitId, "R_renamed");
        assertEquals("d_u", findByName("INV").getParameterStrings()[0]);
    }

    @Test
    void getEditorModel_and_setGraphRegisters_roundTripsAndSupportsUndoRedo() {
        EditorModelResponse initialSnapshot = service.getEditorModel(circuitId);
        assertNotNull(initialSnapshot.graphRegisters());

        GraphRegisterDto reg1 = new GraphRegisterDto(
                "reg-abc",
                "Main Waveforms",
                2,
                java.util.List.of("V(out)", "I(L1)"),
                java.util.Map.of("V(out)", 1, "I(L1)", 2),
                java.util.List.of(),
                "auto",
                true
        );

        CircuitChangeMessage msg = service.setGraphRegisters(circuitId, java.util.List.of(reg1));
        assertEquals("setGraphRegisters", msg.operation());
        assertEquals(circuitId, msg.circuitId());

        EditorModelResponse updatedSnapshot = service.getEditorModel(circuitId);
        assertEquals(1, updatedSnapshot.graphRegisters().size());
        GraphRegisterDto saved = updatedSnapshot.graphRegisters().get(0);
        assertEquals("reg-abc", saved.id());
        assertEquals("Main Waveforms", saved.name());
        assertEquals(2, saved.numGraphs());
        assertEquals(java.util.List.of("V(out)", "I(L1)"), saved.signals());
        assertEquals(1, saved.signalGraphs().get("V(out)"));
        assertEquals(2, saved.signalGraphs().get("I(L1)"));
        assertTrue(saved.cursorsEnabled());

        // Test Undo
        service.undo(circuitId);
        EditorModelResponse undoneSnapshot = service.getEditorModel(circuitId);
        assertEquals(initialSnapshot.graphRegisters().size(), undoneSnapshot.graphRegisters().size());

        // Test Redo
        service.redo(circuitId);
        EditorModelResponse redoneSnapshot = service.getEditorModel(circuitId);
        assertEquals(1, redoneSnapshot.graphRegisters().size());
        assertEquals("reg-abc", redoneSnapshot.graphRegisters().get(0).id());
    }

    @Test
    void allPlaceableParameterizedComponentTypesReceiveDefaultParametersOnCreate() throws Exception {
        int[][] familyAndType = {
                // LK & Reluctance
                {0, 1}, {0, 2}, {0, 3}, {0, 4}, {0, 5}, {0, 6}, {0, 7}, {0, 8},
                {0, 9}, {0, 10}, {0, 12}, {0, 22}, {0, 23}, {0, 24}, {0, 26}, {0, 28}, {0, 33},
                // THERM
                {1, 41}, {1, 42}, {1, 44}, {1, 45}, {1, 46}, {1, 47}, {1, 48},
                // CONTROL
                {2, 1000}, {2, 1004}, {2, 1005}, {2, 1006}, {2, 1007}, {2, 1008}, {2, 1009},
                {2, 1015}, {2, 1021}, {2, 1030}, {2, 1031}, {2, 1032}, {2, 1037},
                {2, 1051}, {2, 1052}, {2, 1053}, {2, 1054}, {2, 1056}
        };
        String[] families = {"LK", "THERM", "CONTROL"};

        for (int i = 0; i < familyAndType.length; i++) {
            String family = families[familyAndType[i][0]];
            int type = familyAndType[i][1];
            String name = "DEF_" + type;
            service.createComponent(circuitId,
                    new ComponentCreateRequest(family, type, name, 10 + i * 2, 30, 503, null));
            CircuitModel.ComponentData created = findByName(name);
            double[] raw = created.getRawParameters();
            assertNotNull(raw, "rawParameters must not be null for type " + type);
            assertTrue(raw.length > 0,
                    "Component type " + type + " (" + family + ") created with null parameters must have non-empty default rawParameters");
            for (double v : raw) {
                assertTrue(Double.isFinite(v), "Default parameter for type " + type + " must be finite");
            }
            assertNotNull(created.getParameters().get("param0"),
                    "param0 must be populated in parameter map for type " + type);
        }

        // Also check SCRIPT (1016) and TEXTBOX (2001) named default parameters
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1016, "SCR_DEF", 20, 50, 503, null));
        assertEquals("yOUT[0] = xIN[0];", findByName("SCR_DEF").getParameters().get("sourceCode"));

        service.createComponent(circuitId,
                new ComponentCreateRequest("SPECIAL", 2001, "TXT_DEF", 30, 50, 503, null));
        assertEquals("Note", findByName("TXT_DEF").getParameters().get("text"));

        // Verify all defaults survive .ipes serialization round-trip
        byte[] bytes = CircuitFileWriter.write(model());
        CircuitModel reparsed = new CircuitFileParser().parse(new ByteArrayInputStream(bytes), "defaults.ipes");
        for (int[] entry : familyAndType) {
            int type = entry[1];
            String name = "DEF_" + type;
            CircuitModel.ComponentData c = reparsed.getAllComponents().stream()
                    .filter(comp -> name.equals(comp.getName()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing after round-trip: " + name));
            assertTrue(c.getRawParameters().length > 0,
                    "Round-tripped component " + name + " (type " + type + ") must retain non-empty parameter[]");
        }
    }

    @Test
    void nativeCCatalogCreatePatchAndRoundTrip() throws Exception {
        boolean inCatalog = service.getCatalog().types().stream()
                .anyMatch(c -> c.type() == 88 && "CONTROL".equals(c.family())
                        && "C_NATIVE_C_FUNCTION".equals(c.name()));
        assertTrue(inCatalog, "NativeC (typ 88) must be listed in component catalog");

        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 88, null, 20, 20, 503, null));
        CircuitModel.ComponentData created = model().getControlComponents().stream()
                .filter(c -> c.getType() == 88)
                .findFirst()
                .orElseThrow();
        assertTrue(created.getName().startsWith("CNATC"),
                "Default NativeC name should use CNATC prefix, got: " + created.getName());
        assertEquals("", created.getParameters().get("libraryPath"));
        assertEquals(3.0, ((Number) created.getParameters().get("anzXIN")).doubleValue());
        assertEquals(2.0, ((Number) created.getParameters().get("anzYOUT")).doubleValue());

        service.patchComponent(circuitId, created.getName(),
                new ComponentPatchRequest(null, null, null, null,
                        Map.of("libraryPath", "my libs/ctrl v2.dll", "anzXIN", 4, "anzYOUT", 3)));

        byte[] bytes = CircuitFileWriter.write(model());
        CircuitModel reparsed = new CircuitFileParser().parse(new ByteArrayInputStream(bytes), "nativec.ipes");
        CircuitModel.ComponentData rt = reparsed.getControlComponents().stream()
                .filter(c -> created.getName().equals(c.getName()))
                .findFirst()
                .orElseThrow();
        assertEquals("my libs/ctrl v2.dll", rt.getParameters().get("libraryPath"));
        assertEquals(4.0, ((Number) rt.getParameters().get("anzXIN")).doubleValue());
        assertEquals(3.0, ((Number) rt.getParameters().get("anzYOUT")).doubleValue());

        String dummyLib = java.util.Base64.getEncoder().encodeToString(new byte[]{1, 2, 3, 4});
        Map<String, Object> staged = circuitFileService.uploadNativeLibrary(circuitId, "C:/tmp/ctrl v2.dll", dummyLib);
        assertEquals("uploaded", staged.get("status"));
        assertEquals("ctrl v2.dll", staged.get("filename"));
        String dir = model().getNativeLibraryDir();
        assertNotNull(dir);
        java.nio.file.Path stagedPath = java.nio.file.Paths.get(dir).resolve("ctrl v2.dll");
        assertTrue(Files.isRegularFile(stagedPath));

        assertThrows(ResponseStatusException.class,
                () -> circuitFileService.uploadNativeLibrary(circuitId, "evil.exe", dummyLib));

        assertTrue(circuitFileService.deleteCircuit(circuitId));
        assertFalse(Files.exists(stagedPath), "Staged native library directory must be cleaned up on deleteCircuit");
    }

    @Test
    void multiDomainComponentDefaultsMatchSchemaSlots() {
        service.createComponent(circuitId, new ComponentCreateRequest("THERM", 41, "PvNew", 10, 10, null, null));
        CircuitModel.ComponentData pv = findByName("PvNew");
        assertEquals(401.0, pv.getRawParameters()[0], 1e-12, "TH_PvCHIP param0 must be mode 401");
        assertEquals(10.0, pv.getRawParameters()[1], 1e-12, "TH_PvCHIP param1 must be default 10 W");

        service.createComponent(circuitId, new ComponentCreateRequest("THERM", 42, "ModNew", 16, 10, null, null));
        CircuitModel.ComponentData mod = findByName("ModNew");
        assertEquals(1.0, mod.getRawParameters()[0], 1e-12);
        assertEquals(1.0, mod.getRawParameters()[1], 1e-12);
        assertEquals(25.0, mod.getRawParameters()[2], 1e-12, "TH_MODUL param2 must default to 25 °C");

        service.createComponent(circuitId, new ComponentCreateRequest("LK", 13, "LisnNew", 22, 10, null, null));
        CircuitModel.ComponentData lisn = findByName("LisnNew");
        assertEquals(0.0, lisn.getRawParameters()[0], 1e-12);
        assertEquals(50.0e-6, lisn.getRawParameters()[1], 1e-12);
        assertEquals(50.0, lisn.getRawParameters()[3], 1e-12);

        service.createComponent(circuitId, new ComponentCreateRequest("LK", 25, "LrelNew", 28, 10, null, null));
        CircuitModel.ComponentData lrel = findByName("LrelNew");
        assertEquals(1.0e-3, lrel.getRawParameters()[0], 1e-12);
        assertEquals(10.0, lrel.getRawParameters()[2], 1e-12);

        service.createComponent(circuitId, new ComponentCreateRequest("LK", 52, "RmNLNew", 34, 10, null, null));
        CircuitModel.ComponentData rmNl = findByName("RmNLNew");
        assertEquals(100.0, rmNl.getRawParameters()[0], 1e-12);
        assertEquals(1.0e-2, rmNl.getRawParameters()[1], 1e-12);
        assertEquals(0.0, rmNl.getRawParameters()[2], 1e-12);
        assertEquals(1000.0, rmNl.getRawParameters()[3], 1e-12);
    }

    @Test
    void patchSimSettingsUpdatesModelAndSupportsUndoRedo() {
        double oldDt = model().getTimeStep();
        double oldDur = model().getSimulationDuration();
        String oldSolver = model().getSolverType().toString();

        CircuitChangeMessage msg = service.patchSimSettings(circuitId,
                new SimSettingsPatchRequest(2.0e-6, 0.25, "trapezoidal"));
        assertEquals("patchSimSettings", msg.operation());
        assertEquals(2.0e-6, model().getTimeStep(), 1e-12);
        assertEquals(0.25, model().getSimulationDuration(), 1e-12);
        assertEquals("trapezoidal", model().getSolverType().toString());

        service.undo(circuitId);
        assertEquals(oldDt, model().getTimeStep(), 1e-12);
        assertEquals(oldDur, model().getSimulationDuration(), 1e-12);
        assertEquals(oldSolver, model().getSolverType().toString());

        service.redo(circuitId);
        assertEquals(2.0e-6, model().getTimeStep(), 1e-12);
        assertEquals(0.25, model().getSimulationDuration(), 1e-12);
        assertEquals("trapezoidal", model().getSolverType().toString());
    }

    @Test
    void patchComponentReportsCompileErrorForUnknownFunctionInScript() {
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 1016, "SCR_ERR", 20, 40, 503, null));

        CircuitChangeMessage badMsg = service.patchComponent(circuitId, "SCR_ERR",
                new ComponentPatchRequest(null, null, null, null,
                        Map.of("sourceCode", "yOUT[0] = unknownHelper(1.0);")));
        assertNotNull(badMsg.compileError(), "expected compileError for unknown function");
        assertTrue(badMsg.compileError().contains("unknownHelper"),
                "compileError should name unknown function, got: " + badMsg.compileError());

        CircuitChangeMessage okMsg = service.patchComponent(circuitId, "SCR_ERR",
                new ComponentPatchRequest(null, null, null, null,
                        Map.of("sourceCode", "yOUT[0] = sin(1.0);")));
        assertNull(okMsg.compileError(), "valid script should have null compileError");
    }

    @Test
    void patchComponentAllowsEnumOptionsOnLegacyConstantAndRejectsCapacitor() {
        String enumJson = "[{\"value\":0,\"label\":\"Mode A\"},{\"value\":1,\"label\":\"Mode B\"}]";

        // Legacy CONTROL Constant (type 3) must start with constant defaults [1.0], NOT LK_C [100e-9, 0.0]
        service.createComponent(circuitId,
                new ComponentCreateRequest("CONTROL", 3, "K_LEGACY", 10, 10, 503, null));
        CircuitModel.ComponentData initial = findByName("K_LEGACY");
        assertEquals(1, initial.getRawParameters().length);
        assertEquals(1.0, initial.getRawParameters()[0], 1e-12);
        assertEquals(1.0, initial.getParameters().get("param0"));
        assertEquals(1.0, initial.getParameters().get("value"));
        assertFalse(initial.getParameters().containsKey("capacitance"),
                "legacy CONTROL type 3 constant must not receive capacitance alias");

        service.patchComponent(circuitId, "K_LEGACY",
                new ComponentPatchRequest(null, null, null, null,
                        Map.of("enumOptions", enumJson, "param0", 2.0)));

        CircuitModel.ComponentData legacyConst = findByName("K_LEGACY");
        assertEquals(enumJson, legacyConst.getParameters().get("enumOptions"));
        assertEquals(2.0, legacyConst.getRawParameters()[0], 1e-12);
        assertEquals(2.0, legacyConst.getParameters().get("value"));
        assertFalse(legacyConst.getParameters().containsKey("capacitance"),
                "legacy CONTROL type 3 constant must not receive capacitance alias");

        EditorModelResponse.Component dto = service.getEditorModel(circuitId).components().stream()
                .filter(c -> "K_LEGACY".equals(c.name()))
                .findFirst()
                .orElseThrow();
        assertEquals(2.0, dto.parameters().get("param0"));
        assertEquals(2.0, dto.parameters().get("value"));
        assertEquals(enumJson, dto.parameters().get("enumOptions"));
        assertFalse(dto.parameters().containsKey("capacitance"));

        // Capacitor (LK type 3) must reject enumOptions
        service.createComponent(circuitId,
                new ComponentCreateRequest("LK", 3, "C_CAP", 12, 12, 503, null));
        assertThrows(ResponseStatusException.class, () ->
                service.patchComponent(circuitId, "C_CAP",
                        new ComponentPatchRequest(null, null, null, null,
                                Map.of("enumOptions", enumJson))));
    }

    @Test
    void loadedLegacyControlConstantUsesValueAliasAndSyncsOnPatch() throws Exception {
        String enumJson = "[{\"value\":0,\"label\":\"Align\"},{\"value\":1,\"label\":\"HFI\"}]";
        CircuitModel raw = new CircuitModel();
        CircuitModel.ComponentData k = new CircuitModel.ComponentData(3, "START_MODE");
        k.setFamily("CONTROL");
        k.setRawParameters(new double[]{0.0});
        k.setParameter("enumOptions", enumJson);
        raw.addControlComponent(k);

        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("legacy-const-", ".ipes");
        try {
            CircuitFileWriter.write(raw, tmp, false, CircuitFileWriter.TokenLanguage.ENGLISH);
            byte[] bytes = java.nio.file.Files.readAllBytes(tmp);
            String id = circuitFileService
                    .loadCircuit(java.util.Base64.getEncoder().encodeToString(bytes), "legacy-const.ipes")
                    .circuitId();

            CircuitModel.ComponentData loaded = circuitFileService.getModel(id).getControlComponents().get(0);
            assertEquals(0.0, loaded.getParameters().get("value"));
            assertFalse(loaded.getParameters().containsKey("capacitance"));
            assertEquals(enumJson, loaded.getParameters().get("enumOptions"));

            service.patchComponent(id, "START_MODE",
                    new ComponentPatchRequest(null, null, null, null, Map.of("param0", 1.0)));

            assertEquals(1.0, loaded.getRawParameters()[0], 1e-12);
            assertEquals(1.0, loaded.getParameters().get("value"));
            EditorModelResponse.Component dto = service.getEditorModel(id).components().stream()
                    .filter(c -> "START_MODE".equals(c.name()))
                    .findFirst()
                    .orElseThrow();
            assertEquals(1.0, dto.parameters().get("param0"));
            assertEquals(1.0, dto.parameters().get("value"));
            assertEquals(enumJson, dto.parameters().get("enumOptions"));
            assertFalse(dto.parameters().containsKey("capacitance"));
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
    }

    // ========== Helpers ==========

    private CircuitModel.ConnectionData wireByLabel(String label) {
        return model().getConnections().stream()
                .filter(c -> label.equals(c.getLabel()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("wire not found: " + label));
    }

    private CircuitModel.ComponentData findByName(String name) {
        CircuitModel.ComponentData comp = findByNameOrNull(name);
        assertNotNull(comp, "component not found: " + name);
        return comp;
    }

    private CircuitModel.ComponentData findByNameOrNull(String name) {
        return model().getAllComponents().stream()
                .filter(c -> c.getName().equals(name)).findFirst().orElse(null);
    }
}
