package gecko.mcp;

import gecko.core.allg.SolverType;
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.netlist.NetlistBuilder;
import gecko.core.control.ControlCalculatorBuilder;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Design Rule Checker (DRC) and static circuit linter for GeckoCIRCUITS models.
 *
 * <p>Diagnoses circuit problems before simulation execution:
 * <ul>
 *   <li>Missing ground references or floating sub-networks</li>
 *   <li>Dangling / single-connection nodes</li>
 *   <li>Short-circuited components (terminals tied together)</li>
 *   <li>Broken control couplings (dangling gates or probes)</li>
 *   <li>Microcontroller script block syntax and division-by-zero risks</li>
 * </ul>
 * </p>
 */
public final class CircuitValidator {

    public record Diagnostic(
            String level, // "ERROR", "WARNING", "INFO"
            String rule,
            String component,
            String message,
            String suggestedFix
    ) {
        public Diagnostic(String level, String rule, String component, String message) {
            this(level, rule, component, message, null);
        }
    }

    private static final Pattern ELEMENT_LK = Pattern.compile("<ElementLK>([\\s\\S]*?)<[\\\\/]+ElementLK>");
    private static final Pattern ELEMENT_CONTROL = Pattern.compile("<ElementCONTROL>([\\s\\S]*?)<[\\\\/]+ElementCONTROL>");
    private static final Pattern ELEMENT_THERM = Pattern.compile("<ElementTHERM>([\\s\\S]*?)<[\\\\/]+ElementTHERM>");
    private static final Pattern CONNECTION_LK = Pattern.compile("<(?:Connection|Verbindung)>([\\s\\S]*?)<[\\\\/]+(?:Connection|Verbindung)>");

    private CircuitValidator() {
    }

    public static Map<String, Object> validate(Path ipesPath) throws IOException {
        return validate(ipesPath, "compile");
    }

    /**
     * Validates a circuit at the given level: {@code "lint"} runs only the
     * regex design rules; {@code "compile"} (default) additionally parses the
     * file with the engine parser, builds the real MNA netlist and CONTROL
     * graph, and performs a two-step test solve to catch singular matrices
     * and broken couplings before an expensive run.
     */
    public static Map<String, Object> validate(Path ipesPath, String level) throws IOException {
        Map<String, Object> result = validate(ipesPath, IpesSupport.readIpesText(ipesPath), level);
        result.put("file", ipesPath.toString());
        return result;
    }

    private static Map<String, Object> validate(Path ipesPath, String content, String level) {
        Map<String, Object> result = new LinkedHashMap<>(validateContent(content,
                ipesPath != null ? ipesPath.getFileName().toString() : "inline_circuit"));
        if (level == null || !"compile".equalsIgnoreCase(level)) {
            return result;
        }
        List<Map<String, Object>> compileChecks = new ArrayList<>();
        boolean compileOk = true;
        try {
            CircuitModel model = ipesPath != null
                    ? new CircuitFileParser().parse(ipesPath.toString())
                    : new CircuitFileParser().parse(
                            new BufferedReader(new StringReader(content)), "inline_circuit");
            try {
                compileOk &= checkPassiveValues(model, compileChecks, result);
                CircuitNetlist netlist = NetlistBuilder.buildFromCircuitModel(model);
                checkWireForeignPinCollisions(model, compileChecks);
                java.util.Set<String> netlistWarnings = new java.util.LinkedHashSet<>(netlist.getBuildWarnings());
                for (String warning : netlistWarnings) {
                    compileChecks.add(compileEntry("WARNING", "NETLIST_WARNING", warning, null));
                }
                ControlCalculatorBuilder.ControlCoupling coupling =
                        ControlCalculatorBuilder.build(model, netlist);
                result.put("control_calculators", coupling.calculators().size());
                result.put("probes", coupling.probes().size());
                result.put("gates", coupling.gateDrives().size());
                result.put("signal_taps", coupling.signalTaps().size());
                for (String cw : coupling.warnings()) {
                    if (cw != null && cw.startsWith("CONTROL_WIRE_SHORT:")) {
                        compileOk = false;
                        compileChecks.add(compileEntry("ERROR", "CONTROL_WIRE_SHORT", cw,
                                "Reroute control wires or use distinct output_label / in_signals net labels so two control outputs do not share a net."));
                        int prevErr = result.get("error_count") instanceof Number n ? n.intValue() : 0;
                        result.put("error_count", prevErr + 1);
                    }
                }
                compileOk &= testSolve(model, compileChecks, netlistWarnings);
            } catch (RuntimeException e) {
                compileOk = false;
                String msg = String.valueOf(e.getMessage());
                String fix = msg.toLowerCase().contains("singular")
                        ? "Check circuit for loops of ideal voltage sources, floating subcircuits, or nodes without a DC path to ground."
                        : null;
                compileChecks.add(compileEntry("ERROR", "NETLIST_BUILD", msg, fix));
            }
        } catch (Exception e) {
            compileOk = false;
            compileChecks.add(compileEntry("ERROR", "PARSE", String.valueOf(e.getMessage()), null));
        }
        result.put("compile_checks", compileChecks);
        result.put("compile_level", "compile");
        boolean lintValid = Boolean.TRUE.equals(result.get("valid"));
        result.put("valid", lintValid && compileOk);
        return result;
    }

