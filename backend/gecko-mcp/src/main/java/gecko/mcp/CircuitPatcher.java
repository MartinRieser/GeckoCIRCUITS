/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * .ipes patching through the full-fidelity model path: the file is parsed
 * with the engine's {@link CircuitFileParser}, modified on the
 * {@link CircuitModel}, and rewritten with {@link CircuitFileWriter} — so a
 * patch is correct by construction instead of regex-based, and accepts
 * catalog parameter names ({"resistance": 25}) in addition to raw slots
 * ({"param0": 25}).
 */
final class CircuitPatcher {

    private static final Set<String> ALLOWED_TASK_KEYS = Set.of(
            "name",
            "triggerMode", "trigger_mode",
            "freqHz", "freq_hz",
            "phaseOffsetSec", "phase_offset_sec",
            "triggerPin", "trigger_pin",
            "triggerSignal", "trigger_signal",
            "edgeMode", "edge_mode",
            "threshold",
            "pwmBlock", "pwm_block",
            "pwmEvent", "pwm_event",
            "pwmPhase", "pwm_phase",
            "divider",
            "parentTask", "parent_task",
            "pipelineDelay", "pipeline_delay",
            "code", "source_code");

    private CircuitPatcher() {
    }

    /**
     * Updates one or more parameters on a named component inside a {@code .ipes} circuit file
     * and writes the modified circuit back to disk.
     *
     * @param circuitPath   path to the source {@code .ipes} file
     * @param componentName exact name of the component to modify
     * @param parameters    map of catalog parameter names or {@code param<slot>} keys to numeric values
     * @param outputPath    optional destination path (if {@code null}, updates {@code circuitPath} in place)
     * @return status map containing applied parameter count and output file path
     * @throws IOException                           if reading or writing fails
     * @throws CircuitFileParser.CircuitParseException if the {@code .ipes} file is malformed
     */
    static Map<String, Object> patchComponent(String circuitPath, String componentName,
                                              Map<String, Object> parameters,
                                              String outputPath) throws IOException,
            CircuitFileParser.CircuitParseException {
        Path path = IpesSupport.resolve(circuitPath);
        if (!IpesSupport.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        CircuitModel.ComponentData component = findComponent(model, componentName);
        if (component == null) {
            throw new IllegalArgumentException("Component '" + componentName + "' not found in circuit");
        }
        if (component.getType() == 88) {
            throw new IllegalArgumentException(
                    "C library block '" + componentName + "' (typ 88) cannot be modified via MCP by design; "
                    + "configure it in the GUI.");
        }

        int applied = 0;
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            String key = entry.getKey();
            double value = asDouble(entry.getValue());
            if (key.startsWith("param")) {
                component.setParameter(key, value);
                applied++;
                continue;
            }
            Integer slot = catalogSlot(component, key);
            if (slot != null) {
                component.setParameter("param" + slot, value);
                applied++;
                continue;
            }
            throw new IllegalArgumentException("Unknown parameter '" + key + "' for component '"
                    + componentName + "' (type " + component.getType() + "); use param<slot> "
                    + "or a catalog parameter name");
        }
        if (applied == 0) {
            throw new IllegalArgumentException("no parameter updates provided");
        }

        Path target = outputPath != null ? IpesSupport.resolve(outputPath) : path;
        boolean compress = target.toString().toLowerCase(Locale.ROOT).endsWith(".gz")
                || IpesSupport.isGzipped(path);
        CircuitFileWriter.write(model, target, compress, CircuitFileWriter.TokenLanguage.ENGLISH);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "SUCCESS");
        result.put("component", componentName);
        result.put("applied", applied);
        result.put("updated_file", target.toString());
        return result;
    }

    /** Resolves a catalog parameter name to its raw slot for the component's type. */
    static Integer catalogSlot(CircuitModel.ComponentData component, String name) {
        for (ComponentCatalog.ComponentDef def : ComponentCatalog.all().values()) {
            if (def.typeNumber() != component.getType()) {
                continue;
            }
            for (ComponentCatalog.ParameterDef parameter : def.parameters()) {
                if (parameter.name().equalsIgnoreCase(name)
                        || parameter.name().toLowerCase(Locale.ROOT)
                                .equals(name.toLowerCase(Locale.ROOT).replace("_", ""))) {
                    return parameter.targetSlot();
                }
            }
        }
        return null;
    }

    static CircuitModel.ComponentData findComponent(CircuitModel model, String componentName) {
        for (CircuitModel.ComponentData comp : model.getAllComponents()) {
            if (componentName.equals(comp.getName())) {
                return comp;
            }
        }
        return null;
    }

    /** Summary of task-list additions/removals performed by {@link #applyScriptUpdate}. */
    record ScriptUpdateReport(List<String> addedTasks, List<String> removedTasks) {
        static final ScriptUpdateReport EMPTY = new ScriptUpdateReport(List.of(), List.of());
    }

    /**
     * Validates that {@code rawTasks} is either {@code null} or a list of map objects,
     * copying each entry into a {@code LinkedHashMap<String, Object>}.
     */
    static List<Map<String, Object>> validateTaskList(Object rawTasks) {
        if (rawTasks == null) {
            return null;
        }
        if (!(rawTasks instanceof List<?> list)) {
            throw new IllegalArgumentException("'tasks' must be a list of task objects");
        }
        List<Map<String, Object>> validated = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException(
                        "tasks[" + i + "] must be an object, got: "
                                + (item == null ? "null" : item.getClass().getSimpleName()));
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                copy.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            validated.add(copy);
        }
        return validated;
    }

    /**
     * Replaces the Java script code of a {@code JAVA_SCRIPT} / {@code C_JAVA_FUNCTION}
     * control block inside a {@code .ipes} file and writes the updated model to disk.
     *
     * @param circuitPath     path to the source {@code .ipes} file
     * @param blockName       name of the script control block
     * @param sourceCode      main step-execution Java source code
     * @param staticVariables optional field declarations for persistent state across steps
     * @param staticCode      optional initialization or helper method code
     * @param outputPath      optional destination path (if {@code null}, updates {@code circuitPath} in place)
     * @return status map containing the updated block name and file path
     * @throws IOException                           if reading or writing fails
     * @throws CircuitFileParser.CircuitParseException if the {@code .ipes} file is malformed
     */
    static Map<String, Object> setScriptCode(String circuitPath, String blockName, String sourceCode,
                                             String staticVariables, String staticCode,
                                             String outputPath) throws IOException,
            CircuitFileParser.CircuitParseException {
        return setScriptCode(circuitPath, blockName, sourceCode, staticVariables, staticCode,
                null, null, outputPath);
    }

    /**
     * Replaces script code in either legacy single-task mode ({@code sourceCode})
     * or multi-task {@link ControlBlockConfig} mode ({@code taskName} or {@code tasks}).
     */
    static Map<String, Object> setScriptCode(String circuitPath, String blockName, String sourceCode,
                                             String staticVariables, String staticCode,
                                             String taskName, List<Map<String, Object>> tasks,
                                             String outputPath) throws IOException,
            CircuitFileParser.CircuitParseException {
        Path path = IpesSupport.resolve(circuitPath);
        if (!IpesSupport.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        CircuitModel.ComponentData block = findComponent(model, blockName);
        if (block == null) {
            throw new IllegalArgumentException("Script block '" + blockName + "' not found in circuit");
        }
        if (block.getType() != CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber()
                && block.getType() != CircuitTypCore.CTRL_SCRIPT.getTypeNumber()) {
            throw new IllegalArgumentException("Component '" + blockName + "' is not a script block "
                    + "(typ " + block.getType() + ")");
        }

        ScriptUpdateReport report = applyScriptUpdate(block, sourceCode, staticVariables, staticCode, taskName, tasks);

        Path target = outputPath != null ? IpesSupport.resolve(outputPath) : path;
        boolean compress = target.toString().toLowerCase(Locale.ROOT).endsWith(".gz")
                || IpesSupport.isGzipped(path);
        CircuitFileWriter.write(model, target, compress, CircuitFileWriter.TokenLanguage.ENGLISH);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "SUCCESS");
        result.put("block", blockName);
        if (taskName != null && !taskName.isBlank()) {
            result.put("task_name", taskName.trim());
        }
        if (tasks != null && !tasks.isEmpty()) {
            result.put("tasks_updated", tasks.size());
        }
        if (!report.addedTasks().isEmpty()) {
            result.put("tasks_added", report.addedTasks());
        }
        if (!report.removedTasks().isEmpty()) {
            result.put("tasks_removed", report.removedTasks());
        }
        result.put("updated_file", target.toString());
        return result;
    }

    /**
     * Applies script code updates to a {@code CTRL_SCRIPT} / {@code C_JAVA_FUNCTION}
     * component, supporting both multi-task {@link ControlBlockConfig} blocks and
     * legacy single-task scripts.
     */
    static ScriptUpdateReport applyScriptUpdate(CircuitModel.ComponentData block, String sourceCode,
                                                String staticVariables, String staticCode,
                                                String taskName, List<Map<String, Object>> tasks) {
        Object rawCfg = block.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY);
        ControlBlockConfig cfg = rawCfg instanceof String s && !s.isBlank()
                ? ControlBlockConfig.fromJson(s) : ControlBlockConfig.empty();
        boolean hasTaskArg = taskName != null && !taskName.isBlank();
        boolean hasTasksArg = tasks != null && !tasks.isEmpty();

        if (!hasTaskArg && !hasTasksArg
                && (sourceCode == null || sourceCode.isEmpty())
                && (staticVariables == null || staticVariables.isEmpty())
                && (staticCode == null || staticCode.isEmpty())) {
            throw new IllegalArgumentException(
                    "Provide at least one of 'source_code', 'static_variables', 'static_code', 'task_name', or 'tasks'.");
        }
        if (hasTaskArg && hasTasksArg) {
            throw new IllegalArgumentException("Provide either 'task_name' or 'tasks', not both.");
        }
        if (hasTaskArg && sourceCode == null) {
            throw new IllegalArgumentException("'task_name' requires 'source_code'.");
        }

        if (!cfg.tasks().isEmpty() && !hasTaskArg && !hasTasksArg
                && sourceCode != null && !sourceCode.isEmpty()) {
            List<String> names = cfg.tasks().stream().map(ControlBlockConfig.TaskConfig::name).toList();
            throw new IllegalArgumentException(
                    "Script block '" + block.getName() + "' uses multi-task blockConfig with tasks "
                            + names + "; pass 'task_name' or 'tasks' instead of bare 'source_code'.");
        }

        ScriptUpdateReport report = ScriptUpdateReport.EMPTY;
        if (hasTaskArg || hasTasksArg) {
            List<ControlBlockConfig.TaskConfig> updatedTasks;
            if (hasTasksArg) {
                Map<String, ControlBlockConfig.TaskConfig> existingByName = new LinkedHashMap<>();
                for (ControlBlockConfig.TaskConfig t : cfg.tasks()) {
                    existingByName.put(t.name().toLowerCase(Locale.ROOT), t);
                }
                updatedTasks = new ArrayList<>(tasks.size());
                List<String> added = new ArrayList<>();
                Set<String> newNamesLower = new LinkedHashSet<>();
                for (Map<String, Object> tm : tasks) {
                    String name = String.valueOf(tm.getOrDefault("name", "step"));
                    String key = ControlBlockConfig.sanitizeIdentifierLower(name, "step");
                    ControlBlockConfig.TaskConfig base = existingByName.get(key);
                    ControlBlockConfig.TaskConfig next = buildTaskConfig(tm, base);
                    if (!newNamesLower.add(next.name().toLowerCase(Locale.ROOT))) {
                        throw new IllegalArgumentException(
                                "Duplicate task name in 'tasks': '" + next.name() + "'");
                    }
                    updatedTasks.add(next);
                    if (base == null) {
                        added.add(next.name());
                    }
                }
                List<String> removed = new ArrayList<>();
                for (ControlBlockConfig.TaskConfig t : cfg.tasks()) {
                    if (!newNamesLower.contains(t.name().toLowerCase(Locale.ROOT))) {
                        removed.add(t.name());
                    }
                }
                report = new ScriptUpdateReport(List.copyOf(added), List.copyOf(removed));
            } else {
                String wanted = ControlBlockConfig.sanitizeIdentifierLower(taskName, "");
                boolean matched = false;
                updatedTasks = new ArrayList<>(cfg.tasks().size());
                for (ControlBlockConfig.TaskConfig t : cfg.tasks()) {
                    if (t.name().equalsIgnoreCase(wanted)) {
                        updatedTasks.add(t.withCode(sourceCode.strip()));
                        matched = true;
                    } else {
                        updatedTasks.add(t);
                    }
                }
                if (!matched) {
                    List<String> names = cfg.tasks().stream().map(ControlBlockConfig.TaskConfig::name).toList();
                    throw new IllegalArgumentException(
                            "Task '" + taskName + "' not found in '" + block.getName()
                                    + "'. Available tasks: " + names);
                }
            }
            ControlBlockConfig updatedCfg = new ControlBlockConfig(
                    cfg.inputPins(), cfg.outputPins(), updatedTasks,
                    cfg.boxHalfWidth(), cfg.headerPath(), cfg.headerAutoSync(),
                    cfg.headerLanguage(), cfg.headerScalarType());
            block.setParameter(ControlBlockConfig.NAMED_PARAM_KEY, updatedCfg.toJson());
            stripNamedParamsExtraLines(block);
        } else if (sourceCode != null) {
            block.setParameter("sourceCode", sourceCode.strip());
        }

        boolean updatedStatic = false;
        if (staticVariables != null && !staticVariables.isEmpty()) {
            block.setParameter("staticVariables", staticVariables.strip());
            updatedStatic = true;
        }
        if (staticCode != null && !staticCode.isEmpty()) {
            block.setParameter("staticCode", staticCode.strip());
            updatedStatic = true;
        }
        if (updatedStatic && (hasTaskArg || hasTasksArg || !cfg.tasks().isEmpty())) {
            block.getParameters().putIfAbsent("sourceCode", "// multi-task block");
        }
        if ((!hasTaskArg && !hasTasksArg) || updatedStatic) {
            stripScriptExtraLines(block);
        }
        return report;
    }

    private static ControlBlockConfig.TaskConfig buildTaskConfig(
            Map<String, Object> m, ControlBlockConfig.TaskConfig base) {
        for (String k : m.keySet()) {
            if (!ALLOWED_TASK_KEYS.contains(k)) {
                throw new IllegalArgumentException(
                        "Unknown task field '" + k + "'. Allowed fields: " + ALLOWED_TASK_KEYS);
            }
        }
        String name = strOr(m, "name", base != null ? base.name() : "step");
        String triggerMode = strOr(m, "triggerMode", strOr(m, "trigger_mode",
                base != null ? base.triggerMode() : ControlBlockConfig.TRIGGER_EVERY_STEP));
        double freqHz = numOr(m, "freqHz", numOr(m, "freq_hz", base != null ? base.freqHz() : 0.0));
        double phaseOffsetSec = numOr(m, "phaseOffsetSec", numOr(m, "phase_offset_sec",
                base != null ? base.phaseOffsetSec() : 0.0));
        int triggerPin = (int) Math.round(numOr(m, "triggerPin", numOr(m, "trigger_pin",
                base != null ? base.triggerPin() : 0)));
        String triggerSignal = strOr(m, "triggerSignal", strOr(m, "trigger_signal",
                base != null ? base.triggerSignal() : ""));
        String edgeMode = strOr(m, "edgeMode", strOr(m, "edge_mode",
                base != null ? base.edgeMode() : ControlBlockConfig.EDGE_RISING));
        double threshold = numOr(m, "threshold", base != null ? base.threshold() : 0.5);
        String pwmBlock = strOr(m, "pwmBlock", strOr(m, "pwm_block",
                base != null ? base.pwmBlock() : ""));
        String pwmEvent = strOr(m, "pwmEvent", strOr(m, "pwm_event",
                base != null ? base.pwmEvent() : ControlBlockConfig.PWM_VALLEY));
        double pwmPhase = numOr(m, "pwmPhase", numOr(m, "pwm_phase",
                base != null ? base.pwmPhase() : 0.0));
        int divider = (int) Math.round(numOr(m, "divider", base != null ? base.divider() : 1));
        String parentTask = strOr(m, "parentTask", strOr(m, "parent_task",
                base != null ? base.parentTask() : ""));
        int pipelineDelay = (int) Math.round(numOr(m, "pipelineDelay", numOr(m, "pipeline_delay",
                base != null ? base.pipelineDelay() : 0)));
        String code = m.containsKey("code") ? strOr(m, "code", "").strip()
                : (m.containsKey("source_code") ? strOr(m, "source_code", "").strip()
                : (base != null ? base.code() : ""));
        return new ControlBlockConfig.TaskConfig(name, triggerMode, freqHz, phaseOffsetSec,
                triggerPin, triggerSignal, edgeMode, threshold,
                pwmBlock, pwmEvent, pwmPhase, divider, parentTask, pipelineDelay, code);
    }

    private static String strOr(Map<String, Object> m, String key, String fallback) {
        Object v = m.get(key);
        if (v == null) {
            return fallback;
        }
        if (v instanceof String s) {
            return s;
        }
        throw new IllegalArgumentException(
                "Task field '" + key + "' must be a string, got: " + v.getClass().getSimpleName());
    }

    private static double numOr(Map<String, Object> m, String key, double fallback) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid numeric value for task field '" + key + "': '" + s + "'", e);
            }
        }
        return fallback;
    }

    /**
     * Removes any raw {@code <namedParams>} block from {@code extraLines}.
     * Lossless because {@code CircuitFileParser} decodes all {@code <namedParams>}
     * entries into {@code ComponentData.getParameters()} and
     * {@code ComponentNamedParams.persistedEntries} re-emits them all on save.
     */
    static void stripNamedParamsExtraLines(CircuitModel.ComponentData block) {
        List<String> stripped = new ArrayList<>();
        boolean inside = false;
        for (String line : block.getExtraLines()) {
            String trimmed = line.trim();
            if (trimmed.startsWith("<namedParams>")) {
                inside = true;
                continue;
            }
            if (inside && trimmed.startsWith("<\\namedParams>")) {
                inside = false;
                continue;
            }
            if (!inside) {
                stripped.add(line);
            }
        }
        block.getExtraLines().clear();
        block.getExtraLines().addAll(stripped);
    }

    /**
     * Removes the script sub-block lines (sourceCode/staticCode/importCode/
     * staticVariables) a classic file keeps in the component's extraLines:
     * the parameters map is now authoritative, and the writer would otherwise
     * emit the stale script next to (or instead of) the updated one.
     */
    static void stripScriptExtraLines(CircuitModel.ComponentData block) {
        List<String> stripped = new ArrayList<>();
        boolean insideScriptTag = false;
        for (String line : block.getExtraLines()) {
            String trimmed = line.trim();
            if (trimmed.startsWith("<sourceCode>") || trimmed.startsWith("<staticCode>")
                    || trimmed.startsWith("<importCode>") || trimmed.startsWith("<staticVariables>")) {
                insideScriptTag = true;
                continue;
            }
            if (insideScriptTag && (trimmed.startsWith("<\\sourceCode>") || trimmed.startsWith("<\\staticCode>")
                    || trimmed.startsWith("<\\importCode>") || trimmed.startsWith("<\\staticVariables>"))) {
                insideScriptTag = false;
                continue;
            }
            if (!insideScriptTag) {
                stripped.add(line);
            }
        }
        block.getExtraLines().clear();
        block.getExtraLines().addAll(stripped);
    }

    private static double asDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return Double.parseDouble(String.valueOf(value));
    }
}
