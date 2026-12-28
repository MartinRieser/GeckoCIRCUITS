/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared structured configuration for Script ({@code CTRL_SCRIPT} / type 1016,
 * {@code C_JAVA_FUNCTION} / type 61) and NativeC ({@code C_NATIVE_C_FUNCTION} /
 * type 88) blocks.
 *
 * <p>Persisted as a single Base64-encoded JSON entry ({@code blockConfig}) inside
 * the component's {@code <namedParams>} sub-block so classic {@code .ipes}
 * tokenization remains untouched.</p>
 */
public record ControlBlockConfig(
        List<PinConfig> inputPins,
        List<PinConfig> outputPins,
        List<TaskConfig> tasks,
        int boxHalfWidth,
        String headerPath,
        boolean headerAutoSync,
        String headerLanguage,
        String headerScalarType
) {
    /** Named-params key used to persist {@link ControlBlockConfig} JSON. */
    public static final String NAMED_PARAM_KEY = "blockConfig";

    public static final String HEADER_LANG_C = "c";
    public static final String HEADER_LANG_CPP = "cpp";
    public static final String HEADER_SCALAR_FLOAT = "float";
    public static final String HEADER_SCALAR_DOUBLE = "double";

    public static final String TRIGGER_EVERY_STEP = "EVERY_STEP";
    public static final String TRIGGER_FIXED_FREQ = "FIXED_FREQ";
    public static final String TRIGGER_PIN_EDGE = "PIN_EDGE";
    public static final String TRIGGER_SIGNAL_EDGE = "SIGNAL_EDGE";
    public static final String TRIGGER_PWM_EVENT = "PWM_EVENT";
    public static final String TRIGGER_TASK_DIVIDER = "TASK_DIVIDER";

    public static final String EDGE_RISING = "RISING";
    public static final String EDGE_FALLING = "FALLING";
    public static final String EDGE_BOTH = "BOTH";

    public static final String PWM_VALLEY = "VALLEY";
    public static final String PWM_PEAK = "PEAK";
    public static final String PWM_VALLEY_PEAK = "VALLEY_PEAK";
    public static final String PWM_CUSTOM_PHASE = "CUSTOM_PHASE";

    /** Per-pin metadata: optional local alias override and output immediate bypass flag. */
    public record PinConfig(String alias, boolean immediate) {
        public PinConfig {
            alias = alias != null ? alias.trim() : "";
        }

        public static PinConfig empty() {
            return new PinConfig("", false);
        }
    }

    /** One scheduled control task executed in table order (top-to-bottom priority). */
    public record TaskConfig(
            String name,
            String triggerMode,
            double freqHz,
            double phaseOffsetSec,
            int triggerPin,
            String triggerSignal,
            String edgeMode,
            double threshold,
            String pwmBlock,
            String pwmEvent,
            double pwmPhase,
            int divider,
            String parentTask,
            int pipelineDelay,
            String code
    ) {
        public TaskConfig {
            name = sanitizeIdentifierLower(name, "step");
            triggerMode = normalizeTriggerMode(triggerMode);
            if (!Double.isFinite(freqHz) || freqHz < 0.0) {
                freqHz = 0.0;
            }
            if (!Double.isFinite(phaseOffsetSec) || phaseOffsetSec < 0.0) {
                phaseOffsetSec = 0.0;
            }
            triggerPin = Math.max(0, triggerPin);
            triggerSignal = triggerSignal != null ? triggerSignal.trim() : "";
            edgeMode = normalizeEdgeMode(edgeMode);
            if (!Double.isFinite(threshold)) {
                threshold = 0.5;
            }
            pwmBlock = pwmBlock != null ? pwmBlock.trim() : "";
            pwmEvent = normalizePwmEvent(pwmEvent);
            if (!Double.isFinite(pwmPhase)) {
                pwmPhase = 0.0;
            } else {
                pwmPhase = Math.max(0.0, Math.min(1.0, pwmPhase));
            }
            divider = Math.max(1, divider);
            parentTask = parentTask != null ? sanitizeIdentifierLower(parentTask, "") : "";
            pipelineDelay = Math.max(0, Math.min(64, pipelineDelay));
            code = code != null ? code : "";
        }

        public static TaskConfig everyStep(String name, String code) {
            return new TaskConfig(
                    name, TRIGGER_EVERY_STEP, 0.0, 0.0,
                    0, "", EDGE_RISING, 0.5,
                    "", PWM_VALLEY, 0.0, 1,
                    "", 0, code);
        }

        /** Returns a copy of this task with its code replaced. */
        public TaskConfig withCode(String newCode) {
            return new TaskConfig(
                    name, triggerMode, freqHz, phaseOffsetSec,
                    triggerPin, triggerSignal, edgeMode, threshold,
                    pwmBlock, pwmEvent, pwmPhase, divider,
                    parentTask, pipelineDelay, newCode);
        }

        /** Returns an ordered map representation containing all task fields. */
        public Map<String, Object> toMap() {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("name", name);
            tm.put("triggerMode", triggerMode);
            tm.put("freqHz", freqHz);
            tm.put("phaseOffsetSec", phaseOffsetSec);
            tm.put("triggerPin", triggerPin);
            tm.put("triggerSignal", triggerSignal);
            tm.put("edgeMode", edgeMode);
            tm.put("threshold", threshold);
            tm.put("pwmBlock", pwmBlock);
            tm.put("pwmEvent", pwmEvent);
            tm.put("pwmPhase", pwmPhase);
            tm.put("divider", divider);
            tm.put("parentTask", parentTask);
            tm.put("pipelineDelay", pipelineDelay);
            tm.put("code", code);
            return tm;
        }
    }

    public ControlBlockConfig {
        inputPins = inputPins != null ? List.copyOf(inputPins) : List.of();
        outputPins = outputPins != null ? List.copyOf(outputPins) : List.of();
        tasks = tasks != null ? List.copyOf(tasks) : List.of();
        if (boxHalfWidth < 0) {
            boxHalfWidth = 0;
        } else if (boxHalfWidth > 6) {
            boxHalfWidth = 6;
        }
        headerPath = headerPath != null ? headerPath.trim() : "";
        headerLanguage = normalizeHeaderLanguage(headerLanguage);
        headerScalarType = normalizeHeaderScalarType(headerScalarType);
    }

    /** Backward-compatible 6-argument constructor defaulting to C99 + float. */
    public ControlBlockConfig(
            List<PinConfig> inputPins,
            List<PinConfig> outputPins,
            List<TaskConfig> tasks,
            int boxHalfWidth,
            String headerPath,
            boolean headerAutoSync) {
        this(inputPins, outputPins, tasks, boxHalfWidth, headerPath, headerAutoSync,
                HEADER_LANG_C, HEADER_SCALAR_FLOAT);
    }

    public static ControlBlockConfig empty() {
        return new ControlBlockConfig(List.of(), List.of(), List.of(), 0, "", false,
                HEADER_LANG_C, HEADER_SCALAR_FLOAT);
    }

    private static String normalizeHeaderLanguage(String language) {
        if (language != null && HEADER_LANG_CPP.equalsIgnoreCase(language.trim())) {
            return HEADER_LANG_CPP;
        }
        return HEADER_LANG_C;
    }

    private static String normalizeHeaderScalarType(String scalarType) {
        if (scalarType != null && HEADER_SCALAR_DOUBLE.equalsIgnoreCase(scalarType.trim())) {
            return HEADER_SCALAR_DOUBLE;
        }
        return HEADER_SCALAR_FLOAT;
    }

    /** Resolved grid half-width for terminal placement (legacy default is 2). */
    public int resolvedHalfWidth() {
        return boxHalfWidth >= 2 ? boxHalfWidth : 2;
    }

    /** True when the output pin at {@code index} bypasses per-task pipeline delay. */
    public boolean isOutputImmediate(int index) {
        return index >= 0 && index < outputPins.size() && outputPins.get(index).immediate();
    }

    /**
     * Resolves unique lowercase identifiers for input or output ports.
     * Local {@link PinConfig#alias()} overrides the schematic wire net label.
     */
    public static List<String> resolvePortNames(String[] netLabels,
                                                List<PinConfig> pinConfigs,
                                                int count,
                                                String fallbackPrefix) {
        List<String> result = new ArrayList<>(Math.max(0, count));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < count; i++) {
            String alias = (pinConfigs != null && i < pinConfigs.size()) ? pinConfigs.get(i).alias() : "";
            String net = (netLabels != null && i < netLabels.length && netLabels[i] != null)
                    ? netLabels[i].trim() : "";
            String raw = !alias.isEmpty() ? alias : net;
            String base = sanitizeIdentifierLower(raw, fallbackPrefix + i);
            String candidate = base;
            int suffix = i;
            while (!seen.add(candidate)) {
                candidate = base + "_" + suffix++;
            }
            result.add(candidate);
        }
        return result;
    }

    /** Sanitizes an arbitrary label to a valid lowercase C/script identifier. */
    public static String sanitizeIdentifierLower(String raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String cleaned = raw.trim()
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_+|_+$", "")
                .toLowerCase(Locale.ROOT);
        if (cleaned.isEmpty()) {
            return fallback;
        }
        if (Character.isDigit(cleaned.charAt(0))) {
            cleaned = "p_" + cleaned;
        }
        return cleaned;
    }

    private static String normalizeTriggerMode(String mode) {
        if (mode == null) {
            return TRIGGER_EVERY_STEP;
        }
        return switch (mode.trim().toUpperCase(Locale.ROOT)) {
            case TRIGGER_FIXED_FREQ -> TRIGGER_FIXED_FREQ;
            case TRIGGER_PIN_EDGE -> TRIGGER_PIN_EDGE;
            case TRIGGER_SIGNAL_EDGE -> TRIGGER_SIGNAL_EDGE;
            case TRIGGER_PWM_EVENT -> TRIGGER_PWM_EVENT;
            case TRIGGER_TASK_DIVIDER -> TRIGGER_TASK_DIVIDER;
            default -> TRIGGER_EVERY_STEP;
        };
    }

    private static String normalizeEdgeMode(String mode) {
        if (mode == null) {
            return EDGE_RISING;
        }
        return switch (mode.trim().toUpperCase(Locale.ROOT)) {
            case EDGE_FALLING -> EDGE_FALLING;
            case EDGE_BOTH -> EDGE_BOTH;
            default -> EDGE_RISING;
        };
    }

    private static String normalizePwmEvent(String event) {
        if (event == null) {
            return PWM_VALLEY;
        }
        return switch (event.trim().toUpperCase(Locale.ROOT)) {
            case PWM_PEAK -> PWM_PEAK;
            case PWM_VALLEY_PEAK -> PWM_VALLEY_PEAK;
            case PWM_CUSTOM_PHASE -> PWM_CUSTOM_PHASE;
            default -> PWM_VALLEY;
        };
    }

    // =========================================================================
    // Minimal zero-dependency JSON codec
    // =========================================================================

    /** Parses a JSON string into a {@link ControlBlockConfig}; returns {@link #empty()} on blank/invalid input. */
    public static ControlBlockConfig fromJson(String json) {
        if (json == null || json.isBlank()) {
            return empty();
        }
        try {
            Object parsed = new JsonReader(json).parseValue();
            if (!(parsed instanceof Map<?, ?> root)) {
                return empty();
            }
            List<PinConfig> inPins = parsePins(root.get("inputPins"));
            List<PinConfig> outPins = parsePins(root.get("outputPins"));
            List<TaskConfig> tasks = parseTasks(root.get("tasks"));
            int halfW = asInt(root.get("boxHalfWidth"), 0);
            String headerPath = asString(root.get("headerPath"), "");
            boolean autoSync = asBoolean(root.get("headerAutoSync"), false);
            String headerLanguage = asString(root.get("headerLanguage"), HEADER_LANG_C);
            String headerScalarType = asString(root.get("headerScalarType"), HEADER_SCALAR_FLOAT);
            return new ControlBlockConfig(inPins, outPins, tasks, halfW, headerPath, autoSync,
                    headerLanguage, headerScalarType);
        } catch (RuntimeException ignored) {
            return empty();
        }
    }

    /** Serializes this configuration to compact JSON. */
    public String toJson() {
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        sb.append("\"inputPins\":");
        appendPins(sb, inputPins);
        sb.append(",\"outputPins\":");
        appendPins(sb, outputPins);
        sb.append(",\"tasks\":");
        appendTasks(sb, tasks);
        sb.append(",\"boxHalfWidth\":").append(boxHalfWidth);
        sb.append(",\"headerPath\":");
        appendJsonString(sb, headerPath);
        sb.append(",\"headerAutoSync\":").append(headerAutoSync);
        sb.append(",\"headerLanguage\":");
        appendJsonString(sb, headerLanguage);
        sb.append(",\"headerScalarType\":");
        appendJsonString(sb, headerScalarType);
        sb.append('}');
        return sb.toString();
    }

    private static List<PinConfig> parsePins(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }
        List<PinConfig> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                out.add(new PinConfig(
                        asString(map.get("alias"), ""),
                        asBoolean(map.get("immediate"), false)));
            } else {
                out.add(PinConfig.empty());
            }
        }
        return out;
    }

    private static List<TaskConfig> parseTasks(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }
        List<TaskConfig> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            out.add(new TaskConfig(
                    asString(map.get("name"), "task_" + i),
                    asString(map.get("triggerMode"), TRIGGER_EVERY_STEP),
                    asDouble(map.get("freqHz"), 0.0),
                    asDouble(map.get("phaseOffsetSec"), 0.0),
                    asInt(map.get("triggerPin"), 0),
                    asString(map.get("triggerSignal"), ""),
                    asString(map.get("edgeMode"), EDGE_RISING),
                    asDouble(map.get("threshold"), 0.5),
                    asString(map.get("pwmBlock"), ""),
                    asString(map.get("pwmEvent"), PWM_VALLEY),
                    asDouble(map.get("pwmPhase"), 0.0),
                    asInt(map.get("divider"), 1),
                    asString(map.get("parentTask"), ""),
                    asInt(map.get("pipelineDelay"), 0),
                    asString(map.get("code"), "")));
        }
        return out;
    }

    private static void appendPins(StringBuilder sb, List<PinConfig> pins) {
        sb.append('[');
        for (int i = 0; i < pins.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            PinConfig p = pins.get(i);
            sb.append("{\"alias\":");
            appendJsonString(sb, p.alias());
            sb.append(",\"immediate\":").append(p.immediate()).append('}');
        }
        sb.append(']');
    }

    private static void appendTasks(StringBuilder sb, List<TaskConfig> tasks) {
        sb.append('[');
        for (int i = 0; i < tasks.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            TaskConfig t = tasks.get(i);
            sb.append("{\"name\":");
            appendJsonString(sb, t.name());
            sb.append(",\"triggerMode\":");
            appendJsonString(sb, t.triggerMode());
            sb.append(",\"freqHz\":").append(t.freqHz());
            sb.append(",\"phaseOffsetSec\":").append(t.phaseOffsetSec());
            sb.append(",\"triggerPin\":").append(t.triggerPin());
            sb.append(",\"triggerSignal\":");
            appendJsonString(sb, t.triggerSignal());
            sb.append(",\"edgeMode\":");
            appendJsonString(sb, t.edgeMode());
            sb.append(",\"threshold\":").append(t.threshold());
            sb.append(",\"pwmBlock\":");
            appendJsonString(sb, t.pwmBlock());
            sb.append(",\"pwmEvent\":");
            appendJsonString(sb, t.pwmEvent());
            sb.append(",\"pwmPhase\":").append(t.pwmPhase());
            sb.append(",\"divider\":").append(t.divider());
            sb.append(",\"parentTask\":");
            appendJsonString(sb, t.parentTask());
            sb.append(",\"pipelineDelay\":").append(t.pipelineDelay());
            sb.append(",\"code\":");
            appendJsonString(sb, t.code());
            sb.append('}');
        }
        sb.append(']');
    }

    private static void appendJsonString(StringBuilder sb, String s) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                switch (ch) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\b' -> sb.append("\\b");
                    case '\f' -> sb.append("\\f");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (ch < 0x20) {
                            sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                        } else {
                            sb.append(ch);
                        }
                    }
                }
            }
        }
        sb.append('"');
    }

    private static String asString(Object o, String def) {
        return o instanceof String s ? s : def;
    }

    private static int asInt(Object o, int def) {
        return o instanceof Number n ? (int) Math.round(n.doubleValue()) : def;
    }

    private static double asDouble(Object o, double def) {
        if (o instanceof Number n && Double.isFinite(n.doubleValue())) {
            return n.doubleValue();
        }
        return def;
    }

    private static boolean asBoolean(Object o, boolean def) {
        return o instanceof Boolean b ? b : def;
    }

    private static final class JsonReader {
        private final String src;
        private int pos;

        JsonReader(String src) {
            this.src = src;
        }

        Object parseValue() {
            skipWs();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (c == '-' || Character.isDigit(c)) {
                        yield parseNumber();
                    }
                    throw new IllegalArgumentException("Unexpected JSON char: " + c);
                }
            };
        }

        private Map<String, Object> parseObject() {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWs();
                String key = parseString();
                skipWs();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                expect('}');
                break;
            }
            return map;
        }

        private List<Object> parseArray() {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return Collections.unmodifiableList(list);
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                expect(']');
                break;
            }
            return Collections.unmodifiableList(list);
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char ch = src.charAt(pos++);
                if (ch == '"') {
                    return sb.toString();
                }
                if (ch == '\\' && pos < src.length()) {
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 <= src.length()) {
                                String hex = src.substring(pos, pos + 4);
                                sb.append((char) Integer.parseInt(hex, 16));
                                pos += 4;
                            }
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(ch);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Double parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            return Double.parseDouble(src.substring(start, pos));
        }

        private Object parseLiteral(String literal, Object value) {
            if (src.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            throw new IllegalArgumentException("Expected " + literal);
        }

        private void expect(char expected) {
            if (pos >= src.length() || src.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' at pos " + pos);
            }
            pos++;
        }

        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
}