    /**
     * Two-step test solve: catches singular matrices, invalid parameter
     * values and nonlinear solver failures cheaply, before any real run.
     */
    private static boolean testSolve(CircuitModel model, List<Map<String, Object>> checks,
                                     java.util.Set<String> netlistWarnings) {
        SimulationConfig config = SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_BE)
                .stepWidth(Math.max(model.getTimeStep(), 1e-9))
                .simulationDuration(2 * Math.max(model.getTimeStep(), 1e-9))
                .enableDataLogging(false)
                .build();
        SimulationResult result = new HeadlessSimulationEngine().runSimulation(config);
        if (result.isSuccess()) {
            for (String warning : result.getWarnings()) {
                if (!netlistWarnings.contains(warning)) {
                    checks.add(compileEntry("WARNING", "ENGINE_WARNING", warning, null));
                }
            }
            checks.add(compileEntry("INFO", "TEST_SOLVE", "two-step test solve passed", null));
            return true;
        }
        String errorMsg = String.valueOf(result.getErrorMessage());
        String fix = null;
        if (errorMsg.toLowerCase().contains("singular")) {
            fix = "Check circuit for loops of ideal voltage sources, floating subcircuits, or nodes without a DC path to ground.";
        }
        checks.add(compileEntry("ERROR", "TEST_SOLVE", errorMsg, fix));
        return false;
    }

    private record PinInfo(String component, String net) {}

    /**
     * Checks whether any labeled LK wire runs across a component pin belonging to
     * a different net label, which silently shorts those two nets in the netlist.
     */
    private static boolean checkPassiveValues(
            CircuitModel model, List<Map<String, Object>> checks, Map<String, Object> result) {
        boolean ok = true;
        int addedErrors = 0;
        int addedWarnings = 0;
        for (CircuitModel.ComponentData comp : model.getCircuitComponents()) {
            String family = comp.getFamily();
            if (family != null && !"LK".equalsIgnoreCase(family)) {
                continue;
            }
            double[] params = comp.getRawParameters();
            if (params == null || params.length == 0) {
                continue;
            }
            int typ = comp.getType();
            if (typ != 1 && typ != 2 && typ != 3 && typ != 12) {
                continue;
            }
            double p0 = params[0];
            String name = comp.getName();
            if (!Double.isFinite(p0)) {
                checks.add(compileEntry("ERROR", "INVALID_PASSIVE_VALUE",
                        "Component '" + name + "' has non-finite primary parameter: " + p0,
                        "Set a finite numeric value."));
                ok = false;
                addedErrors++;
                continue;
            }
            if (typ == 1 && p0 == 0.0) { // LK_R
                checks.add(compileEntry("ERROR", "ZERO_RESISTANCE",
                        "Resistor '" + name + "' has resistance 0.0 Ohm (division by zero / ideal short).",
                        "Use a positive resistance (e.g. 1e-3 Ohm for a very low-impedance sense resistor)."));
                ok = false;
                addedErrors++;
            } else if (typ == 1 && p0 < 0.0) {
                checks.add(compileEntry("WARNING", "NEGATIVE_RESISTANCE",
                        "Resistor '" + name + "' has negative resistance (" + p0 + " Ohm).",
                        "Verify negative resistance is intentional; passive resistors must be > 0 Ohm."));
                addedWarnings++;
            } else if ((typ == 2 || typ == 12) && p0 <= 0.0) { // LK_L, LK_LKOP2
                checks.add(compileEntry("ERROR", "INVALID_INDUCTANCE",
                        "Inductor '" + name + "' has non-positive inductance (" + p0 + " H).",
                        "Set inductance > 0 H."));
                ok = false;
                addedErrors++;
            } else if (typ == 3 && p0 <= 0.0) { // LK_C
                checks.add(compileEntry("ERROR", "INVALID_CAPACITANCE",
                        "Capacitor '" + name + "' has non-positive capacitance (" + p0 + " F).",
                        "Set capacitance > 0 F."));
                ok = false;
                addedErrors++;
            }
        }
        if (addedErrors > 0) {
            int prevErr = result.get("error_count") instanceof Number n ? n.intValue() : 0;
            result.put("error_count", prevErr + addedErrors);
        }
        if (addedWarnings > 0) {
            int prevWarn = result.get("warning_count") instanceof Number n ? n.intValue() : 0;
            result.put("warning_count", prevWarn + addedWarnings);
        }
        return ok;
    }

    private static void checkWireForeignPinCollisions(
            CircuitModel model, List<Map<String, Object>> checks) {
        Map<String, PinInfo> pinNetByCoord = new HashMap<>();

        for (CircuitModel.ComponentData comp : model.getCircuitComponents()) {
            int typ = comp.getType();
            if (typ == 9 || typ == 14 || typ == 23 || typ == 33) {
                continue;
            }
            int[] pos = comp.getPosition();
            if (pos == null || pos.length < 2) {
                continue;
            }
            List<int[]> terms = ComponentTerminals.terminalsOf(comp, pos, comp.getOrientation());
            String[] xLabels = comp.getTerminalXLabels();
            String[] yLabels = comp.getTerminalYLabels();
            if (terms.size() == 2) {
                String lblA = xLabels != null && xLabels.length > 0 ? normalizeNet(xLabels[0]) : null;
                String lblB = yLabels != null && yLabels.length > 0 ? normalizeNet(yLabels[0]) : null;
                if (lblA != null) {
                    pinNetByCoord.put(terms.get(0)[0] + "," + terms.get(0)[1], new PinInfo(comp.getName(), lblA));
                }
                if (lblB != null) {
                    pinNetByCoord.put(terms.get(1)[0] + "," + terms.get(1)[1], new PinInfo(comp.getName(), lblB));
                }
            } else if (terms.size() == 1 && (typ == 31 || typ == 32)) {
                String lbl = xLabels != null && xLabels.length > 0 ? normalizeNet(xLabels[0]) : null;
                if (lbl != null) {
                    pinNetByCoord.put(terms.get(0)[0] + "," + terms.get(0)[1], new PinInfo(comp.getName(), lbl));
                }
            }
        }

        if (pinNetByCoord.isEmpty()) {
            return;
        }
        Set<String> reported = new HashSet<>();
        for (CircuitModel.ConnectionData conn : model.getConnections()) {
            if (conn.getType() != null && !"LK".equalsIgnoreCase(conn.getType())) {
                continue;
            }
            String wireNet = normalizeNet(conn.getLabel());
            if (wireNet == null) {
                continue;
            }
            int[][] pts = conn.getPoints();
            if (pts == null || pts.length == 0) {
                continue;
            }
            for (int i = 0; i < pts.length; i++) {
                int x1 = pts[i][0];
                int y1 = pts[i][1];
                checkPinCollisionAt(x1, y1, wireNet, pinNetByCoord, reported, checks);
                if (i + 1 < pts.length) {
                    int x2 = pts[i + 1][0];
                    int y2 = pts[i + 1][1];
                    int dx = Integer.compare(x2, x1);
                    int dy = Integer.compare(y2, y1);
                    if ((dx == 0 || dy == 0) && (dx != 0 || dy != 0)) {
                        int cx = x1 + dx;
                        int cy = y1 + dy;
                        while (cx != x2 || cy != y2) {
                            checkPinCollisionAt(cx, cy, wireNet, pinNetByCoord, reported, checks);
                            cx += dx;
                            cy += dy;
                        }
                    }
                }
            }
        }
    }

    private static void checkPinCollisionAt(
            int x, int y, String wireNet, Map<String, PinInfo> pinNetByCoord,
            Set<String> reported, List<Map<String, Object>> checks) {
        String key = x + "," + y;
        PinInfo info = pinNetByCoord.get(key);
        if (info == null || netsEquivalent(wireNet, info.net())) {
            return;
        }
        String dedupKey = wireNet + "|" + info.net() + "|" + info.component() + "|" + key;
        if (reported.add(dedupKey)) {
            checks.add(compileEntry(
                    "WARNING",
                    "WIRE_HITS_FOREIGN_PIN",
                    "Wire labeled '" + wireNet + "' crosses (" + x + ", " + y + ") which belongs to "
                            + info.component() + " pin '" + info.net() + "', shorting those nets.",
                    "Reroute '" + wireNet + "' around (" + x + ", " + y + ") or move " + info.component() + "."));
        }
    }

    private static String normalizeNet(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("/")) s = s.substring(1).trim();
        if (s.isEmpty() || s.equalsIgnoreCase("NIX_NIX_NIX")) return null;
        return s;
    }

    private static boolean netsEquivalent(String a, String b) {
        if (a.equals(b)) return true;
        String al = a.toLowerCase(Locale.ROOT);
        String bl = b.toLowerCase(Locale.ROOT);
        boolean ag = al.equals("0") || al.equals("gnd") || al.equals("ground");
        boolean bg = bl.equals("0") || bl.equals("gnd") || bl.equals("ground");
        return ag && bg;
    }

    private static Map<String, Object> compileEntry(String severity, String code, String message, String suggestedFix) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("severity", severity);
        entry.put("code", code);
        entry.put("message", message);
        if (suggestedFix != null && !suggestedFix.isBlank()) {
            entry.put("suggested_fix", suggestedFix);
        }
        return entry;
    }

    public record Point(int x, int y) {}

    public static final class DisjointSet<T> {
        private final Map<T, T> parent = new HashMap<>();

        public T find(T item) {
            T root = parent.get(item);
            if (root == null) {
                parent.put(item, item);
                return item;
            }
            if (!root.equals(item)) {
                root = find(root);
                parent.put(item, root);
            }
            return root;
        }

        public void union(T itemA, T itemB) {
            T rootA = find(itemA);
            T rootB = find(itemB);
            if (!rootA.equals(rootB)) {
                parent.put(rootA, rootB);
            }
        }
    }

    private record ComponentData(
            long uid,
            String name,
            int typ,
            String domain,
            boolean hasPos,
            int x,
            int y,
            int orient,
            List<String> nodesA,
            List<String> nodesB,
            List<Point> pins
    ) {}

    private record WireData(
            String label,
            int connectorType,
            List<Point> points,
            Point endA,
            Point endB
    ) {}

    public static Map<String, Object> validateContent(String content, String circuitName) {
        List<Diagnostic> diagnostics = new ArrayList<>();

        Map<Long, Map<String, Object>> lkComponents = new LinkedHashMap<>();
        Map<String, Map<String, Object>> lkComponentsByName = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> thermComponents = new LinkedHashMap<>();
        Map<String, Map<String, Object>> thermComponentsByName = new LinkedHashMap<>();
        List<ComponentData> allComponents = new ArrayList<>();
        List<WireData> wires = new ArrayList<>();
        Set<Long> drivenSwitchUids = new HashSet<>();
        Set<String> drivenSwitchNames = new HashSet<>();

        long fallbackUidGen = 100000L;

        // 1. Parse LK Components
        Matcher lkMatcher = ELEMENT_LK.matcher(content);
        while (lkMatcher.find()) {
            String block = lkMatcher.group(1);
            long uid = parseLong(group(block, "uniqueObjectIdentifier\\s+([0-9-]+)"), 0L);
            if (uid == 0L) {
                uid = fallbackUidGen++;
            }
            String name = named(group(block, "(?:^|\\n)(?:idStringDialog|name)\\s+([^\\s\\r\\n]+)"), "COMP_" + uid);
            int typ = parseInt(group(block, "(?:^|\\n)(?:typ|type)\\s+([0-9]+)"), 0);

            long switchCoupledId = parseLong(group(block, "coupledReferenceID(?:\\[\\])?[ \\t]+([0-9-]+)"), 0L);
            if (switchCoupledId != 0L) {
                drivenSwitchUids.add(uid);
            }

            Integer posX = parseOptionalInt(group(block, "(?:^|\\n)x\\s+([0-9-]+)"));
            Integer posY = parseOptionalInt(group(block, "(?:^|\\n)y\\s+([0-9-]+)"));
            int orient = parseInt(group(block, "(?:^|\\n)(?:orientierung|orientation)\\s+([0-9]+)"), 503);
            boolean hasPos = posX != null && posY != null;
            int x = hasPos ? posX : 0;
            int y = hasPos ? posY : 0;

            List<String> nodesA = parseNodes(group(block, "(?:labelAnfangsKnoten|labelStartNode)\\[\\][ \\t]*([^\\r\\n]*)"));
            List<String> nodesB = parseNodes(group(block, "(?:labelEndKnoten|labelEndNode)\\[\\][ \\t]*([^\\r\\n]*)"));

            List<Point> pins;
            String xinXStr = group(block, "(?:^|\\n)xXIN(?:\\[\\])?\\s+([0-9\\s-]+)");
            String xinYStr = group(block, "(?:^|\\n)yXIN(?:\\[\\])?\\s+([0-9\\s-]+)");
            String youtXStr = group(block, "(?:^|\\n)xYOUT(?:\\[\\])?\\s+([0-9\\s-]+)");
            String youtYStr = group(block, "(?:^|\\n)yYOUT(?:\\[\\])?\\s+([0-9\\s-]+)");
            int[] xinXs = xinXStr != null ? parseIntArray(xinXStr) : new int[0];
            int[] xinYs = xinYStr != null ? parseIntArray(xinYStr) : new int[0];
            int[] youtXs = youtXStr != null ? parseIntArray(youtXStr) : new int[0];
            int[] youtYs = youtYStr != null ? parseIntArray(youtYStr) : new int[0];
            if (xinXs.length > 0 && xinYs.length > 0 && youtXs.length > 0 && youtYs.length > 0) {
                pins = new ArrayList<>();
                pins.add(new Point(xinXs[0], xinYs[0]));
                pins.add(new Point(youtXs[0], youtYs[0]));
                hasPos = true;
            } else {
                pins = computeComponentPins(typ, "LK", hasPos, x, y, orient);
            }

            ComponentData comp = new ComponentData(uid, name, typ, "LK", hasPos, x, y, orient, nodesA, nodesB, pins);
            allComponents.add(comp);

            Map<String, Object> info = new HashMap<>();
            info.put("uid", uid);
            info.put("name", name);
            info.put("type", typ);
            info.put("nodesA", nodesA);
            info.put("nodesB", nodesB);
            lkComponents.put(uid, info);
            if (!name.isBlank()) {
                lkComponentsByName.put(name, info);
            }
        }

        // 2. Parse Thermal Elements
        Matcher thermMatcher = ELEMENT_THERM.matcher(content);
        while (thermMatcher.find()) {
            String block = thermMatcher.group(1);
            long uid = parseLong(group(block, "uniqueObjectIdentifier\\s+([0-9-]+)"), 0L);
            if (uid == 0L) {
                uid = fallbackUidGen++;
            }
            String name = named(group(block, "(?:^|\\n)(?:idStringDialog|name)\\s+([^\\s\\r\\n]+)"), "THERM_" + uid);
            int typ = parseInt(group(block, "(?:^|\\n)(?:typ|type)\\s+([0-9]+)"), 0);

            Integer posX = parseOptionalInt(group(block, "(?:^|\\n)x\\s+([0-9-]+)"));
            Integer posY = parseOptionalInt(group(block, "(?:^|\\n)y\\s+([0-9-]+)"));
            int orient = parseInt(group(block, "(?:^|\\n)(?:orientierung|orientation)\\s+([0-9]+)"), 503);
            boolean hasPos = posX != null && posY != null;
            int x = hasPos ? posX : 0;
            int y = hasPos ? posY : 0;

            List<String> nodesA = parseNodes(group(block, "(?:labelAnfangsKnoten|labelStartNode)\\[\\][ \\t]*([^\\r\\n]*)"));
            List<String> nodesB = parseNodes(group(block, "(?:labelEndKnoten|labelEndNode)\\[\\][ \\t]*([^\\r\\n]*)"));

            List<Point> pins = computeComponentPins(typ, "THERMAL", hasPos, x, y, orient);

            ComponentData comp = new ComponentData(uid, name, typ, "THERMAL", hasPos, x, y, orient, nodesA, nodesB, pins);
            allComponents.add(comp);

            Map<String, Object> info = new HashMap<>();
            info.put("uid", uid);
            info.put("name", name);
            info.put("type", typ);
            info.put("nodesA", nodesA);
            info.put("nodesB", nodesB);
            thermComponents.put(uid, info);
            if (!name.isBlank()) {
                thermComponentsByName.put(name, info);
            }
        }

        // 3. Parse Connections / Wires
        Matcher connMatcher = CONNECTION_LK.matcher(content);
        while (connMatcher.find()) {
            String block = connMatcher.group(1);
            String label = named(group(block, "(?:^|\\n)label\\s+([^\\s\\r\\n]+)"), "");
            if (label.equalsIgnoreCase("NIX_NIX_NIX")) {
                label = "";
            }
            int connType = parseInt(group(block, "(?:^|\\n)connectorType\\s+([0-9]+)"), 0);
            String xLine = group(block, "(?:^|\\n)x(?:\\[\\])?\\s+([0-9\\s-]+)");
            String yLine = group(block, "(?:^|\\n)y(?:\\[\\])?\\s+([0-9\\s-]+)");
            int[] xs = parseIntArray(xLine);
            int[] ys = parseIntArray(yLine);
            int len = Math.min(xs.length, ys.length);
            if (len == 0) continue;

            List<Point> rawPoints = new ArrayList<>();
            for (int i = 0; i < len; i++) {
                rawPoints.add(new Point(xs[i], ys[i]));
            }
            Point endA = rawPoints.get(0);
            Point endB = rawPoints.get(rawPoints.size() - 1);
            wires.add(new WireData(label, connType, rawPoints, endA, endB));
        }

        // 4. Build Wire Connectivity Graphs per Domain (Endpoint-Junction Rule)
        Map<String, List<WireData>> wiresByDomain = new HashMap<>();
        for (WireData w : wires) {
            String dom = w.connectorType == 2 ? "TH" : w.connectorType == 1 ? "CTRL" : "LK";
            wiresByDomain.computeIfAbsent(dom, k -> new ArrayList<>()).add(w);
        }

        Map<String, DisjointSet<Integer>> wireUfByDomain = new HashMap<>();
        Map<String, Map<Point, List<Integer>>> wiresThroughPointByDomain = new HashMap<>();

        for (String dom : List.of("LK", "TH", "CTRL")) {
            List<WireData> dWires = wiresByDomain.getOrDefault(dom, List.of());
            DisjointSet<Integer> dUf = new DisjointSet<>();
            Map<Point, List<Integer>> dPoints = new HashMap<>();
            for (int i = 0; i < dWires.size(); i++) {
                dUf.find(i);
                WireData w = dWires.get(i);
                for (Point p : w.points) {
                    dPoints.computeIfAbsent(p, k -> new ArrayList<>()).add(i);
                }
            }
            // Wires merge ONLY when an endpoint touches another wire
            for (int i = 0; i < dWires.size(); i++) {
                WireData w = dWires.get(i);
                for (Point end : List.of(w.endA, w.endB)) {
                    for (int j : dPoints.getOrDefault(end, List.of())) {
                        dUf.union(i, j);
                    }
                }
            }
            wireUfByDomain.put(dom, dUf);
            wiresThroughPointByDomain.put(dom, dPoints);
        }

        // 5. Global Net Resolution (Union-Find)
        DisjointSet<String> uf = new DisjointSet<>();
        Set<String> registeredElements = new LinkedHashSet<>();

        // Register wire nets and propagate wire labels
        for (String dom : List.of("LK", "TH", "CTRL")) {
            List<WireData> dWires = wiresByDomain.getOrDefault(dom, List.of());
            DisjointSet<Integer> dUf = wireUfByDomain.get(dom);
            for (int i = 0; i < dWires.size(); i++) {
                int root = dUf.find(i);
                String wireNetKey = "W:" + dom + ":" + root;
                registeredElements.add(wireNetKey);
                WireData w = dWires.get(i);
                if (!w.label.isEmpty()) {
                    String lKey = isGroundLabel(w.label) ? "L:" + dom + ":0" : "L:" + dom + ":" + cleanLabel(w.label).toLowerCase();
                    registeredElements.add(lKey);
                    uf.union(wireNetKey, lKey);
                }
            }
        }

        // Attach component terminals to wire nets or label equivalence classes
        Map<String, List<String>> pinsAtPoint = new HashMap<>();

        for (ComponentData comp : allComponents) {
            String dom = "THERMAL".equals(comp.domain) ? "TH" : "LK";
            int termCount = switch (comp.typ) {
                case 9 -> 0;
                case 23 -> 4;
                case 33 -> 3;
                case 31, 41, 50 -> 1;
                default -> 2;
            };
            Map<Point, List<Integer>> dPoints = wiresThroughPointByDomain.get(dom);
            DisjointSet<Integer> dUf = wireUfByDomain.get(dom);

            for (int t = 0; t < termCount; t++) {
                String tKey = "T:" + comp.uid + ":" + t;
                registeredElements.add(tKey);

                if (comp.typ == 31 && "LK".equals(dom)) { // LK_GLOBAL_TERMINAL
                    String gndKey = "L:LK:0";
                    registeredElements.add(gndKey);
                    uf.union(tKey, gndKey);
                } else if (comp.typ == 50 && "TH".equals(dom)) { // TH_GLOBAL_TERMINAL
                    String gndKey = "L:TH:0";
                    registeredElements.add(gndKey);
                    uf.union(tKey, gndKey);
                }

                if (comp.hasPos && t < comp.pins.size()) {
                    Point pin = comp.pins.get(t);
                    List<Integer> touchingWires = dPoints != null ? dPoints.get(pin) : null;
                    if (touchingWires != null && !touchingWires.isEmpty()) {
                        int rootW = dUf.find(touchingWires.get(0));
                        String wireNetKey = "W:" + dom + ":" + rootW;
                        uf.union(tKey, wireNetKey);
                    }
                    pinsAtPoint.computeIfAbsent(dom + ":" + pin.x + "," + pin.y, k -> new ArrayList<>()).add(tKey);
                }

                String lbl = getTerminalLabel(comp, t);
                if (lbl != null && !lbl.isEmpty() && !lbl.equalsIgnoreCase("NIX_NIX_NIX")) {
                    String lKey = isGroundLabel(lbl) ? "L:" + dom + ":0" : "L:" + dom + ":" + cleanLabel(lbl).toLowerCase();
                    registeredElements.add(lKey);
                    uf.union(tKey, lKey);
                }
            }
        }

        // Union coincident component terminals at the same coordinate
        for (List<String> coincident : pinsAtPoint.values()) {
            if (coincident.size() > 1) {
                String first = coincident.get(0);
                for (int i = 1; i < coincident.size(); i++) {
                    uf.union(coincident.get(i), first);
                }
            }
        }

        // 6. Canonical Net Names Resolution
        Map<String, Set<String>> classMembers = new HashMap<>();
        for (String el : registeredElements) {
            String root = uf.find(el);
            classMembers.computeIfAbsent(root, k -> new LinkedHashSet<>()).add(el);
        }

        Map<String, String> rootToCanonicalNet = new HashMap<>();
        int syntheticNetCounter = 1;
        for (Map.Entry<String, Set<String>> entry : classMembers.entrySet()) {
            String root = entry.getKey();
            Set<String> members = entry.getValue();
            String canonical = resolveCanonicalName(members, syntheticNetCounter++);
            rootToCanonicalNet.put(root, canonical);
        }

        // 7. Map Nets to Components
        Map<String, List<String>> netToComponents = new LinkedHashMap<>();
        Map<String, Integer> netTerminalCounts = new LinkedHashMap<>();
        Set<String> allNets = new LinkedHashSet<>();

        for (WireData w : wires) {
            if (!w.label.isEmpty() && w.connectorType == 0) {
                String dom = "LK";
                String lKey = isGroundLabel(w.label) ? "L:" + dom + ":0" : "L:" + dom + ":" + cleanLabel(w.label).toLowerCase();
                String root = uf.find(lKey);
                String net = rootToCanonicalNet.getOrDefault(root, cleanLabel(w.label));
                allNets.add(net);
            }
        }

        for (ComponentData comp : allComponents) {
            if ("THERMAL".equals(comp.domain) || comp.typ == 31 || comp.typ == 9) {
                continue;
            }
            int termCount = comp.typ == 23 ? 4 : comp.typ == 33 ? 3 : 2;
            for (int t = 0; t < termCount; t++) {
                String tKey = "T:" + comp.uid + ":" + t;
                String root = uf.find(tKey);
                String net = rootToCanonicalNet.get(root);
                if (net == null) continue;

                allNets.add(net);
                netToComponents.computeIfAbsent(net, k -> new ArrayList<>()).add(comp.name);
                netTerminalCounts.put(net, netTerminalCounts.getOrDefault(net, 0) + 1);
            }
        }

        // Rule 1: Short-circuited component check across net equivalence classes
        for (ComponentData comp : allComponents) {
            if ("THERMAL".equals(comp.domain) || comp.typ == 31 || comp.typ == 9 || comp.typ == 22) {
                continue;
            }
            if (comp.typ == 23) { // LK_TRANS
                String pIn = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":0"));
                String pOut = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":1"));
                if (pIn != null && pIn.equals(pOut)) {
                    diagnostics.add(new Diagnostic("ERROR", "SHORT_CIRCUIT", comp.name,
                            "Component " + comp.name + " has primary terminals connected to the same net: '" + pIn + "'",
                            "Disconnect one primary terminal of transformer " + comp.name + " from net '" + pIn + "' or reroute to a distinct circuit node."));
                }
                String sIn = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":2"));
                String sOut = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":3"));
                if (sIn != null && sIn.equals(sOut)) {
                    diagnostics.add(new Diagnostic("ERROR", "SHORT_CIRCUIT", comp.name,
                            "Component " + comp.name + " has secondary terminals connected to the same net: '" + sIn + "'",
                            "Disconnect one secondary terminal of transformer " + comp.name + " from net '" + sIn + "' or reroute to a distinct circuit node."));
                }
            } else if (comp.typ == 33) { // LK_BJT
                String cNet = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":0"));
                String eNet = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":2"));
                if (cNet != null && cNet.equals(eNet)) {
                    diagnostics.add(new Diagnostic("ERROR", "SHORT_CIRCUIT", comp.name,
                            "Component " + comp.name + " has collector and emitter connected to the same net: '" + cNet + "'",
                            "Disconnect collector or emitter of BJT " + comp.name + " from net '" + cNet + "' or insert a collector/emitter branch."));
                }
            } else {
                boolean hasA = isTerminalConnected(comp, 0, wiresThroughPointByDomain.get("LK"));
                boolean hasB = isTerminalConnected(comp, 1, wiresThroughPointByDomain.get("LK"));
                if (hasA && hasB) {
                    String netA = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":0"));
                    String netB = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":1"));
                    if (netA != null && netA.equals(netB)) {
                        diagnostics.add(new Diagnostic("ERROR", "SHORT_CIRCUIT", comp.name,
                                "Component " + comp.name + " has both terminals connected to the same net: '" + netA + "'",
                                "Disconnect one terminal of component " + comp.name + " from net '" + netA + "' or reroute to a distinct circuit node."));
                    }
                }
            }

            if (comp.nodesA.size() > 1 || comp.nodesB.size() > 1) {
                checkPortShort(comp.nodesA, comp.name, "input port", diagnostics);
                checkPortShort(comp.nodesB, comp.name, "output port", diagnostics);
            }
        }

        // Rule 2: Ground existence check
        boolean hasGround = allNets.stream().anyMatch(CircuitValidator::isGroundLabel);
        long powerCompCount = allComponents.stream().filter(c -> "LK".equals(c.domain) && c.typ != 31 && c.typ != 9).count();
        if (powerCompCount > 0 && !hasGround) {
            diagnostics.add(new Diagnostic("ERROR", "MISSING_GROUND", "SYSTEM",
                    "Circuit has no explicit ground reference (node '0' or 'GND'). MNA matrix solution requires a reference node.",
                    "Connect node '0' or place a ground component (LK_GLOBAL_TERMINAL typ 31) to establish a 0V reference potential."));
        }

        // Rule 3: Single-connection / floating net check
        for (Map.Entry<String, Integer> entry : netTerminalCounts.entrySet()) {
            String net = entry.getKey();
            int count = entry.getValue();
            if (count == 1 && !isGroundLabel(net)) {
                List<String> comps = netToComponents.get(net);
                String compName = comps != null && !comps.isEmpty() ? comps.get(0) : "UNKNOWN";
                diagnostics.add(new Diagnostic("WARNING", "FLOATING_NET", compName,
                        "Net '" + net + "' is only connected to component " + compName + " (floating terminal).",
                        "Connect net '" + net + "' to another component terminal or ground reference, or remove the unused terminal."));
            }
        }

        // Rule 3b: Warn on GUI-only power components that lack a headless MNA stamper
        for (ComponentData comp : allComponents) {
            if ("THERMAL".equals(comp.domain) || comp.typ == 29 || comp.typ == 30 || comp.typ == 31 || comp.typ == 32) {
                continue;
            }
            for (ComponentCatalog.ComponentDef def : ComponentCatalog.all().values()) {
                if ("POWER_LK".equals(def.domain()) && def.typeNumber() == comp.typ && !def.headlessExecutable()) {
                    diagnostics.add(new Diagnostic(
                            "WARNING",
                            "NON_EXECUTABLE_HEADLESS",
                            comp.name,
                            "Component '" + comp.name + "' (type " + comp.typ + " / " + def.id()
                                    + ") is GUI-only and has no headless simulation stamper.",
                            def.description()));
                    break;
                }
            }
        }

        // Parse Control Elements
        Map<Long, Map<String, Object>> ctrlComponents = new LinkedHashMap<>();
        Matcher ctrlMatcher = ELEMENT_CONTROL.matcher(content);
        while (ctrlMatcher.find()) {
            String block = ctrlMatcher.group(1);
            long uid = parseLong(group(block, "uniqueObjectIdentifier\\s+([0-9-]+)"), 0L);
            String name = named(group(block, "(?:^|\\n)(?:idStringDialog|name)\\s+([^\\s\\r\\n]+)"), "CTRL_" + uid);
            int typ = parseInt(group(block, "(?:^|\\n)(?:typ|type)\\s+([0-9]+)"), 0);
            long coupledId = parseLong(group(block, "coupledReferenceID(?:\\[\\])?[ \\t]+([0-9-]+)"), 0L);
            String coupledName = extractFirstParameterString(block);
            List<String> paramStrings = extractParameterStrings(block);

            Integer posX = parseOptionalInt(group(block, "(?:^|\\n)x\\s+([0-9-]+)"));
            Integer posY = parseOptionalInt(group(block, "(?:^|\\n)y\\s+([0-9-]+)"));
            boolean hasPos = posX != null && posY != null;
            int x = hasPos ? posX : 0;
            int y = hasPos ? posY : 0;

            // Rule 4: Control coupling integrity (Probes & Gates)
            if (typ == 1 || typ == 2 || typ == 1001 || typ == 1002) { // Voltmeter / Ammeter
                String inNode = cleanNode(group(block, "(?:labelAnfangsKnoten|labelStartNode)(?:\\[\\])?[ \\t]*([^\\r\\n]*)"));
                String outNode = cleanNode(group(block, "(?:labelEndKnoten|labelEndNode)(?:\\[\\])?[ \\t]*([^\\r\\n]*)"));

                boolean hasCoupledComp = (coupledId != 0L && (lkComponents.containsKey(coupledId) || thermComponents.containsKey(coupledId)))
                        || (coupledName != null && (lkComponentsByName.containsKey(coupledName) || thermComponentsByName.containsKey(coupledName)));
                boolean hasMeasuredNodes = !inNode.isEmpty() || !outNode.isEmpty()
                        || paramStrings.size() >= (typ == 1 || typ == 1001 ? 1 : 2);
                boolean touchesWires = hasPos && (
                        (wiresThroughPointByDomain.get("CTRL") != null && wiresThroughPointByDomain.get("CTRL").containsKey(new Point(x, y)))
                        || (wiresThroughPointByDomain.get("LK") != null && wiresThroughPointByDomain.get("LK").containsKey(new Point(x, y)))
                );

                if (!hasCoupledComp && !hasMeasuredNodes && !touchesWires) {
                    diagnostics.add(new Diagnostic("ERROR", "DANGLING_PROBE", name,
                            "Probe " + name + " is neither coupled to a component nor connected to circuit nodes.",
                            "Couple probe '" + name + "' to a component via coupledReferenceID or attach it to measurement nodes."));
                }
            } else if (typ == 6 || typ == 1000) { // Gate
                if (coupledId != 0L) drivenSwitchUids.add(coupledId);
                if (coupledName != null) drivenSwitchNames.add(coupledName);
                for (String ps : paramStrings) drivenSwitchNames.add(ps);

                Map<String, Object> target = null;
                if (coupledId != 0L && lkComponents.containsKey(coupledId)) {
                    target = lkComponents.get(coupledId);
                } else if (coupledName != null && lkComponentsByName.containsKey(coupledName)) {
                    target = lkComponentsByName.get(coupledName);
                }

                if (target == null) {
                    diagnostics.add(new Diagnostic("ERROR", "DANGLING_GATE", name,
                            "Gate " + name + " has coupledReferenceID=" + coupledId
                            + (coupledName != null ? " (target '" + coupledName + "')" : "")
                            + " which does not match any switch component.",
                            "Set coupledReferenceID or parameterString to the uniqueObjectIdentifier or name of the target semiconductor switch."));
                } else {
                    int targetType = (int) target.get("type");
                    if (!isSwitchType(targetType)) {
                        diagnostics.add(new Diagnostic("WARNING", "INVALID_GATE_TARGET", name,
                                "Gate " + name + " is coupled to non-switch component type: " + targetType,
                                "Change the coupled component to an active switch (MOSFET, IGBT, Thyristor, Ideal Switch, or BJT)."));
                    }
                }
            } else if (typ == 88) { // NativeC C-library block
                String libPath = "";
                String classicSel = "";
                for (String rawLine : block.split("\n")) {
                    String line = rawLine.trim();
                    if (line.startsWith("libraryPath ")) {
                        libPath = line.substring("libraryPath ".length()).trim();
                    } else if (line.startsWith("nativeCLibrary ")) {
                        classicSel = line.substring("nativeCLibrary ".length()).trim();
                    }
                }
                if (libPath.isEmpty() && classicSel.isEmpty()) {
                    diagnostics.add(new Diagnostic("ERROR", "NATIVEC_NO_LIBRARY", name,
                            "C library block " + name + " has no library configured (libraryPath).",
                            "Specify the path to the compiled .dll/.so library in the libraryPath parameter."));
                }
            } else if (typ == 61 || typ == 1016) { // ScriptBlock
                int numIn = parseInt(group(block, "anzXIN\\s+([0-9]+)"), 0);
                int numOut = parseInt(group(block, "anzYOUT\\s+([0-9]+)"), 1);
                String src = named(group(block, "<sourceCode>([\\s\\S]*?)<\\\\sourceCode>"), "");
                String staticCode = named(group(block, "<staticCode>([\\s\\S]*?)<\\\\staticCode>"), "");
                String staticVars = named(group(block, "<staticVariables>([\\s\\S]*?)<\\\\staticVariables>"), "");

                // Check if script directly references any switch names
                for (ComponentData c : allComponents) {
                    if (isActiveSwitchType(c.typ) && (src.contains(c.name) || staticCode.contains(c.name) || staticVars.contains(c.name))) {
                        drivenSwitchNames.add(c.name);
                    }
                }

                // Validate script compilation directly and identify failing statement
                try {
                    gecko.core.control.calculators.ScriptBlockCalculator calc =
                            new gecko.core.control.calculators.ScriptBlockCalculator(numIn, numOut, src, staticCode, staticVars);
                    if (!calc.isCompiled()) {
                        String failingStmt = "";
                        String normalized = gecko.core.control.calculators.ScriptBlockCalculator.normalizeCode(staticVars + "\n" + src);
                        for (String stmt : normalized.split(";")) {
                            String trimmed = stmt.trim();
                            if (trimmed.isEmpty()) continue;
                            try {
                                new gecko.core.control.calculators.ScriptBlockCalculator(numIn, numOut, trimmed + ";");
                            } catch (Exception ex) {
                                failingStmt = trimmed;
                                break;
                            }
                        }
                        String detail = failingStmt.isEmpty() ? "" : " at statement [" + failingStmt + "]";
                        diagnostics.add(new Diagnostic("ERROR", "SCRIPT_COMPILE_ERROR", name,
                                "Script block " + name + " compilation failed" + detail + ": " + calc.getCompileError(),
                                "Check Java syntax in the script block sourceCode and staticCode sections."));
                    }
                } catch (Exception e) {
                    diagnostics.add(new Diagnostic("ERROR", "SCRIPT_COMPILE_ERROR", name,
                            "Script block " + name + " error: " + e.getMessage(),
                            "Check Java syntax in the script block sourceCode and staticCode sections."));
                }

                // Rule 5: Script block linter
                checkScriptBlock(name, src, diagnostics);
            }

            Map<String, Object> info = new HashMap<>();
            info.put("name", name);
            info.put("type", typ);
            ctrlComponents.put(uid, info);
        }

        // Rule 6: Voltage Source Loop Check (Singular Matrix Prevention)
        DisjointSet<String> vsUf = new DisjointSet<>();
        for (ComponentData comp : allComponents) {
            if ("LK".equals(comp.domain) && comp.typ == 4) { // VOLTAGE_SOURCE (DC/AC)
                String net0 = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":0"));
                String net1 = rootToCanonicalNet.get(uf.find("T:" + comp.uid + ":1"));
                if (net0 != null && net1 != null && !net0.equals(net1)) {
                    if (vsUf.find(net0).equals(vsUf.find(net1))) {
                        diagnostics.add(new Diagnostic(
                                "ERROR",
                                "VOLTAGE_SOURCE_LOOP",
                                comp.name,
                                "Voltage source " + comp.name + " forms a closed loop of ideal voltage sources between nets '"
                                        + net0 + "' and '" + net1 + "', causing an MNA singular matrix.",
                                "Insert an internal series damping resistor (e.g. 10 mOhm) or remove redundant parallel voltage source branches to break the ideal voltage source loop."
                        ));
                    } else {
                        vsUf.union(net0, net1);
                    }
                }
            }
        }

        // Rule 7b: Duplicate component names within the same domain
        Set<String> seenDomainNames = new HashSet<>();
        for (ComponentData comp : allComponents) {
            if (comp.name == null || comp.name.isBlank()) continue;
            if (comp.typ == 31 || comp.typ == 32 || comp.typ == 50) continue; // ground/terminal markers
            String key = comp.domain + ":" + comp.name;
            if (!seenDomainNames.add(key)) {
                diagnostics.add(new Diagnostic("WARNING", "DUPLICATE_COMPONENT_NAME", comp.name,
                        "Duplicate component name '" + comp.name + "' in domain " + comp.domain
                                + "; parameter overrides and lookups may target the wrong instance.",
                        "Rename one of the components so every component name in the domain is unique."));
            }
        }

        // Rule 7: Inductive Cutset Check
        Map<String, List<ComponentData>> netToLKComps = new LinkedHashMap<>();
        for (ComponentData comp : allComponents) {
            if (!"LK".equals(comp.domain) || comp.typ == 31 || comp.typ == 9) continue;
            int termCount = comp.typ == 23 ? 4 : comp.typ == 33 ? 3 : 2;
            for (int t = 0; t < termCount; t++) {
                String tKey = "T:" + comp.uid + ":" + t;
                String net = rootToCanonicalNet.get(uf.find(tKey));
                if (net != null) {
                    netToLKComps.computeIfAbsent(net, k -> new ArrayList<>()).add(comp);
                }
            }
        }

        for (Map.Entry<String, List<ComponentData>> entry : netToLKComps.entrySet()) {
            String net = entry.getKey();
            if (isGroundLabel(net)) continue;
            List<ComponentData> rawComps = entry.getValue();
            Set<ComponentData> uniqueComps = new LinkedHashSet<>(rawComps);
            if (uniqueComps.size() < 2) continue;

            int indCount = 0;
            int csCount = 0;
            int otherCount = 0;
            ComponentData firstInd = null;
            ComponentData firstCs = null;

            for (ComponentData c : uniqueComps) {
                if (c.typ == 2 || c.typ == 12) {
                    indCount++;
                    if (firstInd == null) firstInd = c;
                } else if (c.typ == 5) { // CURRENT_SOURCE
                    csCount++;
                    if (firstCs == null) firstCs = c;
                } else {
                    otherCount++;
                }
            }

            if (otherCount == 0 && indCount >= 1 && csCount >= 1) {
                diagnostics.add(new Diagnostic(
                        "ERROR",
                        "INDUCTIVE_CUTSET",
                        firstInd.name,
                        "Net '" + net + "' connects inductor " + firstInd.name + " directly in series with ideal current source "
                                + firstCs.name + " with no parallel path for current redistribution.",
                        "Add a parallel damping resistor (e.g. 1 MOhm) or snubber across the inductor branch to avoid an ideal inductive current cutset."
                ));
            } else if (otherCount == 0 && indCount == 2 && csCount == 0 && uniqueComps.size() == 2) {
                List<ComponentData> indList = new ArrayList<>(uniqueComps);
                diagnostics.add(new Diagnostic(
                        "WARNING",
                        "INDUCTIVE_CUTSET",
                        indList.get(0).name,
                        "Net '" + net + "' connects inductors " + indList.get(0).name + " and " + indList.get(1).name
                                + " in series with no intermediate impedance.",
                        "Combine the two series inductors into a single equivalent inductor (L_total = L1 + L2) or add a parallel damping resistance."
                ));
            }
        }

        // Rule 8: Unconnected Gate Check (Floating Switch Prevention)
        for (ComponentData comp : allComponents) {
            if ("LK".equals(comp.domain) && isActiveSwitchType(comp.typ)
                    && !drivenSwitchUids.contains(comp.uid) && !drivenSwitchNames.contains(comp.name)) {
                boolean baseConnected = comp.typ == 33 && isTerminalConnected(comp, 1, wiresThroughPointByDomain.get("LK"));
                if (!baseConnected) {
                    diagnostics.add(new Diagnostic(
                            "WARNING",
                            "UNCONNECTED_GATE",
                            comp.name,
                            "Active semiconductor switch " + comp.name + " (typ " + comp.typ
                                    + ") has no gate drive or control coupling; switch will remain permanently in its initial state.",
                            "Add a GATE block (typ 6 / 1000) coupled to switch '" + comp.name + "' or provide a gating control signal."
                    ));
                }
            }
        }

        long errorCount = diagnostics.stream().filter(d -> "ERROR".equals(d.level())).count();
        long warningCount = diagnostics.stream().filter(d -> "WARNING".equals(d.level())).count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("circuit", circuitName);
        result.put("valid", errorCount == 0);
        result.put("error_count", errorCount);
        result.put("warning_count", warningCount);
        result.put("power_components", lkComponents.size());
        result.put("thermal_components", thermComponents.size());
        result.put("control_components", ctrlComponents.size());
        result.put("nets_count", allNets.size());

        List<Map<String, String>> diagList = new ArrayList<>();
        for (Diagnostic d : diagnostics) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("level", d.level());
            m.put("rule", d.rule());
            m.put("component", d.component());
            m.put("message", d.message());
            if (d.suggestedFix() != null && !d.suggestedFix().isBlank()) {
                m.put("suggested_fix", d.suggestedFix());
            }
            diagList.add(m);
        }
        result.put("diagnostics", diagList);
        return result;
    }

    private static boolean isSwitchType(int typ) {
        return typ == 7 || typ == 8 || typ == 10 || typ == 11 || typ == 28 || typ == 33 || typ == 6;
    }

    private static boolean isActiveSwitchType(int typ) {
        return typ == 7 || typ == 8 || typ == 10 || typ == 11 || typ == 28 || typ == 33;
    }

    private static String extractFirstParameterString(String block) {
        String ps = group(block, "parameterString(?:\\[\\])?[ \\t]+([^\\r\\n]+)");
        if (ps == null) return null;
        ps = ps.trim();
        if (ps.startsWith("/")) ps = ps.substring(1);
        int slash = ps.indexOf('/');
        if (slash >= 0) ps = ps.substring(0, slash);
        ps = ps.trim();
        if (ps.isEmpty() || ps.equalsIgnoreCase("NIX_NIX_NIX")) return null;
        return ps;
    }

    private static List<String> extractParameterStrings(String block) {
        String ps = group(block, "parameterString(?:\\[\\])?[ \\t]+([^\\r\\n]+)");
        if (ps == null || ps.isBlank()) return List.of();
        List<String> list = new ArrayList<>();
        for (String part : ps.trim().split("/")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !trimmed.equalsIgnoreCase("NIX_NIX_NIX")) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private static boolean isTerminalConnected(ComponentData comp, int t, Map<Point, List<Integer>> lkWires) {
        if (comp.hasPos && t < comp.pins.size() && lkWires != null && lkWires.containsKey(comp.pins.get(t))) {
            return true;
        }
        String lbl = getTerminalLabel(comp, t);
        return lbl != null && !lbl.isEmpty() && !lbl.equalsIgnoreCase("NIX_NIX_NIX");
    }

    private static void checkScriptBlock(String blockName, String sourceCode, List<Diagnostic> diagnostics) {
        if (sourceCode.isBlank()) {
            diagnostics.add(new Diagnostic("WARNING", "EMPTY_SCRIPT", blockName,
                    "Script block " + blockName + " has empty source code.",
                    "Add control statements to the script block source code or remove the empty block."));
            return;
        }

        // Check for unbalanced braces
        int openBraces = 0;
        int closeBraces = 0;
        for (char ch : sourceCode.toCharArray()) {
            if (ch == '{') openBraces++;
            if (ch == '}') closeBraces++;
        }
        if (openBraces != closeBraces) {
            diagnostics.add(new Diagnostic("ERROR", "UNBALANCED_BRACES", blockName,
                    "Script block " + blockName + " has unbalanced braces: " + openBraces + " '{' vs " + closeBraces + " '}'",
                    "Ensure every opening brace '{' has a matching closing brace '}' in the script code."));
        }

        // Check for non-short-circuit division in boolean conditions, e.g. "x > 0 && 1 / x"
        if (sourceCode.matches("(?s).*&&\\s*[^&|;]*?/\\s*[a-zA-Z0-9_]+.*")) {
            diagnostics.add(new Diagnostic("WARNING", "DIVIDE_BY_ZERO_RISK", blockName,
                    "Script block contains division inside logical '&&' expression. ScriptBlockCalculator does not short-circuit sub-expressions; guard divisions with ternary or safe variable bounds.",
                    "Guard divisions with ternary operators or safe non-zero bounds: 'denom != 0.0 ? num / denom : 0.0'."));
        }
    }

    private static void checkPortShort(List<String> nodes, String compName, String portName, List<Diagnostic> diagnostics) {
        if (nodes.size() < 2) return;
        Set<String> unique = new HashSet<>(nodes);
        if (unique.size() == 1) {
            String net = nodes.get(0);
            if (!net.isEmpty() && !net.equalsIgnoreCase("NIX_NIX_NIX")) {
                diagnostics.add(new Diagnostic("ERROR", "SHORT_CIRCUIT", compName,
                        "Component " + compName + " has all " + portName + " terminals connected to the same net: '" + net + "'",
                        "Reroute " + portName + " terminals of " + compName + " across separate circuit nodes."));
            }
        }
    }

    private static List<String> parseNodes(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> list = new ArrayList<>();
        for (String part : raw.trim().split("/")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !trimmed.equalsIgnoreCase("NIX_NIX_NIX")) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private static String cleanNode(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.equalsIgnoreCase("NIX_NIX_NIX")) return "";
        if (s.startsWith("/")) s = s.substring(1);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        s = s.trim();
        return s.equalsIgnoreCase("NIX_NIX_NIX") ? "" : s;
    }

    private static String group(String text, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String named(String value, String fallback) {
        return value != null && !value.isBlank() ? value.trim() : fallback;
    }

    private static int parseInt(String value, int fallback) {
        if (value == null) return fallback;
        try { return Integer.parseInt(value.trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) return fallback;
        try { return Long.parseLong(value.trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private static List<Point> computeComponentPins(int typ, String domain, boolean hasPos, int x, int y, int orient) {
        List<Point> pins = new ArrayList<>();
        if (!hasPos) {
            return pins;
        }
        if ("LK".equals(domain)) {
            if (typ == 23) { // LK_TRANS
                int primX, primY, primOrient, secX, secY, secOrient;
                switch (orient) {
                    case ComponentTerminals.SOUTH_NORTH -> { primX = x + 1; primY = y; primOrient = 501; secX = x - 1; secY = y; secOrient = 501; }
                    case ComponentTerminals.EAST_WEST -> { primX = x; primY = y - 1; primOrient = 504; secX = x; secY = y + 1; secOrient = 504; }
                    case ComponentTerminals.WEST_EAST -> { primX = x; primY = y + 1; primOrient = 502; secX = x; secY = y - 1; secOrient = 502; }
                    default -> { primX = x - 1; primY = y; primOrient = 503; secX = x + 1; secY = y; secOrient = 503; }
                }
                int[] pDir = ComponentTerminals.flowVector(primOrient);
                int[] sDir = ComponentTerminals.flowVector(secOrient);
                pins.add(new Point(primX - pDir[0] * 2, primY - pDir[1] * 2));
                pins.add(new Point(primX + pDir[0] * 2, primY + pDir[1] * 2));
                pins.add(new Point(secX - sDir[0] * 2, secY - sDir[1] * 2));
                pins.add(new Point(secX + sDir[0] * 2, secY + sDir[1] * 2));
            } else if (typ == 33) { // LK_BJT
                int[] dir = ComponentTerminals.flowVector(orient);
                pins.add(new Point(x - dir[0] * 2, y - dir[1] * 2));
                pins.add(rotatePinOffset(x, y, orient, -2, 0));
                pins.add(new Point(x + dir[0] * 2, y + dir[1] * 2));
            } else if (typ == 31) { // LK_GLOBAL_TERMINAL
                pins.add(new Point(x, y));
            } else if (typ == 9) { // LK_M mutual coupler has no pins
                return pins;
            } else {
                int[] dir = ComponentTerminals.flowVector(orient);
                pins.add(new Point(x - dir[0] * 2, y - dir[1] * 2));
                pins.add(new Point(x + dir[0] * 2, y + dir[1] * 2));
            }
        } else if ("THERMAL".equals(domain)) {
            if (typ == 50) { // TH_GLOBAL_TERMINAL
                pins.add(new Point(x, y));
            } else if (typ == 41) { // TH_PvCHIP: single output terminal on the Y side (Tj)
                int[] dir = ComponentTerminals.flowVector(orient);
                pins.add(new Point(x + dir[0] * 2, y + dir[1] * 2));
            } else {
                int[] dir = ComponentTerminals.flowVector(orient);
                pins.add(new Point(x - dir[0] * 2, y - dir[1] * 2));
                pins.add(new Point(x + dir[0] * 2, y + dir[1] * 2));
            }
        }
        return pins;
    }

    private static String getTerminalLabel(ComponentData comp, int t) {
        if (comp.typ == 23) {
            return switch (t) {
                case 0 -> comp.nodesA.size() > 0 ? comp.nodesA.get(0) : null;
                case 1 -> comp.nodesA.size() > 1 ? comp.nodesA.get(1) : null;
                case 2 -> comp.nodesB.size() > 0 ? comp.nodesB.get(0) : null;
                case 3 -> comp.nodesB.size() > 1 ? comp.nodesB.get(1) : null;
                default -> null;
            };
        } else if (comp.typ == 33) {
            return switch (t) {
                case 0 -> comp.nodesA.size() > 0 ? comp.nodesA.get(0) : null;
                case 1 -> null;
                case 2 -> comp.nodesB.size() > 0 ? comp.nodesB.get(0) : null;
                default -> null;
            };
        } else if (comp.typ == 31 || comp.typ == 50) {
            return comp.nodesA.size() > 0 ? comp.nodesA.get(0) : comp.nodesB.size() > 0 ? comp.nodesB.get(0) : null;
        } else if (comp.typ == 41) {
            return comp.nodesB.size() > 0 ? comp.nodesB.get(0) : comp.nodesA.size() > 0 ? comp.nodesA.get(0) : null;
        } else {
            return switch (t) {
                case 0 -> comp.nodesA.size() > 0 ? comp.nodesA.get(0) : null;
                case 1 -> comp.nodesB.size() > 0 ? comp.nodesB.get(0) : null;
                default -> null;
            };
        }
    }

    private static String resolveCanonicalName(Set<String> set, int fallbackId) {
        for (String item : set) {
            if (item.startsWith("L:")) {
                String lbl = item.substring(item.lastIndexOf(':') + 1);
                if (isGroundLabel(lbl)) {
                    return "0";
                }
            }
        }
        for (String item : set) {
            if (item.startsWith("L:")) {
                String lbl = item.substring(item.lastIndexOf(':') + 1);
                if (!lbl.isEmpty() && !lbl.equalsIgnoreCase("NIX_NIX_NIX")) {
                    return lbl;
                }
            }
        }
        for (String item : set) {
            if (item.startsWith("W:")) {
                String id = item.substring(item.indexOf(":", 2) + 1);
                return "NET_" + id.replace(':', '_');
            }
        }
        return "NET_" + fallbackId;
    }

    private static int[] parseIntArray(String line) {
        if (line == null || line.isBlank()) return new int[0];
        String[] parts = line.trim().split("\\s+");
        List<Integer> list = new ArrayList<>();
        for (String p : parts) {
            try {
                list.add(Integer.parseInt(p.trim()));
            } catch (NumberFormatException ignored) {} // ALLOWED: lenient integer-list parsing skips malformed tokens
        }
        int[] res = new int[list.size()];
        for (int i = 0; i < list.size(); i++) res[i] = list.get(i);
        return res;
    }

    private static Point rotatePinOffset(int cx, int cy, int orient, int posX, int posY) {
        return switch (orient) {
            case ComponentTerminals.EAST_WEST -> new Point(cx + posY, cy + posX);
            case ComponentTerminals.SOUTH_NORTH -> new Point(cx - posX, cy + posY);
            case ComponentTerminals.WEST_EAST -> new Point(cx - posY, cy - posX);
            default -> new Point(cx + posX, cy - posY); // NORTH_SOUTH (503)
        };
    }

    private static boolean isGroundLabel(String label) {
        if (label == null) return false;
        String trimmed = label.trim().toLowerCase();
        if (trimmed.startsWith("/")) trimmed = trimmed.substring(1);
        return trimmed.equals("0") || trimmed.equals("gnd") || trimmed.equals("ground");
    }

    private static String cleanLabel(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("/")) s = s.substring(1).trim();
        if (s.equalsIgnoreCase("NIX_NIX_NIX")) return "";
        return s;
    }

    private static Integer parseOptionalInt(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
