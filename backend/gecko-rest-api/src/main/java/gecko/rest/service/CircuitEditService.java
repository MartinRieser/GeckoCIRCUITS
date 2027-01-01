package gecko.rest.service;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.CircuitModel;
import gecko.core.io.ScopeSettingsKeys;
import gecko.rest.model.circuit.CatalogResponse;
import gecko.rest.model.circuit.CircuitChangeMessage;
import gecko.rest.model.circuit.ComponentCreateRequest;
import gecko.core.allg.SolverType;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.rest.model.circuit.ComponentInfo;
import gecko.rest.model.circuit.SimSettingsPatchRequest;
import gecko.rest.model.circuit.ComponentPatchRequest;
import gecko.rest.model.circuit.ConnectionCreateRequest;
import gecko.rest.model.circuit.ConnectionPatchRequest;
import gecko.core.io.GraphRegisterData;
import gecko.rest.model.circuit.EditorModelResponse;
import gecko.rest.model.circuit.GraphRegisterDto;
import gecko.rest.model.circuit.NodeLabelRequest;
import gecko.rest.model.circuit.WireInfo;
import gecko.rest.service.CircuitFileService.CircuitState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Circuit editing operations (P1): component/wire CRUD, node labels,
 * undo/redo and change broadcasting. The circuit store itself lives in
 * {@link CircuitFileService}; this service owns the mutation logic.
 *
 * <p>Every successful mutation bumps the circuit's model version, records an
 * undo/redo pair on the bounded history stack and broadcasts a
 * {@link CircuitChangeMessage} on {@code /topic/circuits/{circuitId}}.
 * All mutating methods return that change message; its payload carries the
 * operation result (e.g. the created component as {@link ComponentInfo}).</p>
 */
@Service
public class CircuitEditService {

    private final CircuitFileService circuitFileService;

    // Optional: absent in @WebMvcTest slices without WebSocket infrastructure
    @Autowired(required = false)
    private SimpMessagingTemplate messagingTemplate;

    public CircuitEditService(CircuitFileService circuitFileService) {
        this.circuitFileService = circuitFileService;
    }

    // ========== AI Lock (Human Priority) ==========

    /**
     * Returns whether external MCP mutations are currently paused for a circuit.
     *
     * @param circuitId identifier of the loaded circuit
     * @return {@code true} if external MCP edits are locked out
     * @throws ResponseStatusException with HTTP 404 if the circuit does not exist
     */
    public boolean isAiLocked(String circuitId) {
        CircuitState state = requireState(circuitId);
        return state.aiLocked.get();
    }

    /**
     * Pauses or resumes external MCP mutations for a circuit without bumping
     * {@code modelVersion}, marking the schematic dirty, or emitting a model-edit
     * WebSocket event (lock state is session metadata, not a circuit edit).
     *
     * @param circuitId identifier of the loaded circuit
     * @param locked    {@code true} to pause external MCP edits, {@code false} to resume
     * @return the updated lock state
     * @throws ResponseStatusException with HTTP 404 if the circuit does not exist
     */
    public boolean setAiLocked(String circuitId, boolean locked) {
        CircuitState state = requireState(circuitId);
        state.aiLocked.set(locked);
        return locked;
    }

    /**
     * Enforces the human-priority AI lock for mutating requests coming from MCP clients.
     *
     * @param circuitId    identifier of the loaded circuit
     * @param clientSource optional {@code X-Gecko-Client} request header value
     * @throws ResponseStatusException with HTTP 423 LOCKED when locked and source is {@code mcp}
     */
    public void checkAiLock(String circuitId, String clientSource) {
        if (clientSource != null && "mcp".equalsIgnoreCase(clientSource.trim())) {
            CircuitState state = requireState(circuitId);
            if (state.aiLocked.get()) {
                throw new ResponseStatusException(
                        HttpStatus.LOCKED,
                        "AI edits are paused by the user (Esc / Pause AI)");
            }
        }
    }

    // ========== Components ==========

