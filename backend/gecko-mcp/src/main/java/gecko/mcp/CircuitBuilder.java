package gecko.mcp;

import gecko.core.allg.SolverType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * High-level circuit synthesis engine for GeckoCIRCUITS.
 *
 * <p>Translates human/LLM-readable JSON circuit definitions into a core
 * {@link CircuitModel} and serializes it through {@link CircuitFileWriter},
 * so generated projects carry the full-fidelity .ipes grammar (gzip, thermal
 * domain, scripter blocks) and round-trip through the engine's parser.</p>
 *
 * <p>Power and thermal components are placed on a collision-free grid with
 * their terminals spread exactly like the classic editor; control blocks use
 * the engine terminal geometry (inputs at (x - 2, y + i), outputs at
 * (x + 2, y + j) in screen grid coordinates for NORTH_SOUTH) and CONTROL wires
 * are routed orthogonally in disjoint lanes.</p>
 */
public final class CircuitBuilder {

    private CircuitBuilder() {
    }

    /** Grid x where the generic control block columns start. */
    private static final int CONTROL_BLOCK_BASE_X = 40;
    /** Vertical stride of control blocks (tallest block is the 3-input selector). */
    private static final int CONTROL_BLOCK_STRIDE = 5;
    /** Horizontal stride when wrapping control blocks to the next column. */
    private static final int CONTROL_BLOCK_COLUMN_STRIDE = 14;
    /** Feedback wires (routing leftwards) start this far left of the blocks. */
    private static final int FEEDBACK_LANE_BASE_OFFSET = 4;

    /** Default grid Y row for series (horizontal) power components. */
    private static final int SERIES_ROW_Y = 6;
    /** Default grid Y row for shunt (vertical to ground) power components. */
    private static final int SHUNT_ROW_Y = 12;
    /** Default grid Y row for the bottom ground return rail. */
    private static final int GROUND_RAIL_Y = 14;
    /** Default grid Y row for the ground symbol origin (pin is 2 units above at y = 14). */
    private static final int GROUND_SYMBOL_Y = 16;
    /** Horizontal grid pitch between consecutive auto-placed power components. */
    private static final int HORIZONTAL_PITCH = 8;
    /** Vertical grid offset step for parallel/antiparallel series branches. */
    private static final int PARALLEL_BRANCH_STEP_Y = 4;

    /** Orientation code: terminals point South then North (501). */
    private static final int ORIENT_SOUTH_NORTH = 501;
    /** Orientation code: terminals point West then East (502). */
    private static final int ORIENT_WEST_EAST = 502;
    /** Orientation code: terminals point North then South (503). */
    private static final int ORIENT_NORTH_SOUTH = 503;
    /** Orientation code: terminals point East then West (504). */
    private static final int ORIENT_EAST_WEST = 504;

