/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.io;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.ControlBlockConfig;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Single registry for named (non-numeric) component parameters that are edited
 * by the web Properties panel and consumed by the headless engine.
 *
 * <p>Short signal labels are mirrored into the classic {@code parameterString[]}
 * slots expected by the .ipes format. Arbitrary multiline text (notably the FEM
 * {@code lutCsv}) is persisted in a per-element {@code <namedParams>} block as
 * base64-encoded {@code key=value} lines.</p>
 */
public final class ComponentNamedParams {

    public static final String EXT_TORQUE_SIGNAL = "extTorqueSignal";
    public static final String EXT_LOCK_SIGNAL = "extLockSignal";
    public static final String LUT_CSV = "lutCsv";
    public static final String DUTY_SIGNAL_U = "dutySignalU";
    public static final String DUTY_SIGNAL_V = "dutySignalV";
    public static final String DUTY_SIGNAL_W = "dutySignalW";
    public static final String ENABLE_SIGNAL = "enableSignal";
    public static final String MACHINE_NAME = "machineName";
    public static final String SIGNAL_TAG = "signalTag";
    public static final String ENUM_OPTIONS = "enumOptions";

    private static final int LEGACY_CTRL_CONSTANT_TYPE = 3;

    /** NativeC multi-rate schedule parameters and their raw parameter array slots. */
    public static final Map<String, Integer> NATIVE_C_SLOTS = Map.of(
            "execMode", 3,
            "ctrlFreqHz", 4,
            "triggerDivider", 5,
            "pipelineDelaySteps", 6,
            "slowTaskMode", 7,
            "slowFreqHz", 8,
            "slowDividerM", 9);

    public static final String BLOCK_START = "<namedParams>";
    public static final String BLOCK_END = "<\\namedParams>";

    private static final String[] SHORT_LABEL_KEYS = {
            EXT_TORQUE_SIGNAL, EXT_LOCK_SIGNAL,
            DUTY_SIGNAL_U, DUTY_SIGNAL_V, DUTY_SIGNAL_W, ENABLE_SIGNAL,
            MACHINE_NAME, SIGNAL_TAG
    };

    private ComponentNamedParams() {
    }

    /** True for component types that carry persisted named parameters. */
    private static boolean isMotor(int type) {
        return type == CircuitTypCore.LK_MOTOR.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_PERM.getTypeNumber();
    }

    private static boolean isAvgInverter(int type) {
        return type == CircuitTypCore.LK_INV_AVG.getTypeNumber();
    }

    private static boolean isEncoderOrLoad(int type) {
        return type == CircuitTypCore.CTRL_ENCODER.getTypeNumber()
                || type == CircuitTypCore.CTRL_MECH_LOAD.getTypeNumber();
    }

    private static boolean isPortal(int type) {
        return type == CircuitTypCore.CTRL_GOTO.getTypeNumber()
                || type == CircuitTypCore.CTRL_FROM.getTypeNumber();
    }

    private static boolean isNativeC(int type) {
        return type == CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber();
    }

    private static boolean isCodeBlock(int type) {
        return isNativeC(type)
                || type == CircuitTypCore.CTRL_SCRIPT.getTypeNumber()
                || type == CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber();
    }

    /** True for modern {@code CTRL_CONSTANT} (1005) and legacy CONTROL-family constant (3). */
    public static boolean isConstant(CircuitModel.ComponentData comp) {
        if (comp == null) {
            return false;
        }
        int type = comp.getType();
        if (type == CircuitTypCore.CTRL_CONSTANT.getTypeNumber()) {
            return true;
        }
        return type == LEGACY_CTRL_CONSTANT_TYPE && "CONTROL".equalsIgnoreCase(comp.getFamily());
    }

    /** Returns the parameterString[] slot for a named string parameter, or -1. */
    public static int stringSlot(int type, String key) {
        if (key == null) {
            return -1;
        }
        if (isMotor(type)) {
            return switch (key) {
                case EXT_TORQUE_SIGNAL -> 0;
                case EXT_LOCK_SIGNAL -> 1;
                default -> -1;
            };
        }
        if (isAvgInverter(type)) {
            return switch (key) {
                case DUTY_SIGNAL_U -> 0;
                case DUTY_SIGNAL_V -> 1;
                case DUTY_SIGNAL_W -> 2;
                case ENABLE_SIGNAL -> 3;
                default -> -1;
            };
        }
        if (isEncoderOrLoad(type) && MACHINE_NAME.equals(key)) {
            return 0;
        }
        if (isPortal(type) && SIGNAL_TAG.equals(key)) {
            return 0;
        }
        return -1;
    }