    public CircuitChangeMessage createComponent(String circuitId, ComponentCreateRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            int reqType = (request.type() != null && request.type() == 6 && "CONTROL".equalsIgnoreCase(request.family()))
                    ? CircuitTypCore.CTRL_GATE.getTypeNumber()
                    : request.type() != null ? request.type() : 0;
            String family = validateFamilyAndType(request.family(), reqType);
            CircuitModel model = state.model;

            CircuitModel.ComponentData comp = new CircuitModel.ComponentData(
                    reqType,
                    uniqueName(model, request.name(), baseName(reqType)),
                    snap(request.x()),
                    snap(request.y()),
                    normalizeOrientation(request.orientation()));
            comp.setFamily(family);
            comp.setUniqueObjectIdentifier(state.nextUid());
            comp.setEnabledShorted(1);
            applyDefaultParameters(comp);
            if (request.parameters() != null && !request.parameters().isEmpty()) {
                applyParameterMap(comp, request.parameters(), model);
            }

            List<CircuitModel.ComponentData> list = familyList(model, family);
            list.add(comp);

            state.recordEdit(() -> list.remove(comp), () -> list.add(comp));
            return change(state, circuitId, "createComponent", toInfo(comp, family));
        }
    }

    /**
     * Address of a wire point that was moved together with a component:
     * the owning connection and point index plus the pre-move coordinates,
     * so undo can restore and redo can re-apply the shift.
     */
    record WirePointRef(int connectionIndex, int pointIndex, int originalX, int originalY, int newX, int newY) {}

    /**
     * Snapshot of one component's name-based coupling state (coupledComponent
     * parameter + parameterString[0] + coupledReferenceID + raw uid slots for
     * mutual couplers), taken before a rename remap or delete cleanup so the
     * reference edit is undoable.
     */
    private record CouplingRefSnapshot(
            CircuitModel.ComponentData holder,
            String oldCoupledParam,
            boolean hadCoupledParam,
            String[] oldParamStrings,
            long oldCoupledReferenceId,
            double[] oldRawParameters) {

        static CouplingRefSnapshot of(CircuitModel.ComponentData holder) {
            Object coupled = holder.getParameters().get("coupledComponent");
            return new CouplingRefSnapshot(
                    holder,
                    coupled != null ? coupled.toString() : null,
                    coupled != null,
                    holder.getParameterStrings() != null ? holder.getParameterStrings().clone() : null,
                    holder.getCoupledReferenceID(),
                    holder.getRawParameters() != null ? holder.getRawParameters().clone() : null);
        }

        void restore() {
            if (hadCoupledParam) {
                holder.setParameter("coupledComponent", oldCoupledParam);
            } else {
                holder.getParameters().remove("coupledComponent");
            }
            if (oldParamStrings != null) {
                holder.setParameterStrings(oldParamStrings.clone());
            }
            holder.setCoupledReferenceID(oldCoupledReferenceId);
            if (oldRawParameters != null) {
                holder.setRawParameters(oldRawParameters.clone());
            }
        }
    }

    /**
     * True for component types whose {@code parameterString[0]} slot stores a
     * control/portal signal name rather than a coupled component name.
     */
    private static boolean usesStringSlot0ForSignal(int type) {
        if (type == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                || type == CircuitTypCore.CTRL_FROM.getTypeNumber()
                || type == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
            return true;
        }
        CircuitTypCore typ = CircuitTypCore.findByTypeNumber(type);
        return typ != null && typ.isMotor();
    }

    /**
     * True when the component carries a name reference to {@code targetName}:
     * either the coupledComponent parameter or parameterString[0] (the slot
     * {@code ControlCalculatorBuilder.resolveCoupledElementIndex} reads by name).
     */
    private static boolean referencesName(CircuitModel.ComponentData comp, String targetName) {
        if (usesStringSlot0ForSignal(comp.getType())) {
            return false;
        }
        Object coupled = comp.getParameters().get("coupledComponent");
        if (coupled != null && targetName.contentEquals(coupled.toString())) {
            return true;
        }
        String[] ps = comp.getParameterStrings();
        return ps != null && ps.length > 0 && targetName.equals(ps[0]);
    }

    /**
     * Remaps every name reference to {@code oldName} onto {@code newName}
     * (gate drivers, switch back-references, ammeter/voltmeter targets).
     * Returns snapshots of every touched component for undo.
     */
    private static List<CouplingRefSnapshot> remapNameReferences(
            CircuitModel model, String oldName, String newName) {
        List<CouplingRefSnapshot> touched = new ArrayList<>();
        for (CircuitModel.ComponentData other : model.getAllComponents()) {
            if (!referencesName(other, oldName)) {
                continue;
            }
            touched.add(CouplingRefSnapshot.of(other));
            Object coupled = other.getParameters().get("coupledComponent");
            if (coupled != null && oldName.contentEquals(coupled.toString())) {
                other.setParameter("coupledComponent", newName);
            }
            String[] ps = other.getParameterStrings();
            if (ps != null && ps.length > 0 && oldName.equals(ps[0])) {
                ps[0] = newName;
            }
        }
        return touched;
    }

    private static void restoreNameReferences(List<CouplingRefSnapshot> snapshots) {
        for (CouplingRefSnapshot snap : snapshots) {
            snap.restore();
        }
    }

    /**
     * Clears every reference to the component being deleted so no gate,
     * meter, or mutual coupler is left pointing at a nonexistent target.
     * Returns snapshots of every touched component for undo.
     */
    private static List<CouplingRefSnapshot> clearReferencesTo(CircuitModel model, CircuitModel.ComponentData target) {
        String targetName = target.getName();
        long targetUid = target.getUniqueObjectIdentifier();
        List<CouplingRefSnapshot> touched = new ArrayList<>();
        for (CircuitModel.ComponentData other : model.getAllComponents()) {
            if (other == target) {
                continue;
            }
            boolean byName = targetName != null && !targetName.isBlank()
                    && referencesName(other, targetName);
            boolean byUid = targetUid != 0 && other.getCoupledReferenceID() == targetUid;
            boolean couplerSlot = false;
            double[] raw = other.getRawParameters();
            if (targetUid != 0
                    && other.getType() == CircuitTypCore.LK_M.getTypeNumber()
                    && raw != null && raw.length >= 3
                    && ((long) raw[1] == targetUid || (long) raw[2] == targetUid)) {
                couplerSlot = true;
            }
            if (!byName && !byUid && !couplerSlot) {
                continue;
            }
            touched.add(CouplingRefSnapshot.of(other));
            if (byName || byUid) {
                other.setParameter("coupledComponent", "");
                other.setCoupledReferenceID(0);
                String[] ps = other.getParameterStrings();
                if (ps != null && ps.length > 0 && targetName != null && targetName.equals(ps[0])) {
                    ps[0] = "NIX_NIX_NIX";
                }
            }
            if (couplerSlot) {
                if ((long) raw[1] == targetUid) {
                    raw[1] = 0.0;
                    other.setParameter("param1", 0.0);
                }
                if ((long) raw[2] == targetUid) {
                    raw[2] = 0.0;
                    other.setParameter("param2", 0.0);
                }
            }
        }
        return touched;
    }

    /**
     * Patches position, orientation, name and/or parameters of a component.
     *
     * <p>When the component moves or rotates, wire points that sit exactly on one of its
     * terminals (see {@link ComponentTerminals#terminalsOf}) are shifted to the new
     * terminal positions.</p>
     */
    public CircuitChangeMessage patchComponent(String circuitId, String name, ComponentPatchRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            CircuitModel.ComponentData comp = findComponent(model, name);

            int[] beforePosition = comp.getPosition().clone();
            int beforeOrientation = comp.getOrientation();
            String beforeName = comp.getName();
            double[] beforeParams = comp.getRawParameters().clone();
            Map<String, Object> beforeParameters = new LinkedHashMap<>(comp.getParameters());
            String[] beforeParamStrings = comp.getParameterStrings() != null
                    ? comp.getParameterStrings().clone() : new String[0];
            String[] beforeRawX = comp.getRawTerminalXLabels() != null
                    ? comp.getRawTerminalXLabels().clone() : new String[0];
            String[] beforeRawY = comp.getRawTerminalYLabels() != null
                    ? comp.getRawTerminalYLabels().clone() : new String[0];
            String[] beforeSemX = comp.getTerminalXLabels() != null
                    ? comp.getTerminalXLabels().clone() : new String[0];
            String[] beforeSemY = comp.getTerminalYLabels() != null
                    ? comp.getTerminalYLabels().clone() : new String[0];
            boolean signalTagPatch = request.parameters() != null && request.parameters().containsKey("signalTag");
            List<ComponentStateSnapshot> portalSnapshots = signalTagPatch
                    ? snapshotSignalPortals(model) : List.of();
            List<String> beforeWireLabels = signalTagPatch ? snapshotConnectionLabels(model) : List.of();

            int newX = request.x() != null ? snap(request.x()) : beforePosition[0];
            int newY = request.y() != null ? snap(request.y()) : beforePosition[1];
            int newOrientation = request.orientation() != null
                    ? normalizeOrientation(request.orientation()) : beforeOrientation;
            String newName = request.newName() != null && !request.newName().isBlank()
                    ? request.newName() : beforeName;
            if (!newName.equals(beforeName)) {
                requireNameFree(model, newName);
            }

            int dx = newX - beforePosition[0];
            int dy = newY - beforePosition[1];
            boolean orientationChanged = newOrientation != beforeOrientation;
            List<WirePointRef> wireEdits = new ArrayList<>();

            if (dx != 0 || dy != 0 || orientationChanged) {
                List<int[]> oldTerminals = ComponentTerminals.terminalsOf(comp, beforePosition, beforeOrientation);
                List<int[]> newTerminals = ComponentTerminals.terminalsOf(comp, new int[]{newX, newY}, newOrientation);
                for (int t = 0; t < oldTerminals.size() && t < newTerminals.size(); t++) {
                    int[] oldT = oldTerminals.get(t);
                    int[] newT = newTerminals.get(t);
                    if (oldT[0] == newT[0] && oldT[1] == newT[1]) continue;

                    for (int wIdx = 0; wIdx < model.getConnections().size(); wIdx++) {
                        CircuitModel.ConnectionData conn = model.getConnections().get(wIdx);
                        int[][] pts = conn.getPoints();
                        if (pts == null) continue;
                        for (int pIdx = 0; pIdx < pts.length; pIdx++) {
                            if (pts[pIdx][0] == oldT[0] && pts[pIdx][1] == oldT[1]) {
                                wireEdits.add(new WirePointRef(wIdx, pIdx, oldT[0], oldT[1], newT[0], newT[1]));
                                pts[pIdx][0] = newT[0];
                                pts[pIdx][1] = newT[1];
                                break;
                            }
                        }
                    }
                }
            }

            comp.getPosition()[0] = newX;
            comp.getPosition()[1] = newY;
            comp.setOrientation(newOrientation);
            comp.setName(newName);
            // Renaming must retarget every name reference (gate drivers, switch
            // back-references, meter targets) or they dangle while the uid
            // fallback masks it — until the stale name is recycled.
            List<CouplingRefSnapshot> refEdits = newName.equals(beforeName)
                    ? List.of() : remapNameReferences(model, beforeName, newName);
            if (request.parameters() != null && !request.parameters().isEmpty()) {
                applyParameterMap(comp, request.parameters(), model);
            }

            state.recordEdit(
                    () -> {
                        restoreComponent(comp, beforePosition, beforeOrientation, beforeName, beforeParams);
                        comp.getParameters().clear();
                        comp.getParameters().putAll(beforeParameters);
                        comp.setParameterStrings(beforeParamStrings);
                        comp.setRawTerminalXLabels(beforeRawX);
                        comp.setRawTerminalYLabels(beforeRawY);
                        comp.setTerminalXLabels(beforeSemX);
                        comp.setTerminalYLabels(beforeSemY);
                        restoreComponentSnapshots(portalSnapshots);
                        restoreConnectionLabels(model, beforeWireLabels);
                        restoreNameReferences(refEdits);
                        for (WirePointRef ref : wireEdits) {
                            if (ref.connectionIndex < model.getConnections().size()) {
                                int[][] pts = model.getConnections().get(ref.connectionIndex).getPoints();
                                if (pts != null && ref.pointIndex < pts.length) {
                                    pts[ref.pointIndex][0] = ref.originalX;
                                    pts[ref.pointIndex][1] = ref.originalY;
                                }
                            }
                        }
                    },
                    () -> {
                        comp.getPosition()[0] = newX;
                        comp.getPosition()[1] = newY;
                        comp.setOrientation(newOrientation);
                        comp.setName(newName);
                        if (!refEdits.isEmpty()) {
                            remapNameReferences(model, beforeName, newName);
                        }
                        for (WirePointRef ref : wireEdits) {
                            if (ref.connectionIndex < model.getConnections().size()) {
                                int[][] pts = model.getConnections().get(ref.connectionIndex).getPoints();
                                if (pts != null && ref.pointIndex < pts.length) {
                                    pts[ref.pointIndex][0] = ref.newX;
                                    pts[ref.pointIndex][1] = ref.newY;
                                }
                            }
                        }
                        if (request.parameters() != null && !request.parameters().isEmpty()) {
                            applyParameterMap(comp, request.parameters(), model);
                        }
                    });
            String compileError = maybeCheckScriptCompile(comp, request.parameters());
            return change(state, circuitId, "patchComponent",
                    toInfo(comp, familyOf(model, comp)), compileError);
        }
    }

    public CircuitChangeMessage deleteComponent(String circuitId, String name) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            CircuitModel.ComponentData comp = findComponent(model, name);
            List<CircuitModel.ComponentData> list = containingList(model, comp);

            int originalIndex = list.indexOf(comp);
            // Clear references to the doomed component (gates, meters, K coupler
            // uid slots) so nothing dangles; snapshots make the cleanup undoable.
            List<CouplingRefSnapshot> refEdits = clearReferencesTo(model, comp);
            list.remove(comp);

            state.recordEdit(
                    () -> {
                        list.add(Math.min(originalIndex, list.size()), comp);
                        restoreNameReferences(refEdits);
                    },
                    () -> {
                        clearReferencesTo(model, comp);
                        list.remove(comp);
                    });
            return change(state, circuitId, "deleteComponent", Map.of("name", name));
        }
    }

    // ========== Connections (wires) ==========

    public CircuitChangeMessage createConnection(String circuitId, ConnectionCreateRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            String type = normalizeConnectionType(request.type());
            int[][] points = snapPoints(request.points(), true);

            CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData(type, points);
            conn.setLabel(request.label() != null ? request.label() : "");
            conn.setEnabledShorted(1);
            model.getConnections().add(conn);

            state.recordEdit(
                    () -> model.getConnections().remove(conn),
                    () -> model.getConnections().add(conn));
            return change(state, circuitId, "createConnection",
                    toWireInfo(model.getConnections().size() - 1, conn));
        }
    }

    public CircuitChangeMessage patchConnection(String circuitId, int index, ConnectionPatchRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            CircuitModel.ConnectionData conn = connectionAt(model, index);

            int[][] beforePoints = conn.getPoints();
            String beforeLabel = conn.getLabel();
            int[][] newPoints = request.points() != null
                    ? snapPoints(request.points(), true) : beforePoints;
            String newLabel = request.label() != null ? request.label() : beforeLabel;

            Set<String> oldConnPoints = densifyToPointKeys(beforePoints);
            Set<String> newConnPoints = densifyToPointKeys(newPoints);
            Set<String> removedPoints = new HashSet<>(oldConnPoints);
            removedPoints.removeAll(newConnPoints);

            Set<String> activeWirePoints = new HashSet<>(newConnPoints);
            for (int w = 0; w < model.getConnections().size(); w++) {
                if (w == index) continue;
                CircuitModel.ConnectionData other = model.getConnections().get(w);
                if (other != null && other.getPoints() != null) {
                    activeWirePoints.addAll(densifyToPointKeys(other.getPoints()));
                }
            }

            List<LabelClearSnapshot> clearedLabels =
                    clearDisconnectedTerminalLabels(model, removedPoints, activeWirePoints);

            conn.setPoints(newPoints);
            conn.setLabel(newLabel);

            state.recordEdit(
                    () -> {
                        conn.setPoints(beforePoints);
                        conn.setLabel(beforeLabel);
                        applyLabelRestoration(clearedLabels);
                    },
                    () -> {
                        conn.setPoints(newPoints);
                        conn.setLabel(newLabel);
                        applyLabelClearing(clearedLabels);
                    });
            return change(state, circuitId, "patchConnection", toWireInfo(index, conn));
        }
    }

    public CircuitChangeMessage deleteConnection(String circuitId, int index) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            CircuitModel.ConnectionData conn = connectionAt(model, index);

            Set<String> connPoints = densifyToPointKeys(conn.getPoints());
            model.getConnections().remove(index);

            // Collect all points on remaining connections (densified)
            Set<String> remainingWirePoints = new HashSet<>();
            for (CircuitModel.ConnectionData remaining : model.getConnections()) {
                if (remaining != null && remaining.getPoints() != null) {
                    remainingWirePoints.addAll(densifyToPointKeys(remaining.getPoints()));
                }
            }

            List<LabelClearSnapshot> clearedLabels =
                    clearDisconnectedTerminalLabels(model, connPoints, remainingWirePoints);

            state.recordEdit(
                    () -> {
                        model.getConnections().add(Math.min(index, model.getConnections().size()), conn);
                        applyLabelRestoration(clearedLabels);
                    },
                    () -> {
                        model.getConnections().remove(conn);
                        applyLabelClearing(clearedLabels);
                    });
            return change(state, circuitId, "deleteConnection", Map.of("index", index));
        }
    }

    private static Set<String> densifyToPointKeys(int[][] points) {
        Set<String> set = new HashSet<>();
        if (points == null || points.length == 0) return set;
        if (points.length == 1) {
            if (points[0] != null && points[0].length >= 2) {
                set.add(points[0][0] + "," + points[0][1]);
            }
            return set;
        }
        for (int p = 0; p < points.length - 1; p++) {
            int[] p1 = points[p];
            int[] p2 = points[p + 1];
            if (p1 == null || p2 == null || p1.length < 2 || p2.length < 2) continue;
            int x1 = p1[0], y1 = p1[1];
            int x2 = p2[0], y2 = p2[1];
            if (x1 == x2 || y1 == y2) {
                int dx = Integer.compare(x2, x1);
                int dy = Integer.compare(y2, y1);
                int x = x1, y = y1;
                while (x != x2 || y != y2) {
                    set.add(x + "," + y);
                    if (x != x2) x += dx;
                    if (y != y2) y += dy;
                }
            } else {
                set.add(x1 + "," + y1);
            }
        }
        int[] last = points[points.length - 1];
        if (last != null && last.length >= 2) {
            set.add(last[0] + "," + last[1]);
        }
        return set;
    }

    private record LabelClearSnapshot(CircuitModel.ComponentData comp,
                                      boolean inputSide,
                                      String[] oldRaw,
                                      String[] oldSemantic) {}

    private static List<LabelClearSnapshot> clearDisconnectedTerminalLabels(
            CircuitModel model, Set<String> removedPoints, Set<String> remainingWirePoints) {
        List<LabelClearSnapshot> cleared = new ArrayList<>();
        if (removedPoints == null || removedPoints.isEmpty()) {
            return cleared;
        }
        for (CircuitModel.ComponentData comp : model.getAllComponents()) {
            int[] pos = comp.getPosition();
            int x = pos != null && pos.length >= 2 ? pos[0] : 0;
            int y = pos != null && pos.length >= 2 ? pos[1] : 0;
            int orient = comp.getOrientation() != 0 ? comp.getOrientation() : ComponentTerminals.NORTH_SOUTH;
            int[] dir = ComponentTerminals.isControlFamily(comp)
                    ? ComponentTerminals.controlFlowVector(orient)
                    : ComponentTerminals.flowVector(orient);
            int d = ComponentTerminals.TERMINAL_DISTANCE;

            String inPoint = (x - dir[0] * d) + "," + (y - dir[1] * d);
            String outPoint = (x + dir[0] * d) + "," + (y + dir[1] * d);

            if (removedPoints.contains(inPoint) && !remainingWirePoints.contains(inPoint)) {
                String[] raw = comp.getRawTerminalXLabels();
                String[] semantic = comp.getTerminalXLabels();
                if ((raw != null && raw.length > 0) || (semantic != null && semantic.length > 0)) {
                    cleared.add(new LabelClearSnapshot(comp, true,
                            raw != null ? raw.clone() : new String[0],
                            semantic != null ? semantic.clone() : new String[0]));
                    comp.setRawTerminalXLabels(new String[0]);
                    comp.setTerminalXLabels(new String[0]);
                }
            }
            if (removedPoints.contains(outPoint) && !remainingWirePoints.contains(outPoint)) {
                String[] raw = comp.getRawTerminalYLabels();
                String[] semantic = comp.getTerminalYLabels();
                if ((raw != null && raw.length > 0) || (semantic != null && semantic.length > 0)) {
                    cleared.add(new LabelClearSnapshot(comp, false,
                            raw != null ? raw.clone() : new String[0],
                            semantic != null ? semantic.clone() : new String[0]));
                    comp.setRawTerminalYLabels(new String[0]);
                    comp.setTerminalYLabels(new String[0]);
                }
            }
        }
        return cleared;
    }

    private static void applyLabelRestoration(List<LabelClearSnapshot> cleared) {
        for (LabelClearSnapshot snap : cleared) {
            if (snap.inputSide()) {
                snap.comp().setRawTerminalXLabels(snap.oldRaw());
                snap.comp().setTerminalXLabels(snap.oldSemantic());
            } else {
                snap.comp().setRawTerminalYLabels(snap.oldRaw());
                snap.comp().setTerminalYLabels(snap.oldSemantic());
            }
        }
    }

    private static void applyLabelClearing(List<LabelClearSnapshot> cleared) {
        for (LabelClearSnapshot snap : cleared) {
            if (snap.inputSide()) {
                snap.comp().setRawTerminalXLabels(new String[0]);
                snap.comp().setTerminalXLabels(new String[0]);
            } else {
                snap.comp().setRawTerminalYLabels(new String[0]);
                snap.comp().setTerminalYLabels(new String[0]);
            }
        }
    }

    // ========== Node labels ==========

    /**
     * Sets a node label on a component terminal. Terminals sharing a label
     * are electrically connected (label-based connectivity of the netlist).
     */
    public CircuitChangeMessage setNodeLabel(String circuitId, String componentName, NodeLabelRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            CircuitModel.ComponentData comp = findComponent(model, componentName);

            boolean inputSide = switch (request.side().toLowerCase()) {
                case "x", "input" -> true;
                case "y", "output" -> false;
                default -> throw badRequest("side must be 'x' (input) or 'y' (output)");
            };
            int index = request.terminalIndex();
            if (index < 0) {
                throw badRequest("terminalIndex must be >= 0");
            }
            String label = request.label() != null ? request.label() : "";

            if (Boolean.TRUE.equals(request.remove())) {
                String[] beforeRaw = sideArray(comp, inputSide, true).clone();
                String[] beforeSemantic = sideArray(comp, inputSide, false).clone();
                int count = Math.max(beforeRaw.length, beforeSemantic.length);
                if (index >= count) {
                    throw badRequest("terminalIndex " + index + " has no label to remove");
                }
                if (count <= 1) {
                    throw badRequest("cannot remove the last terminal label of a side");
                }

                removeAndShift(comp, inputSide, index);
                state.recordEdit(
                        () -> restoreSide(comp, inputSide, beforeRaw, beforeSemantic),
                        () -> removeAndShift(comp, inputSide, index));
                return change(state, circuitId, "removeNodeLabel", Map.of(
                        "component", componentName, "terminalIndex", index,
                        "side", inputSide ? "x" : "y"));
            }

            String[] beforeRaw = sideArray(comp, inputSide, true).clone();
            String[] beforeSemantic = sideArray(comp, inputSide, false).clone();

            growAndSet(comp, inputSide, index, label);

            state.recordEdit(
                    () -> restoreSide(comp, inputSide, beforeRaw, beforeSemantic),
                    () -> growAndSet(comp, inputSide, index, label));
            return change(state, circuitId, "setNodeLabel", Map.of(
                    "component", componentName, "terminalIndex", index,
                    "side", inputSide ? "x" : "y", "label", label));
        }
    }

    // ========== Undo / Redo ==========

    public CircuitChangeMessage undo(String circuitId) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitState.Edit edit = state.pollUndo();
            if (edit == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Nothing to undo");
            }
            edit.undo().run();
            return change(state, circuitId, "undo", Map.of());
        }
    }

    public CircuitChangeMessage redo(String circuitId) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitState.Edit edit = state.pollRedo();
            if (edit == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Nothing to redo");
            }
            edit.redo().run();
            return change(state, circuitId, "redo", Map.of());
        }
    }

    // ========== Editor snapshot ==========

    /**
     * Full editor snapshot: components with terminal labels, wires with
     * indices, render scale and current version.
     */
    public EditorModelResponse getEditorModel(String circuitId) {
        CircuitState state = requireState(circuitId);
        circuitFileService.touchCircuit(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;

            List<EditorModelResponse.Component> components = new ArrayList<>();
            appendComponents(components, model.getCircuitComponents(), "LK");
            appendComponents(components, model.getControlComponents(), "CONTROL");
            appendComponents(components, model.getThermalComponents(), "THERM");
            appendComponents(components, model.getSpecialComponents(), "SPECIAL");

            List<EditorModelResponse.Wire> wires = new ArrayList<>();
            for (int i = 0; i < model.getConnections().size(); i++) {
                CircuitModel.ConnectionData conn = model.getConnections().get(i);
                wires.add(new EditorModelResponse.Wire(i, conn.getType(), conn.getLabel(), conn.getPoints()));
            }

            List<GraphRegisterDto> registers = new ArrayList<>();
            if (model.getGraphRegisters() != null) {
                for (GraphRegisterData reg : model.getGraphRegisters()) {
                    registers.add(new GraphRegisterDto(
                            reg.id(),
                            reg.name(),
                            reg.numGraphs(),
                            reg.signals(),
                            reg.signalGraphs(),
                            reg.hiddenSignals(),
                            reg.yScaleMode(),
                            reg.cursorsEnabled(),
                            reg.defaultTStart(),
                            reg.defaultTEnd()
                    ));
                }
            }

            return new EditorModelResponse(circuitId, state.version.get(), state.filename,
                    model.getDisplayPixels(), model.getWorksheetSize(), components, wires,
                    simulationDefaults(model), registers, diskFilePathOrNull(model.getFilePath()));
        }
    }

    private static String diskFilePathOrNull(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return null;
        }
        String trimmed = filePath.trim();
        if (trimmed.indexOf('/') < 0 && trimmed.indexOf('\\') < 0) {
            return null;
        }
        try {
            return java.nio.file.Path.of(trimmed).getParent() != null ? trimmed : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Updates the full list of graph registers (oscilloscope tab configurations) for this circuit.
     * Records undo/redo operations and broadcasts the change event.
     */
    public CircuitChangeMessage setGraphRegisters(String circuitId, List<GraphRegisterDto> registers) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            List<GraphRegisterData> oldRegisters = new ArrayList<>(model.getGraphRegisters());

            List<GraphRegisterData> newRegisters = new ArrayList<>();
            if (registers != null) {
                for (GraphRegisterDto dto : registers) {
                    newRegisters.add(new GraphRegisterData(
                            dto.id(),
                            dto.name(),
                            dto.numGraphs(),
                            dto.signals(),
                            dto.signalGraphs(),
                            dto.hiddenSignals(),
                            dto.yScaleMode(),
                            dto.cursorsEnabled(),
                            dto.defaultTStart(),
                            dto.defaultTEnd()
                    ));
                }
            }

            model.setGraphRegisters(newRegisters);
            state.recordEdit(
                    () -> model.setGraphRegisters(oldRegisters),
                    () -> model.setGraphRegisters(newRegisters)
            );
            return change(state, circuitId, "setGraphRegisters", registers);
        }
    }

    /**
     * Sim panel pre-fill values from the file metadata; signals default to
     * the circuit's node labels when the file carries no dataContainerSignals.
     */
    private static EditorModelResponse.SimulationDefaults simulationDefaults(CircuitModel model) {
        List<String> signals = new ArrayList<>();
        String[] stored = model.getDataContainerSignals();
        if (stored != null) {
            for (String signal : stored) {
                if (signal != null && !signal.isBlank() && !signal.equals("[]")) {
                    signals.add(signal);
                }
            }
        }
        if (signals.isEmpty()) {
            LinkedHashSet<String> labels = new LinkedHashSet<>();
            for (CircuitModel.ComponentData comp : model.getAllComponents()) {
                collectLabel(labels, comp.getTerminalXLabels());
                collectLabel(labels, comp.getTerminalYLabels());
            }
            for (CircuitModel.ConnectionData conn : model.getConnections()) {
                collectLabel(labels, new String[] {conn.getLabel()});
            }
            signals.addAll(labels);
        }
        return new EditorModelResponse.SimulationDefaults(
                model.getTimeStep(), model.getSimulationDuration(),
                model.getSolverType().toString(), signals);
    }

    private static void collectLabel(Set<String> target, String[] labels) {
        for (String label : labels) {
            if (label == null) {
                continue;
            }
            String trimmed = label.trim();
            String lower = trimmed.toLowerCase();
            if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("NIX_NIX_NIX")
                    || lower.equals("0") || lower.equals("gnd") || lower.equals("ground")) {
                continue;
            }
            target.add(trimmed);
        }
    }

    private static void appendComponents(List<EditorModelResponse.Component> target,
                                         List<CircuitModel.ComponentData> source, String family) {
        for (CircuitModel.ComponentData comp : source) {
            Map<String, Object> params = new LinkedHashMap<>(comp.getParameters());
            if (!("CONTROL".equalsIgnoreCase(family) && comp.getType() < 1000)) {
                double[] defaults = DEFAULT_PARAMETERS.get(comp.getType());
                if (defaults != null) {
                    for (int i = 0; i < defaults.length; i++) {
                        params.putIfAbsent("param" + i, defaults[i]);
                    }
                }
            }
            String[] pStrings = comp.getParameterStrings();
            boolean isSignalPortal = comp.getType() == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                    || comp.getType() == CircuitTypCore.CTRL_FROM.getTypeNumber();
            boolean isSlot0Signal = usesStringSlot0ForSignal(comp.getType());
            if (pStrings != null && pStrings.length > 0 && pStrings[0] != null) {
                String first = pStrings[0].trim();
                if (first.startsWith("/")) first = first.substring(1);
                if (!first.isEmpty() && !first.equalsIgnoreCase("NIX_NIX_NIX")) {
                    if (isSignalPortal) {
                        params.put("signalTag", first);
                    } else if (comp.getType() == 1 || comp.getType() == 1001 || (comp.getName() != null && comp.getName().startsWith("VOLT"))) {
                        String second = pStrings.length > 1 && pStrings[1] != null ? pStrings[1].trim() : "";
                        if (second.startsWith("/")) second = second.substring(1);
                        if (!second.isEmpty() && !second.equalsIgnoreCase("NIX_NIX_NIX")) {
                            params.put("nodeA", first);
                            params.put("nodeB", second);
                        } else {
                            params.put("coupledComponent", first);
                        }
                    } else if (!isSlot0Signal) {
                        params.put("coupledComponent", first);
                    }
                }
            }
            if (comp.getParameters().containsKey("nodeA")) {
                params.put("nodeA", comp.getParameters().get("nodeA"));
            }
            if (comp.getParameters().containsKey("nodeB")) {
                params.put("nodeB", comp.getParameters().get("nodeB"));
            }
            if (comp.getParameters().containsKey("coupledComponent")) {
                params.put("coupledComponent", comp.getParameters().get("coupledComponent"));
            }
            if (isSlot0Signal) {
                params.remove("coupledComponent");
            }
            if (comp.getParameters().containsKey("signalTag")) {
                String tagVal = String.valueOf(comp.getParameters().get("signalTag")).trim().replaceFirst("^/+", "");
                params.put("signalTag", tagVal);
            }
            gecko.core.io.ComponentNamedParams.appendToDtoParams(comp, params);
            target.add(new EditorModelResponse.Component(
                    comp.getType(), comp.getName(), comp.getUniqueObjectIdentifier(), family,
                    comp.getPosition(), comp.getOrientation(),
                    params, comp.getTerminalXLabels(), comp.getTerminalYLabels()));
        }
    }

    // ========== Catalog ==========

    private static volatile List<CatalogResponse.CatalogEntry> catalog;

    public CatalogResponse getCatalog() {
        if (catalog == null) {
            List<CatalogResponse.CatalogEntry> entries = new ArrayList<>();
            for (CircuitTypCore typ : CircuitTypCore.values()) {
                if ((typ.isTerminal() && typ != CircuitTypCore.LK_GLOBAL_TERMINAL)
                        || typ == CircuitTypCore.C_JAVA_FUNCTION) {
                    continue;
                }
                String family;
                if (typ.isThermal()) {
                    family = "THERM";
                } else if (typ.isControl()) {
                    family = "CONTROL";
                } else if (typ.isSpecial()) {
                    family = "SPECIAL";
                } else {
                    family = "LK";
                }
                entries.add(new CatalogResponse.CatalogEntry(
                        typ.getTypeNumber(), typ.name(), family));
            }
            catalog = entries;
        }
        return new CatalogResponse(catalog);
    }

    // ========== Helpers ==========

    private CircuitState requireState(String circuitId) {
        CircuitState state = circuitFileService.getState(circuitId);
        if (state == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Circuit not found: " + circuitId);
        }
        return state;
    }

    private static String validateFamilyAndType(String family, Integer type) {
        if (family == null || type == null) {
            throw badRequest("family and type are required");
        }
        switch (family.toUpperCase()) {
            case "LK" -> {
                if (!CircuitTypCore.isValidTypeNumber(type)) {
                    throw badRequest("Unknown type number: " + type);
                }
                if (CircuitTypCore.fromTypeNumber(type).isThermal()) {
                    throw badRequest("Type " + CircuitTypCore.fromTypeNumber(type).name()
                            + " belongs to family THERM");
                }
                return "LK";
            }
            case "THERM" -> {
                if (!CircuitTypCore.isValidTypeNumber(type) || !CircuitTypCore.fromTypeNumber(type).isThermal()) {
                    throw badRequest("Unknown thermal type number: " + type);
                }
                return "THERM";
            }
            case "CONTROL" -> {
                int effType = switch (type) {
                    case 1 -> CircuitTypCore.CTRL_VOLT.getTypeNumber();
                    case 2 -> CircuitTypCore.CTRL_AMP.getTypeNumber();
                    case 3, 6 -> CircuitTypCore.CTRL_GATE.getTypeNumber();
                    case 5 -> CircuitTypCore.CTRL_SCOPE.getTypeNumber();
                    default -> type;
                };
                if (!CircuitTypCore.isValidTypeNumber(effType) || !CircuitTypCore.fromTypeNumber(effType).isControl()) {
                    throw badRequest("Unknown control type number: " + type);
                }
                return "CONTROL";
            }
            case "SPECIAL", "ANNOTATION" -> {
                if (type == CircuitTypCore.TEXTBOX.getTypeNumber()
                        || (CircuitTypCore.isValidTypeNumber(type) && CircuitTypCore.fromTypeNumber(type).isSpecial())) {
                    return "SPECIAL";
                }
                throw badRequest("Unknown special type number: " + type);
            }
            default -> throw badRequest(
                    "family must be LK, THERM, CONTROL or SPECIAL");
        }
    }

    private static String normalizeConnectionType(String type) {
        if (type == null || type.isBlank()) {
            return "LK";
        }
        return switch (type.toUpperCase()) {
            case "LK" -> "LK";
            case "CONTROL" -> "CONTROL";
            case "THERM", "THERMAL" -> "THERMAL";
            default -> throw badRequest("type must be LK, CONTROL or THERM");
        };
    }

    private static String baseName(int type) {
        if (type == CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber()) {
            return "CNATC";
        }
        String name = CircuitTypCore.fromTypeNumber(type).name();
        for (String prefix : new String[] {"LK_", "TH_", "REL_", "CTRL_", "SPECIAL_"}) {
            if (name.startsWith(prefix)) {
                return name.substring(prefix.length());
            }
        }
        return name;
    }

    private static String uniqueName(CircuitModel model, String requested, String base) {
        String candidate = requested != null && !requested.isBlank() ? requested : base;
        if (findComponentOrNull(model, candidate) == null) {
            return candidate;
        }
        if (candidate.equals(base)) {
            for (int suffix = 2; ; suffix++) {
                candidate = base + "_" + suffix;
                if (findComponentOrNull(model, candidate) == null) {
                    return candidate;
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Component name already exists: " + requested);
    }

    private static void requireNameFree(CircuitModel model, String name) {
        if (findComponentOrNull(model, name) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Component name already exists: " + name);
        }
    }

    private static CircuitModel.ComponentData findComponentOrNull(CircuitModel model, String name) {
        for (CircuitModel.ComponentData comp : model.getAllComponents()) {
            if (comp.getName().equals(name)) {
                return comp;
            }
        }
        return null;
    }

    private static CircuitModel.ComponentData findComponent(CircuitModel model, String name) {
        CircuitModel.ComponentData comp = findComponentOrNull(model, name);
        if (comp == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Component not found: " + name);
        }
        return comp;
    }

    private static List<CircuitModel.ComponentData> familyList(CircuitModel model, String family) {
        return switch (family) {
            case "LK" -> model.getCircuitComponents();
            case "THERM" -> model.getThermalComponents();
            case "CONTROL" -> model.getControlComponents();
            default -> model.getSpecialComponents();
        };
    }

    private static List<CircuitModel.ComponentData> containingList(CircuitModel model,
                                                                   CircuitModel.ComponentData comp) {
        for (List<CircuitModel.ComponentData> list : List.of(model.getCircuitComponents(),
                model.getControlComponents(), model.getThermalComponents(), model.getSpecialComponents())) {
            if (list.contains(comp)) {
                return list;
            }
        }
        throw new IllegalStateException("Component not in any family list: " + comp.getName());
    }

    private static String familyOf(CircuitModel model, CircuitModel.ComponentData comp) {
        if (model.getCircuitComponents().contains(comp)) {
            return "LK";
        }
        if (model.getControlComponents().contains(comp)) {
            return "CONTROL";
        }
        if (model.getThermalComponents().contains(comp)) {
            return "THERM";
        }
        return "SPECIAL";
    }

    private static CircuitModel.ConnectionData connectionAt(CircuitModel model, int index) {
        List<CircuitModel.ConnectionData> connections = model.getConnections();
        if (index < 0 || index >= connections.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No connection with index " + index + " (valid: 0.." + Math.max(0, connections.size() - 1) + ")");
        }
        return connections.get(index);
    }

    /**
     * Grid raster snapping: .ipes coordinates are integer grid units
     * (dpix is only the pixel render scale), so integer coordinates remain unchanged.
     */
    private static int snap(int value) {
        return value;
    }

    private static int[][] snapPoints(int[][] points, boolean requireTwo) {
        if (points == null || (requireTwo && points.length < 2)) {
            throw badRequest("A wire needs at least two [x, y] points");
        }
        int[][] snapped = new int[points.length][2];
        for (int i = 0; i < points.length; i++) {
            if (points[i] == null || points[i].length != 2) {
                throw badRequest("Each point must be [x, y]");
            }
            snapped[i][0] = snap(points[i][0]);
            snapped[i][1] = snap(points[i][1]);
        }
        return snapped;
    }

    /**
     * Orientation codes of the .ipes format (ComponentDirection old ordinals):
     * 501 = SOUTH_NORTH, 502 = WEST_EAST, 503 = NORTH_SOUTH (default),
     * 504 = EAST_WEST. Rotation cycles 503 -> 504 -> 501 -> 502 -> 503.
     */
    private static final int[] ORIENTATION_CYCLE = {503, 504, 501, 502};

    private static int normalizeOrientation(Integer orientation) {
        if (orientation == null) {
            return ORIENTATION_CYCLE[0];
        }
        for (int valid : ORIENTATION_CYCLE) {
            if (valid == orientation) {
                return orientation;
            }
        }
        throw badRequest("orientation must be one of 501 (SOUTH_NORTH), 502 (WEST_EAST), "
                + "503 (NORTH_SOUTH), 504 (EAST_WEST)");
    }

    /** Next orientation in the GUI rotation cycle (right-click / 'r' key). */
    static int rotateOrientation(int orientation) {
        for (int i = 0; i < ORIENTATION_CYCLE.length; i++) {
            if (ORIENTATION_CYCLE[i] == orientation) {
                return ORIENTATION_CYCLE[(i + 1) % ORIENTATION_CYCLE.length];
            }
        }
        return ORIENTATION_CYCLE[0];
    }

    /**
     * Default parameter arrays for new components, mirroring the classic GUI's
     * constructor defaults (see AbstractResistor, AbstractCapacitor, AbstractCircuitSource,
     * AbstractSemiconductor, AbstractSwitch). Sources carry the classic layout:
     * [0]=source type code, [1]=DC value / SIN peak amplitude, [2]=frequency,
     * [3]=offset, [4]=phase. Switches/diodes: [0]=dynamic resistance (state),
     * then type-specific values. The SIN amplitude lives in slot [1]; the
     * solver's amplitude slot [20] is derived from it at netlist build time.
     */
    private static final Map<Integer, double[]> DEFAULT_PARAMETERS = Map.ofEntries(
            Map.entry(1, new double[]{1000.0}),
            Map.entry(2, new double[]{3.0e-4, 0.0}),
            Map.entry(3, new double[]{100.0e-9, 0.0}),
            Map.entry(4, sourceDefaults(10.0)),
            Map.entry(5, sourceDefaults(1.0)),
            Map.entry(6, new double[]{10.0e-3, 0.6, 10.0e-3, 1.0e7}),
            Map.entry(7, new double[]{1.0e7, 10.0e-3, 1.0e7}),
            Map.entry(8, new double[]{1.0e7, 0.8, 10.0e-3, 1.0e7}),
            Map.entry(9, new double[]{0.98, 0.0, 0.0}),
            Map.entry(10, new double[]{1.0e7, 0.8, 10.0e-3, 1.0e7}),
            Map.entry(12, new double[]{1.0e-3, 0.0}),
            Map.entry(13, new double[]{0.0, 50.0e-6, 0.1e-6, 50.0, 1.0e-6, 5.0}),
            Map.entry(22, new double[]{90000.0, 0.12, 0.0, 0.0, 1.0e5, 10000.0, 0.0, 12.0, -12.0}),
            Map.entry(23, new double[]{10.0, 2.0, -1.0}),
            Map.entry(24, new double[]{1.0}),
            Map.entry(25, new double[]{1.0e-3, 0.0, 10.0}),
            Map.entry(26, new double[]{401.0, 100.0}),
            Map.entry(28, new double[]{1.0e7, 0.8, 10.0e-3, 1.0e7}),
            Map.entry(33, new double[]{0.0, 100.0, 60.0, 0.1, 1.0}),
            // Thermal & reluctance domain defaults follow CircuitTypCore numbering:
            // 41=TH_PvCHIP (mode, Pv, tempCoeff, refTemp), 42=TH_MODUL (Rth, Cth, T0), 44=TH_FLOW,
            // 45=TH_TEMP (temperature source), 46=TH_RTH (thermal resistance),
            // 47=TH_CTH (thermal capacitance), 48=TH_AMBIENT, 52=NONLIN_REL
            Map.entry(41, new double[]{401.0, 10.0, 0.0, 25.0}),
            Map.entry(42, new double[]{1.0, 1.0, 25.0}),
            Map.entry(44, new double[]{401.0, 10.0}),
            Map.entry(45, new double[]{401.0, 25.0}),
            Map.entry(46, new double[]{1.0}),
            Map.entry(47, new double[]{1.0, 25.0}),
            Map.entry(48, new double[]{401.0, 25.0}),
            Map.entry(52, new double[]{100.0, 1.0e-2, 0.0, 1000.0}),
            // Control domain defaults matching frontend/src/model/componentSchema.ts
            Map.entry(1000, new double[]{0.0}),
            Map.entry(1004, new double[]{404.0, 1.0, 100000.0, 0.0, 0.0, 0.5}),
            Map.entry(1005, new double[]{1.0}),
            Map.entry(1006, new double[]{1.0}),
            Map.entry(1007, new double[]{1.0, 0.01}),
            Map.entry(1008, new double[]{0.001}),
            Map.entry(1009, new double[]{0.0}),
            Map.entry(1015, new double[]{0.001}),
            Map.entry(1021, new double[]{-1.0, 1.0}),
            Map.entry(1030, new double[]{0.1}),
            Map.entry(1031, new double[]{0.001, 1.0}),
            Map.entry(1032, new double[]{1.0}),
            Map.entry(1037, new double[]{200.0e-9}),
            Map.entry(1051, new double[]{0.004, 50.0, 30.0}),
            Map.entry(1052, new double[]{2.0, 0.05, 20.0, 5.0, 0.01, 400.0}),
            Map.entry(1053, new double[]{600.0}),
            Map.entry(1054, new double[]{3.0}),
            Map.entry(1056, new double[]{0.02, 50.0}));

    private static double[] sourceDefaults(double dcValue) {
        double[] params = new double[5];
        params[0] = 401.0;   // QUELLE_DC
        params[1] = dcValue; // DC value, or peak amplitude when switched to SIN
        params[2] = 50.0;    // frequency
        return params;
    }

    private static double[] defaultParametersFor(CircuitModel.ComponentData comp) {
        if ("CONTROL".equalsIgnoreCase(comp.getFamily()) && comp.getType() < 1000) {
            return switch (comp.getType()) {
                case 3 -> new double[]{1.0}; // Legacy CONTROL constant
                default -> null;
            };
        }
        return DEFAULT_PARAMETERS.get(comp.getType());
    }

    private static void applyDefaultParameters(CircuitModel.ComponentData comp) {
        if (comp.getType() == CircuitTypCore.CTRL_SCRIPT.getTypeNumber()
                || comp.getType() == CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber()) {
            comp.setParameter("sourceCode", "yOUT[0] = xIN[0];");
            comp.setParameter("anzXIN", 1);
            comp.setParameter("anzYOUT", 1);
        } else if (comp.getType() == CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber()) {
            comp.setParameter("libraryPath", "");
            comp.setParameter("anzXIN", 3);
            comp.setParameter("anzYOUT", 2);
        } else if (comp.getType() == CircuitTypCore.TEXTBOX.getTypeNumber()) {
            comp.setParameter("text", "Note");
            comp.setParameter("width", 26);
            comp.setParameter("height", 14);
        }
        double[] defaults = defaultParametersFor(comp);
        if (defaults == null) {
            return;
        }
        comp.setRawParameters(defaults.clone());
        for (int i = 0; i < defaults.length; i++) {
            comp.setParameter("param" + i, defaults[i]);
        }
        String primaryKey = CircuitModel.ComponentData.resolveParameterKey(comp);
        int primarySlot = CircuitModel.ComponentData.resolveSemanticSlot(comp, primaryKey);
        double primaryValue = (primarySlot >= 0 && primarySlot < defaults.length)
                ? defaults[primarySlot] : defaults[0];
        comp.setParameter(primaryKey, primaryValue);
    }

    private static void applyParameterMap(CircuitModel.ComponentData comp, Map<String, Object> parameters, CircuitModel model) {
        if (parameters == null || parameters.isEmpty()) {
            return;
        }
        int maxIndex = -1;
        for (String key : parameters.keySet()) {
            Integer idx = parameterIndex(key);
            if (idx != null) {
                maxIndex = Math.max(maxIndex, idx);
            } else if (!isNamedControlParameter(comp, key) && !isNamedAnnotationParameter(comp, key)
                    && !"coupledComponent".equals(key)
                    && !gecko.core.io.ComponentNamedParams.isAllowed(comp, key)) {
                throw badRequest("Parameter keys must be 'param<index>', got: " + key);
            }
        }

        if (maxIndex >= 0) {
            double[] raw = Arrays.copyOf(comp.getRawParameters(),
                    Math.max(comp.getRawParameters().length, maxIndex + 1));
            for (Map.Entry<String, Object> entry : parameters.entrySet()) {
                Integer idx = parameterIndex(entry.getKey());
                if (idx != null && entry.getValue() instanceof Number n) {
                    raw[idx] = n.doubleValue();
                }
            }
            int typ = comp.getType();
            boolean isControlFamily = "CONTROL".equalsIgnoreCase(comp.getFamily());
            // When initial condition (param1) is modified, synchronize/clear legacy operating-point cache slots
            // so stale state from previously loaded or paused runs never overrides the user's setting.
            if (!isControlFamily && parameters.containsKey("param1") && parameters.get("param1") instanceof Number n) {
                double val = n.doubleValue();
                if (typ == 3) { // Capacitor: raw[1]=uC0, raw[2]=i0, raw[3]=uC, raw[4]=pX, raw[5]=pY
                    if (raw.length > 2) raw[2] = 0.0;
                    if (raw.length > 3) raw[3] = val;
                    if (raw.length > 4) raw[4] = val;
                    if (raw.length > 5) raw[5] = 0.0;
                } else if (typ == 2 && raw.length > 2) { // Inductor: raw[1]=iL0, raw[2]=i0
                    raw[2] = val;
                }
            }
            comp.setRawParameters(raw);
            // Keep the semantic primary alias (resistance/inductance/capacitance)
            // in sync with param0 so consumers of the named key never see a stale value.
            if (!isControlFamily && raw.length > 0 && (typ == 1 || typ == 2 || typ == 3)) {
                comp.setParameter(CircuitModel.ComponentData.resolveParameterKey(typ), raw[0]);
            }
            if (gecko.core.io.ComponentNamedParams.isConstant(comp)
                    && raw.length > 0 && parameters.containsKey("param0")) {
                comp.setParameter("value", raw[0]);
            }
        }
        String oldSignalTag = null;
        if (parameters.containsKey("signalTag")) {
            oldSignalTag = currentSignalTag(comp);
        }
        try {
            gecko.core.io.ComponentNamedParams.validateNumericPatch(parameters);
        } catch (IllegalArgumentException e) {
            throw badRequest(e.getMessage());
        }
        parameters.forEach(comp::setParameter);
        try {
            gecko.core.io.ComponentNamedParams.applyPatch(comp, parameters);
        } catch (IllegalArgumentException e) {
            throw badRequest(e.getMessage());
        }
        if (parameters.containsKey("signalTag")) {
            boolean isGoto = comp.getType() == CircuitTypCore.CTRL_GOTO.getTypeNumber();
            boolean isFrom = comp.getType() == CircuitTypCore.CTRL_FROM.getTypeNumber();
            Object rawTag = parameters.get("signalTag");
            String tag = stripLeadingSlashes(rawTag == null ? "" : rawTag.toString());
            if (tag.equalsIgnoreCase("NIX_NIX_NIX")) {
                tag = "";
            }
            String storedLabel = tag.isEmpty() ? "NIX_NIX_NIX" : tag;
            comp.setParameter("signalTag", tag);
            comp.setParameterStrings(new String[]{storedLabel, "NIX_NIX_NIX", "0"});
            if (isGoto) {
                comp.setTerminalXLabels(new String[]{storedLabel});
                comp.setRawTerminalXLabels(new String[]{storedLabel});
            } else if (isFrom) {
                comp.setTerminalYLabels(new String[]{storedLabel});
                comp.setRawTerminalYLabels(new String[]{storedLabel});
            }
            if (model != null && (isGoto || isFrom)
                    && oldSignalTag != null && !oldSignalTag.isEmpty()
                    && !oldSignalTag.equalsIgnoreCase(tag)) {
                // Renaming the source GOTO broadcasts the net rename to paired
                // FROM flags; editing a FROM is a single-flag re-bind so it can
                // be pointed at another existing GOTO without renaming that net.
                if (isGoto) {
                    renameMatchingPortals(model, comp, oldSignalTag, tag);
                }
                renameConnectedControlWireLabels(model, comp, oldSignalTag, tag);
            }
        } else if (parameters.containsKey("nodeA") || parameters.containsKey("nodeB")
                || parameters.containsKey("positiveNode") || parameters.containsKey("negativeNode")) {
            // The inspector patches one field at a time, so a request usually
            // carries only nodeA or only nodeB. The omitted node must keep its
            // stored value — blanking it would flip the voltmeter back into
            // across-component mode the moment the user clears a field to
            // retype it.
            String nA = resolveNodeName(parameters, comp, "nodeA", "positiveNode", "");
            String nB = resolveNodeName(parameters, comp, "nodeB", "negativeNode", "0");
            comp.setParameter("nodeA", nA);
            comp.setParameter("nodeB", nB);
            comp.setParameterStrings(new String[]{nA, nB, "0"});
            comp.setCoupledReferenceID(0);
            comp.setParameter("coupledComponent", "");
        } else if (parameters.containsKey("coupledComponent") || parameters.containsKey("measuredComponent")) {
            Object val = parameters.containsKey("coupledComponent")
                    ? parameters.get("coupledComponent")
                    : parameters.get("measuredComponent");
            String coupled = val == null ? "" : val.toString().trim();
            if (coupled.isEmpty() || coupled.equalsIgnoreCase("none") || coupled.equalsIgnoreCase("NIX_NIX_NIX")) {
                comp.setParameter("coupledComponent", "");
                comp.setCoupledReferenceID(0);
                // In node mode parameterStrings[0] holds the positive node label,
                // not a coupled component name — the clear-coupling patch (which
                // the node branch fires implicitly) must not clobber it.
                if (!isNodeModeActive(comp)
                        && comp.getParameterStrings() != null && comp.getParameterStrings().length > 0) {
                    comp.getParameterStrings()[0] = "NIX_NIX_NIX";
                }
            } else {
                comp.setParameter("coupledComponent", coupled);
                comp.setParameter("nodeA", "");
                comp.setParameter("nodeB", "");
                String[] pStrings = comp.getParameterStrings();
                if (pStrings == null || pStrings.length == 0) {
                    comp.setParameterStrings(new String[]{coupled, "NIX_NIX_NIX", "0"});
                } else {
                    pStrings[0] = coupled;
                    if (pStrings.length > 1) {
                        pStrings[1] = "NIX_NIX_NIX";
                    }
                }
                if (model != null) {
                    CircuitModel.ComponentData target = findComponentOrNull(model, coupled);
                    if (target != null) {
                        comp.setCoupledReferenceID(target.getUniqueObjectIdentifier());
                    } else {
                        comp.setCoupledReferenceID(0);
                    }
                }
            }
        }
    }

    /**
     * Resolves a voltmeter node name from a parameter patch: the request's own
     * key wins, then its legacy alias, then the component's stored value so a
     * single-field patch never wipes the other node mid-edit. The fallback
     * applies only when the component carries no stored value yet (a fresh
     * voltmeter, whose negative node defaults to ground "0").
     */
    private static String resolveNodeName(Map<String, Object> request, CircuitModel.ComponentData comp,
                                          String key, String legacyKey, String fallback) {
        Object value;
        if (request.containsKey(key)) {
            value = request.get(key);
        } else if (request.containsKey(legacyKey)) {
            value = request.get(legacyKey);
        } else {
            value = comp.getParameters().get(key);
            if (value == null) {
                return fallback;
            }
        }
        String s = String.valueOf(value);
        return s.equals("null") ? fallback : s;
    }

    /**
     * True when the voltmeter measures between two node labels (nodeA set)
     * rather than across a coupled component.
     */
    private static boolean isNodeModeActive(CircuitModel.ComponentData comp) {
        Object nA = comp.getParameters().get("nodeA");
        return nA != null && !String.valueOf(nA).isBlank() && !"null".equals(nA);
    }

    /**
     * Classic .ipes CONTROL-family scope type number. Kept as a local constant
     * because the unified {@link CircuitTypCore} namespace already assigns 5 to
     * the electrical current source LK_I; the CONTROL family only reuses the
     * number inside its own blocks.
     */
    private static final int LEGACY_CONTROL_SCOPE_TYPE = 5;

    /**
     * Named (non {@code param<index>}) parameters accepted by
     * {@link #applyParameterMap}. Only control/scope blocks may carry them:
     * modern catalog scopes ({@link CircuitTypCore#CTRL_SCOPE}), classic
     * CONTROL typ-5 scopes, any CONTROL-family block, and blocks following the
     * conventional SCOPE/OSZI name prefix used by imported legacy files (the
     * same detection heuristic the frontend applies).
     */
    private static String stripLeadingSlashes(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.startsWith("/") && trimmed.length() > 1) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed.equals("/") ? "" : trimmed;
    }

    private static String currentSignalTag(CircuitModel.ComponentData comp) {
        Object existing = comp.getParameters().get("signalTag");
        if (existing != null) {
            String cleaned = stripLeadingSlashes(existing.toString());
            if (!cleaned.isEmpty() && !cleaned.equalsIgnoreCase("NIX_NIX_NIX")) {
                return cleaned;
            }
        }
        String[] ps = comp.getParameterStrings();
        if (ps != null && ps.length > 0 && ps[0] != null) {
            String cleaned = stripLeadingSlashes(ps[0]);
            if (!cleaned.isEmpty() && !cleaned.equalsIgnoreCase("NIX_NIX_NIX")) {
                return cleaned;
            }
        }
        String[] labels = comp.getType() == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                ? comp.getRawTerminalXLabels()
                : comp.getRawTerminalYLabels();
        if (labels != null && labels.length > 0 && labels[0] != null) {
            String cleaned = stripLeadingSlashes(labels[0]);
            if (!cleaned.isEmpty() && !cleaned.equalsIgnoreCase("NIX_NIX_NIX")) {
                return cleaned;
            }
        }
        return "";
    }

    /**
     * Propagates a portal tag rename to every matching {@code CTRL_GOTO}/
     * {@code CTRL_FROM} portal so the paired flags never silently split.
     */
    private static void renameMatchingPortals(CircuitModel model, CircuitModel.ComponentData edited,
                                              String oldTag, String newTag) {
        String storedLabel = newTag == null || newTag.isEmpty() ? "NIX_NIX_NIX" : newTag;
        for (CircuitModel.ComponentData comp : model.getControlComponents()) {
            if (comp == edited) {
                continue;
            }
            int type = comp.getType();
            boolean isGoto = type == CircuitTypCore.CTRL_GOTO.getTypeNumber();
            boolean isFrom = type == CircuitTypCore.CTRL_FROM.getTypeNumber();
            if (!isGoto && !isFrom) {
                continue;
            }
            String current = currentSignalTag(comp);
            if (!oldTag.equalsIgnoreCase(current)) {
                continue;
            }
            comp.setParameter("signalTag", newTag == null ? "" : newTag);
            comp.setParameterStrings(new String[]{storedLabel, "NIX_NIX_NIX", "0"});
            if (isGoto) {
                comp.setTerminalXLabels(new String[]{storedLabel});
                comp.setRawTerminalXLabels(new String[]{storedLabel});
            } else {
                comp.setTerminalYLabels(new String[]{storedLabel});
                comp.setRawTerminalYLabels(new String[]{storedLabel});
            }
            renameConnectedControlWireLabels(model, comp, oldTag, newTag);
        }
    }

    /**
     * When a {@code CTRL_GOTO}/{@code CTRL_FROM} flag is renamed, also rename any
     * directly attached CONTROL wire whose bare label matches the old tag so the
     * stale tag does not remain aliased to the renamed net.
     */
    private static void renameConnectedControlWireLabels(CircuitModel model, CircuitModel.ComponentData comp,
                                                         String oldTag, String newTag) {
        if (model.getConnections() == null || model.getConnections().isEmpty()) {
            return;
        }
        List<int[]> terminals = ComponentTerminals.terminalsOf(comp, comp.getPosition(), comp.getOrientation());
        if (terminals.isEmpty()) {
            return;
        }
        int[] termPt = terminals.get(0);
        for (CircuitModel.ConnectionData conn : model.getConnections()) {
            if (conn == null || !"CONTROL".equalsIgnoreCase(conn.getType()) || conn.getPoints() == null) {
                continue;
            }
            String wireTag = stripLeadingSlashes(conn.getLabel());
            if (!oldTag.equalsIgnoreCase(wireTag)) {
                continue;
            }
            for (int[] pt : conn.getPoints()) {
                if (pt != null && pt.length >= 2 && pt[0] == termPt[0] && pt[1] == termPt[1]) {
                    conn.setLabel(newTag);
                    break;
                }
            }
        }
    }

    private static boolean isNamedControlParameter(CircuitModel.ComponentData comp, String key) {
        boolean isSignalPortal = comp.getType() == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                || comp.getType() == CircuitTypCore.CTRL_FROM.getTypeNumber();
        if ("signalTag".equals(key)) {
            return isSignalPortal;
        }
        boolean isControlOrScope = "CONTROL".equalsIgnoreCase(comp.getFamily())
                || comp.getType() == CircuitTypCore.CTRL_SCOPE.getTypeNumber()
                || comp.getType() == LEGACY_CONTROL_SCOPE_TYPE
                || (comp.getName() != null && (comp.getName().startsWith("SCOPE") || comp.getName().startsWith("OSZI")));
        return isControlOrScope && (
                "sourceCode".equals(key) ||
                "staticCode".equals(key) ||
                "staticVariables".equals(key) ||
                "anzXIN".equals(key) ||
                "anzYOUT".equals(key) ||
                "libraryPath".equals(key) ||
                "nativeCLibrary".equals(key) ||
                "nativeCLibraries".equals(key) ||
                "nodeA".equals(key) ||
                "nodeB".equals(key) ||
                "positiveNode".equals(key) ||
                "negativeNode".equals(key) ||
                "measuredComponent".equals(key) ||
                ScopeSettingsKeys.ALL_KEYS.contains(key)
        );
    }

    private static boolean isNamedAnnotationParameter(CircuitModel.ComponentData comp, String key) {
        boolean isAnnotation = comp.getType() == CircuitTypCore.TEXTBOX.getTypeNumber()
                || "SPECIAL".equalsIgnoreCase(comp.getFamily())
                || "ANNOTATION".equalsIgnoreCase(comp.getFamily())
                || (comp.getName() != null && comp.getName().startsWith("NOTE"));
        return isAnnotation && ("text".equals(key) || "width".equals(key) || "height".equals(key));
    }

    private static Integer parameterIndex(String key) {
        if (!key.startsWith("param")) {
            return null;
        }
        try {
            return Integer.parseInt(key.substring("param".length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }


    private static void restoreComponent(CircuitModel.ComponentData comp, int[] position, int orientation,
                                         String name, double[] params) {
        comp.getPosition()[0] = position[0];
        comp.getPosition()[1] = position[1];
        comp.setOrientation(orientation);
        comp.setName(name);
        comp.setRawParameters(params);
    }

    /** Full mutable state snapshot used for undo/redo of named/signal-tag edits. */
    private record ComponentStateSnapshot(
            CircuitModel.ComponentData component,
            Map<String, Object> parameters,
            String[] parameterStrings,
            String[] rawX,
            String[] rawY,
            String[] semX,
            String[] semY) {
        static ComponentStateSnapshot of(CircuitModel.ComponentData comp) {
            return new ComponentStateSnapshot(
                    comp,
                    new LinkedHashMap<>(comp.getParameters()),
                    comp.getParameterStrings() != null ? comp.getParameterStrings().clone() : new String[0],
                    comp.getRawTerminalXLabels() != null ? comp.getRawTerminalXLabels().clone() : new String[0],
                    comp.getRawTerminalYLabels() != null ? comp.getRawTerminalYLabels().clone() : new String[0],
                    comp.getTerminalXLabels() != null ? comp.getTerminalXLabels().clone() : new String[0],
                    comp.getTerminalYLabels() != null ? comp.getTerminalYLabels().clone() : new String[0]);
        }
    }

    private static List<ComponentStateSnapshot> snapshotSignalPortals(CircuitModel model) {
        List<ComponentStateSnapshot> snapshots = new ArrayList<>();
        for (CircuitModel.ComponentData c : model.getControlComponents()) {
            int t = c.getType();
            if (t == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                    || t == CircuitTypCore.CTRL_FROM.getTypeNumber()) {
                snapshots.add(ComponentStateSnapshot.of(c));
            }
        }
        return snapshots;
    }

    private static void restoreComponentSnapshots(List<ComponentStateSnapshot> snapshots) {
        for (ComponentStateSnapshot snap : snapshots) {
            CircuitModel.ComponentData c = snap.component();
            c.getParameters().clear();
            c.getParameters().putAll(snap.parameters());
            c.setParameterStrings(snap.parameterStrings());
            c.setRawTerminalXLabels(snap.rawX());
            c.setRawTerminalYLabels(snap.rawY());
            c.setTerminalXLabels(snap.semX());
            c.setTerminalYLabels(snap.semY());
        }
    }

    private static List<String> snapshotConnectionLabels(CircuitModel model) {
        List<String> labels = new ArrayList<>();
        if (model.getConnections() != null) {
            for (CircuitModel.ConnectionData conn : model.getConnections()) {
                labels.add(conn.getLabel());
            }
        }
        return labels;
    }

    private static void restoreConnectionLabels(CircuitModel model, List<String> labels) {
        if (model.getConnections() == null || labels.isEmpty()) {
            return;
        }
        for (int i = 0; i < model.getConnections().size() && i < labels.size(); i++) {
            model.getConnections().get(i).setLabel(labels.get(i));
        }
    }

    /** Raw side arrays when raw is non-empty, otherwise the semantic arrays. */
    private static String[] sideArray(CircuitModel.ComponentData comp, boolean inputSide, boolean raw) {
        if (raw) {
            return inputSide ? comp.getRawTerminalXLabels() : comp.getRawTerminalYLabels();
        }
        return inputSide ? comp.getTerminalXLabels() : comp.getTerminalYLabels();
    }

    /**
     * Grows the terminal label arrays of the given side to {@code index + 1}
     * entries and sets the label.
     */
    private static void growAndSet(CircuitModel.ComponentData comp, boolean inputSide, int index, String label) {
        String[] raw = grown(sideArray(comp, inputSide, true), index, label);
        String[] semantic = grown(sideArray(comp, inputSide, false), index, label);
        if (inputSide) {
            comp.setRawTerminalXLabels(raw);
            comp.setTerminalXLabels(semantic);
        } else {
            comp.setRawTerminalYLabels(raw);
            comp.setTerminalYLabels(semantic);
        }
    }

    private static void restoreSide(CircuitModel.ComponentData comp, boolean inputSide,
                                    String[] raw, String[] semantic) {
        if (inputSide) {
            comp.setRawTerminalXLabels(raw);
            comp.setTerminalXLabels(semantic);
        } else {
            comp.setRawTerminalYLabels(raw);
            comp.setTerminalYLabels(semantic);
        }
    }

    private static String[] grown(String[] array, int index, String label) {
        String[] result = Arrays.copyOf(array, Math.max(array.length, index + 1));
        result[index] = label;
        return result;
    }

    /**
     * Removes the label at {@code index} from both label arrays of the given
     * side, shifting the labels above down by one so the array shrinks.
     */
    private static void removeAndShift(CircuitModel.ComponentData comp, boolean inputSide, int index) {
        if (inputSide) {
            comp.setRawTerminalXLabels(removed(sideArray(comp, inputSide, true), index));
            comp.setTerminalXLabels(removed(sideArray(comp, inputSide, false), index));
        } else {
            comp.setRawTerminalYLabels(removed(sideArray(comp, inputSide, true), index));
            comp.setTerminalYLabels(removed(sideArray(comp, inputSide, false), index));
        }
    }

    private static String[] removed(String[] array, int index) {
        if (index >= array.length) {
            return array;
        }
        String[] result = new String[array.length - 1];
        System.arraycopy(array, 0, result, 0, index);
        System.arraycopy(array, index + 1, result, index, array.length - index - 1);
        return result;
    }

    private static ComponentInfo toInfo(CircuitModel.ComponentData comp, String family) {
        return new ComponentInfo(comp.getType(), comp.getName(), family, comp.getUniqueObjectIdentifier(),
                comp.getPosition(), comp.getOrientation(), comp.getParameters());
    }

    private static WireInfo toWireInfo(int index, CircuitModel.ConnectionData conn) {
        return new WireInfo(index, conn.getType(), conn.getLabel(), conn.getPoints());
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    // ========== Version bump + broadcast ==========

    /**
     * Updates simulation settings (timeStep, duration, solverType) live with undo/redo and WebSocket broadcast.
     */
    public CircuitChangeMessage patchSimSettings(String circuitId, SimSettingsPatchRequest request) {
        CircuitState state = requireState(circuitId);
        synchronized (state) {
            CircuitModel model = state.model;
            double oldDt = model.getTimeStep();
            double oldDuration = model.getSimulationDuration();
            SolverType oldSolver = model.getSolverType();

            double newDt = oldDt;
            double newDuration = oldDuration;
            SolverType newSolver = oldSolver;

            if (request.timeStep() != null) {
                double dt = request.timeStep();
                if (!Double.isFinite(dt) || dt <= 0.0) {
                    throw badRequest("timeStep must be a positive finite number");
                }
                newDt = dt;
            }
            if (request.duration() != null) {
                double dur = request.duration();
                if (!Double.isFinite(dur) || dur <= 0.0) {
                    throw badRequest("duration must be a positive finite number");
                }
                newDuration = dur;
            }
            if (request.solverType() != null && !request.solverType().isBlank()) {
                newSolver = parseSolverType(request.solverType());
            }

            final double fOldDt = oldDt;
            final double fOldDuration = oldDuration;
            final SolverType fOldSolver = oldSolver;
            final double fNewDt = newDt;
            final double fNewDuration = newDuration;
            final SolverType fNewSolver = newSolver;

            model.setTimeStep(fNewDt);
            model.setSimulationDuration(fNewDuration);
            model.setSolverType(fNewSolver);

            state.recordEdit(
                    () -> {
                        model.setTimeStep(fOldDt);
                        model.setSimulationDuration(fOldDuration);
                        model.setSolverType(fOldSolver);
                    },
                    () -> {
                        model.setTimeStep(fNewDt);
                        model.setSimulationDuration(fNewDuration);
                        model.setSolverType(fNewSolver);
                    });

            return change(state, circuitId, "patchSimSettings", simulationDefaults(model), null);
        }
    }

    private static SolverType parseSolverType(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (SolverType st : SolverType.values()) {
            if (st.toString().equalsIgnoreCase(normalized) || st.name().equalsIgnoreCase(normalized)) {
                return st;
            }
        }
        return switch (normalized) {
            case "be" -> SolverType.SOLVER_BE;
            case "trz", "trapezoid" -> SolverType.SOLVER_TRZ;
            case "gs", "gear" -> SolverType.SOLVER_GS;
            case "tr-bdf2", "trbdf2", "3" -> SolverType.SOLVER_TRBDF2;
            default -> throw badRequest("Unsupported solverType: " + raw
                    + " (expected backward-euler, trapezoidal, gear-shichman, or tr-bdf2)");
        };
    }

    private static String maybeCheckScriptCompile(CircuitModel.ComponentData comp, Map<String, Object> patchedParams) {
        if (patchedParams == null || patchedParams.isEmpty()) {
            return null;
        }
        int typ = comp.getType();
        if (typ != CircuitTypCore.CTRL_SCRIPT.getTypeNumber() && typ != CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber()) {
            return null;
        }
        boolean scriptTouched = patchedParams.containsKey("sourceCode")
                || patchedParams.containsKey("staticCode")
                || patchedParams.containsKey("staticVariables")
                || patchedParams.containsKey("blockConfig");
        if (!scriptTouched) {
            return null;
        }
        Map<String, Object> params = comp.getParameters();
        int nIn = toIntParam(params.get("anzXIN"), -1);
        if (nIn < 0) {
            nIn = toIntParam(params.get("numberInputTerminals"), -1);
        }
        if (nIn < 0) {
            String[] xLabels = comp.getRawTerminalXLabels();
            nIn = (xLabels != null && xLabels.length > 0) ? xLabels.length : 1;
        }
        int nOut = toIntParam(params.get("anzYOUT"), -1);
        if (nOut < 0) {
            nOut = toIntParam(params.get("numberOutputTerminals"), -1);
        }
        if (nOut < 0) {
            String[] yLabels = comp.getRawTerminalYLabels();
            nOut = (yLabels != null && yLabels.length > 0) ? yLabels.length : 1;
        }
        String sourceCode = stringParam(params.get("sourceCode"));
        String staticCode = stringParam(params.get("staticCode"));
        String staticVariables = stringParam(params.get("staticVariables"));
        ControlBlockConfig cfg = ControlBlockConfig.fromJson(stringParam(params.get("blockConfig")));
        ScriptBlockCalculator calc = new ScriptBlockCalculator(
                Math.max(0, nIn), Math.max(1, nOut), sourceCode, staticCode, staticVariables, cfg,
                comp.getTerminalXLabels(), comp.getTerminalYLabels());
        return calc.getCompileError();
    }

    private static String stringParam(Object val) {
        return val != null ? String.valueOf(val) : "";
    }

    private static int toIntParam(Object val, int fallback) {
        if (val instanceof Number n) {
            return n.intValue();
        }
        if (val != null) {
            try {
                return (int) Math.round(Double.parseDouble(String.valueOf(val).trim()));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private CircuitChangeMessage change(CircuitState state, String circuitId, String operation, Object payload) {
        return change(state, circuitId, operation, payload, null);
    }

    private CircuitChangeMessage change(CircuitState state, String circuitId, String operation, Object payload, String compileError) {
        circuitFileService.touchCircuit(circuitId);
        CircuitChangeMessage message = new CircuitChangeMessage(
                circuitId, state.version.incrementAndGet(), operation, payload, compileError);
        if (messagingTemplate != null) {
            try {
                messagingTemplate.convertAndSend("/topic/circuits/" + circuitId, message);
            } catch (Exception ignored) {
                // a failed broadcast must never break the edit itself
            }
        }
        return message;
    }
}