    /** Web catalog control type numbers of the specially-placed blocks. */
    /**
     * Expands {@code BRAKE_CHOPPER} / {@code DC_BRAKE_CHOPPER} macro entries into
     * standard resistor + ideal switch + voltmeter + hysteresis script block + gate
     * entries using mutable copies so caller maps are never modified.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> expandBrakeChoppers(
            Map<String, Object> request,
            List<Map<String, Object>> rawComponents,
            List<String> warnings) {
        boolean any = false;
        for (Map<String, Object> c : rawComponents) {
            String t = String.valueOf(c.getOrDefault("type", "")).trim().toUpperCase(Locale.ROOT);
            if ("BRAKE_CHOPPER".equals(t) || "DC_BRAKE_CHOPPER".equals(t)) {
                any = true;
                break;
            }
        }
        if (!any) {
            return request;
        }
        Set<String> usedCompNames = new HashSet<>();
        Set<String> usedNetNames = new HashSet<>();
        for (Map<String, Object> c : rawComponents) {
            String t = String.valueOf(c.getOrDefault("type", "")).trim().toUpperCase(Locale.ROOT);
            if (!"BRAKE_CHOPPER".equals(t) && !"DC_BRAKE_CHOPPER".equals(t)) {
                Object n = c.get("name");
                if (n != null && !String.valueOf(n).isBlank()) {
                    usedCompNames.add(String.valueOf(n).trim());
                }
            }
            if (c.get("nodes") instanceof List<?> nl) {
                for (Object node : nl) {
                    if (node != null && !String.valueOf(node).isBlank()) {
                        usedNetNames.add(String.valueOf(node).trim());
                    }
                }
            }
        }
        if (request.get("control") instanceof Map<?, ?> cm) {
            for (String key : List.of("probes", "script_blocks", "blocks", "gates")) {
                if (cm.get(key) instanceof List<?> cl) {
                    for (Object item : cl) {
                        if (item instanceof Map<?, ?> im && im.get("name") != null) {
                            String nm = String.valueOf(im.get("name")).trim();
                            if (!nm.isEmpty()) usedCompNames.add(nm);
                        }
                    }
                }
            }
        }

        Map<String, Object> outReq = new LinkedHashMap<>(request);
        List<Map<String, Object>> expandedComps = new ArrayList<>();
        Map<String, Object> ctrl = request.get("control") instanceof Map<?, ?> cm
                ? new LinkedHashMap<>((Map<String, Object>) cm)
                : new LinkedHashMap<>();
        List<Map<String, Object>> probes = ctrl.get("probes") instanceof List<?> l
                ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>();
        List<Map<String, Object>> scriptBlocks = ctrl.get("script_blocks") instanceof List<?> l
                ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>();
        List<Map<String, Object>> gates = ctrl.get("gates") instanceof List<?> l
                ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>();

        Set<String> knownParams = Set.of("r_brake", "v_on", "v_off", "r_on", "r_off");
        int bcIdx = 1;
        for (Map<String, Object> c : rawComponents) {
            String t = String.valueOf(c.getOrDefault("type", "")).trim().toUpperCase(Locale.ROOT);
            if (!"BRAKE_CHOPPER".equals(t) && !"DC_BRAKE_CHOPPER".equals(t)) {
                expandedComps.add(c);
                continue;
            }
            Object rawName = c.get("name");
            String bcName;
            if (rawName == null) {
                do {
                    bcName = "BC" + (bcIdx++);
                } while (usedCompNames.contains(bcName));
            } else {
                bcName = String.valueOf(rawName).trim();
                if (bcName.isEmpty()) {
                    throw new IllegalArgumentException("BRAKE_CHOPPER 'name' must not be blank");
                }
            }
            if (!usedCompNames.add(bcName)) {
                throw new IllegalArgumentException("Duplicate component/macro name: '" + bcName + "'");
            }
            List<String> nodes = (List<String>) c.getOrDefault("nodes", List.of());
            if (nodes.size() != 2) {
                throw new IllegalArgumentException(
                        "BRAKE_CHOPPER '" + bcName + "' expects 2 nodes [dc_pos, dc_neg], got " + nodes.size());
            }
            Object pObj = c.get("parameters");
            if (pObj == null) pObj = c.get("params");
            Map<String, Object> params = pObj instanceof Map<?, ?> pm
                    ? (Map<String, Object>) pm : Map.of();
            for (Map.Entry<String, Object> pe : params.entrySet()) {
                if (!knownParams.contains(pe.getKey())) {
                    warnings.add("BRAKE_CHOPPER '" + bcName + "' unknown parameter '" + pe.getKey() + "' ignored.");
                } else if (!(pe.getValue() instanceof Number)) {
                    throw new IllegalArgumentException(
                            "BRAKE_CHOPPER '" + bcName + "' parameter '" + pe.getKey() + "' must be numeric, got: " + pe.getValue());
                }
            }
            double rBrake = getDouble(params, "r_brake", 40.0);
            double vOn = getDouble(params, "v_on", 390.0);
            double vOff = getDouble(params, "v_off", 370.0);
            double rOn = getDouble(params, "r_on", 0.05);
            double rOff = getDouble(params, "r_off", 1e6);
            if (!(rBrake > 0.0) || !Double.isFinite(rBrake)) {
                throw new IllegalArgumentException("BRAKE_CHOPPER '" + bcName + "' r_brake must be > 0");
            }
            if (!(rOn > 0.0) || !Double.isFinite(rOn) || !(rOff > rOn) || !Double.isFinite(rOff)) {
                throw new IllegalArgumentException("BRAKE_CHOPPER '" + bcName + "' requires 0 < r_on < r_off");
            }
            if (!(vOff > 0.0) || !(vOn > vOff) || !Double.isFinite(vOn) || !Double.isFinite(vOff)) {
                throw new IllegalArgumentException("BRAKE_CHOPPER '" + bcName + "' requires 0 < v_off < v_on");
            }

            String dcPos = nodes.get(0);
            String dcNeg = nodes.get(1);
            String mid = bcName + "_mid";
            if (!usedNetNames.add(mid)) {
                throw new IllegalArgumentException(
                        "BRAKE_CHOPPER '" + bcName + "' generated net '" + mid + "' collides with an existing net");
            }
            String swName = bcName + "_SW";
            String rName = bcName + "_R";
            String vName = bcName + "_V";
            String ctrlName = bcName + "_CTRL";
            String gateName = bcName + "_GATE";
            for (String gen : List.of(rName, swName, vName, ctrlName, gateName)) {
                if (!usedCompNames.add(gen)) {
                    throw new IllegalArgumentException(
                            "BRAKE_CHOPPER '" + bcName + "' generated component '" + gen + "' collides with an existing component");
                }
            }
            String vSig = bcName + "_vdc";
            String gSig = bcName + "_gate";

            expandedComps.add(Map.of(
                    "type", "RESISTOR",
                    "name", rName,
                    "nodes", List.of(dcPos, mid),
                    "parameters", Map.of("resistance", rBrake)));
            expandedComps.add(Map.of(
                    "type", "IDEAL_SWITCH",
                    "name", swName,
                    "nodes", List.of(mid, dcNeg),
                    "parameters", Map.of("r_on", rOn, "r_off", rOff)));

            Map<String, Object> probe = new LinkedHashMap<>();
            probe.put("type", "VOLTMETER");
            probe.put("name", vName);
            probe.put("node_a", dcPos);
            probe.put("node_b", dcNeg);
            probe.put("signal_name", vSig);
            probes.add(probe);

            Map<String, Object> script = new LinkedHashMap<>();
            script.put("name", ctrlName);
            script.put("in_signals", List.of(vSig));
            script.put("out_signals", List.of(gSig));
            script.put("static_variables", String.format(Locale.ROOT,
                    "double state = 0.0;%ndouble v_on = %.12g;%ndouble v_off = %.12g;%n", vOn, vOff));
            script.put("code", "if (xIN[0] >= v_on) { state = 1.0; } else if (xIN[0] <= v_off) { state = 0.0; }\n"
                    + "yOUT[0] = state;\nreturn yOUT;");
            scriptBlocks.add(script);

            Map<String, Object> gate = new LinkedHashMap<>();
            gate.put("name", gateName);
            gate.put("in_signal", gSig);
            gate.put("target_switch", swName);
            gates.add(gate);
        }

        ctrl.put("probes", probes);
        ctrl.put("script_blocks", scriptBlocks);
        ctrl.put("gates", gates);
        outReq.put("components", expandedComps);
        outReq.put("control", ctrl);
        return outReq;
    }

    private static final int TYP_PROBE_VOLT = CircuitTypCore.CTRL_VOLT.getTypeNumber();
    private static final int TYP_PROBE_AMP = CircuitTypCore.CTRL_AMP.getTypeNumber();
    private static final int TYP_SCRIPT = CircuitTypCore.CTRL_SCRIPT.getTypeNumber();
    private static final int TYP_GATE = CircuitTypCore.CTRL_GATE.getTypeNumber();

    /**
     * Synthesizes a complete {@link CircuitModel} from a declarative JSON specification
     * and writes it to the requested {@code output_path} in {@code .ipes} format.
     *
     * @param request map containing {@code output_path}, {@code simulation}, {@code components},
     *                and optional {@code thermal_components}, {@code thermal_networks},
     *                {@code control}, {@code connections}, and {@code notes} sections
     * @return summary map containing creation status, component/wire counts, and node map
     * @throws IOException if writing the {@code .ipes} file fails
     */
    public static Map<String, Object> create(Map<String, Object> request) throws IOException {
        String outputPathStr = (String) request.get("output_path");
        if (outputPathStr == null || outputPathStr.isBlank()) {
            throw new IllegalArgumentException("output_path is required");
        }
        Path outputPath = IpesSupport.resolve(outputPathStr);

        // 1. Simulation parameters
        @SuppressWarnings("unchecked")
        Map<String, Object> simParams = (Map<String, Object>) request.getOrDefault("simulation", Map.of());
        double dt = getDouble(simParams, "dt", 1e-6);
        double duration = getDouble(simParams, "duration",
                getDouble(simParams, "simulation_time", 20e-3));
        Object solverObj = simParams.getOrDefault("solver", 0);
        int solverCode = solverObj instanceof Number n ? n.intValue()
                : switch (String.valueOf(solverObj).toLowerCase(Locale.ROOT)) {
                    case "be", "backward-euler" -> 0;
                    case "trz", "trapezoidal" -> 1;
                    case "gs", "gear-shichman" -> 2;
                    case "tr-bdf2", "trbdf2", "3" -> 3;
                    default -> 0;
                };

        boolean compress = Boolean.TRUE.equals(request.get("compress"));

        // 2. Power components (expanding high-level macros such as BRAKE_CHOPPER)
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rawComponentsInput =
                (List<Map<String, Object>>) request.getOrDefault("components", List.of());
        if (rawComponentsInput.isEmpty()) {
            throw new IllegalArgumentException("at least one power component is required");
        }
        List<String> macroWarnings = new ArrayList<>();
        Map<String, Object> effectiveRequest = expandBrakeChoppers(request, rawComponentsInput, macroWarnings);
        request = effectiveRequest;
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rawComponents =
                (List<Map<String, Object>>) request.getOrDefault("components", List.of());

        CircuitModel model = new CircuitModel();
        model.setTimeStep(dt);
        model.setSimulationDuration(duration);
        model.setSolverType(solver(solverCode));

        long nextLkId = 100;
        long nextCtrlId = 2001;
        long nextThermId = 4001;

        Map<String, Long> componentIdMap = new LinkedHashMap<>();
        int gridX = 6;
        int maxRowY = 14;

        // power nets: net name -> terminal points (one ConnectionData per net)
        Map<String, Set<Point>> netToPoints = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>(macroWarnings);
        Set<String> knownTopLevel = Set.of(
                "output_path", "simulation", "compress", "components",
                "thermal_components", "thermal_networks", "control",
                "power_connections", "connections", "notes", "textboxes",
                "coupled_inductors", "parameterized_blocks", "controllers",
                "control_blocks", "name", "title", "description");
        for (String topKey : request.keySet()) {
            if (!knownTopLevel.contains(topKey)) {
                String hint = topKey.toLowerCase(Locale.ROOT).contains("coupl")
                        ? " (did you mean 'coupled_inductors'?)"
                        : "";
                warnings.add("Unknown top-level key '" + topKey + "' ignored" + hint + ".");
            }
        }
        Map<String, SeriesPlacement> seriesByNodePair = new HashMap<>();
        List<Map<String, Object>> deferredCouplers = new ArrayList<>();
        Set<String> coupledInductorNames = collectCoupledInductorNames(request, rawComponents);
        long[] lkIdCounter = new long[]{nextLkId};
        long[] thermIdCounter = new long[]{nextThermId};

        for (Map<String, Object> c : rawComponents) {
            String typeStr = (String) c.get("type");
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(typeStr);
            if (def == null) {
                throw new IllegalArgumentException("Unknown component type: '" + typeStr + "'");
            }
            if (!"POWER_LK".equals(def.domain())) {
                throw new IllegalArgumentException(
                        "Component '" + typeStr + "' is a " + def.domain() + " component; "
                                + "place it via the thermal_components or control section");
            }

            if (def.typeNumber() == 9) { // MUTUAL_INDUCTANCE / LK_M
                deferredCouplers.add(c);
                continue;
            }

            @SuppressWarnings("unchecked")
            List<String> rawNodes = (List<String>) c.getOrDefault("nodes", List.of());
            List<String> nodes = new ArrayList<>(rawNodes);
            if ((def.typeNumber() == 31 || def.typeNumber() == 32) && nodes.isEmpty()) {
                nodes.add("0");
            }
            if ((def.typeNumber() == 31 || def.typeNumber() == 32) && nodes.size() > 1) {
                nodes = new ArrayList<>(List.of(nodes.get(0)));
            }
            Object pObj = c.get("parameters");
            if (pObj == null) pObj = c.get("params");
            @SuppressWarnings("unchecked")
            Map<String, Object> params = (pObj instanceof Map) ? (Map<String, Object>) pObj : Map.of();
            int expectedPins = def.pins().isEmpty() ? 2 : def.pins().size();
            boolean isThreePhMotor = def.typeNumber() == 15 || def.typeNumber() == 18
                    || def.typeNumber() == 20 || def.typeNumber() == 21;
            boolean isWoundSm = def.typeNumber() == 16 || def.typeNumber() == 17;
            boolean validPinCount;
            if (def.typeNumber() == 14) {
                int mode = getInt(params, "excitation_mode", getInt(params, "param3", 0));
                int expected = mode == 0 ? 4 : 2;
                validPinCount = nodes.size() == expected;
                if (!validPinCount) {
                    throw new IllegalArgumentException("Component " + typeStr + " with excitation_mode=" + mode
                            + " expects " + expected + " nodes, got " + nodes.size());
                }
            } else if (isThreePhMotor || isWoundSm) {
                int winding = getInt(params, "winding_connection", getInt(params, "param19", 0));
                int expected = isWoundSm && winding == 1 ? 6 : (isWoundSm ? 5 : (winding == 1 ? 4 : 3));
                validPinCount = nodes.size() == expected;
                if (!validPinCount) {
                    throw new IllegalArgumentException("Component " + typeStr + " with winding_connection="
                            + winding + " expects " + expected + " nodes, got " + nodes.size());
                }
            } else {
                validPinCount = nodes.size() == expectedPins;
            }
            if (!validPinCount) {
                throw new IllegalArgumentException("Component " + typeStr + " expects "
                        + expectedPins + " nodes " + def.pins() + ", got " + nodes.size());
            }
            collectUnknownParamWarnings(warnings, (String) c.getOrDefault("name", typeStr), def, params);

            boolean hasExplicitOrient = c.containsKey("orientation");
            int orient = getOrientation(c, def);
            int posX = getInt(c, "x", -1);
            int posY = getInt(c, "y", -1);

            if (posX == -1 || posY == -1) {
                if (def.typeNumber() == 31 || def.typeNumber() == 32) {
                    posX = Math.max(4, gridX - HORIZONTAL_PITCH);
                    posY = GROUND_SYMBOL_Y;
                    orient = ORIENT_NORTH_SOUTH;
                } else if (def.typeNumber() == CircuitTypCore.LK_TRANS.getTypeNumber() || expectedPins > 2) {
                    posX = gridX;
                    posY = SHUNT_ROW_Y;
                    if (!hasExplicitOrient) {
                        orient = ORIENT_NORTH_SOUTH;
                    }
                    gridX += 10;
                } else if (nodes.size() == 2) {
                    String n0 = nodes.get(0);
                    String n1 = nodes.get(1);
                    boolean r0 = isReturnRailNode(n0);
                    boolean r1 = isReturnRailNode(n1);
                    if (r0 ^ r1) {
                        // Shunt component between active node and ground/return rail
                        posX = gridX;
                        posY = SHUNT_ROW_Y;
                        if (!hasExplicitOrient) {
                            orient = r1 ? ORIENT_NORTH_SOUTH : ORIENT_SOUTH_NORTH; // 503: top=n0, bottom=ret; 501: bottom=ret, top=n1
                        }
                        gridX += HORIZONTAL_PITCH;
                    } else if (r0 && r1 && !n0.equals(n1)) {
                        // Isolation bridge between two distinct return rails (e.g. R_ISO between sec_gnd and 0)
                        Set<Point> pts0 = netToPoints.get(n0);
                        Set<Point> pts1 = netToPoints.get(n1);
                        if (pts0 != null && !pts0.isEmpty() && pts1 != null && !pts1.isEmpty()) {
                            int min0 = pts0.stream().mapToInt(Point::x).min().orElse(0);
                            int max0 = pts0.stream().mapToInt(Point::x).max().orElse(0);
                            int min1 = pts1.stream().mapToInt(Point::x).min().orElse(0);
                            int max1 = pts1.stream().mapToInt(Point::x).max().orElse(0);
                            boolean n0IsLeft = max0 <= min1 || min0 < min1;
                            int leftMaxX = n0IsLeft ? max0 : max1;
                            int rightMinX = n0IsLeft ? min1 : min0;
                            int gap = rightMinX - leftMaxX;
                            int midX = (leftMaxX + rightMinX) / 2;
                            if (midX % 2 != 0) midX++;
                            posX = midX;
                            posY = gap >= 6 ? GROUND_RAIL_Y : GROUND_RAIL_Y + 4;
                            if (!hasExplicitOrient) {
                                orient = n0IsLeft ? ORIENT_WEST_EAST : ORIENT_EAST_WEST;
                            }
                        } else {
                            posX = gridX;
                            posY = GROUND_RAIL_Y;
                            if (!hasExplicitOrient) {
                                orient = isGroundNode(n0) ? ORIENT_WEST_EAST : ORIENT_EAST_WEST;
                            }
                            gridX += HORIZONTAL_PITCH;
                        }
                    } else if (!r0 && !r1 && coupledInductorNames.contains(name(c))) {
                        // Coupled transformer winding placed vertically so primary/secondary windings face each other
                        posX = gridX;
                        posY = 8;
                        if (!hasExplicitOrient) {
                            orient = ORIENT_NORTH_SOUTH;
                        }
                        gridX += HORIZONTAL_PITCH;
                    } else {
                        // Series component between two non-ground nodes (or both ground)
                        String pairKey = canonicalPairKey(n0, n1);
                        SeriesPlacement existing = seriesByNodePair.get(pairKey);
                        if (existing != null) {
                            // Parallel / antiparallel series branch (e.g. antiparallel diode across switch)
                            int pIdx = ++existing.parallelCount;
                            posX = existing.x;
                            posY = Math.max(2, SERIES_ROW_Y - PARALLEL_BRANCH_STEP_Y * pIdx);
                            if (!hasExplicitOrient) {
                                orient = n0.equals(existing.n0) ? ORIENT_WEST_EAST : ORIENT_EAST_WEST;
                            }
                        } else {
                            posX = gridX;
                            posY = SERIES_ROW_Y;
                            if (!hasExplicitOrient) {
                                orient = ORIENT_WEST_EAST;
                            }
                            seriesByNodePair.put(pairKey, new SeriesPlacement(posX, n0));
                            gridX += HORIZONTAL_PITCH;
                        }
                    }
                } else {
                    posX = gridX;
                    posY = HORIZONTAL_PITCH;
                    gridX += HORIZONTAL_PITCH;
                }
            }
            maxRowY = Math.max(maxRowY, posY + 2);

            // multi-pin split: X side = def.xPinCount pins, Y side = the rest
            int xSplit = Math.min(def.xPinCount(), nodes.size());
            List<String> xNodes = nodes.subList(0, xSplit);
            List<String> yNodes = nodes.subList(xSplit, nodes.size());
            List<Point> termA;
            List<Point> termB;
            if (def.typeNumber() == 31 || def.typeNumber() == 32) {
                termA = List.of(getTerminalA(posX, posY, orient));
                termB = List.of();
            } else if (def.typeNumber() == CircuitTypCore.LK_TRANS.getTypeNumber()) {
                // The netlist expands an ideal transformer into two windings
                // placed one grid pitch left/right of center; the wires must
                // touch exactly those expanded terminals.
                List<Point> primary = windingTerminals(posX, posY, orient, true);
                List<Point> secondary = windingTerminals(posX, posY, orient, false);
                termA = List.of(primary.get(0), primary.get(1));
                termB = List.of(secondary.get(0), secondary.get(1));
            } else if (def.typeNumber() == CircuitTypCore.LK_BJT.getTypeNumber()) {
                // collector = two-port input, base = classic offset (-2, 0),
                // emitter = two-port output
                termA = List.of(getTerminalA(posX, posY, orient), basePoint(posX, posY, orient));
                termB = List.of(getTerminalB(posX, posY, orient));
            } else if (def.typeNumber() == CircuitTypCore.LK_OPV1.getTypeNumber()) {
                // 3-pin op-amp matching ComponentTerminals.java: (+), (-), out
                termA = List.of(
                        rotatePinOffset(posX, posY, orient, 1, 2),
                        rotatePinOffset(posX, posY, orient, -1, 2));
                termB = List.of(rotatePinOffset(posX, posY, orient, 0, -2));
            } else if (def.typeNumber() == 15 || def.typeNumber() == 18
                    || def.typeNumber() == 20 || def.typeNumber() == 21) {
                // Exact NetlistBuilder pin offsets for PMSM and Induction motors
                termA = List.of(
                        rotatePinOffset(posX, posY, orient, -2, 1),
                        rotatePinOffset(posX, posY, orient, -2, 0),
                        rotatePinOffset(posX, posY, orient, -2, -1));
                termB = yNodes.isEmpty() ? List.of() : List.of(rotatePinOffset(posX, posY, orient, 2, 0));
            } else if (def.typeNumber() == 16 || def.typeNumber() == 17) {
                // Exact NetlistBuilder pin offsets for wound-rotor synchronous machines
                termA = List.of(
                        rotatePinOffset(posX, posY, orient, -2, 1),
                        rotatePinOffset(posX, posY, orient, -2, 0),
                        rotatePinOffset(posX, posY, orient, -2, -1));
                termB = yNodes.size() >= 3
                        ? List.of(
                                rotatePinOffset(posX, posY, orient, 2, 1),
                                rotatePinOffset(posX, posY, orient, 2, -1),
                                rotatePinOffset(posX, posY, orient, 2, 0))
                        : List.of(
                                rotatePinOffset(posX, posY, orient, 2, 1),
                                rotatePinOffset(posX, posY, orient, 2, -1));
            } else if (def.typeNumber() == 14 && nodes.size() == 4) {
                // Exact NetlistBuilder pin offsets for 4-pin separately excited DC motor
                termA = List.of(
                        rotatePinOffset(posX, posY, orient, -2, 1),
                        rotatePinOffset(posX, posY, orient, -2, -1));
                termB = List.of(
                        rotatePinOffset(posX, posY, orient, 2, 1),
                        rotatePinOffset(posX, posY, orient, 2, -1));
            } else if (def.typeNumber() == 54) {
                // Exact NetlistBuilder pin offsets for AVG_INVERTER (dc+, dc- -> u, v, w)
                termA = List.of(
                        rotatePinOffset(posX, posY, orient, -2, 1),
                        rotatePinOffset(posX, posY, orient, -2, -1));
                termB = List.of(
                        rotatePinOffset(posX, posY, orient, 2, 1),
                        rotatePinOffset(posX, posY, orient, 2, 0),
                        rotatePinOffset(posX, posY, orient, 2, -1));
            } else {
                termA = spreadTerminals(getTerminalA(posX, posY, orient), posX, posY, xNodes.size());
                termB = spreadTerminals(getTerminalB(posX, posY, orient), posX, posY, yNodes.size());
            }
            for (int pin = 0; pin < xNodes.size() && pin < termA.size(); pin++) {
                netToPoints.computeIfAbsent(xNodes.get(pin), k -> new LinkedHashSet<>()).add(termA.get(pin));
            }
            for (int pin = 0; pin < yNodes.size() && pin < termB.size(); pin++) {
                netToPoints.computeIfAbsent(yNodes.get(pin), k -> new LinkedHashSet<>()).add(termB.get(pin));
            }

            long uid = lkIdCounter[0]++;
            componentIdMap.put(name(c), uid);

            double[] paramArray = normalizeParams(def, params);
            applyRawParameters(paramArray, c.get("parameters_raw"));

            CircuitModel.ComponentData comp =
                    new CircuitModel.ComponentData(def.typeNumber(), name(c), posX, posY, orient);
            comp.setFamily("LK");
            comp.setRawParameters(paramArray);
            comp.setTerminalXLabels(xNodes.toArray(new String[0]));
            comp.setTerminalYLabels(yNodes.isEmpty() ? (def.typeNumber() == 31 || def.typeNumber() == 32 ? xNodes.toArray(new String[0]) : new String[0]) : yNodes.toArray(new String[0]));
            comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
            if (def.typeNumber() == 54) {
                applyAvgInverterSignals(comp, c, params);
            }
            comp.setUniqueObjectIdentifier(uid);
            applyNonlinearInductorSettings(comp, c);
            model.addCircuitComponent(comp);
        }

        // Process coupled inductors (MUTUAL_INDUCTANCE or coupled_inductors list)
        processCoupledInductors(request, deferredCouplers, model, componentIdMap, lkIdCounter);

        // 3. Thermal components & declarative thermal networks
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rawThermal =
                (List<Map<String, Object>>) request.getOrDefault("thermal_components", List.of());
        Map<String, Set<Point>> thermNetToPoints = new LinkedHashMap<>();
        int thermY = maxRowY + 14;
        for (Map<String, Object> c : rawThermal) {
            String typeStr = (String) c.get("type");
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(typeStr);
            if (def == null || !"THERM".equals(def.domain())) {
                throw new IllegalArgumentException(
                        "thermal_components entries must be thermal components, got: '" + typeStr + "'");
            }
            @SuppressWarnings("unchecked")
            List<String> nodes = (List<String>) c.getOrDefault("nodes", List.of());
            @SuppressWarnings("unchecked")
            Map<String, Object> params = (Map<String, Object>) c.getOrDefault("parameters", Map.of());

            int orient = getOrientation(c, def);
            int posX = getInt(c, "x", 4);
            int posY = getInt(c, "y", thermY);
            thermY = Math.max(thermY, posY + 6);
            maxRowY = Math.max(maxRowY, posY);

            if (def.typeNumber() == 50) { // TH_GLOBAL_TERMINAL
                String gndNode = !nodes.isEmpty() ? nodes.get(0) : "0";
                thermNetToPoints.computeIfAbsent(gndNode, k -> new LinkedHashSet<>()).add(getTerminalA(posX, posY, orient));
                CircuitModel.ComponentData comp =
                        new CircuitModel.ComponentData(50, name(c), posX, posY, orient);
                comp.setFamily("THERM");
                comp.setRawParameters(new double[]{});
                comp.setTerminalXLabels(new String[]{gndNode});
                comp.setTerminalYLabels(new String[]{gndNode});
                comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                long uid = thermIdCounter[0]++;
                comp.setUniqueObjectIdentifier(uid);
                componentIdMap.put(name(c), uid);
                model.addThermalComponent(comp);
            } else if (def.typeNumber() == 48) { // TH_AMBIENT (1-pin boundary reference)
                if (nodes.isEmpty() || nodes.size() > 2) {
                    throw new IllegalArgumentException("Thermal component " + typeStr + " expects 1 node (or 2 for legacy TREF)");
                }
                String ambNode = nodes.get(0);
                thermNetToPoints.computeIfAbsent(ambNode, k -> new LinkedHashSet<>()).add(getTerminalA(posX, posY, orient));
                CircuitModel.ComponentData comp =
                        new CircuitModel.ComponentData(48, name(c), posX, posY, orient);
                comp.setFamily("THERM");
                comp.setRawParameters(normalizeParams(def, params));
                comp.setTerminalXLabels(new String[]{ambNode});
                comp.setTerminalYLabels(new String[0]);
                comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                long uid = thermIdCounter[0]++;
                comp.setUniqueObjectIdentifier(uid);
                componentIdMap.put(name(c), uid);
                model.addThermalComponent(comp);
            } else if (def.typeNumber() == 41) { // TH_PvCHIP
                String targetSwitch = (String) c.getOrDefault("target_switch",
                        c.getOrDefault("target_component", c.get("target")));
                String outNode = nodes.size() == 1 ? nodes.get(0) : nodes.size() > 1 ? nodes.get(1) : "Tj";
                String inNode = nodes.size() > 1 ? nodes.get(0) : "NIX_NIX_NIX";
                Point termB = getTerminalB(posX, posY, orient);
                thermNetToPoints.computeIfAbsent(outNode, k -> new LinkedHashSet<>()).add(termB);
                if (!"NIX_NIX_NIX".equals(inNode)) {
                    Point termA = getTerminalA(posX, posY, orient);
                    thermNetToPoints.computeIfAbsent(inNode, k -> new LinkedHashSet<>()).add(termA);
                }
                CircuitModel.ComponentData comp =
                        new CircuitModel.ComponentData(41, name(c), posX, posY, orient);
                comp.setFamily("THERM");
                comp.setRawParameters(normalizeParams(def, params));
                comp.setTerminalXLabels(new String[]{inNode});
                comp.setTerminalYLabels(new String[]{outNode});
                if (targetSwitch != null) {
                    comp.setParameterStrings(new String[]{"/" + targetSwitch, "NIX_NIX_NIX", "0"});
                    Long switchUid = componentIdMap.get(targetSwitch);
                    if (switchUid != null) comp.setCoupledReferenceID(switchUid);
                } else {
                    comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                }
                long uid = thermIdCounter[0]++;
                comp.setUniqueObjectIdentifier(uid);
                componentIdMap.put(name(c), uid);
                model.addThermalComponent(comp);
            } else {
                if (nodes.size() != 2) {
                    throw new IllegalArgumentException("Thermal component " + typeStr + " expects 2 nodes");
                }
                Point termA = getTerminalA(posX, posY, orient);
                Point termB = getTerminalB(posX, posY, orient);
                thermNetToPoints.computeIfAbsent(nodes.get(0), k -> new LinkedHashSet<>()).add(termA);
                thermNetToPoints.computeIfAbsent(nodes.get(1), k -> new LinkedHashSet<>()).add(termB);

                CircuitModel.ComponentData comp =
                        new CircuitModel.ComponentData(def.typeNumber(), name(c), posX, posY, orient);
                comp.setFamily("THERM");
                comp.setRawParameters(normalizeParams(def, params));
                comp.setTerminalXLabels(new String[]{nodes.get(0)});
                comp.setTerminalYLabels(new String[]{nodes.get(1)});
                comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                long uid = thermIdCounter[0]++;
                comp.setUniqueObjectIdentifier(uid);
                componentIdMap.put(name(c), uid);
                model.addThermalComponent(comp);
            }
        }

        // Synthesize declarative thermal networks
        int thermEndY = synthesizeThermalNetworks(request, model, componentIdMap, thermNetToPoints, maxRowY + 8, thermIdCounter, warnings);
        if (!model.getThermalComponents().isEmpty()) {
            maxRowY = Math.max(maxRowY, thermEndY);
        }

        // 4. Control components
        @SuppressWarnings("unchecked")
        Map<String, Object> control = (Map<String, Object>) request.getOrDefault("control", Map.of());
        int ctrlY = maxRowY + 6;

        Map<String, Set<Point>> ctrlNetToPoints = new LinkedHashMap<>();
        // name -> PlacedControl for explicit wire routing
        Map<String, PlacedControl> controlsByName = new LinkedHashMap<>();

        int probeY = ctrlY;
        for (Map<String, Object> p : probeList(control)) {
            String name = name(p, "PROBE." + nextCtrlId);
            String type = (String) p.getOrDefault("type", "VOLTMETER");
            String signal = (String) p.getOrDefault("signal_name",
                    p.getOrDefault("signal", name.toLowerCase(Locale.ROOT)));
            int px = getInt(p, "x", 8);
            int py = getInt(p, "y", probeY);
            long uid = nextCtrlId++;

            if ("MOTOR_PROBE".equalsIgnoreCase(type) || "VIEWMOT".equalsIgnoreCase(type)) {
                String motorName = firstNonBlank(p, "target_component", "machine_name");
                if (motorName == null) motorName = firstNonBlank(p, "motor", "target");
                String sigKey = firstNonBlank(p, "signal_key", "motor_signal");
                if (sigKey == null) sigKey = firstNonBlank(p, "quantity", "channel");
                if (motorName == null || sigKey == null) {
                    throw new IllegalArgumentException(
                            "MOTOR_PROBE '" + name + "' requires target_component (motor name) and signal_key (e.g. 'omega_m', 'theta_e', 'Te').");
                }
                if (signal != null) {
                    ctrlNetToPoints.computeIfAbsent(signal, k -> new LinkedHashSet<>()).add(new Point(px + 2, py));
                }
                PlacedControl placed = new PlacedControl(name, 62, uid, px, py, 503,
                        List.of("NIX_NIX_NIX"), List.of(signal != null ? signal : "NIX_NIX_NIX"),
                        motorName + "." + sigKey, 0L, Map.of(), Map.of());
                controlsByName.put(name, placed);
                model.addControlComponent(placed.toComponentData());
                if (!p.containsKey("x") && !p.containsKey("y")) {
                    probeY += 3;
                }
                continue;
            }

            String targetName = (String) p.getOrDefault("target_component",
                    p.getOrDefault("target", p.get("component")));
            Long targetUid = targetName != null ? componentIdMap.get(targetName) : null;
            String nodeA = firstNonBlank(p, "node_a", "nodeA");
            String nodeB = firstNonBlank(p, "node_b", "nodeB");
            if (nodeA == null && p.get("nodes") instanceof List<?> probeNodes && probeNodes.size() >= 1) {
                nodeA = String.valueOf(probeNodes.get(0));
                if (probeNodes.size() >= 2) {
                    nodeB = String.valueOf(probeNodes.get(1));
                }
            }
            if (nodeA != null && nodeB == null) {
                nodeB = "0";
            }
            if (targetUid == null && nodeA == null) {
                throw new IllegalArgumentException(
                        "Probe " + name + " requires either target_component (an existing power/thermal component name) "
                                + "or node_a / node_b (net labels); got target_component='" + targetName + "'");
            }
            int typeNum = "AMMETER".equalsIgnoreCase(type) || "AMP".equalsIgnoreCase(type)
                    ? TYP_PROBE_AMP : TYP_PROBE_VOLT;

            if (signal != null) {
                ctrlNetToPoints.computeIfAbsent(signal, k -> new LinkedHashSet<>()).add(new Point(px + 2, py));
            }
            List<String> inLabels = List.of("NIX_NIX_NIX");
            List<String> outLabels = List.of(signal != null ? signal : "NIX_NIX_NIX");
            Map<String, Object> strParams = new LinkedHashMap<>();
            if (nodeA != null) {
                strParams.put("nodeA", nodeA);
                strParams.put("nodeB", nodeB != null ? nodeB : "0");
            }
            PlacedControl placed = new PlacedControl(name, typeNum, uid, px, py, 503,
                    inLabels, outLabels, targetName, targetUid != null ? targetUid : 0L,
                    Map.of(), strParams);
            controlsByName.put(name, placed);
            model.addControlComponent(placed.toComponentData());
            if (!p.containsKey("x") && !p.containsKey("y")) {
                probeY += 3;
            }
        }

        // Parameterized control blocks (SPWM, PI, Dead-Time)
        List<Map<String, Object>> autoGates = new ArrayList<>();
        Set<String> explicitlyGatedSwitches = new HashSet<>();
        for (Map<String, Object> g : gateList(control)) {
            String sw = (String) g.getOrDefault("target_switch",
                    g.getOrDefault("target_component", g.getOrDefault("target", g.get("switch"))));
            if (sw != null) explicitlyGatedSwitches.add(sw);
        }

        long[] ctrlIdCounter = new long[]{nextCtrlId};
        List<Map<String, Object>> synthesizedScriptBlocks =
                collectParameterizedBlocks(request, control, ctrlIdCounter, autoGates, explicitlyGatedSwitches);
        nextCtrlId = ctrlIdCounter[0];

        List<Map<String, Object>> allScriptBlocks = new ArrayList<>(scriptList(control));
        for (Map<String, Object> b : blockList(control)) {
            if (!isParameterizedBlock(b) && isScriptBlockEntry(b)) {
                allScriptBlocks.add(b);
            }
        }
        allScriptBlocks.addAll(synthesizedScriptBlocks);

        int mcuY = ctrlY;
        for (Map<String, Object> sb : allScriptBlocks) {
            String name = name(sb, "CTRL_MCU");
            @SuppressWarnings("unchecked")
            List<String> inputs = (List<String>) sb.getOrDefault("inputs",
                    sb.getOrDefault("in_signals", sb.getOrDefault("input_signals", List.of())));
            @SuppressWarnings("unchecked")
            List<String> outputs = (List<String>) sb.getOrDefault("outputs",
                    sb.getOrDefault("out_signals", sb.getOrDefault("output_signals", List.of())));
            @SuppressWarnings("unchecked")
            List<String> scriptSwitches = (List<String>) sb.getOrDefault("switches",
                    sb.getOrDefault("target_switches", List.of()));
            for (int swIdx = 0; swIdx < scriptSwitches.size() && swIdx < outputs.size(); swIdx++) {
                String swName = scriptSwitches.get(swIdx);
                String sigName = outputs.get(swIdx);
                if (swName != null && !swName.isBlank() && !explicitlyGatedSwitches.contains(swName)) {
                    explicitlyGatedSwitches.add(swName);
                    autoGates.add(Map.of(
                            "name", "GATE_" + swName,
                            "target_switch", swName,
                            "in_signal", sigName
                    ));
                }
            }
            String sourceCode = (String) sb.getOrDefault("source_code",
                    sb.getOrDefault("code", sb.getOrDefault("sourceCode", "")));
            String staticVariables = (String) sb.getOrDefault("static_variables",
                    sb.getOrDefault("staticVariables", ""));
            String staticCode = (String) sb.getOrDefault("static_code",
                    sb.getOrDefault("staticCode", ""));

            int mcuX = getInt(sb, "x", 20);
            int curMcuY = getInt(sb, "y", mcuY);

            long uid = nextCtrlId++;
            for (int inIdx = 0; inIdx < inputs.size(); inIdx++) {
                ctrlNetToPoints.computeIfAbsent(inputs.get(inIdx), k -> new LinkedHashSet<>())
                        .add(new Point(mcuX - 2, curMcuY + inIdx));
            }
            for (int outIdx = 0; outIdx < outputs.size(); outIdx++) {
                ctrlNetToPoints.computeIfAbsent(outputs.get(outIdx), k -> new LinkedHashSet<>())
                        .add(new Point(mcuX + 2, curMcuY + outIdx));
            }

            PlacedControl placed = new PlacedControl(name, TYP_SCRIPT, uid, mcuX, curMcuY, 503,
                    inputs, outputs, null, 0L,
                    Map.of("sourceCode", sourceCode, "staticCode", staticCode,
                            "staticVariables", staticVariables,
                            "anzXIN", inputs.size(), "anzYOUT", outputs.size()),
                    Map.of());
            controlsByName.put(name, placed);
            model.addControlComponent(placed.toComponentData());
            if (!sb.containsKey("x") && !sb.containsKey("y")) {
                mcuY += Math.max(inputs.size(), outputs.size()) + 4;
            }
        }

        List<Map<String, Object>> allGates = new ArrayList<>(gateList(control));
        allGates.addAll(autoGates);

        int defaultGateX = 32 + Math.max(0, allGates.size() - 4) * 2;
        int gateY = ctrlY;
        for (Map<String, Object> g : allGates) {
            String name = name(g, "GATE." + nextCtrlId);
            String targetName = (String) g.getOrDefault("target_switch",
                    g.getOrDefault("target_component", g.getOrDefault("target", g.get("switch"))));
            Long targetUid = componentIdMap.get(targetName);
            if (targetUid == null) {
                throw new IllegalArgumentException(
                        "Gate " + name + " references unknown switch: '" + targetName + "'");
            }
            String signal = (String) g.getOrDefault("in_signal",
                    g.getOrDefault("signal", g.get("signal_name")));

            int gx = getInt(g, "x", defaultGateX);
            int gy = getInt(g, "y", gateY);

            long uid = nextCtrlId++;
            if (signal != null) {
                ctrlNetToPoints.computeIfAbsent(signal, k -> new LinkedHashSet<>()).add(new Point(gx - 2, gy));
            }
            PlacedControl placed = new PlacedControl(name, TYP_GATE, uid, gx, gy, 503,
                    List.of(signal != null ? signal : "NIX_NIX_NIX"), List.of("NIX_NIX_NIX"),
                    targetName, targetUid, Map.of(), Map.of());
            controlsByName.put(name, placed);
            model.addControlComponent(placed.toComponentData());
            if (!g.containsKey("x") && !g.containsKey("y")) {
                gateY += 3;
            }
        }

        // Generic control blocks from the catalog (CONSTANT, PI, COMPARATOR, ...)
        int blockX = CONTROL_BLOCK_BASE_X;
        int blockY = ctrlY;
        for (Map<String, Object> b : blockList(control)) {
            if (isParameterizedBlock(b) || isScriptBlockEntry(b)) {
                continue;
            }
            String typeStr = (String) b.get("type");
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(typeStr);
            if (def == null || !"CONTROL".equals(def.domain())) {
                throw new IllegalArgumentException(
                        "control blocks entries must be control components, got: '" + typeStr + "'");
            }
            if (def.typeNumber() == 88) {
                throw new IllegalArgumentException(
                        "C library blocks (NATIVE_C, typ 88) cannot be created via MCP by design; "
                        + "place and configure them in the GUI.");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> params = (Map<String, Object>) b.getOrDefault("parameters", Map.of());
            String outputLabel = (String) b.getOrDefault("output_label", b.get("signal_name"));
            List<String> inLabels = stringList(b, "in_signals", "inputs", "input_signals");
            List<String> outLabels = stringList(b, "out_signals", "outputs", "output_signals");
            if (outLabels.isEmpty()) {
                outLabels = outputLabel == null ? List.of("NIX_NIX_NIX") : List.of(outputLabel);
            }

            int posX = getInt(b, "x", blockX);
            int posY = getInt(b, "y", blockY);
            int orientation = getInt(b, "orientation", 503);

            long uid = nextCtrlId++;
            Map<String, Object> strParams = controlStringParams(b);
            if (strParams.isEmpty() && !params.isEmpty()) {
                strParams = controlStringParams(params);
            }
            PlacedControl placed = new PlacedControl(name(b, def.defaultPrefix() + "." + uid),
                    def.typeNumber(), uid, posX, posY, orientation,
                    inLabels, outLabels,
                    null, 0L, normalizeControlParams(def, params),
                    strParams);
            collectUnknownParamWarnings(warnings, placed.name(), def, params);
            controlsByName.put(placed.name(), placed);
            model.addControlComponent(placed.toComponentData());
            if (!b.containsKey("x") && !b.containsKey("y")) {
                int pinSpan = Math.max(Math.max(1, def.xPinCount()),
                        Math.max(1, def.pins().size() - def.xPinCount()));
                blockY += Math.max(CONTROL_BLOCK_STRIDE, pinSpan + 3);
                if (blockY > ctrlY + 48) {
                    blockY = ctrlY;
                    blockX += CONTROL_BLOCK_COLUMN_STRIDE;
                }
            }
        }

        // 5. Obstacle-aware, collision-free CONTROL wire router shared between
        // explicit control.wires and label-matched script/gate/probe signal nets
        ControlRouter controlRouter = new ControlRouter(controlsByName.values());
        for (Map<String, Object> w : wireList(control)) {
            String from = (String) w.get("from");
            String to = (String) w.get("to");
            PlacedControl source = from != null ? controlsByName.get(from) : null;
            PlacedControl target = to != null ? controlsByName.get(to) : null;
            if (source == null || target == null) {
                throw new IllegalArgumentException("Control wire '" + from + "' -> '" + to
                        + "' references unknown control blocks");
            }
            int fromOutput = (int) getDouble(w, "from_output", 0);
            int toInput = (int) getDouble(w, "to_input", 0);
            Point start = source.outputPoint(source.orientation(), fromOutput);
            Point end = target.inputPoint(target.orientation(), toInput);
            String netKey = "SRC:" + start.x() + "," + start.y();
            List<Point> path;
            if (w.containsKey("points")) {
                path = parsePoints((List<?>) w.get("points"));
                controlRouter.registerPath(path, netKey);
            } else {
                path = controlRouter.route(start, end, netKey);
            }
            CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData("CONTROL", toPoints(path));
            conn.setConnectorType(1);
            model.addConnection(conn);
        }

        // 6. LK, CONTROL, and THERMAL connections
        List<Map<String, Object>> explicitPowerConns = asMapList(request.get("power_connections"));
        if (explicitPowerConns.isEmpty()) {
            explicitPowerConns = asMapList(request.get("connections"));
        }

        Set<String> explicitlyConnectedNets = new HashSet<>();
        if (!explicitPowerConns.isEmpty()) {
            for (Map<String, Object> cDef : explicitPowerConns) {
                String net = (String) cDef.getOrDefault("net", cDef.get("label"));
                if (net != null) {
                    explicitlyConnectedNets.add(net);
                }
                int connectorType = getInt(cDef, "connector_type", 0);
                String type = (String) cDef.getOrDefault("type",
                        connectorType == 1 ? "CONTROL" : connectorType == 2 ? "THERMAL" : "LK");
                List<Point> pts = parsePoints((List<?>) cDef.get("points"));
                if (pts.size() >= 2) {
                    CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData(type, toPoints(pts));
                    conn.setConnectorType(connectorType);
                    if (net != null && !net.isBlank()) {
                        conn.setLabel(net);
                    }
                    model.addConnection(conn);
                }
            }
        }

        // Auto-generate orthogonal LK connections for nets not explicitly defined
        routeDomainNets(model, netToPoints, explicitlyConnectedNets, model.getCircuitComponents(), "LK", 0);

        // Auto-generate orthogonal CONTROL connections for signal nets (sharing the same collision-free router)
        routeControlSignalNets(model, ctrlNetToPoints, controlRouter);

        // Auto-generate orthogonal THERMAL connections for thermal nets
        routeDomainNets(model, thermNetToPoints, explicitlyConnectedNets, model.getThermalComponents(), "THERMAL", 2);

        // 7. Documentation notes / textboxes (SPECIAL domain)
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rawNotes =
                (List<Map<String, Object>>) request.getOrDefault("notes",
                        request.getOrDefault("textboxes", List.of()));
        long nextSpecialId = 5001;
        for (Map<String, Object> note : rawNotes) {
            String noteName = name(note, "NOTE." + nextSpecialId);
            String text = (String) note.getOrDefault("text", "## Circuit Notes\nWrite markdown documentation here.");
            int posX = getInt(note, "x", 10);
            int posY = getInt(note, "y", 4);
            int width = getInt(note, "width", 26);
            int height = getInt(note, "height", 14);
            CircuitModel.ComponentData comp = new CircuitModel.ComponentData(2001, noteName, posX, posY, 503);
            comp.setFamily("SPECIAL");
            comp.setUniqueObjectIdentifier(nextSpecialId++);
            comp.setRawParameters(new double[]{});
            comp.setTerminalXLabels(new String[]{});
            comp.setTerminalYLabels(new String[]{});
            comp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
            comp.getParameters().put("text", text);
            comp.getParameters().put("width", width);
            comp.getParameters().put("height", height);
            model.addSpecialComponent(comp);
        }

        // 7. Serialize through the full-fidelity core writer
        byte[] bytes = CircuitFileWriter.write(model, compress, CircuitFileWriter.TokenLanguage.ENGLISH);
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        Files.write(outputPath, bytes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "CREATED");
        result.put("output_path", outputPath.toString());
        result.put("power_components_count", model.getCircuitComponents().size());
        result.put("control_components_count", model.getControlComponents().size());
        result.put("thermal_components_count", model.getThermalComponents().size());
        result.put("special_components_count", model.getSpecialComponents().size());
        result.put("nets_count", netToPoints.size());
        result.put("control_signals_count", ctrlNetToPoints.size());
        if (!warnings.isEmpty()) {
            result.put("warnings", warnings);
        }
        return result;
    }

    private static void collectUnknownParamWarnings(
            List<String> warnings, String compName,
            ComponentCatalog.ComponentDef def, Map<String, Object> inputParams) {
        if (inputParams == null || inputParams.isEmpty()) {
            return;
        }
        Set<String> valid = new LinkedHashSet<>();
        for (ComponentCatalog.ParameterDef p : def.parameters()) {
            valid.add(p.name());
            valid.add(p.name().toLowerCase(Locale.ROOT));
            valid.add("param" + p.targetSlot());
        }
        if ("TH_RTH".equals(def.id())) {
            valid.add("resistance");
        }
        if ("TH_CTH".equals(def.id())) {
            valid.add("capacitance");
        }
        if ("VOLTAGE_SOURCE_AC".equals(def.id()) || "CURRENT_SOURCE_AC".equals(def.id())) {
            valid.add("phase");
        }
        if ("AVG_INVERTER".equals(def.id())) {
            for (String k : List.of("duty_signals", "duty_signal_u", "duty_signal_v", "duty_signal_w",
                    "enable_signal", "dutySignalU", "dutySignalV", "dutySignalW", "enableSignal")) {
                valid.add(k);
                valid.add(k.toLowerCase(Locale.ROOT));
            }
        }
        if ("ENCODER".equals(def.id()) || "MECH_LOAD".equals(def.id())) {
            for (String k : List.of("machine_name", "machineName", "target_motor", "target_component", "motor")) {
                valid.add(k);
                valid.add(k.toLowerCase(Locale.ROOT));
            }
        }
        if ("SIGNAL_GOTO".equals(def.id()) || "SIGNAL_FROM".equals(def.id())) {
            for (String k : List.of("signalTag", "signal_tag")) {
                valid.add(k);
                valid.add(k.toLowerCase(Locale.ROOT));
            }
        }
        for (String key : inputParams.keySet()) {
            if (!valid.contains(key) && !valid.contains(key.toLowerCase(Locale.ROOT))) {
                List<String> knownNames = def.parameters().stream()
                        .map(ComponentCatalog.ParameterDef::name).toList();
                warnings.add("Unknown parameter '" + key + "' on component '" + compName
                        + "' (" + def.id() + ") was ignored. Valid parameters: " + knownNames);
            }
        }
    }

    // ---------- placement helpers ----------

    private static String firstNonBlank(Map<String, Object> m, String key1, String key2) {
        Object v = m.get(key1);
        if (v != null && !String.valueOf(v).isBlank()) {
            return String.valueOf(v).trim();
        }
        v = m.get(key2);
        if (v != null && !String.valueOf(v).isBlank()) {
            return String.valueOf(v).trim();
        }
        return null;
    }

    private static String name(Map<String, Object> c) {
        return name(c, "COMP." + System.identityHashCode(c));
    }

    private static String name(Map<String, Object> c, String fallback) {
        String name = (String) c.get("name");
        return name != null && !name.isBlank() ? name : fallback;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asMapList(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?>) {
                out.add((Map<String, Object>) item);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> probeList(Map<String, Object> control) {
        Object value = control.getOrDefault("probes", List.of());
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> scriptList(Map<String, Object> control) {
        Object value = control.getOrDefault("script_blocks", List.of());
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> gateList(Map<String, Object> control) {
        Object value = control.getOrDefault("gates", List.of());
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> blockList(Map<String, Object> control) {
        Object value = control.getOrDefault("blocks", List.of());
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> wireList(Map<String, Object> control) {
        Object value = control.getOrDefault("wires", List.of());
        return value instanceof List ? (List<Map<String, Object>>) value : List.of();
    }

    private static boolean isScriptBlockEntry(Map<String, Object> b) {
        Object t = b.get("type");
        if (t == null) {
            return false;
        }
        ComponentCatalog.ComponentDef def = ComponentCatalog.get(t.toString());
        return def != null && "CONTROL".equals(def.domain())
                && (def.typeNumber() == TYP_SCRIPT || def.typeNumber() == 1016);
    }

    private static boolean isParameterizedBlock(Map<String, Object> b) {
        String type = (String) b.get("type");
        if (type == null) return false;
        String t = type.trim().toUpperCase(Locale.ROOT);
        if (t.equals("SPWM_GENERATOR") || t.equals("SPWM") || t.equals("PWM_SPWM")
                || t.equals("PI_CONTROLLER") || t.equals("PI_REGULATOR") || t.equals("PI_ANTI_WINDUP")
                || t.equals("DEADTIME_GENERATOR") || t.equals("DEAD_TIME")) {
            return true;
        }
        if (t.equals("DEADTIME") && (b.containsKey("in_signals") || b.containsKey("switches")
                || b.containsKey("out_signals") || b.containsKey("in_signal"))) {
            return true;
        }
        if (t.equals("PI")) {
            List<String> inSigs = stringList(b, "in_signals", "inputs", "input_signals");
            boolean hasLegacyKeys = b.containsKey("anti_windup") || b.containsKey("limit_min")
                    || b.containsKey("limit_max") || b.containsKey("ki") || b.containsKey("in_signal");
            return inSigs.size() >= 2 || hasLegacyKeys;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> collectParameterizedBlocks(
            Map<String, Object> request,
            Map<String, Object> control,
            long[] nextCtrlId,
            List<Map<String, Object>> autoGates,
            Set<String> explicitlyGatedSwitches
    ) {
        List<Map<String, Object>> specs = new ArrayList<>();
        Set<Map<String, Object>> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        for (String key : List.of("parameterized_blocks", "controllers", "control_blocks")) {
            Object obj = control.get(key);
            if (obj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m) {
                        Map<String, Object> spec = (Map<String, Object>) m;
                        if (seen.add(spec)) specs.add(spec);
                    }
                }
            }
        }

        for (Map.Entry<String, String> entry : Map.of(
                "spwm_generators", "SPWM_GENERATOR",
                "pi_controllers", "PI_CONTROLLER",
                "deadtime_generators", "DEADTIME_GENERATOR"
        ).entrySet()) {
            Object obj = control.get(entry.getKey());
            if (obj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m) {
                        Map<String, Object> spec = new LinkedHashMap<>((Map<String, Object>) m);
                        spec.putIfAbsent("type", entry.getValue());
                        if (seen.add(spec)) specs.add(spec);
                    }
                }
            }
        }

        for (Map<String, Object> b : blockList(control)) {
            if (isParameterizedBlock(b) && seen.add(b)) {
                specs.add(b);
            }
        }

        for (String key : List.of("parameterized_blocks", "controllers", "control_blocks")) {
            Object obj = request.get(key);
            if (obj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m) {
                        Map<String, Object> spec = (Map<String, Object>) m;
                        if (seen.add(spec)) specs.add(spec);
                    }
                }
            }
        }

        List<Map<String, Object>> synthesized = new ArrayList<>();
        for (Map<String, Object> rawSpec : specs) {
            Map<String, Object> spec = rawSpec;
            Object nestedParams = rawSpec.get("parameters");
            if (!(nestedParams instanceof Map<?, ?>)) {
                nestedParams = rawSpec.get("params");
            }
            if (nestedParams instanceof Map<?, ?> pm && !pm.isEmpty()) {
                Map<String, Object> merged = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : pm.entrySet()) {
                    merged.put(String.valueOf(e.getKey()), e.getValue());
                }
                merged.putAll(rawSpec);
                spec = merged;
            }
            String type = (String) spec.getOrDefault("type", "");
            String t = type.trim().toUpperCase(Locale.ROOT);
            long uid = nextCtrlId[0]++;
            if (t.equals("SPWM") || t.equals("SPWM_GENERATOR") || t.equals("PWM_SPWM") || t.contains("SPWM")) {
                synthesized.add(synthesizeSpwmGenerator(spec, uid, autoGates, explicitlyGatedSwitches));
            } else if (t.equals("PI") || t.equals("PI_CONTROLLER") || t.equals("PI_CTRL")) {
                synthesized.add(synthesizePiController(spec, uid));
            } else if (t.equals("DEADTIME") || t.equals("DEAD_TIME") || t.equals("DEADTIME_GENERATOR") || t.equals("DT")) {
                synthesized.add(synthesizeDeadtimeGenerator(spec, uid, autoGates, explicitlyGatedSwitches));
            } else {
                throw new IllegalArgumentException("Unknown parameterized control block type: '" + type
                        + "'. Supported: SPWM_GENERATOR, PI_CONTROLLER, DEADTIME_GENERATOR");
            }
        }
        return synthesized;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> synthesizeSpwmGenerator(
            Map<String, Object> spec,
            long uid,
            List<Map<String, Object>> autoGates,
            Set<String> explicitlyGatedSwitches
    ) {
        String name = name(spec, "SPWM." + uid);
        double fCarrier = getDouble(spec, "carrier_frequency",
                getDouble(spec, "f_carrier", getDouble(spec, "fc", 10000.0)));
        if (!Double.isFinite(fCarrier) || fCarrier <= 0.0) {
            throw new IllegalArgumentException("SPWM_GENERATOR '" + name + "' carrier_frequency must be > 0, got: " + fCarrier);
        }
        double fGrid = getDouble(spec, "grid_frequency",
                getDouble(spec, "f_grid", getDouble(spec, "f_line", getDouble(spec, "frequency", 50.0))));
        double ma = getDouble(spec, "modulation_index",
                getDouble(spec, "m_a", getDouble(spec, "ma", 0.85)));
        double deadTime = getDouble(spec, "dead_time",
                getDouble(spec, "td", getDouble(spec, "t_dead", 0.0)));

        double phase = getDouble(spec, "phase", getDouble(spec, "phi", 0.0));
        if (spec.containsKey("phase_deg")) {
            phase = Math.toRadians(getDouble(spec, "phase_deg", 0.0));
        }

        List<String> inSignals = (List<String>) spec.getOrDefault("in_signals",
                spec.getOrDefault("inputs", List.of()));

        List<String> rawSwitches = (List<String>) spec.getOrDefault("switches",
                spec.getOrDefault("target_switches", List.of()));

        boolean threePhase = Boolean.TRUE.equals(spec.get("three_phase"))
                || Boolean.TRUE.equals(spec.get("is_3ph"))
                || name.toUpperCase(Locale.ROOT).contains("3PH")
                || rawSwitches.size() == 6;

        List<String> outSignals = (List<String>) spec.getOrDefault("out_signals",
                spec.getOrDefault("outputs", List.of()));

        if (outSignals.isEmpty()) {
            if (threePhase || rawSwitches.size() == 6) {
                outSignals = List.of("g1", "g4", "g3", "g6", "g5", "g2");
                threePhase = true;
            } else if (rawSwitches.size() == 2) {
                outSignals = List.of("g_hi", "g_lo");
            } else if (rawSwitches.size() == 1) {
                outSignals = List.of("pwm");
            } else {
                outSignals = List.of("g1", "g2", "g3", "g4");
            }
        } else if (outSignals.size() == 6) {
            threePhase = true;
        }

        for (int i = 0; i < rawSwitches.size() && i < outSignals.size(); i++) {
            String swName = rawSwitches.get(i);
            String sigName = outSignals.get(i);
            if (!explicitlyGatedSwitches.contains(swName)) {
                autoGates.add(Map.of(
                        "name", "GATE_" + swName,
                        "target_switch", swName,
                        "in_signal", sigName
                ));
            }
        }

        int outCount = outSignals.size();
        boolean hasExtMod = !inSignals.isEmpty();

        StringBuilder sv = new StringBuilder();
        sv.append("double phase = 0.0;\n");
        if (deadTime > 0.0) {
            sv.append("double last_s1 = 0.0, timer_hi1 = 1e9, timer_lo1 = 1e9;\n");
            if (outCount >= 4) {
                sv.append("double last_s2 = 0.0, timer_hi2 = 1e9, timer_lo2 = 1e9;\n");
            }
            if (outCount >= 6) {
                sv.append("double last_s3 = 0.0, timer_hi3 = 1e9, timer_lo3 = 1e9;\n");
            }
        }

        StringBuilder src = new StringBuilder();
        src.append(String.format(Locale.ROOT, "double f_carrier = %.6e;\n", fCarrier));
        src.append(String.format(Locale.ROOT, "double f_line = %.6e;\n", fGrid));
        src.append(String.format(Locale.ROOT, "double m_a = %.6f;\n", ma));
        src.append(String.format(Locale.ROOT, "double phi = %.6f;\n", phase));
        src.append("phase += dt * f_carrier;\n");
        src.append("if (phase >= 1.0) phase -= 1.0;\n");
        src.append("double tri = 2.0 * Math.abs(phase - 0.5);\n");

        if (hasExtMod) {
            src.append("double ref_a = 0.5 * (1.0 + Math.max(-1.0, Math.min(1.0, xIN[0])));\n");
            if (outCount >= 4 && !threePhase) {
                if (inSignals.size() > 1) {
                    src.append("double ref_b = 0.5 * (1.0 + Math.max(-1.0, Math.min(1.0, xIN[1])));\n");
                } else {
                    src.append("double ref_b = 1.0 - ref_a;\n");
                }
            } else if (threePhase || outCount >= 6) {
                if (inSignals.size() > 1) {
                    src.append("double ref_b = 0.5 * (1.0 + Math.max(-1.0, Math.min(1.0, xIN[1])));\n");
                } else {
                    src.append("double ref_b = 0.5;\n");
                }
                if (inSignals.size() > 2) {
                    src.append("double ref_c = 0.5 * (1.0 + Math.max(-1.0, Math.min(1.0, xIN[2])));\n");
                } else {
                    src.append("double ref_c = 0.5;\n");
                }
            }
        } else {
            src.append("double ref_a = 0.5 * (1.0 + m_a * Math.sin(2.0 * Math.PI * f_line * t + phi));\n");
            if (outCount >= 4 && !threePhase) {
                src.append("double ref_b = 0.5 * (1.0 - m_a * Math.sin(2.0 * Math.PI * f_line * t + phi));\n");
            } else if (threePhase || outCount >= 6) {
                src.append("double ref_b = 0.5 * (1.0 + m_a * Math.sin(2.0 * Math.PI * f_line * t + phi - 2.0943951023931953));\n");
                src.append("double ref_c = 0.5 * (1.0 + m_a * Math.sin(2.0 * Math.PI * f_line * t + phi + 2.0943951023931953));\n");
            }
        }

        if (outCount == 1) {
            src.append("yOUT[0] = (ref_a > tri) ? 1.0 : 0.0;\n");
        } else if (outCount == 2) {
            src.append("double pwm1 = (ref_a > tri) ? 1.0 : 0.0;\n");
            if (deadTime > 0.0) {
                src.append(String.format(Locale.ROOT, "double t_dead = %.6e;\n", deadTime));
                src.append("if (pwm1 > 0.5 && last_s1 <= 0.5) timer_hi1 = 0.0;\n");
                src.append("else if (pwm1 <= 0.5 && last_s1 > 0.5) timer_lo1 = 0.0;\n");
                src.append("else { timer_hi1 += dt; timer_lo1 += dt; }\n");
                src.append("last_s1 = pwm1;\n");
                src.append("yOUT[0] = (pwm1 > 0.5 && timer_hi1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[1] = (pwm1 <= 0.5 && timer_lo1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
            } else {
                src.append("yOUT[0] = pwm1;\n");
                src.append("yOUT[1] = 1.0 - pwm1;\n");
            }
        } else if (outCount == 4) {
            src.append("double pwm1 = (ref_a > tri) ? 1.0 : 0.0;\n");
            src.append("double pwm2 = (ref_b > tri) ? 1.0 : 0.0;\n");
            if (deadTime > 0.0) {
                src.append(String.format(Locale.ROOT, "double t_dead = %.6e;\n", deadTime));
                src.append("if (pwm1 > 0.5 && last_s1 <= 0.5) timer_hi1 = 0.0;\n");
                src.append("else if (pwm1 <= 0.5 && last_s1 > 0.5) timer_lo1 = 0.0;\n");
                src.append("else { timer_hi1 += dt; timer_lo1 += dt; }\n");
                src.append("last_s1 = pwm1;\n");
                src.append("yOUT[0] = (pwm1 > 0.5 && timer_hi1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[1] = (pwm1 <= 0.5 && timer_lo1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");

                src.append("if (pwm2 > 0.5 && last_s2 <= 0.5) timer_hi2 = 0.0;\n");
                src.append("else if (pwm2 <= 0.5 && last_s2 > 0.5) timer_lo2 = 0.0;\n");
                src.append("else { timer_hi2 += dt; timer_lo2 += dt; }\n");
                src.append("last_s2 = pwm2;\n");
                src.append("yOUT[2] = (pwm2 > 0.5 && timer_hi2 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[3] = (pwm2 <= 0.5 && timer_lo2 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
            } else {
                src.append("yOUT[0] = pwm1;\n");
                src.append("yOUT[1] = 1.0 - pwm1;\n");
                src.append("yOUT[2] = pwm2;\n");
                src.append("yOUT[3] = 1.0 - pwm2;\n");
            }
        } else if (outCount >= 6) {
            src.append("double pwm1 = (ref_a > tri) ? 1.0 : 0.0;\n");
            src.append("double pwm2 = (ref_b > tri) ? 1.0 : 0.0;\n");
            src.append("double pwm3 = (ref_c > tri) ? 1.0 : 0.0;\n");
            if (deadTime > 0.0) {
                src.append(String.format(Locale.ROOT, "double t_dead = %.6e;\n", deadTime));
                src.append("if (pwm1 > 0.5 && last_s1 <= 0.5) timer_hi1 = 0.0;\n");
                src.append("else if (pwm1 <= 0.5 && last_s1 > 0.5) timer_lo1 = 0.0;\n");
                src.append("else { timer_hi1 += dt; timer_lo1 += dt; }\n");
                src.append("last_s1 = pwm1;\n");
                src.append("yOUT[0] = (pwm1 > 0.5 && timer_hi1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[1] = (pwm1 <= 0.5 && timer_lo1 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");

                src.append("if (pwm2 > 0.5 && last_s2 <= 0.5) timer_hi2 = 0.0;\n");
                src.append("else if (pwm2 <= 0.5 && last_s2 > 0.5) timer_lo2 = 0.0;\n");
                src.append("else { timer_hi2 += dt; timer_lo2 += dt; }\n");
                src.append("last_s2 = pwm2;\n");
                src.append("yOUT[2] = (pwm2 > 0.5 && timer_hi2 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[3] = (pwm2 <= 0.5 && timer_lo2 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");

                src.append("if (pwm3 > 0.5 && last_s3 <= 0.5) timer_hi3 = 0.0;\n");
                src.append("else if (pwm3 <= 0.5 && last_s3 > 0.5) timer_lo3 = 0.0;\n");
                src.append("else { timer_hi3 += dt; timer_lo3 += dt; }\n");
                src.append("last_s3 = pwm3;\n");
                src.append("yOUT[4] = (pwm3 > 0.5 && timer_hi3 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
                src.append("yOUT[5] = (pwm3 <= 0.5 && timer_lo3 + 1e-12 >= t_dead) ? 1.0 : 0.0;\n");
            } else {
                src.append("yOUT[0] = pwm1;\n");
                src.append("yOUT[1] = 1.0 - pwm1;\n");
                src.append("yOUT[2] = pwm2;\n");
                src.append("yOUT[3] = 1.0 - pwm2;\n");
                src.append("yOUT[4] = pwm3;\n");
                src.append("yOUT[5] = 1.0 - pwm3;\n");
            }
        }
        src.append("return yOUT;\n");

        Map<String, Object> sb = new LinkedHashMap<>();
        sb.put("name", name);
        sb.put("inputs", inSignals);
        sb.put("outputs", outSignals);
        sb.put("source_code", src.toString());
        sb.put("static_variables", sv.toString());
        return sb;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> synthesizePiController(
            Map<String, Object> spec,
            long uid
    ) {
        String name = name(spec, "PI." + uid);
        double kp = getDouble(spec, "kp", getDouble(spec, "proportional_gain", getDouble(spec, "Kp", 1.0)));
        double ki = getDouble(spec, "ki", getDouble(spec, "integral_gain", getDouble(spec, "Ki", -1.0)));
        if (ki < 0.0) {
            double tn = getDouble(spec, "tn", getDouble(spec, "ti", getDouble(spec, "integration_time", 0.01)));
            ki = tn > 0.0 ? kp / tn : 0.0;
        }
        double limitMin = getDouble(spec, "limit_min", getDouble(spec, "y_min", getDouble(spec, "min", -1.0)));
        double limitMax = getDouble(spec, "limit_max", getDouble(spec, "y_max", getDouble(spec, "max", 1.0)));
        if (limitMin > limitMax) {
            throw new IllegalArgumentException("PI_CONTROLLER '" + name + "' limit_min (" + limitMin
                    + ") must be <= limit_max (" + limitMax + ")");
        }
        boolean antiWindup = !Boolean.FALSE.equals(spec.get("anti_windup"));
        double y0 = getDouble(spec, "initial_output", getDouble(spec, "y0", getDouble(spec, "initial_integral", 0.0)));

        List<String> inSignals = (List<String>) spec.get("in_signals");
        if (inSignals == null) inSignals = (List<String>) spec.get("inputs");
        if (inSignals == null) {
            if (spec.containsKey("in_signal")) {
                inSignals = List.of(String.valueOf(spec.get("in_signal")));
            } else if (spec.containsKey("reference") && spec.containsKey("feedback")) {
                inSignals = List.of(String.valueOf(spec.get("reference")), String.valueOf(spec.get("feedback")));
            } else {
                inSignals = List.of("v_err");
            }
        }

        List<String> outSignals = (List<String>) spec.get("out_signals");
        if (outSignals == null) outSignals = (List<String>) spec.get("outputs");
        if (outSignals == null) {
            if (spec.containsKey("out_signal")) {
                outSignals = List.of(String.valueOf(spec.get("out_signal")));
            } else {
                outSignals = List.of("v_ctrl");
            }
        }

        StringBuilder sv = new StringBuilder();
        sv.append(String.format(Locale.ROOT, "double integral = %.6f;\n", y0));

        StringBuilder src = new StringBuilder();
        src.append(String.format(Locale.ROOT, "double kp = %.6e;\n", kp));
        src.append(String.format(Locale.ROOT, "double ki = %.6e;\n", ki));
        src.append(String.format(Locale.ROOT, "double limit_min = %.6e;\n", limitMin));
        src.append(String.format(Locale.ROOT, "double limit_max = %.6e;\n", limitMax));

        if (inSignals.size() >= 3) {
            src.append("if (xIN[2] > 0.5) integral = 0.0;\n");
        }
        if (inSignals.size() >= 2) {
            src.append("double err = xIN[0] - xIN[1];\n");
        } else if (!inSignals.isEmpty()) {
            src.append("double err = xIN[0];\n");
        } else {
            src.append("double err = 0.0;\n");
        }
        src.append("double unsat = kp * err + integral;\n");
        src.append("double out = Math.max(limit_min, Math.min(limit_max, unsat));\n");
        if (antiWindup) {
            src.append("boolean saturated_hi = (unsat >= limit_max);\n");
            src.append("boolean saturated_lo = (unsat <= limit_min);\n");
            src.append("if (!(saturated_hi && err > 0.0) && !(saturated_lo && err < 0.0)) {\n");
            src.append("    integral += ki * err * dt;\n");
            src.append("}\n");
            src.append("integral = Math.max(limit_min, Math.min(limit_max, integral));\n");
        } else {
            src.append("integral += ki * err * dt;\n");
        }
        src.append("yOUT[0] = out;\n");
        if (outSignals.size() >= 2) {
            src.append("yOUT[1] = integral;\n");
        }
        src.append("return yOUT;\n");

        Map<String, Object> sb = new LinkedHashMap<>();
        sb.put("name", name);
        sb.put("inputs", inSignals);
        sb.put("outputs", outSignals);
        sb.put("source_code", src.toString());
        sb.put("static_variables", sv.toString());
        return sb;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> synthesizeDeadtimeGenerator(
            Map<String, Object> spec,
            long uid,
            List<Map<String, Object>> autoGates,
            Set<String> explicitlyGatedSwitches
    ) {
        String name = name(spec, "DT." + uid);
        double deadTime = getDouble(spec, "dead_time",
                getDouble(spec, "delay", getDouble(spec, "td", getDouble(spec, "t_dead", 1.0e-6))));

        List<String> inSignals = (List<String>) spec.get("in_signals");
        if (inSignals == null) inSignals = (List<String>) spec.get("inputs");
        if (inSignals == null) {
            String singleSig = (String) spec.getOrDefault("in_signal", spec.get("signal"));
            inSignals = List.of(singleSig != null ? singleSig : "pwm");
        }

        List<String> outSignals = (List<String>) spec.get("out_signals");
        if (outSignals == null) outSignals = (List<String>) spec.get("outputs");
        if (outSignals == null) {
            if (spec.containsKey("out_hi") && spec.containsKey("out_lo")) {
                outSignals = List.of(String.valueOf(spec.get("out_hi")), String.valueOf(spec.get("out_lo")));
            } else {
                outSignals = List.of("gate_hi", "gate_lo");
            }
        }

        List<String> rawSwitches = (List<String>) spec.get("switches");
        if (rawSwitches == null) rawSwitches = (List<String>) spec.get("target_switches");
        if (rawSwitches == null && spec.containsKey("switch_hi") && spec.containsKey("switch_lo")) {
            rawSwitches = List.of(String.valueOf(spec.get("switch_hi")), String.valueOf(spec.get("switch_lo")));
        }
        if (rawSwitches != null) {
            for (int i = 0; i < rawSwitches.size() && i < outSignals.size(); i++) {
                String swName = rawSwitches.get(i);
                String sigName = outSignals.get(i);
                if (!explicitlyGatedSwitches.contains(swName)) {
                    autoGates.add(Map.of(
                            "name", "GATE_" + swName,
                            "target_switch", swName,
                            "in_signal", sigName
                    ));
                }
            }
        }

        StringBuilder sv = new StringBuilder();
        sv.append("double lastPwm = 0.0;\n");
        sv.append("double riseTimer = 1e9;\n");
        sv.append("double fallTimer = 1e9;\n");
        sv.append("boolean initialized = false;\n");

        StringBuilder src = new StringBuilder();
        src.append(String.format(Locale.ROOT, "double t_dead = %.6e;\n", deadTime));
        if (!inSignals.isEmpty()) {
            src.append("double pwm = (xIN[0] > 0.5) ? 1.0 : 0.0;\n");
        } else {
            src.append("double pwm = 0.0;\n");
        }
        src.append("if (!initialized) {\n");
        src.append("    lastPwm = pwm;\n");
        src.append("    if (pwm > 0.5) { riseTimer = t_dead; fallTimer = 0.0; }\n");
        src.append("    else { fallTimer = t_dead; riseTimer = 0.0; }\n");
        src.append("    initialized = true;\n");
        src.append("} else {\n");
        src.append("    if (pwm > 0.5 && lastPwm <= 0.5) {\n");
        src.append("        riseTimer = 0.0;\n");
        src.append("    } else if (pwm <= 0.5 && lastPwm > 0.5) {\n");
        src.append("        fallTimer = 0.0;\n");
        src.append("    } else {\n");
        src.append("        riseTimer += dt;\n");
        src.append("        fallTimer += dt;\n");
        src.append("    }\n");
        src.append("    lastPwm = pwm;\n");
        src.append("}\n");
        src.append("double eps = 1e-12;\n");
        src.append("yOUT[0] = ((pwm > 0.5) && (riseTimer + eps >= t_dead)) ? 1.0 : 0.0;\n");
        if (outSignals.size() > 1) {
            src.append("yOUT[1] = ((pwm <= 0.5) && (fallTimer + eps >= t_dead)) ? 1.0 : 0.0;\n");
        }
        src.append("return yOUT;\n");

        Map<String, Object> sb = new LinkedHashMap<>();
        sb.put("name", name);
        sb.put("inputs", inSignals);
        sb.put("outputs", outSignals);
        sb.put("source_code", src.toString());
        sb.put("static_variables", sv.toString());
        return sb;
    }

    /** Binds optional duty/enable control signal labels onto an {@code AVG_INVERTER} (type 54). */
    private static void applyAvgInverterSignals(CircuitModel.ComponentData comp,
                                                Map<String, Object> spec,
                                                Map<String, Object> params) {
        List<String> duties = stringList(spec, "duty_signals");
        if (duties.isEmpty()) {
            duties = stringList(params, "duty_signals");
        }
        String dU = duties.size() >= 1 ? duties.get(0) : firstNonBlank(params, "duty_signal_u", "dutySignalU");
        if (dU == null) dU = firstNonBlank(spec, "duty_signal_u", "dutySignalU");
        String dV = duties.size() >= 2 ? duties.get(1) : firstNonBlank(params, "duty_signal_v", "dutySignalV");
        if (dV == null) dV = firstNonBlank(spec, "duty_signal_v", "dutySignalV");
        String dW = duties.size() >= 3 ? duties.get(2) : firstNonBlank(params, "duty_signal_w", "dutySignalW");
        if (dW == null) dW = firstNonBlank(spec, "duty_signal_w", "dutySignalW");
        String en = firstNonBlank(params, "enable_signal", "enableSignal");
        if (en == null) en = firstNonBlank(spec, "enable_signal", "enableSignal");

        comp.setParameterStrings(new String[]{
                dU != null ? dU : "NIX_NIX_NIX",
                dV != null ? dV : "NIX_NIX_NIX",
                dW != null ? dW : "NIX_NIX_NIX",
                en != null ? en : "NIX_NIX_NIX"
        });
        if (dU != null) comp.setParameter("dutySignalU", dU);
        if (dV != null) comp.setParameter("dutySignalV", dV);
        if (dW != null) comp.setParameter("dutySignalW", dW);
        if (en != null) comp.setParameter("enableSignal", en);
    }

    /** Semantic control parameters (coupled component, measurement node pair, motor coupling). */
    private static Map<String, Object> controlStringParams(Map<String, Object> spec) {
        Map<String, Object> strings = new LinkedHashMap<>();
        for (String key : new String[]{"coupledComponent", "nodeA", "nodeB", "machineName",
                "signalTag", "signal_tag"}) {
            Object value = spec.get(key);
            if (value != null) {
                strings.put("signal_tag".equals(key) ? "signalTag" : key, String.valueOf(value));
            }
        }
        if (!strings.containsKey("machineName")) {
            String mName = firstNonBlank(spec, "machine_name", "target_motor");
            if (mName == null) mName = firstNonBlank(spec, "motor", "target_component");
            if (mName != null) {
                strings.put("machineName", mName);
            }
        }
        return strings;
    }

    private static Map<String, Object> normalizeControlParams(ComponentCatalog.ComponentDef def,
                                                              Map<String, Object> inputParams) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (ComponentCatalog.ParameterDef p : def.parameters()) {
            double value = p.defaultValue();
            if (inputParams.containsKey(p.name())) {
                value = getDouble(inputParams, p.name(), p.defaultValue());
            } else if (inputParams.containsKey(p.name().toLowerCase(Locale.ROOT))) {
                value = getDouble(inputParams, p.name().toLowerCase(Locale.ROOT), p.defaultValue());
            } else if (inputParams.containsKey("param" + p.targetSlot())) {
                value = getDouble(inputParams, "param" + p.targetSlot(), p.defaultValue());
            }
            normalized.put("param" + p.targetSlot(), value);
        }
        return normalized;
    }

    /** Grid point of the X (input) terminal for the given orientation. */
    private static Point getTerminalA(int x, int y, int orientation) {
        return switch (orientation) {
            case 501 -> new Point(x, y + 2);  // SOUTH_NORTH: flow (0, -1), input (x, y+2)
            case 502 -> new Point(x - 2, y);  // WEST_EAST:   flow (1, 0),  input (x-2, y)
            case 504 -> new Point(x + 2, y);  // EAST_WEST:   flow (-1, 0), input (x+2, y)
            default  -> new Point(x, y - 2);  // NORTH_SOUTH: flow (0, 1),  input (x, y-2)
        };
    }

    private static Point getTerminalB(int x, int y, int orientation) {
        return switch (orientation) {
            case 501 -> new Point(x, y - 2);  // SOUTH_NORTH: flow (0, -1), output (x, y-2)
            case 502 -> new Point(x + 2, y);  // WEST_EAST:   flow (1, 0),  output (x+2, y)
            case 504 -> new Point(x - 2, y);  // EAST_WEST:   flow (-1, 0), output (x-2, y)
            default  -> new Point(x, y + 2);  // NORTH_SOUTH: flow (0, 1),  output (x, y+2)
        };
    }

    /**
     * Terminals of the ideal transformer's expanded windings, mirroring
     * NetlistBuilder's expansion: the primary sits one grid pitch on the
     * input side of center, the secondary one pitch on the output side, both
     * as two-ports in the component's orientation. {@code primary} selects
     * the winding; the returned points are [input, output].
     */
    private static List<Point> windingTerminals(int x, int y, int orientation, boolean primary) {
        int wx;
        int wy;
        switch (orientation) {
            case 501 -> { wx = x + 1; wy = y; }             // SOUTH_NORTH: input side is +x
            case 504 -> { wx = x; wy = y - 1; }             // EAST_WEST:   input side is -y
            case 502 -> { wx = x; wy = y + 1; }             // WEST_EAST:   input side is +y
            default -> { wx = x - 1; wy = y; }              // NORTH_SOUTH: input side is -x
        }
        if (!primary) {
            wx = 2 * x - wx;
            wy = 2 * y - wy;
        }
        return List.of(getTerminalA(wx, wy, orientation), getTerminalB(wx, wy, orientation));
    }

    /**
     * Rotates a classic component-relative pin offset (posX, posY with posY pointing "up")
     * matching {@code ComponentTerminals.rotatePinOffset} and {@code NetlistBuilder.rotatePinOffset}.
     */
    private static Point rotatePinOffset(int cx, int cy, int orientation, int posX, int posY) {
        int orient = orientation != 0 ? orientation : 503;
        return switch (orient) {
            case 504 -> new Point(cx + posY, cy + posX);   // EAST_WEST
            case 501 -> new Point(cx - posX, cy + posY);   // SOUTH_NORTH
            case 502 -> new Point(cx - posY, cy - posX);   // WEST_EAST
            default -> new Point(cx + posX, cy - posY);    // NORTH_SOUTH
        };
    }

    /**
     * BJT base terminal at the classic relative offset (-2, 0), rotated with
     * the component orientation exactly like NetlistBuilder.rotatePinOffset.
     */
    private static Point basePoint(int x, int y, int orientation) {
        return switch (orientation) {
            case 501 -> new Point(x + 2, y);   // SOUTH_NORTH
            case 502 -> new Point(x, y + 2);   // WEST_EAST
            case 504 -> new Point(x, y - 2);   // EAST_WEST
            default -> new Point(x - 2, y);    // NORTH_SOUTH
        };
    }

    /**
     * Terminals of one component side for multi-pin elements: the side anchor
     * plus pins spread perpendicular to the flow direction, 2 grid units
     * apart, centered on the anchor (N pins at offsets -(N-1) .. +(N-1)).
     */
    private static List<Point> spreadTerminals(Point anchor, int cx, int cy, int count) {
        List<Point> points = new ArrayList<>(count);
        if (count <= 1) {
            points.add(anchor);
            return points;
        }
        int dx = (anchor.x() - cx) / 2; // 0 or +/-1 per axis
        int dy = (anchor.y() - cy) / 2;
        int perpX = -dy;
        int perpY = dx;
        for (int i = 0; i < count; i++) {
            int offset = 2 * i - 2 * (count - 1) / 2; // 2 units apart, centered
            points.add(new Point(anchor.x() + perpX * offset, anchor.y() + perpY * offset));
        }
        return points;
    }

    /**
     * Reads a string-list parameter from the first matching alias key.
     */
    private static List<String> stringList(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object raw = map.get(key);
            if (raw instanceof List<?> list && !list.isEmpty()) {
                List<String> out = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item == null) {
                        out.add("NIX_NIX_NIX");
                    } else {
                        String s = String.valueOf(item).trim();
                        out.add(s.isEmpty() ? "NIX_NIX_NIX" : s);
                    }
                }
                return out;
            }
        }
        return List.of();
    }

    /**
     * Collision-free, obstacle-aware orthogonal router for CONTROL wires.
     * Enforces three strict invariants across distinct nets:
     * <ol>
     *   <li>No segment passes through any foreign control terminal (or block pin).</li>
     *   <li>No segment overlaps collinearly with a wire belonging to a different net.</li>
     *   <li>No endpoint of one net lies on any segment of a different net (no unintended T-junctions).</li>
     * </ol>
     * Perpendicular crossings between distinct nets are legal in {@code ControlCalculatorBuilder}
     * (only endpoints join nets). Fan-out wires from the same net may legally share a stem.
     */
    private static final class ControlRouter {
        private record HSeg(int y, int minX, int maxX, String net) {}
        private record VSeg(int x, int minY, int maxY, String net) {}

        private final Set<Point> allPins = new HashSet<>();
        private final Set<Point> allBodies = new HashSet<>();
        private final List<HSeg> hSegs = new ArrayList<>();
        private final List<VSeg> vSegs = new ArrayList<>();
        private final Map<Point, String> endpointOwner = new HashMap<>();
        private final int minBlockX;
        private final int maxBlockX;
        private final int minBlockY;
        private final int maxBlockY;
        private int fallbackLaneIdx = 0;

        ControlRouter(Collection<PlacedControl> controls) {
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            for (PlacedControl c : controls) {
                minX = Math.min(minX, c.x() - 2);
                maxX = Math.max(maxX, c.x() + 2);
                int maxPinIdx = Math.max(Math.max(2, c.inNodes().size()), c.outNodes().size());
                // Match ControlCalculatorBuilder pin geometry conservatively (inputs 0..maxPinIdx, outputs 0..maxPinIdx)
                for (int i = 0; i <= maxPinIdx; i++) {
                    allPins.add(c.inputPoint(c.orientation(), i));
                    allPins.add(c.outputPoint(c.orientation(), i));
                }
                int maxSpanY = Math.max(1, maxPinIdx);
                for (int dy = -1; dy <= maxSpanY; dy++) {
                    allBodies.add(new Point(c.x(), c.y() + dy));
                }
                minY = Math.min(minY, c.y() - 1);
                maxY = Math.max(maxY, c.y() + maxSpanY);
            }
            if (minX > maxX) {
                minX = 0; maxX = 40; minY = 0; maxY = 40;
            }
            this.minBlockX = minX;
            this.maxBlockX = maxX;
            this.minBlockY = minY;
            this.maxBlockY = maxY;
        }

        List<Point> route(Point start, Point end, String netKey) {
            if (start.equals(end)) {
                return List.of(start, end);
            }
            // 1. Direct straight line if axis-aligned and completely clear
            if (start.x() == end.x() || start.y() == end.y()) {
                List<Point> straight = List.of(start, end);
                if (isPathClear(straight, start, end, netKey)) {
                    registerPath(straight, netKey);
                    return straight;
                }
            }
            // 2. 4-point Z-route searching midX outward from midpoint, preferring interior then outer lanes
            if (start.x() != end.x() && start.y() != end.y()) {
                int lo = Math.min(start.x(), end.x());
                int hi = Math.max(start.x(), end.x());
                int ideal = (end.x() > start.x())
                        ? (start.x() + end.x()) / 2
                        : lo - FEEDBACK_LANE_BASE_OFFSET;
                for (int d = 0; d <= 64; d++) {
                    int[] cands = d == 0 ? new int[]{ideal} : new int[]{ideal + d, ideal - d};
                    for (int midX : cands) {
                        if (midX == start.x() || midX == end.x()) {
                            continue;
                        }
                        if (end.x() > start.x() && (midX < lo - 40 || midX > hi + 40)) {
                            continue;
                        }
                        List<Point> cand = List.of(
                                start,
                                new Point(midX, start.y()),
                                new Point(midX, end.y()),
                                end);
                        if (isPathClear(cand, start, end, netKey)) {
                            registerPath(cand, netKey);
                            return cand;
                        }
                    }
                }
            }
            // 3. 6-point dogleg using guaranteed-free horizontal trunk channel above or below all blocks
            int[] stubOffsets = {1, -1, 2, -2, 3, -3, 4, -4};
            for (int laneStep = 0; laneStep <= 120; laneStep++) {
                int laneY = (laneStep % 2 == 0)
                        ? maxBlockY + 3 + (laneStep / 2)
                        : minBlockY - 3 - (laneStep / 2);
                for (int d1 : stubOffsets) {
                    int sx = start.x() + d1;
                    for (int d2 : stubOffsets) {
                        int ex = end.x() + d2;
                        if (sx == ex) {
                            continue;
                        }
                        List<Point> cand = List.of(
                                start,
                                new Point(sx, start.y()),
                                new Point(sx, laneY),
                                new Point(ex, laneY),
                                new Point(ex, end.y()),
                                end);
                        if (isPathClear(cand, start, end, netKey)) {
                            registerPath(cand, netKey);
                            return cand;
                        }
                    }
                }
            }
            // 4. Ultimate isolated perimeter lane (uniquely indexed per call so collinear overlap is impossible).
            // Pick the perimeter side closer to start/end to avoid cutting across foreign block rows.
            int unique = fallbackLaneIdx++;
            int midBlockX = (minBlockX + maxBlockX) / 2;
            int sx = (start.x() >= midBlockX) ? (maxBlockX + 4 + unique) : (minBlockX - 4 - unique);
            int ex = (end.x() >= midBlockX) ? (maxBlockX + 4 + unique) : (minBlockX - 4 - unique);
            if (sx == ex) {
                ex = (end.x() >= midBlockX) ? (sx + 1) : (sx - 1);
            }
            int ly = maxBlockY + 4 + unique;
            List<Point> fallback = List.of(
                    start,
                    new Point(sx, start.y()),
                    new Point(sx, ly),
                    new Point(ex, ly),
                    new Point(ex, end.y()),
                    end);
            registerPath(fallback, netKey);
            return fallback;
        }

        private boolean isPathClear(List<Point> pts, Point start, Point end, String netKey) {
            for (int i = 0; i < pts.size() - 1; i++) {
                Point a = pts.get(i);
                Point b = pts.get(i + 1);
                if (!isSegmentClear(a, b, start, end, netKey)) {
                    return false;
                }
            }
            return true;
        }

        private boolean isSegmentClear(Point a, Point b, Point start, Point end, String netKey) {
            if (a.y() == b.y()) {
                int y = a.y();
                int lo = Math.min(a.x(), b.x());
                int hi = Math.max(a.x(), b.x());
                // Check foreign collinear horizontal overlap
                for (HSeg h : hSegs) {
                    if (h.y == y && !h.net.equals(netKey) && Math.min(hi, h.maxX) >= Math.max(lo, h.minX)) {
                        return false;
                    }
                }
                // Check foreign pin / body / endpoint collisions along this horizontal segment
                for (int x = lo; x <= hi; x++) {
                    Point p = new Point(x, y);
                    boolean isOwnEnd = p.equals(start) || p.equals(end);
                    if (!isOwnEnd && (allPins.contains(p) || allBodies.contains(p))) {
                        return false;
                    }
                    String owner = endpointOwner.get(p);
                    if (owner != null && !owner.equals(netKey)) {
                        return false;
                    }
                }
                // Check if our endpoints land on an existing foreign vertical segment
                if (start.y() == y && start.x() >= lo && start.x() <= hi && hitsForeignVSeg(start, netKey)) {
                    return false;
                }
                if (end.y() == y && end.x() >= lo && end.x() <= hi && hitsForeignVSeg(end, netKey)) {
                    return false;
                }
                return true;
            } else if (a.x() == b.x()) {
                int x = a.x();
                int lo = Math.min(a.y(), b.y());
                int hi = Math.max(a.y(), b.y());
                for (VSeg v : vSegs) {
                    if (v.x == x && !v.net.equals(netKey) && Math.min(hi, v.maxY) >= Math.max(lo, v.minY)) {
                        return false;
                    }
                }
                for (int y = lo; y <= hi; y++) {
                    Point p = new Point(x, y);
                    boolean isOwnEnd = p.equals(start) || p.equals(end);
                    if (!isOwnEnd && (allPins.contains(p) || allBodies.contains(p))) {
                        return false;
                    }
                    String owner = endpointOwner.get(p);
                    if (owner != null && !owner.equals(netKey)) {
                        return false;
                    }
                }
                if (start.x() == x && start.y() >= lo && start.y() <= hi && hitsForeignHSeg(start, netKey)) {
                    return false;
                }
                if (end.x() == x && end.y() >= lo && end.y() <= hi && hitsForeignHSeg(end, netKey)) {
                    return false;
                }
                return true;
            }
            return false;
        }

        private boolean hitsForeignVSeg(Point p, String netKey) {
            for (VSeg v : vSegs) {
                if (!v.net.equals(netKey) && v.x == p.x() && p.y() >= v.minY && p.y() <= v.maxY) {
                    return true;
                }
            }
            return false;
        }

        private boolean hitsForeignHSeg(Point p, String netKey) {
            for (HSeg h : hSegs) {
                if (!h.net.equals(netKey) && h.y == p.y() && p.x() >= h.minX && p.x() <= h.maxX) {
                    return true;
                }
            }
            return false;
        }

        void registerPath(List<Point> pts, String netKey) {
            if (pts.size() < 2) {
                return;
            }
            endpointOwner.putIfAbsent(pts.get(0), netKey);
            endpointOwner.putIfAbsent(pts.get(pts.size() - 1), netKey);
            for (int i = 0; i < pts.size() - 1; i++) {
                Point a = pts.get(i);
                Point b = pts.get(i + 1);
                if (a.y() == b.y()) {
                    hSegs.add(new HSeg(a.y(), Math.min(a.x(), b.x()), Math.max(a.x(), b.x()), netKey));
                } else if (a.x() == b.x()) {
                    vSegs.add(new VSeg(a.x(), Math.min(a.y(), b.y()), Math.max(a.y(), b.y()), netKey));
                }
            }
        }
    }

    /**
     * Tracks the horizontal grid position and node orientation of a placed series
     * branch so parallel or antiparallel components (such as freewheeling diodes
     * across switches) stack cleanly above the primary device at the same X column.
     */
    private static final class SeriesPlacement {
        final int x;
        final String n0;
        int parallelCount = 0;

        SeriesPlacement(int x, String n0) {
            this.x = x;
            this.n0 = n0;
        }
    }

    /**
     * Represents an occupied horizontal routing track at row {@code y} spanning
     * {@code [minX, maxX]} to prevent distinct nets from sharing overlapping trunk lines
     * or unnecessarily crossing each other.
     */
    private record TrackSpan(int y, int minX, int maxX, String net) {}

    /**
     * Represents an occupied vertical routing segment at column {@code x} spanning
     * {@code [minY, maxY]} so subsequent horizontal trunks can choose crossing-free rows.
     */
    private record VertSpan(int x, int minY, int maxY, String net) {}

    /**
     * Returns {@code true} if the given node name represents the reference ground net.
     *
     * @param node net identifier string
     * @return {@code true} for {@code "0"}, {@code "/0"}, {@code "gnd"}, or {@code "ground"}
     */
    private static boolean isGroundNode(String node) {
        if (node == null) return false;
        String t = node.trim().toLowerCase(Locale.ROOT);
        return t.equals("0") || t.equals("/0") || t.equals("gnd") || t.equals("ground");
    }

    /**
     * Returns {@code true} for primary ground references as well as isolated secondary
     * return rails (e.g. {@code sec_gnd}, {@code pri_ret}, {@code vss}) so each domain
     * lays out cleanly as vertical shunts down to a bottom return bus while remaining
     * electrically distinct in the netlist.
     */
    private static boolean isReturnRailNode(String node) {
        if (isGroundNode(node)) return true;
        if (node == null) return false;
        String t = node.trim().toLowerCase(Locale.ROOT);
        return t.endsWith("_gnd") || t.endsWith("gnd") || t.startsWith("gnd_")
                || t.equals("return") || t.equals("com")
                || t.endsWith("_ret") || t.endsWith("_return")
                || t.equals("sec_com") || t.equals("vss");
    }

    private static Set<String> collectCoupledInductorNames(
            Map<String, Object> request, List<Map<String, Object>> rawComponents) {
        Set<String> names = new HashSet<>();
        List<Map<String, Object>> couplers = new ArrayList<>();
        if (request.get("coupled_inductors") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = (Map<String, Object>) m;
                    couplers.add(map);
                }
            }
        }
        for (Map<String, Object> c : rawComponents) {
            ComponentCatalog.ComponentDef def = ComponentCatalog.get((String) c.get("type"));
            if (def != null && def.typeNumber() == 9) {
                couplers.add(c);
            }
        }
        for (Map<String, Object> c : couplers) {
            if (c.get("inductors") instanceof List<?> inds && inds.size() >= 2) {
                names.add(String.valueOf(inds.get(0)));
                names.add(String.valueOf(inds.get(1)));
            } else {
                Object i1 = c.getOrDefault("inductor1", c.getOrDefault("target_1", c.get("target1")));
                Object i2 = c.getOrDefault("inductor2", c.getOrDefault("target_2", c.get("target2")));
                if (i1 != null) names.add(String.valueOf(i1));
                if (i2 != null) names.add(String.valueOf(i2));
            }
        }
        return names;
    }

    /**
     * Builds an order-independent key for a pair of node names so parallel branches
     * connecting the same two nodes in either polarity map to the same column.
     */
    private static String canonicalPairKey(String a, String b) {
        return a.compareTo(b) <= 0 ? (a + "|" + b) : (b + "|" + a);
    }

    /**
     * Routes all power or thermal nets orthogonally using a collision-free
     * Trunk-and-Stub (Steiner comb) router so wires never cut diagonally across
     * components or short-circuit foreign terminals.
     *
     * @param model                   target circuit model to receive routed connections
     * @param netToPoints             map of net names to their attached terminal coordinates
     * @param explicitlyConnectedNets nets that already have user-supplied wire paths
     * @param domainComponents        components belonging to the current domain (LK or THERM)
     * @param connType                connection domain string ({@code "LK"} or {@code "THERMAL"})
     * @param connectorTypeCode       numeric connector domain code ({@code 0} for LK, {@code 2} for THERMAL)
     */
    private static void routeDomainNets(
            CircuitModel model,
            Map<String, Set<Point>> netToPoints,
            Set<String> explicitlyConnectedNets,
            List<CircuitModel.ComponentData> domainComponents,
            String connType,
            int connectorTypeCode
    ) {
        Map<Point, String> terminalOwner = new HashMap<>();
        for (Map.Entry<String, Set<Point>> e : netToPoints.entrySet()) {
            for (Point p : e.getValue()) {
                terminalOwner.put(p, e.getKey());
            }
        }

        List<TrackSpan> usedTrunks = new ArrayList<>();
        List<VertSpan> usedVerts = new ArrayList<>();

        for (Map.Entry<String, Set<Point>> entry : netToPoints.entrySet()) {
            String net = entry.getKey();
            if (explicitlyConnectedNets.contains(net)) {
                continue;
            }
            List<Point> pts = new ArrayList<>(entry.getValue());
            if (pts.size() < 2) {
                continue;
            }
            pts.sort(Comparator.comparingInt(Point::x).thenComparingInt(Point::y));

            int minX = pts.get(0).x();
            int maxX = pts.get(pts.size() - 1).x();

            if (minX == maxX) {
                int minY = pts.stream().mapToInt(Point::y).min().orElse(0);
                int maxY = pts.stream().mapToInt(Point::y).max().orElse(0);
                if (!verticalSegmentBlocked(minX, minY, maxY, net, terminalOwner, domainComponents)) {
                    addUnitSteppedConnection(model, connType, connectorTypeCode, net,
                            List.of(new Point(minX, minY), new Point(minX, maxY)));
                    usedVerts.add(new VertSpan(minX, minY, maxY, net));
                    continue;
                }
            }

            int trunkY = chooseCleanTrunkY(net, pts, minX, maxX, terminalOwner, domainComponents, usedTrunks, usedVerts);
            usedTrunks.add(new TrackSpan(trunkY, minX, maxX, net));

            if (minX < maxX) {
                addUnitSteppedConnection(model, connType, connectorTypeCode, net,
                        List.of(new Point(minX, trunkY), new Point(maxX, trunkY)));
            }
            for (Point p : pts) {
                if (p.y() != trunkY) {
                    int y1 = Math.min(p.y(), trunkY);
                    int y2 = Math.max(p.y(), trunkY);
                    List<Point> stubPath;
                    if (!verticalSegmentBlocked(p.x(), y1, y2, net, terminalOwner, domainComponents)) {
                        stubPath = List.of(new Point(p.x(), p.y()), new Point(p.x(), trunkY));
                        usedVerts.add(new VertSpan(p.x(), y1, y2, net));
                    } else {
                        int detourX = findClearDetourX(p, trunkY, minX, maxX, net, terminalOwner, domainComponents, usedVerts, usedTrunks);
                        int attachX = Math.min(Math.max(detourX, minX), maxX);
                        stubPath = List.of(
                                new Point(p.x(), p.y()),
                                new Point(detourX, p.y()),
                                new Point(detourX, trunkY),
                                new Point(attachX, trunkY)
                        );
                        usedVerts.add(new VertSpan(detourX, y1, y2, net));
                        int hx1 = Math.min(p.x(), detourX);
                        int hx2 = Math.max(p.x(), detourX);
                        if (hx1 < hx2) {
                            usedTrunks.add(new TrackSpan(p.y(), hx1, hx2, net));
                        }
                        int ax1 = Math.min(detourX, attachX);
                        int ax2 = Math.max(detourX, attachX);
                        if (ax1 < ax2) {
                            usedTrunks.add(new TrackSpan(trunkY, ax1, ax2, net));
                        }
                    }
                    addUnitSteppedConnection(model, connType, connectorTypeCode, net, stubPath);
                }
            }
        }
    }

    /**
     * Finds an unblocked vertical column {@code detourX} outside {@code [minX, maxX]}
     * to route around intermediate components when a pin {@code p} and its horizontal
     * trunk {@code trunkY} are separated by other components in the same column.
     */
    private static int findClearDetourX(
            Point p,
            int trunkY,
            int minX,
            int maxX,
            String net,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps,
            List<VertSpan> usedVerts,
            List<TrackSpan> usedTrunks
    ) {
        int y1 = Math.min(p.y(), trunkY);
        int y2 = Math.max(p.y(), trunkY);
        // Try nearby offsets first (both sides of minX and maxX, and right next to p.x())
        int[] candidates = new int[]{
                minX - 2, maxX + 2, minX - 4, maxX + 4,
                minX - 6, maxX + 6, minX - 8, maxX + 8,
                minX - 10, maxX + 10, minX - 12, maxX + 12,
                p.x() - 2, p.x() + 2, p.x() - 3, p.x() + 3
        };
        for (int candX : candidates) {
            if (verticalSegmentBlocked(candX, y1, y2, net, terminalOwner, comps)) {
                continue;
            }
            int hx1 = Math.min(p.x(), candX);
            int hx2 = Math.max(p.x(), candX);
            if (horizontalStubBlocked(hx1, hx2, p.y(), net, terminalOwner, comps, usedTrunks)) {
                continue;
            }
            boolean overlapsUsed = false;
            for (VertSpan v : usedVerts) {
                if (v.x() == candX && !net.equals(v.net())
                        && Math.max(v.minY(), y1) <= Math.min(v.maxY(), y2)) {
                    overlapsUsed = true;
                    break;
                }
            }
            if (!overlapsUsed) {
                return candX;
            }
        }
        return minX - 14;
    }

    private static boolean horizontalStubBlocked(
            int x1,
            int x2,
            int y,
            String net,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps,
            List<TrackSpan> usedTrunks
    ) {
        for (TrackSpan span : usedTrunks) {
            if (span.y() == y && !net.equals(span.net())
                    && Math.max(span.minX(), x1) <= Math.min(span.maxX(), x2)) {
                return true;
            }
        }
        for (int x = x1; x <= x2; x++) {
            String owner = terminalOwner.get(new Point(x, y));
            if (owner != null && !owner.equals(net)) {
                return true;
            }
        }
        for (CircuitModel.ComponentData c : comps) {
            if (c.getType() == 31 || c.getType() == 32 || c.getType() == 50 || c.getType() == 9) {
                continue;
            }
            int[] pos = c.getPosition();
            if (pos == null || pos.length < 2) continue;
            int cx = pos[0];
            int cy = pos[1];
            int orient = c.getOrientation();
            boolean horiz = orient == ORIENT_WEST_EAST || orient == ORIENT_EAST_WEST;
            if (horiz) {
                if (cy == y && Math.max(cx - 1, x1) <= Math.min(cx + 1, x2)) {
                    return true;
                }
            } else {
                if (cx >= x1 && cx <= x2 && y >= cy - 1 && y <= cy + 1) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Selects a horizontal grid row {@code trunkY} for routing {@code net} across
     * {@code [minX, maxX]} that avoids all foreign terminals, component bodies,
     * and previously allocated horizontal trunks.
     */
    private static int chooseCleanTrunkY(
            String net,
            List<Point> pts,
            int minX,
            int maxX,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps,
            List<TrackSpan> usedTrunks,
            List<VertSpan> usedVerts
    ) {
        List<Integer> candidates = new ArrayList<>();
        int maxPtY = pts.stream().mapToInt(Point::y).max().orElse(GROUND_RAIL_Y);
        int minPtY = pts.stream().mapToInt(Point::y).min().orElse(4);
        int midPtY = (minPtY + maxPtY) / 2;
        if (isReturnRailNode(net)) {
            for (int y : new int[]{maxPtY, maxPtY + 2, GROUND_RAIL_Y, GROUND_SYMBOL_Y, Math.max(GROUND_SYMBOL_Y, maxPtY) + 2}) {
                if (!candidates.contains(y)) {
                    candidates.add(y);
                }
            }
        } else {
            boolean allSameY = pts.stream().allMatch(p -> p.y() == pts.get(0).y());
            if (allSameY) {
                candidates.add(pts.get(0).y());
            }
            for (int y : new int[]{minPtY, maxPtY, minPtY - 2, maxPtY + 2, 0, -2, 8, 10, SERIES_ROW_Y, 7, 9, midPtY, minPtY + 1, maxPtY - 1, 4, 5, 3, 1, 15, 17, 18}) {
                if (!candidates.contains(y)) {
                    candidates.add(y);
                }
            }
        }

        int bestY = Integer.MIN_VALUE;
        int bestCrossings = Integer.MAX_VALUE;
        for (int y : candidates) {
            if (isTrunkValid(y, net, pts, minX, maxX, terminalOwner, comps, usedTrunks, usedVerts)) {
                int crossings = countCrossings(y, net, pts, minX, maxX, usedTrunks, usedVerts);
                if (crossings == 0) {
                    return y;
                }
                if (crossings < bestCrossings) {
                    bestCrossings = crossings;
                    bestY = y;
                }
            }
        }
        int centerRef = (minPtY + maxPtY) / 2;
        for (int delta = 1; delta <= 40; delta++) {
            for (int cand : new int[]{centerRef + delta, centerRef - delta}) {
                if (isTrunkValid(cand, net, pts, minX, maxX, terminalOwner, comps, usedTrunks, usedVerts)) {
                    int crossings = countCrossings(cand, net, pts, minX, maxX, usedTrunks, usedVerts);
                    if (crossings == 0) {
                        return cand;
                    }
                    if (crossings < bestCrossings) {
                        bestCrossings = crossings;
                        bestY = cand;
                    }
                }
            }
        }
        if (bestY != Integer.MIN_VALUE) {
            return bestY;
        }
        // Fallback: allow trunks whose vertical stubs need detours, while STILL keeping the
        // horizontal trunk itself free of foreign pins, other trunks, component bodies,
        // and T-junctions on foreign vertical segments.
        for (int y : candidates) {
            if (isTrunkRowOnlyValid(y, net, minX, maxX, terminalOwner, comps, usedTrunks, usedVerts)) {
                return y;
            }
        }
        for (int delta = 1; delta <= 40; delta++) {
            for (int cand : new int[]{centerRef + delta, centerRef - delta}) {
                if (isTrunkRowOnlyValid(cand, net, minX, maxX, terminalOwner, comps, usedTrunks, usedVerts)) {
                    return cand;
                }
            }
        }
        return isReturnRailNode(net) ? Math.max(GROUND_SYMBOL_Y, maxPtY) + 2 : minPtY - 2;
    }

    private static int countCrossings(
            int trunkY,
            String net,
            List<Point> pts,
            int minX,
            int maxX,
            List<TrackSpan> usedTrunks,
            List<VertSpan> usedVerts
    ) {
        int crossings = 0;
        for (VertSpan v : usedVerts) {
            if (net.equals(v.net())) continue;
            if (v.x() >= minX && v.x() <= maxX && trunkY >= v.minY() && trunkY <= v.maxY()) {
                crossings++;
            }
        }
        for (Point p : pts) {
            if (p.y() == trunkY) continue;
            int y1 = Math.min(p.y(), trunkY);
            int y2 = Math.max(p.y(), trunkY);
            for (TrackSpan t : usedTrunks) {
                if (net.equals(t.net())) continue;
                if (p.x() >= t.minX() && p.x() <= t.maxX() && t.y() >= y1 && t.y() <= y2) {
                    crossings++;
                }
            }
        }
        return crossings;
    }

    /**
     * Verifies whether a candidate horizontal trunk at {@code trunkY} from {@code minX}
     * to {@code maxX} and all its vertical drop-stubs to {@code pts} are free of
     * collisions with other trunks, foreign pins, and component bodies.
     */
    private static boolean isTrunkRowOnlyValid(
            int trunkY,
            String net,
            int minX,
            int maxX,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps,
            List<TrackSpan> usedTrunks,
            List<VertSpan> usedVerts
    ) {
        for (TrackSpan span : usedTrunks) {
            if (span.y() == trunkY && Math.max(span.minX(), minX) <= Math.min(span.maxX(), maxX)) {
                return false;
            }
        }
        // Prevent horizontal trunk endpoints from landing on a foreign vertical segment
        // (NetlistBuilder merges any endpoint touching another wire's interior as a T-junction).
        for (VertSpan v : usedVerts) {
            if (net.equals(v.net())) {
                continue;
            }
            if ((v.x() == minX || v.x() == maxX) && trunkY >= v.minY() && trunkY <= v.maxY()) {
                return false;
            }
        }
        for (int x = minX; x <= maxX; x++) {
            String owner = terminalOwner.get(new Point(x, trunkY));
            if (owner != null && !owner.equals(net)) {
                return false;
            }
        }
        for (CircuitModel.ComponentData c : comps) {
            if (c.getType() == 31 || c.getType() == 32 || c.getType() == 50 || c.getType() == 9) {
                continue;
            }
            int[] pos = c.getPosition();
            if (pos == null || pos.length < 2) continue;
            int cx = pos[0];
            int cy = pos[1];
            int orient = c.getOrientation();
            boolean horiz = orient == ORIENT_WEST_EAST || orient == ORIENT_EAST_WEST;
            if (horiz) {
                if (cy == trunkY && Math.max(cx - 1, minX) <= Math.min(cx + 1, maxX)) {
                    return false;
                }
            } else {
                if (cx >= minX && cx <= maxX && trunkY >= cy - 1 && trunkY <= cy + 1) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isTrunkValid(
            int trunkY,
            String net,
            List<Point> pts,
            int minX,
            int maxX,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps,
            List<TrackSpan> usedTrunks,
            List<VertSpan> usedVerts
    ) {
        if (!isTrunkRowOnlyValid(trunkY, net, minX, maxX, terminalOwner, comps, usedTrunks, usedVerts)) {
            return false;
        }
        for (Point p : pts) {
            int y1 = Math.min(p.y(), trunkY);
            int y2 = Math.max(p.y(), trunkY);
            if (verticalSegmentBlocked(p.x(), y1, y2, net, terminalOwner, comps)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks whether the vertical grid segment at column {@code x} between {@code y1}
     * and {@code y2} passes through any foreign terminal or 2-port component body.
     */
    private static boolean verticalSegmentBlocked(
            int x,
            int y1,
            int y2,
            String net,
            Map<Point, String> terminalOwner,
            List<CircuitModel.ComponentData> comps
    ) {
        for (int y = y1; y <= y2; y++) {
            String owner = terminalOwner.get(new Point(x, y));
            if (owner != null && !owner.equals(net)) {
                return true;
            }
        }
        for (CircuitModel.ComponentData c : comps) {
            if (c.getType() == 31 || c.getType() == 32 || c.getType() == 50 || c.getType() == 9) {
                continue;
            }
            int[] pos = c.getPosition();
            if (pos == null || pos.length < 2) continue;
            int cx = pos[0];
            int cy = pos[1];
            int orient = c.getOrientation();
            boolean horiz = orient == ORIENT_WEST_EAST || orient == ORIENT_EAST_WEST;
            if (horiz) {
                if (x >= cx - 1 && x <= cx + 1 && cy >= y1 && cy <= y2) {
                    return true;
                }
            } else {
                if (x == cx && Math.max(cy - 1, y1) <= Math.min(cy + 1, y2)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Routes label-matched CONTROL signal nets into orthogonal collision-free
     * unit-stepped wires using the shared {@link ControlRouter}.
     */
    private static void routeControlSignalNets(
            CircuitModel model, Map<String, Set<Point>> ctrlNetToPoints, ControlRouter router) {
        for (Map.Entry<String, Set<Point>> entry : ctrlNetToPoints.entrySet()) {
            String signal = entry.getKey();
            List<Point> pts = new ArrayList<>(entry.getValue());
            if (pts.size() < 2) {
                continue;
            }
            pts.sort(Comparator.comparingInt(Point::x).thenComparingInt(Point::y));
            Point start = pts.get(0);
            String netKey = "SIG:" + signal;
            for (int i = 1; i < pts.size(); i++) {
                Point end = pts.get(i);
                List<Point> path = router.route(start, end, netKey);
                addUnitSteppedConnection(model, "CONTROL", 1, i == 1 ? signal : null, path);
            }
        }
    }

    /**
     * Expands an orthogonal corner path into unit-stepped grid points so
     * NetlistBuilder and ControlCalculatorBuilder register every intermediate
     * grid coordinate along the wire for mid-wire terminal attachment.
     */
    private static void addUnitSteppedConnection(
            CircuitModel model,
            String type,
            int connectorType,
            String label,
            List<Point> corners
    ) {
        if (corners.size() < 2) {
            return;
        }
        List<Point> stepped = new ArrayList<>();
        stepped.add(corners.get(0));
        for (int i = 1; i < corners.size(); i++) {
            Point prev = stepped.get(stepped.size() - 1);
            Point target = corners.get(i);
            if (prev.x() != target.x() && prev.y() != target.y()) {
                // Force orthogonal elbow if non-orthogonal points were passed
                Point elbow = new Point(target.x(), prev.y());
                appendLinearSteps(stepped, prev, elbow);
                prev = elbow;
            }
            appendLinearSteps(stepped, prev, target);
        }
        if (stepped.size() >= 2) {
            CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData(type, toPoints(stepped));
            conn.setConnectorType(connectorType);
            if (label != null && !label.isBlank()) {
                conn.setLabel(label);
            }
            model.addConnection(conn);
        }
    }

    /**
     * Appends unit-length horizontal or vertical grid steps from {@code from} (exclusive)
     * to {@code to} (inclusive) into {@code out}.
     */
    private static void appendLinearSteps(List<Point> out, Point from, Point to) {
        int dx = Integer.compare(to.x(), from.x());
        int dy = Integer.compare(to.y(), from.y());
        int cx = from.x();
        int cy = from.y();
        while (cx != to.x() || cy != to.y()) {
            cx += dx;
            cy += dy;
            out.add(new Point(cx, cy));
        }
    }

    private static List<Point> parsePoints(List<?> list) {
        List<Point> points = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof List<?> coord && coord.size() >= 2) {
                int px = ((Number) coord.get(0)).intValue();
                int py = ((Number) coord.get(1)).intValue();
                points.add(new Point(px, py));
            } else if (item instanceof Map<?, ?> map && map.containsKey("x") && map.containsKey("y")) {
                int px = ((Number) map.get("x")).intValue();
                int py = ((Number) map.get("y")).intValue();
                points.add(new Point(px, py));
            }
        }
        return points;
    }

    private static int[][] toPoints(Collection<Point> points) {
        return points.stream().map(p -> new int[]{p.x(), p.y()}).toArray(int[][]::new);
    }

    /** Overrides parameter slots with a raw numeric vector (expert escape
     *  hatch for components without documented parameter names, e.g. motors). */
    private static void applyRawParameters(double[] slots, Object raw) {
        if (!(raw instanceof List<?> values)) {
            return;
        }
        for (int i = 0; i < values.size() && i < slots.length; i++) {
            if (values.get(i) instanceof Number n) {
                slots[i] = n.doubleValue();
            }
        }
    }

    private static int getOrientation(Map<String, Object> c, ComponentCatalog.ComponentDef def) {
        Object orientObj = c.get("orientation");
        if (orientObj instanceof Number n) {
            return n.intValue();
        }
        if (orientObj instanceof String s) {
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.contains("west_east") || lower.contains("horizontal") || lower.equals("502")) return 502;
            if (lower.contains("south_north") || lower.equals("501")) return 501;
            if (lower.contains("east_west") || lower.equals("504")) return 504;
            if (lower.contains("north_south") || lower.contains("vertical") || lower.equals("503")) return 503;
        }

        // Sensible defaults by component category
        return switch (def.id()) {
            case "CAPACITOR", "VOLTMETER", "CONSTANT", "GAIN", "PI", "PT1", "INTEGRATOR",
                 "COMPARATOR", "AND", "OR", "NOT", "SELECTOR", "DELAY", "TH_CTH" -> 503; // Vertical
            case "VOLTAGE_SOURCE_AC", "VOLTAGE_SOURCE_DC" -> 504; // EAST_WEST for positive nodeA
            default -> 502; // Horizontal by default
        };
    }

    private static double[] normalizeParams(ComponentCatalog.ComponentDef def, Map<String, Object> inputParams) {
        int maxSlot = 21; // Allocate at least slots 0..21 for legacy compatibility
        for (ComponentCatalog.ParameterDef p : def.parameters()) {
            if (p.targetSlot() > maxSlot) {
                maxSlot = p.targetSlot();
            }
        }
        double[] out = new double[maxSlot + 1];
        Arrays.fill(out, 0.0);

        // Fill defaults first
        for (ComponentCatalog.ParameterDef p : def.parameters()) {
            out[p.targetSlot()] = p.defaultValue();
        }

        // Apply provided values
        for (ComponentCatalog.ParameterDef p : def.parameters()) {
            if (inputParams.containsKey(p.name())) {
                out[p.targetSlot()] = getDouble(inputParams, p.name(), p.defaultValue());
            } else if ("r_th".equals(p.name()) && inputParams.containsKey("resistance")) {
                out[p.targetSlot()] = getDouble(inputParams, "resistance", p.defaultValue());
            } else if ("c_th".equals(p.name()) && inputParams.containsKey("capacitance")) {
                out[p.targetSlot()] = getDouble(inputParams, "capacitance", p.defaultValue());
            } else if ("phase_deg".equals(p.name()) && inputParams.containsKey("phase")) {
                out[p.targetSlot()] = getDouble(inputParams, "phase", p.defaultValue());
            }
        }

        // Handle component-specific derived slots
        switch (def.id()) {
            case "CAPACITOR", "TH_CTH" -> {
                double primary = out[0];
                out[6] = primary; // MNA companion model slot
                out[7] = primary; // nonlinear factor
            }
            case "COUPLED_INDUCTOR", "LKOP2" -> {
                double primary = out[0];
                out[10] = primary; // companion matrix A slot
            }
            case "VOLTAGE_SOURCE_AC", "CURRENT_SOURCE_AC" -> {
                out[0] = 402.0; // SourceType.QUELLE_SIN
                out[20] = out[1]; // Amplitude slot 20
            }
            case "VOLTAGE_SOURCE_DC", "CURRENT_SOURCE_DC", "TH_FLOW", "TH_TEMP" -> {
                out[0] = 401.0; // SourceType.QUELLE_DC
            }
            case "DIODE", "THYRISTOR" -> {
                double uF = (inputParams.containsKey("u_forward") && out[1] >= 0.0)
                        ? out[1] : (out[1] > 0 ? out[1] : 0.7);
                double rOn = out[2] > 0 ? out[2] : 0.005;
                double rOff = out[3] > 0 ? out[3] : 1e7;
                out[0] = rOff; // Initial resistance rD
                out[1] = uF;
                out[2] = rOn;
                out[3] = rOff;
            }
            case "MOSFET" -> {
                double rOn = out[2] > 0 ? out[2] : 0.005;
                double rOff = out[3] > 0 ? out[3] : 1e7;
                out[0] = rOff; // initial blocking state resistance
                out[2] = rOn;
                out[3] = rOff;
            }
            case "IDEAL_SWITCH" -> {
                double rOn = out[1] > 0 ? out[1] : 0.005;
                double rOff = out[2] > 0 ? out[2] : 1e6;
                out[0] = rOff; // initial blocking state resistance
                out[1] = rOn;
                out[2] = rOff;
            }
            case "IGBT" -> {
                double uF = (inputParams.containsKey("u_forward") && out[1] >= 0.0)
                        ? out[1] : (out[1] > 0 ? out[1] : 1.2);
                double rOn = out[2] > 0 ? out[2] : 0.005;
                double rOff = out[3] > 0 ? out[3] : 1e7;
                out[0] = rOff;
                out[1] = uF;
                out[2] = rOn;
                out[3] = rOff;
            }
            case "PMSM_MOTOR" -> {
                // Use ComponentCatalog defaults (e.g. load_torque = 0.0) and
                // user-provided named parameters directly without injecting
                // unrelated 10 kW preset values into omitted slots.
            }
        }

        return out;
    }

    private static SolverType solver(int code) {
        return switch (code) {
            case 1 -> SolverType.SOLVER_TRZ;
            case 2 -> SolverType.SOLVER_GS;
            case 3 -> SolverType.SOLVER_TRBDF2;
            default -> SolverType.SOLVER_BE;
        };
    }

    private static double getDouble(Map<String, Object> map, String key, double fallback) {
        Object val = map.get(key);
        if (val instanceof Number n) return n.doubleValue();
        if (val instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {} // ALLOWED: lenient MCP parameter parsing falls back to default
        }
        return fallback;
    }

    private static int getInt(Map<String, Object> map, String key, int fallback) {
        Object val = map.get(key);
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s) {
            try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {} // ALLOWED: lenient MCP parameter parsing falls back to default
        }
        return fallback;
    }

    /** Integer grid point of the schematic raster. */
    private record Point(int x, int y) {}

    /**
     * One placed control block with the data needed for explicit wire routing:
     * the engine terminal geometry derives input {@code i} at (x - 2, y + i)
     * and output {@code j} at (x + 2, y + j) for NORTH_SOUTH orientation.
     */
    private record PlacedControl(String name, int type, long uid, int x, int y, int orientation,
                                 List<String> inNodes, List<String> outNodes,
                                 String coupledComponent, long coupledUid,
                                 Map<String, Object> numericParams, Map<String, Object> stringParams) {

        Point inputPoint(int orientationCode, int index) {
            return terminalPoint(x, y, orientationCode, true, index);
        }

        Point outputPoint(int orientationCode, int index) {
            return terminalPoint(x, y, orientationCode, false, index);
        }

        private static Point terminalPoint(int cx, int cy, int orientation, boolean input, int index) {
            // mirrors ControlCalculatorBuilder.terminalPoint
            int px = input ? -2 : 2;
            int py = -index;
            int dx;
            int dy;
            switch (orientation) {
                case 504 -> { dx = py; dy = px; }
                case 501 -> { dx = -px; dy = py; }
                case 502 -> { dx = -py; dy = -px; }
                default -> { dx = px; dy = -py; } // NORTH_SOUTH (503)
            }
            return new Point(cx + dx, cy + dy);
        }

        CircuitModel.ComponentData toComponentData() {
            CircuitModel.ComponentData comp = new CircuitModel.ComponentData(type, name, x, y, orientation);
            comp.setFamily("CONTROL");
            comp.setUniqueObjectIdentifier(uid);
            if (coupledComponent != null) {
                comp.setParameterStrings(new String[]{coupledComponent});
                if (coupledUid != 0) {
                    comp.setCoupledReferenceID(coupledUid);
                }
            } else if (stringParams.containsKey("nodeA")) {
                String nA = String.valueOf(stringParams.get("nodeA"));
                String nB = String.valueOf(stringParams.getOrDefault("nodeB", "0"));
                comp.setParameterStrings(new String[]{"/" + nA, "/" + nB, "0"});
            } else if (stringParams.containsKey("machineName")) {
                comp.setParameterStrings(new String[]{String.valueOf(stringParams.get("machineName"))});
            } else if (stringParams.containsKey("signalTag")) {
                comp.setParameterStrings(new String[]{String.valueOf(stringParams.get("signalTag"))});
            }
            if (!inNodes.isEmpty() && !inNodes.get(0).equals("NIX_NIX_NIX")) {
                comp.setTerminalXLabels(inNodes.toArray(new String[0]));
            }
            if (!outNodes.isEmpty() && !outNodes.get(0).equals("NIX_NIX_NIX")) {
                comp.setTerminalYLabels(outNodes.toArray(new String[0]));
            }
            for (Map.Entry<String, Object> entry : numericParams.entrySet()) {
                comp.setParameter(entry.getKey(), entry.getValue());
            }
            for (Map.Entry<String, Object> entry : stringParams.entrySet()) {
                comp.setParameter(entry.getKey(), entry.getValue());
            }
            if (numericParams.isEmpty() && stringParams.isEmpty()) {
                comp.setRawParameters(new double[]{0.0});
            }
            return comp;
        }
    }

    private static void applyNonlinearInductorSettings(CircuitModel.ComponentData comp, Map<String, Object> c) {
        String typeStr = (String) c.get("type");
        boolean isNonlinear = "NONLINEAR_INDUCTOR".equalsIgnoreCase(typeStr)
                || Boolean.TRUE.equals(c.get("is_nonlinear"))
                || Boolean.TRUE.equals(c.get("isNonlinear"))
                || c.containsKey("saturation_table")
                || c.containsKey("saturation_currents")
                || c.containsKey("nonlinX");
        if (!isNonlinear) {
            return;
        }
        List<Double> xList = new ArrayList<>();
        List<Double> yList = new ArrayList<>();
        if (c.get("saturation_table") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof List<?> pair && pair.size() >= 2) {
                    xList.add(((Number) pair.get(0)).doubleValue());
                    yList.add(((Number) pair.get(1)).doubleValue());
                }
            }
        } else if (c.get("saturation_currents") instanceof List<?> xs && c.get("saturation_inductances") instanceof List<?> ys) {
            for (Object x : xs) if (x instanceof Number n) xList.add(n.doubleValue());
            for (Object y : ys) if (y instanceof Number n) yList.add(n.doubleValue());
        } else if (c.get("nonlinX") instanceof List<?> xs && c.get("nonlinY") instanceof List<?> ys) {
            for (Object x : xs) if (x instanceof Number n) xList.add(n.doubleValue());
            for (Object y : ys) if (y instanceof Number n) yList.add(n.doubleValue());
        }
        if (xList.isEmpty() || yList.isEmpty()) {
            double lNom = comp.getRawParameters() != null && comp.getRawParameters().length > 0
                    ? comp.getRawParameters()[0] : 1e-3;
            xList = List.of(0.0, 10.0, 15.0, 30.0);
            yList = List.of(lNom, lNom, lNom * 0.3, lNom * 0.2);
        } else {
            if (xList.size() != yList.size()) {
                throw new IllegalArgumentException("Nonlinear inductor '" + comp.getName()
                        + "' saturation curve length mismatch: " + xList.size() + " currents vs " + yList.size() + " inductances");
            }
            if (xList.size() < 2) {
                throw new IllegalArgumentException("Nonlinear inductor '" + comp.getName()
                        + "' saturation curve requires at least 2 points, got: " + xList.size());
            }
            for (int i = 0; i < xList.size(); i++) {
                double yv = yList.get(i);
                if (!Double.isFinite(yv) || yv <= 0.0) {
                    throw new IllegalArgumentException("Nonlinear inductor '" + comp.getName()
                            + "' saturation inductance must be > 0, got: " + yv);
                }
                if (i > 0 && xList.get(i) <= xList.get(i - 1)) {
                    throw new IllegalArgumentException("Nonlinear inductor '" + comp.getName()
                            + "' saturation currents must be strictly increasing, got " + xList.get(i - 1) + " >= " + xList.get(i));
                }
            }
        }
        comp.addExtraLine("berechneVerluste false");
        comp.addExtraLine("isNonlinear true");
        StringBuilder sbX = new StringBuilder("nonlinX[] ");
        for (double v : xList) sbX.append(v).append(" ");
        comp.addExtraLine(sbX.toString());
        StringBuilder sbY = new StringBuilder("nonlinY[] ");
        for (double v : yList) sbY.append(v).append(" ");
        comp.addExtraLine(sbY.toString());
        comp.addExtraLine("nonLinearCharHashValue 0");
    }

    @SuppressWarnings("unchecked")
    private static void processCoupledInductors(
            Map<String, Object> request,
            List<Map<String, Object>> deferredCouplers,
            CircuitModel model,
            Map<String, Long> componentIdMap,
            long[] lkIdGen) {
        List<Map<String, Object>> couplers = new ArrayList<>(deferredCouplers);
        if (request.get("coupled_inductors") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    couplers.add((Map<String, Object>) m);
                }
            }
        }

        for (Map<String, Object> c : couplers) {
            String name = (String) c.get("name");
            double k = getDouble(c, "k", 0.99);
            if (!Double.isFinite(k) || k <= 0.0 || k > 1.0) {
                throw new IllegalArgumentException(
                        "Coupling coefficient k must be in (0, 1] (swap nodes[0]/nodes[1] of one inductor to invert polarity), got: " + k);
            }

            String ind1Name = null;
            String ind2Name = null;
            if (c.get("inductors") instanceof List<?> inds && inds.size() >= 2) {
                ind1Name = String.valueOf(inds.get(0));
                ind2Name = String.valueOf(inds.get(1));
            } else {
                ind1Name = (String) c.getOrDefault("inductor1", c.getOrDefault("target_1", c.get("target1")));
                ind2Name = (String) c.getOrDefault("inductor2", c.getOrDefault("target_2", c.get("target2")));
            }

            if (ind1Name == null || ind2Name == null) {
                throw new IllegalArgumentException("Coupled inductor definition requires two inductor names");
            }

            CircuitModel.ComponentData ind1 = null;
            CircuitModel.ComponentData ind2 = null;
            for (CircuitModel.ComponentData comp : model.getCircuitComponents()) {
                if (ind1Name.equals(comp.getName())) ind1 = comp;
                if (ind2Name.equals(comp.getName())) ind2 = comp;
            }

            if (ind1 == null || ind2 == null) {
                throw new IllegalArgumentException("Coupled inductors references unknown inductor: "
                        + (ind1 == null ? ind1Name : ind2Name));
            }

            // Upgrade referenced inductors to LK_LKOP2 (typ 12) if needed
            upgradeToCoupledInductor(ind1);
            upgradeToCoupledInductor(ind2);

            String kName = name != null && !name.isBlank() ? name : "K_" + ind1.getName() + "_" + ind2.getName();
            int kX = (ind1.getPosition()[0] + ind2.getPosition()[0]) / 2;
            int kY = Math.max(2, Math.min(ind1.getPosition()[1], ind2.getPosition()[1]) - 4);

            CircuitModel.ComponentData kComp = new CircuitModel.ComponentData(9, kName, kX, kY, 503);
            kComp.setFamily("LK");
            long uid = lkIdGen[0]++;
            kComp.setUniqueObjectIdentifier(uid);
            componentIdMap.put(kName, uid);

            double[] raw = new double[40];
            raw[0] = k;
            raw[1] = (double) ind1.getUniqueObjectIdentifier();
            raw[2] = (double) ind2.getUniqueObjectIdentifier();
            kComp.setRawParameters(raw);
            kComp.setParameterStrings(new String[]{"/" + ind1.getName(), "/" + ind2.getName(), "1"});
            kComp.setTerminalXLabels(new String[]{"NIX_NIX_NIX"});
            kComp.setTerminalYLabels(new String[]{"NIX_NIX_NIX"});

            model.addCircuitComponent(kComp);
        }
    }

    private static void upgradeToCoupledInductor(CircuitModel.ComponentData comp) {
        if (comp.getType() == 2) { // LK_L -> LK_LKOP2 (12)
            comp.setType(12);
            double[] p = comp.getRawParameters();
            if (p != null && p.length > 0) {
                double[] up = new double[40];
                System.arraycopy(p, 0, up, 0, p.length);
                up[10] = up[0]; // INDEX_EFFECTIVE_L
                comp.setRawParameters(up);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static int synthesizeThermalNetworks(
            Map<String, Object> request,
            CircuitModel model,
            Map<String, Long> componentIdMap,
            Map<String, Set<Point>> thermNetToPoints,
            int startY,
            long[] thermIdGen,
            List<String> warnings) {
        List<Map<String, Object>> networks = (List<Map<String, Object>>) request.get("thermal_networks");
        if (networks == null || networks.isEmpty()) {
            return startY;
        }

        int curY = startY;
        for (Map<String, Object> net : networks) {
            String targetSwitch = (String) net.getOrDefault("target_switch",
                    net.getOrDefault("target_component", net.get("target")));
            String name = (String) net.getOrDefault("name",
                    targetSwitch != null ? "TH_" + targetSwitch : "TH_NET");
            String modelType = ((String) net.getOrDefault("model_type", "foster")).toLowerCase(Locale.ROOT);
            String junctionNode = (String) net.getOrDefault("junction_node",
                    targetSwitch != null ? "Tj_" + targetSwitch : "Tj_" + name);
            String ambientNode = (String) net.getOrDefault("ambient_node", "T_amb_" + name);
            double ambientTemp = getDouble(net, "ambient_temperature", 25.0);

            // Extract stages
            List<Double> rList = new ArrayList<>();
            List<Double> cList = new ArrayList<>();
            if (net.get("stages") instanceof List<?> stageList) {
                for (Object item : stageList) {
                    if (item instanceof Map<?, ?> sm) {
                        rList.add(getDouble((Map<String, Object>) sm, "r", 0.5));
                        cList.add(getDouble((Map<String, Object>) sm, "c", 0.05));
                    }
                }
            } else {
                if (net.get("r_th") instanceof List<?> rs) {
                    for (Object r : rs) if (r instanceof Number n) rList.add(n.doubleValue());
                }
                if (net.get("c_th") instanceof List<?> cs) {
                    for (Object c : cs) if (c instanceof Number n) cList.add(n.doubleValue());
                }
            }

            if (rList.isEmpty()) {
                rList.add(getDouble(net, "r_th", 0.5));
                cList.add(getDouble(net, "c_th", 0.05));
            }
            while (cList.size() < rList.size()) {
                cList.add(0.01);
            }

            int netX = getInt(net, "x", 32);
            int netY = getInt(net, "y", curY);

            // 1. Loss injection: TH_PvCHIP (coupled to switch) and/or TH_FLOW
            int pvY = netY;
            if (targetSwitch != null) {
                CircuitModel.ComponentData pv = new CircuitModel.ComponentData(41, "Pv_" + targetSwitch, netX, pvY, 503);
                pv.setFamily("THERM");
                pv.setRawParameters(new double[]{403.0, 0.0});
                pv.setTerminalXLabels(new String[]{"NIX_NIX_NIX"});
                pv.setTerminalYLabels(new String[]{junctionNode});
                pv.setParameterStrings(new String[]{"/" + targetSwitch, "NIX_NIX_NIX", "0"});
                Long swUid = componentIdMap.get(targetSwitch);
                if (swUid != null) {
                    pv.setCoupledReferenceID(swUid);
                }
                long pvUid = thermIdGen[0]++;
                pv.setUniqueObjectIdentifier(pvUid);
                componentIdMap.put(pv.getName(), pvUid);
                model.addThermalComponent(pv);

                Point termPv = getTerminalB(netX, pvY, 503);
                thermNetToPoints.computeIfAbsent(junctionNode, k -> new LinkedHashSet<>()).add(termPv);
            }
            if (net.containsKey("heat_flow") || targetSwitch == null) {
                double heatFlow = getDouble(net, "heat_flow", 50.0);
                int flowX = targetSwitch != null ? netX + 6 : netX;
                CircuitModel.ComponentData flow = new CircuitModel.ComponentData(44, "P_" + name, flowX, pvY, 503);
                flow.setFamily("THERM");
                flow.setRawParameters(new double[]{401.0, heatFlow});
                flow.setTerminalXLabels(new String[]{"0"});
                flow.setTerminalYLabels(new String[]{junctionNode});
                flow.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                long flowUid = thermIdGen[0]++;
                flow.setUniqueObjectIdentifier(flowUid);
                model.addThermalComponent(flow);

                thermNetToPoints.computeIfAbsent("0", k -> new LinkedHashSet<>()).add(getTerminalA(flowX, pvY, 503));
                thermNetToPoints.computeIfAbsent(junctionNode, k -> new LinkedHashSet<>()).add(getTerminalB(flowX, pvY, 503));
            }

            // 2. RC Ladder stages (6 grid units vertical pitch so inter-stage trunks never touch terminals)
            int stageCount = rList.size();
            for (int i = 0; i < stageCount; i++) {
                String nodeFrom = (i == 0) ? junctionNode : (name + "_n" + i);
                String nodeTo = (i == stageCount - 1) ? ambientNode : (name + "_n" + (i + 1));
                double rVal = rList.get(i);
                double cVal = cList.get(i);
                int stageY = pvY + 6 * (i + 1);

                if ("cauer".equals(modelType)) {
                    // Cauer ladder: Rth in series, Cth in shunt to ambient
                    CircuitModel.ComponentData rComp = new CircuitModel.ComponentData(
                            46, name + "_Rth" + (i + 1), netX, stageY, 503);
                    rComp.setFamily("THERM");
                    rComp.setRawParameters(new double[]{rVal});
                    rComp.setTerminalXLabels(new String[]{nodeFrom});
                    rComp.setTerminalYLabels(new String[]{nodeTo});
                    rComp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                    rComp.setUniqueObjectIdentifier(thermIdGen[0]++);
                    model.addThermalComponent(rComp);
                    thermNetToPoints.computeIfAbsent(nodeFrom, k -> new LinkedHashSet<>()).add(getTerminalA(netX, stageY, 503));
                    thermNetToPoints.computeIfAbsent(nodeTo, k -> new LinkedHashSet<>()).add(getTerminalB(netX, stageY, 503));

                    CircuitModel.ComponentData cComp = new CircuitModel.ComponentData(
                            47, name + "_Cth" + (i + 1), netX + 6, stageY, 503);
                    cComp.setFamily("THERM");
                    double[] cParams = new double[40];
                    cParams[0] = cVal;
                    cParams[6] = cVal;
                    cParams[7] = cVal;
                    cComp.setRawParameters(cParams);
                    cComp.setTerminalXLabels(new String[]{nodeFrom});
                    cComp.setTerminalYLabels(new String[]{ambientNode});
                    cComp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                    cComp.setUniqueObjectIdentifier(thermIdGen[0]++);
                    model.addThermalComponent(cComp);
                    thermNetToPoints.computeIfAbsent(nodeFrom, k -> new LinkedHashSet<>()).add(getTerminalA(netX + 6, stageY, 503));
                    thermNetToPoints.computeIfAbsent(ambientNode, k -> new LinkedHashSet<>()).add(getTerminalB(netX + 6, stageY, 503));
                } else {
                    // Foster chain: parallel Rth and Cth between nodeFrom and nodeTo
                    CircuitModel.ComponentData rComp = new CircuitModel.ComponentData(
                            46, name + "_Rth" + (i + 1), netX, stageY, 503);
                    rComp.setFamily("THERM");
                    rComp.setRawParameters(new double[]{rVal});
                    rComp.setTerminalXLabels(new String[]{nodeFrom});
                    rComp.setTerminalYLabels(new String[]{nodeTo});
                    rComp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                    rComp.setUniqueObjectIdentifier(thermIdGen[0]++);
                    model.addThermalComponent(rComp);
                    thermNetToPoints.computeIfAbsent(nodeFrom, k -> new LinkedHashSet<>()).add(getTerminalA(netX, stageY, 503));
                    thermNetToPoints.computeIfAbsent(nodeTo, k -> new LinkedHashSet<>()).add(getTerminalB(netX, stageY, 503));

                    CircuitModel.ComponentData cComp = new CircuitModel.ComponentData(
                            47, name + "_Cth" + (i + 1), netX + 6, stageY, 503);
                    cComp.setFamily("THERM");
                    double[] cParams = new double[40];
                    cParams[0] = cVal;
                    cParams[6] = cVal;
                    cParams[7] = cVal;
                    cComp.setRawParameters(cParams);
                    cComp.setTerminalXLabels(new String[]{nodeFrom});
                    cComp.setTerminalYLabels(new String[]{nodeTo});
                    cComp.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
                    cComp.setUniqueObjectIdentifier(thermIdGen[0]++);
                    model.addThermalComponent(cComp);
                    thermNetToPoints.computeIfAbsent(nodeFrom, k -> new LinkedHashSet<>()).add(getTerminalA(netX + 6, stageY, 503));
                    thermNetToPoints.computeIfAbsent(nodeTo, k -> new LinkedHashSet<>()).add(getTerminalB(netX + 6, stageY, 503));
                }
            }

            // 3. Ambient boundary source & ground terminal
            int ambY = pvY + 6 * (stageCount + 1);
            CircuitModel.ComponentData tAmb = new CircuitModel.ComponentData(
                    45, "Tamb_" + name, netX, ambY, 503);
            tAmb.setFamily("THERM");
            tAmb.setRawParameters(new double[]{401.0, ambientTemp});
            tAmb.setTerminalXLabels(new String[]{ambientNode});
            tAmb.setTerminalYLabels(new String[]{"0"});
            tAmb.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
            tAmb.setUniqueObjectIdentifier(thermIdGen[0]++);
            model.addThermalComponent(tAmb);
            thermNetToPoints.computeIfAbsent(ambientNode, k -> new LinkedHashSet<>()).add(getTerminalA(netX, ambY, 503));
            thermNetToPoints.computeIfAbsent("0", k -> new LinkedHashSet<>()).add(getTerminalB(netX, ambY, 503));

            CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                    50, "GND_TH_" + name, netX, ambY + 4, 503);
            gnd.setFamily("THERM");
            gnd.setRawParameters(new double[]{});
            gnd.setTerminalXLabels(new String[]{"0"});
            gnd.setTerminalYLabels(new String[]{"0"});
            gnd.setParameterStrings(new String[]{"NIX_NIX_NIX", "NIX_NIX_NIX", "0"});
            gnd.setUniqueObjectIdentifier(thermIdGen[0]++);
            model.addThermalComponent(gnd);
            thermNetToPoints.computeIfAbsent("0", k -> new LinkedHashSet<>()).add(getTerminalA(netX, ambY + 4, 503));

            curY = ambY + 8;
        }
        return curY;
    }
}