    /** Minimum parameterString[] length for a component type when creating entries. */
    private static int minimumStringSlots(int type) {
        if (isAvgInverter(type)) {
            return 4;
        }
        if (isMotor(type) || isEncoderOrLoad(type) || isPortal(type)) {
            return 3;
        }
        return 0;
    }

    /** True when the REST/MCP patch whitelist should accept this named key for the type. */
    public static boolean isAllowed(int type, String key) {
        if (key == null) {
            return false;
        }
        if (isNativeC(type) && NATIVE_C_SLOTS.containsKey(key)) {
            return true;
        }
        if (ControlBlockConfig.NAMED_PARAM_KEY.equals(key) && isCodeBlock(type)) {
            return true;
        }
        if (ENUM_OPTIONS.equals(key) && type == CircuitTypCore.CTRL_CONSTANT.getTypeNumber()) {
            return true;
        }
        if (LUT_CSV.equals(key) && isMotor(type)) {
            return true;
        }
        return stringSlot(type, key) >= 0;
    }

    /** Family-aware overload handling legacy CONTROL type 3 without colliding with {@code LK_C}. */
    public static boolean isAllowed(CircuitModel.ComponentData comp, String key) {
        if (comp == null) {
            return false;
        }
        if (ENUM_OPTIONS.equals(key)) {
            return isConstant(comp);
        }
        return isAllowed(comp.getType(), key);
    }

    private static boolean isLabelLike(String key) {
        return !LUT_CSV.equals(key);
    }

    private static String normalizeValue(String key, String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (isLabelLike(key)) {
            while (trimmed.startsWith("/") && trimmed.length() > 1) {
                trimmed = trimmed.substring(1).trim();
            }
            if (trimmed.equals("/")) {
                trimmed = "";
            }
            if (trimmed.equalsIgnoreCase("NIX_NIX_NIX")) {
                trimmed = "";
            }
        }
        return trimmed;
    }

    /**
     * Returns a copy of {@code parameterString[]} with all named string
     * parameters currently stored in the component merged into their canonical
     * slots. Does not mutate the live component (safe during serialization).
     */
    public static String[] effectiveParameterStrings(CircuitModel.ComponentData comp) {
        if (comp == null) {
            return new String[0];
        }
        String[] existing = comp.getParameterStrings();
        String[] out = existing != null ? existing.clone() : new String[0];
        int type = comp.getType();
        Map<String, Object> params = comp.getParameters();
        if (params == null) {
            return out;
        }
        for (String key : SHORT_LABEL_KEYS) {
            int slot = stringSlot(type, key);
            if (slot < 0 || !params.containsKey(key) || params.get(key) == null) {
                continue;
            }
            String value = normalizeValue(key, String.valueOf(params.get(key)));
            out = ensureLength(out, Math.max(minimumStringSlots(type), slot + 1));
            out[slot] = value;
        }
        if (isMotor(type) && params.containsKey(LUT_CSV)) {
            String csv = params.get(LUT_CSV) == null ? "" : String.valueOf(params.get(LUT_CSV));
            out = ensureLength(out, Math.max(3, minimumStringSlots(type)));
            // Single-line LUTs remain legacy-readable via slot 2; multiline CSVs
            // live in <namedParams>. Clearing the named key clears any stale slot.
            out[2] = (!csv.isBlank() && !csv.contains("\n") && !csv.contains("\r")) ? csv : "";
        }
        return out;
    }

    private static String[] ensureLength(String[] values, int length) {
        if (values == null) {
            values = new String[0];
        }
        if (values.length >= length) {
            return values;
        }
        String[] grown = Arrays.copyOf(values, length);
        for (int i = values.length; i < length; i++) {
            grown[i] = i == length - 1 ? "0" : "";
        }
        return grown;
    }

    /**
     * Mirrors legacy {@code parameterString[]} slots into their named parameter
     * keys after parsing so simulation/engine consumers see one canonical map.
     */
    public static void applyLegacyStrings(CircuitModel.ComponentData comp) {
        if (comp == null) {
            return;
        }
        int type = comp.getType();
        String[] ps = comp.getParameterStrings();
        if (ps == null || ps.length == 0) {
            return;
        }
        for (String key : SHORT_LABEL_KEYS) {
            int slot = stringSlot(type, key);
            if (slot < 0 || slot >= ps.length || ps[slot] == null) {
                continue;
            }
            String value = normalizeValue(key, ps[slot]);
            if (!value.isEmpty()) {
                comp.getParameters().putIfAbsent(key, value);
            }
        }
        if (isMotor(type) && ps.length > 2 && ps[2] != null) {
            String csv = ps[2].trim();
            if (!csv.isEmpty() && !"NIX_NIX_NIX".equalsIgnoreCase(csv) && !"0".equals(csv)) {
                comp.getParameters().putIfAbsent(LUT_CSV, ps[2]);
            }
        }
    }

