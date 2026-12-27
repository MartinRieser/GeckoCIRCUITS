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

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;
import gecko.core.io.CircuitModel.ComponentData;
import gecko.core.io.CircuitModel.ConnectionData;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Atomic multi-operation batch editor for existing {@code .ipes} circuit files.
 * Parses once, applies every requested structural or parameter edit strictly in
 * memory, and writes once — if any operation fails validation, the file on disk
 * is left completely untouched.
 */
final class CircuitBatchEditor {

    private CircuitBatchEditor() {
    }

    /**
     * Parses a circuit once, applies every edit in {@code args.edits} atomically in
     * memory, and writes the modified model once. Throws without modifying disk if
     * any operation fails validation.
     *
     * @param args map containing {@code circuit_path}, {@code edits}, and optional {@code output_path}
     * @return status map listing applied operation count, per-edit summaries, and output path
     * @throws IOException                           if reading or writing fails
     * @throws CircuitFileParser.CircuitParseException if the source {@code .ipes} file is malformed
     */
    static Map<String, Object> applyEdits(Map<String, Object> args)
            throws IOException, CircuitFileParser.CircuitParseException {
        String circuitPath = reqStr(args, "circuit_path");
        Path path = IpesSupport.resolve(circuitPath);
        if (!IpesSupport.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        Object rawEdits = args.get("edits");
        if (!(rawEdits instanceof List<?> edits) || edits.isEmpty()) {
            throw new IllegalArgumentException("edits must be a non-empty array of edit objects");
        }

        CircuitModel model = new CircuitFileParser().parse(path.toString());
        long nextUid = maxUid(model) + 1;
        List<Map<String, Object>> applied = new ArrayList<>();

        for (int i = 0; i < edits.size(); i++) {
            Object raw = edits.get(i);
            if (!(raw instanceof Map<?, ?> editMap)) {
                throw new IllegalArgumentException("Edit #" + i + " must be an object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> edit = (Map<String, Object>) editMap;
            String op = reqStr(edit, "op").toLowerCase(Locale.ROOT);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("index", i);
            summary.put("op", op);

            switch (op) {
                case "patch_component" -> {
                    String name = reqCompName(edit);
                    ComponentData comp = CircuitPatcher.findComponent(model, name);
                    if (comp == null) {
                        throw new IllegalArgumentException("Edit #" + i + ": component '" + name + "' not found");
                    }
                    if (comp.getType() == 88) {
                        throw new IllegalArgumentException("Edit #" + i + ": C library block '" + name + "' cannot be edited via MCP");
                    }
                    if (edit.get("x") instanceof Number nx) {
                        comp.getPosition()[0] = nx.intValue();
                    }
                    if (edit.get("y") instanceof Number ny) {
                        comp.getPosition()[1] = ny.intValue();
                    }
                    if (edit.get("orientation") instanceof Number orient) {
                        comp.setOrientation(orient.intValue());
                    }
                    if (edit.get("new_name") instanceof String newName && !newName.isBlank()) {
                        if (CircuitPatcher.findComponent(model, newName) != null && !newName.equals(name)) {
                            throw new IllegalArgumentException("Edit #" + i + ": name '" + newName + "' already exists");
                        }
                        comp.setName(newName.trim());
                        summary.put("new_name", newName.trim());
                    }
                    if (edit.get("parameters") instanceof Map<?, ?> params) {
                        int count = applyParams(comp, params);
                        summary.put("parameters_updated", count);
                    }
                    summary.put("component", comp.getName());
                }
                case "add_component" -> {
                    String typeQuery = reqStr(edit, "type");
                    String name = reqStr(edit, "name");
                    if (CircuitPatcher.findComponent(model, name) != null) {
                        throw new IllegalArgumentException("Edit #" + i + ": component '" + name + "' already exists");
                    }
                    ComponentCatalog.ComponentDef def = ComponentCatalog.get(typeQuery);
                    if (def == null) {
                        throw new IllegalArgumentException("Edit #" + i + ": unknown component type '" + typeQuery + "'");
                    }
                    int[] pos = resolveAddPosition(model, edit);
                    int orient = edit.get("orientation") instanceof Number o ? o.intValue() : 502;
                    ComponentData comp = new ComponentData(def.typeNumber(), name, pos[0], pos[1], orient);
                    comp.setUniqueObjectIdentifier(nextUid++);
                    comp.setEnabledShorted(1);
                    String family = domainToFamily(def.domain());
                    comp.setFamily(family);
                    for (ComponentCatalog.ParameterDef pd : def.parameters()) {
                        comp.setParameter("param" + pd.targetSlot(), pd.defaultValue());
                    }
                    if (edit.get("parameters") instanceof Map<?, ?> params) {
                        applyParams(comp, params);
                    }
                    if (edit.get("nodes") instanceof List<?> nodes && !nodes.isEmpty()) {
                        int xCount = "CONTROL".equals(family)
                                ? Math.max(0, def.xPinCount())
                                : Math.max(1, def.xPinCount());
                        List<String> xLabels = new ArrayList<>();
                        List<String> yLabels = new ArrayList<>();
                        for (int n = 0; n < nodes.size(); n++) {
                            String lbl = String.valueOf(nodes.get(n));
                            if (n < xCount) xLabels.add(lbl);
                            else yLabels.add(lbl);
                        }
                        if (!xLabels.isEmpty()) {
                            String[] arr = xLabels.toArray(new String[0]);
                            comp.setTerminalXLabels(arr);
                            comp.setRawTerminalXLabels(arr.clone());
                        }
                        if (!yLabels.isEmpty()) {
                            String[] arr = yLabels.toArray(new String[0]);
                            comp.setTerminalYLabels(arr);
                            comp.setRawTerminalYLabels(arr.clone());
                        }
                    }
                    familyList(model, family).add(comp);
                    summary.put("component", name);
                    summary.put("type", def.id());
                    summary.put("family", family);
                    summary.put("position", List.of(pos[0], pos[1]));
                }
                case "remove_component" -> {
                    String name = reqCompName(edit);
                    boolean removed = removeByName(model.getCircuitComponents(), name)
                            || removeByName(model.getControlComponents(), name)
                            || removeByName(model.getThermalComponents(), name);
                    if (!removed) {
                        throw new IllegalArgumentException("Edit #" + i + ": component '" + name + "' not found");
                    }
                    summary.put("component", name);
                }
                case "add_wire" -> {
                    String wireType = edit.get("type") != null
                            ? String.valueOf(edit.get("type")).toUpperCase(Locale.ROOT) : "LK";
                    Object ptsObj = edit.get("points");
                    if (!(ptsObj instanceof List<?> rawPts) || rawPts.size() < 2) {
                        throw new IllegalArgumentException("Edit #" + i + ": add_wire requires at least 2 points");
                    }
                    int[][] pts = new int[rawPts.size()][2];
                    for (int p = 0; p < rawPts.size(); p++) {
                        if (!(rawPts.get(p) instanceof List<?> pair) || pair.size() < 2) {
                            throw new IllegalArgumentException("Edit #" + i + ": point #" + p + " must be [x, y]");
                        }
                        pts[p][0] = ((Number) pair.get(0)).intValue();
                        pts[p][1] = ((Number) pair.get(1)).intValue();
                    }
                    ConnectionData conn = new ConnectionData(wireType, pts);
                    conn.setUniqueObjectIdentifier(nextUid++);
                    conn.setEnabledShorted(1);
                    if (edit.get("label") instanceof String lbl && !lbl.isBlank()) {
                        conn.setLabel(lbl.trim());
                        summary.put("label", lbl.trim());
                    }
                    model.addConnection(conn);
                    summary.put("wire_index", model.getConnections().size() - 1);
                }
                case "remove_wire" -> {
                    if (!(edit.get("index") instanceof Number idxNum)) {
                        throw new IllegalArgumentException("Edit #" + i + ": remove_wire requires numeric index");
                    }
                    int idx = idxNum.intValue();
                    List<ConnectionData> conns = model.getConnections();
                    if (idx < 0 || idx >= conns.size()) {
                        throw new IllegalArgumentException("Edit #" + i + ": wire index " + idx + " out of range (0.." + (conns.size() - 1) + ")");
                    }
                    conns.remove(idx);
                    summary.put("removed_index", idx);
                }
                case "set_script_code" -> {
                    String name = reqCompName(edit);
                    ComponentData block = CircuitPatcher.findComponent(model, name);
                    if (block == null) {
                        throw new IllegalArgumentException("Edit #" + i + ": script block '" + name + "' not found");
                    }
                    if (block.getType() != CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber()
                            && block.getType() != CircuitTypCore.CTRL_SCRIPT.getTypeNumber()) {
                        throw new IllegalArgumentException("Edit #" + i + ": '" + name + "' is not a script block");
                    }
                    String src = edit.get("source_code") instanceof String s ? s : null;
                    String sv = edit.get("static_variables") instanceof String s ? s : null;
                    String sc = edit.get("static_code") instanceof String s ? s : null;
                    String taskName = edit.get("task_name") instanceof String s ? s : null;
                    List<Map<String, Object>> tasks = CircuitPatcher.validateTaskList(edit.get("tasks"));
                    CircuitPatcher.ScriptUpdateReport report =
                            CircuitPatcher.applyScriptUpdate(block, src, sv, sc, taskName, tasks);
                    summary.put("component", name);
                    if (taskName != null && !taskName.isBlank()) {
                        summary.put("task_name", taskName.trim());
                    }
                    if (tasks != null && !tasks.isEmpty()) {
                        summary.put("tasks_updated", tasks.size());
                    }
                    if (!report.addedTasks().isEmpty()) {
                        summary.put("tasks_added", report.addedTasks());
                    }
                    if (!report.removedTasks().isEmpty()) {
                        summary.put("tasks_removed", report.removedTasks());
                    }
                }
                case "set_sim_settings" -> {
                    if (edit.get("duration") instanceof Number dur && dur.doubleValue() > 0) {
                        model.setSimulationDuration(dur.doubleValue());
                        summary.put("duration", dur.doubleValue());
                    }
                    if (edit.get("dt") instanceof Number dt && dt.doubleValue() > 0) {
                        model.setTimeStep(dt.doubleValue());
                        summary.put("dt", dt.doubleValue());
                    }
                    if (edit.get("solver") != null) {
                        model.setSolverType(RunOptions.solver(String.valueOf(edit.get("solver"))));
                        summary.put("solver", String.valueOf(edit.get("solver")));
                    }
                }
                default -> throw new IllegalArgumentException("Edit #" + i + ": unsupported op '" + op + "'");
            }
            applied.add(summary);
        }

        String outStr = args.get("output_path") != null ? String.valueOf(args.get("output_path")) : null;
        Path target = outStr != null ? IpesSupport.resolve(outStr) : path;
        boolean compress = target.toString().toLowerCase(Locale.ROOT).endsWith(".gz")
                || (outStr == null && IpesSupport.isGzipped(path));
        CircuitFileWriter.write(model, target, compress, CircuitFileWriter.TokenLanguage.ENGLISH);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "SUCCESS");
        result.put("operations_applied", applied.size());
        result.put("changes", applied);
        result.put("updated_file", target.toString());
        return result;
    }

    private static int applyParams(ComponentData comp, Map<?, ?> params) {
        int count = 0;
        for (Map.Entry<?, ?> entry : params.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object rawVal = entry.getValue();
            double value = rawVal instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(rawVal));
            if (key.startsWith("param")) {
                comp.setParameter(key, value);
                count++;
                continue;
            }
            Integer slot = CircuitPatcher.catalogSlot(comp, key);
            if (slot != null) {
                comp.setParameter("param" + slot, value);
                count++;
                continue;
            }
            throw new IllegalArgumentException("Unknown parameter '" + key + "' for component '"
                    + comp.getName() + "' (type " + comp.getType() + ")");
        }
        return count;
    }

    private static int[] resolveAddPosition(CircuitModel model, Map<String, Object> edit) {
        if (edit.get("x") instanceof Number nx && edit.get("y") instanceof Number ny) {
            return new int[]{nx.intValue(), ny.intValue()};
        }
        int maxX = 4;
        int baseY = 8;
        for (ComponentData c : model.getAllComponents()) {
            int[] p = c.getPosition();
            if (p != null && p.length >= 2 && p[0] > maxX) {
                maxX = p[0];
                baseY = p[1];
            }
        }
        return new int[]{maxX + 6, baseY};
    }

    private static String domainToFamily(String domain) {
        if (domain == null) return "LK";
        return switch (domain.toUpperCase(Locale.ROOT)) {
            case "CONTROL" -> "CONTROL";
            case "THERM", "THERMAL" -> "THERM";
            default -> "LK";
        };
    }

    private static List<ComponentData> familyList(CircuitModel model, String family) {
        return switch (family) {
            case "CONTROL" -> model.getControlComponents();
            case "THERM" -> model.getThermalComponents();
            default -> model.getCircuitComponents();
        };
    }

    private static boolean removeByName(List<ComponentData> list, String name) {
        return list.removeIf(c -> name.equals(c.getName()));
    }

    private static long maxUid(CircuitModel model) {
        long max = 0;
        for (ComponentData c : model.getAllComponents()) {
            max = Math.max(max, c.getUniqueObjectIdentifier());
        }
        for (ConnectionData w : model.getConnections()) {
            max = Math.max(max, w.getUniqueObjectIdentifier());
        }
        return max;
    }

    private static String reqCompName(Map<String, Object> map) {
        for (String key : List.of("component", "component_name", "block_name", "name")) {
            Object v = map.get(key);
            if (v != null && !String.valueOf(v).isBlank()) {
                return String.valueOf(v).trim();
            }
        }
        throw new IllegalArgumentException(
                "Missing required component name field ('component', 'component_name', 'block_name', or 'name')");
    }

    private static String reqStr(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new IllegalArgumentException("Missing required string field '" + key + "'");
        }
        return String.valueOf(v).trim();
    }
}