    /** Validates numeric named parameters before any model mutation occurs. */
    public static void validateNumericPatch(Map<String, Object> patch) {
        if (patch == null || patch.isEmpty()) {
            return;
        }
        for (String key : NATIVE_C_SLOTS.keySet()) {
            if (patch.containsKey(key)) {
                toDouble(patch.get(key), key);
            }
        }
    }

    /**
     * Applies named string/numeric parameters from a REST patch to the component,
     * updating {@code parameterString[]} / raw parameter slots so they round-trip
     * through the .ipes writer.
     *
     * @return true when at least one key was recognized
     */
    public static boolean applyPatch(CircuitModel.ComponentData comp, Map<String, Object> patch) {
        if (comp == null || patch == null || patch.isEmpty()) {
            return false;
        }
        int type = comp.getType();
        boolean handled = false;
        if (isNativeC(type)) {
            double[] raw = comp.getRawParameters() != null ? comp.getRawParameters().clone() : new double[0];
            boolean rawChanged = false;
            Map<String, Double> parsedNative = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> entry : NATIVE_C_SLOTS.entrySet()) {
                if (patch.containsKey(entry.getKey())) {
                    parsedNative.put(entry.getKey(), toDouble(patch.get(entry.getKey()), entry.getKey()));
                }
            }
            for (Map.Entry<String, Double> nativeEntry : parsedNative.entrySet()) {
                String key = nativeEntry.getKey();
                handled = true;
                double value = nativeEntry.getValue();
                int slot = NATIVE_C_SLOTS.get(key);
                if (slot >= raw.length) {
                    raw = Arrays.copyOf(raw, slot + 1);
                }
                raw[slot] = value;
                rawChanged = true;
                comp.setParameter(key, value);
            }
            if (rawChanged) {
                comp.setRawParameters(raw);
            }
        }
        for (String key : SHORT_LABEL_KEYS) {
            if (!patch.containsKey(key)) {
                continue;
            }
            int slot = stringSlot(type, key);
            if (slot < 0) {
                continue;
            }
            handled = true;
            String value = normalizeValue(key, patch.get(key) == null ? "" : String.valueOf(patch.get(key)));
            comp.setParameter(key, value);
            String[] ps = ensureLength(
                    comp.getParameterStrings() != null ? comp.getParameterStrings().clone() : new String[0],
                    Math.max(minimumStringSlots(type), slot + 1));
            ps[slot] = value;
            comp.setParameterStrings(ps);
        }
        if (patch.containsKey(LUT_CSV) && isMotor(type)) {
            handled = true;
            String csv = patch.get(LUT_CSV) == null ? "" : String.valueOf(patch.get(LUT_CSV));
            comp.setParameter(LUT_CSV, csv);
            String[] ps = ensureLength(
                    comp.getParameterStrings() != null ? comp.getParameterStrings().clone() : new String[0],
                    Math.max(3, minimumStringSlots(type)));
            ps[2] = (!csv.isBlank() && !csv.contains("\n") && !csv.contains("\r")) ? csv : "";
            comp.setParameterStrings(ps);
        }
        if (patch.containsKey(ControlBlockConfig.NAMED_PARAM_KEY) && isCodeBlock(type)) {
            handled = true;
            String json = patch.get(ControlBlockConfig.NAMED_PARAM_KEY) == null
                    ? "" : String.valueOf(patch.get(ControlBlockConfig.NAMED_PARAM_KEY));
            comp.setParameter(ControlBlockConfig.NAMED_PARAM_KEY, json);
        }
        if (patch.containsKey(ENUM_OPTIONS) && isConstant(comp)) {
            handled = true;
            String json = patch.get(ENUM_OPTIONS) == null
                    ? "" : String.valueOf(patch.get(ENUM_OPTIONS));
            comp.setParameter(ENUM_OPTIONS, json);
        }
        return handled;
    }

    private static double toDouble(Object value, String key) {
        final double parsed;
        if (value instanceof Number n) {
            parsed = n.doubleValue();
        } else {
            String raw = value == null ? "" : String.valueOf(value).trim();
            if (raw.isEmpty()) {
                throw new IllegalArgumentException("Invalid numeric value for parameter '" + key + "': empty");
            }
            try {
                parsed = Double.parseDouble(raw);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid numeric value for parameter '" + key + "': " + raw);
            }
        }
        if (!Double.isFinite(parsed)) {
            throw new IllegalArgumentException("Invalid numeric value for parameter '" + key + "': " + value);
        }
        return parsed;
    }

    /**
     * Extracts named parameters for the REST editor DTO from both the named
     * parameter map and legacy {@code parameterString[]} slots.
     */
    public static void appendToDtoParams(CircuitModel.ComponentData comp, Map<String, Object> params) {
        if (comp == null || params == null) {
            return;
        }
        int type = comp.getType();
        String[] ps = comp.getParameterStrings();
        for (String key : SHORT_LABEL_KEYS) {
            int slot = stringSlot(type, key);
            if (slot < 0) {
                continue;
            }
            Object named = comp.getParameters() != null ? comp.getParameters().get(key) : null;
            String value = null;
            if (named instanceof String s && !s.isBlank()) {
                value = normalizeValue(key, s);
            } else if (ps != null && slot < ps.length && ps[slot] != null && !ps[slot].isBlank()) {
                String legacy = normalizeValue(key, ps[slot]);
                if (!legacy.isEmpty()) {
                    value = legacy;
                }
            }
            if (value != null && !value.isEmpty()) {
                params.put(key, value);
            }
        }
        if (isMotor(type)) {
            Object namedLut = comp.getParameters() != null ? comp.getParameters().get(LUT_CSV) : null;
            if (namedLut instanceof String s && !s.isBlank()) {
                params.put(LUT_CSV, s);
            } else if (ps != null && ps.length > 2 && ps[2] != null && !ps[2].isBlank()
                    && !"NIX_NIX_NIX".equalsIgnoreCase(ps[2].trim())) {
                params.put(LUT_CSV, ps[2]);
            }
        }
        if (isCodeBlock(type)) {
            Object cfg = comp.getParameters() != null
                    ? comp.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY) : null;
            if (cfg instanceof String s && !s.isBlank()) {
                params.put(ControlBlockConfig.NAMED_PARAM_KEY, s);
            }
        }
        if (isConstant(comp)) {
            Object enumOpts = comp.getParameters() != null
                    ? comp.getParameters().get(ENUM_OPTIONS) : null;
            if (enumOpts instanceof String s && !s.isBlank()) {
                params.put(ENUM_OPTIONS, s);
            }
        }
        if (isNativeC(type)) {
            double[] raw = comp.getRawParameters();
            for (Map.Entry<String, Integer> entry : NATIVE_C_SLOTS.entrySet()) {
                String key = entry.getKey();
                int slot = entry.getValue();
                Object named = comp.getParameters() != null ? comp.getParameters().get(key) : null;
                if (named instanceof Number n) {
                    params.put(key, n.doubleValue());
                } else if (raw != null && slot < raw.length && Double.isFinite(raw[slot])) {
                    params.put(key, raw[slot]);
                }
            }
        }
    }

    /** Persisted named string entries to emit in the {@code <namedParams>} block. */
    public static List<String[]> persistedEntries(CircuitModel.ComponentData comp) {
        List<String[]> entries = new ArrayList<>();
        if (comp == null || comp.getParameters() == null) {
            return entries;
        }
        int type = comp.getType();
        Map<String, Object> params = comp.getParameters();
        // Short label keys are persisted via parameterString[]; multiline FEM LUT
        // text and ControlBlockConfig JSON use the Base64 <namedParams> block.
        if (isAllowed(type, LUT_CSV)) {
            Object value = params.get(LUT_CSV);
            if (value instanceof String s && !s.isBlank()) {
                entries.add(new String[]{LUT_CSV, s});
            }
        }
        if (isAllowed(type, ControlBlockConfig.NAMED_PARAM_KEY)) {
            Object value = params.get(ControlBlockConfig.NAMED_PARAM_KEY);
            if (value instanceof String s && !s.isBlank()) {
                entries.add(new String[]{ControlBlockConfig.NAMED_PARAM_KEY, s});
            }
        }
        if (isAllowed(comp, ENUM_OPTIONS)) {
            Object value = params.get(ENUM_OPTIONS);
            if (value instanceof String s && !s.isBlank()) {
                entries.add(new String[]{ENUM_OPTIONS, s});
            }
        }
        return entries;
    }

    /** Encodes a named-parameter block line as {@code key=base64(value)}. */
    public static String encodeLine(String key, String value) {
        return key + "=" + Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    /** Decodes one {@code key=base64(value)} line; returns null when malformed. */
    public static String[] decodeLine(String line) {
        if (line == null) {
            return null;
        }
        int eq = line.indexOf('=');
        if (eq <= 0 || eq == line.length() - 1) {
            return null;
        }
        String key = line.substring(0, eq).trim();
        String encoded = line.substring(eq + 1).trim();
        try {
            String value = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
            return new String[]{key, value};
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** Returns all named entries as a map (used by tests/consumers that need both). */
    public static Map<String, String> persistedMap(CircuitModel.ComponentData comp) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String[] entry : persistedEntries(comp)) {
            map.put(entry[0], entry[1]);
        }
        return map;
    }
}
