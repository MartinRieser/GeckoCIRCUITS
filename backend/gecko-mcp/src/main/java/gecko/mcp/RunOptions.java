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

import gecko.core.allg.SolverType;
import gecko.core.circuit.losscalculation.SemiconductorDeviceLossModel;
import gecko.core.circuit.losscalculation.SemiconductorLossEngine;
import gecko.core.circuit.losscalculation.SwitchingLossConfig;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.netlist.NetlistBuilder;
import gecko.core.control.ControlCalculatorBuilder;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.magnetic.MagneticNetworkSolver;
import gecko.core.magnetic.MagneticNode;
import gecko.core.magnetic.MagneticWinding;
import gecko.core.magnetic.NonlinearReluctance;
import gecko.core.magnetic.ReluctanceBranch;
import gecko.core.simulation.EarlyStopCondition;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.MatrixSolverKind;
import gecko.core.simulation.SemiconductorModelKind;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import gecko.core.thermal.ThermalCoupling;
import gecko.core.thermal.ThermalRCModel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Maps the JSON run arguments of the simulate tool family
 * ({@code gecko_simulate}, {@code gecko_get_waveforms}, {@code gecko_measure_metrics},
 * {@code gecko_list_signals}) onto the headless engine's {@link SimulationConfig},
 * exposing the full simulation surface: signal selection, parameter overrides,
 * matrix solver selection, adaptive stepping, semiconductor modeling, and the
 * thermal and magnetic multi-domain configuration.
 */
final class RunOptions {

    private RunOptions() {
    }

    /** Default simulation duration in seconds when the caller omits it. */
    private static final double DEFAULT_DURATION = 20e-3;
    /** Default time step in seconds when the caller omits it. */
    private static final double DEFAULT_DT = 1e-6;
    /** Default ambient temperature for thermal-domain runs. */
    private static final double DEFAULT_AMBIENT_TEMPERATURE = 25.0;
    /** Default signal magnitude threshold for numerical blowup detection. */
    static final double DEFAULT_BLOWUP_MAX_MAGNITUDE = 1e6;
    /** Default average loss power threshold [W] for numerical blowup detection. */
    static final double DEFAULT_BLOWUP_MAX_LOSS_W = 1e6;

    /** Thermal model kinds of the coupling JSON. */
    private static final String MODEL_KIND_FOSTER = "foster";
    private static final String MODEL_KIND_CAUER = "cauer";
    /** Thermal feedback kinds of the coupling JSON. */
    private static final String COUPLING_KIND_RESISTOR = "resistor";
    private static final String COUPLING_KIND_DIODE = "diode";

    /** Result of one headless run with the extracted engine reporting. */
    record RunResult(long totalSteps, List<String> signalNames, long executionTimeMs,
                     Map<String, Object> metadata, List<String> warnings) {
    }

    /**
     * Builds a simulation config from a circuit file path plus the JSON
     * argument map of a simulate-family tool call.
     */
    static SimulationConfig buildConfig(Path circuit, Map<String, Object> args) {
        return buildConfig(circuit, args, null);
    }

    /**
     * Builds a simulation config from a circuit file path plus the JSON argument map,
     * optionally reusing a pre-parsed read-only {@code cachedModel} to avoid re-parsing
     * the {@code .ipes} file from disk for override canonicalization and default timing.
     */
    static SimulationConfig buildConfig(Path circuit, Map<String, Object> args, CircuitModel cachedModel) {
        return buildConfigInternal(circuit, args, cachedModel, false);
    }

    private static SimulationConfig buildConfigInternal(
            Path circuit, Map<String, Object> args, CircuitModel cachedModel, boolean attachModel) {
        CircuitModel model = cachedModel;
        if (model == null && circuit != null && Files.isRegularFile(circuit)) {
            boolean missingDuration = !hasFinitePositive(args, "duration")
                    && !hasFinitePositive(args, "simulation_time");
            boolean missingDt = !hasFinitePositive(args, "dt");
            boolean hasOverrides = args.get("parameter_overrides") instanceof Map<?, ?> raw && !raw.isEmpty();
            boolean needsModel = missingDuration || missingDt || hasOverrides;
            if (needsModel) {
                try {
                    model = new CircuitFileParser().parse(circuit.toString());
                } catch (Exception ignored) {
                    model = null;
                }
            }
        }
        Map<String, Object> effectiveArgs = resolveCatalogOverridesForModel(model, args);
        double defaultDuration = (model != null && Double.isFinite(model.getSimulationDuration())
                && model.getSimulationDuration() > 0.0)
                ? model.getSimulationDuration() : DEFAULT_DURATION;
        double defaultDt = (model != null && Double.isFinite(model.getTimeStep())
                && model.getTimeStep() > 0.0)
                ? model.getTimeStep() : DEFAULT_DT;
        SimulationConfig.Builder builder = SimulationConfig.builder()
                .circuitFile(circuit.toString())
                .solverType(solver(str(effectiveArgs, "solver", "be")))
                .stepWidth(optionalDouble(effectiveArgs, "dt", defaultDt))
                .simulationDuration(optionalDouble(effectiveArgs, "duration",
                        optionalDouble(effectiveArgs, "simulation_time", defaultDuration)));
        if (attachModel && cachedModel != null) {
            builder.circuitModel(cachedModel);
        }
        applyOptions(builder, effectiveArgs);
        return builder.build();
    }

    /**
     * Telemetry keys actually emitted by the machine model for the bound
     * component type (mirrors each model's {@code getSupportedSignalKeys()}).
     */
    private static String[] machineSignalKeys(gecko.core.circuit.circuitcomponents.CircuitTypCore type) {
        if (type == null) {
            return gecko.core.machine.PmsmMachineModel.supportedSignalKeys();
        }
        return switch (type) {
            case LK_MOTOR_IMA, LK_MOTOR_IMC, LK_MOTOR_IMSAT ->
                    gecko.core.machine.InductionMachineModel.supportedSignalKeys();
            case LK_MOTOR, LK_MOTOR_PERM ->
                    gecko.core.machine.DcAndUniversalMachineModel.supportedSignalKeys();
            case LK_MOTOR_SMSALIENT, LK_MOTOR_SMROUND ->
                    gecko.core.machine.WoundRotorSmMachineModel.supportedSignalKeys();
            default -> gecko.core.machine.PmsmMachineModel.supportedSignalKeys();
        };
    }

    private static boolean hasFinitePositive(Map<String, Object> args, String key) {
        if (args == null) {
            return false;
        }
        Object v = args.get(key);
        return v instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() > 0.0;
    }

    /**
     * Rewrites any {@code parameter_overrides} entry using a {@link ComponentCatalog}
     * parameter name not yet known to {@code CircuitModel.ComponentData.resolveSemanticSlot}
     * (such as control-block parameters like {@code CTRL_LIMITER} or {@code CTRL_PT1})
     * into its canonical {@code Comp.param<slot>} form.
     */
    private static Map<String, Object> resolveCatalogOverridesForModel(CircuitModel model, Map<String, Object> args) {
        if (model == null
                || !(args.get("parameter_overrides") instanceof Map<?, ?> rawOverrides)
                || rawOverrides.isEmpty()) {
            return args;
        }
        Map<String, Object> resolved = new LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<?, ?> entry : rawOverrides.entrySet()) {
            String key = stripSurroundingQuotes(String.valueOf(entry.getKey()));
            Object val = entry.getValue();
            String rewritten = rewriteCatalogOverrideKey(model, key);
            if (!rewritten.equals(key) || !key.equals(String.valueOf(entry.getKey()))) {
                changed = true;
            }
            resolved.put(rewritten, val);
        }
        if (!changed) {
            return args;
        }
        Map<String, Object> copy = new LinkedHashMap<>(args);
        copy.put("parameter_overrides", resolved);
        return copy;
    }

    private static String rewriteCatalogOverrideKey(CircuitModel model, String path) {
        int lastDot = path.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= path.length() - 1) {
            return path;
        }
        String compName = path.substring(0, lastDot);
        String paramKey = path.substring(lastDot + 1);
        CircuitModel.ComponentData comp = CircuitPatcher.findComponent(model, compName);
        if (comp == null) {
            int firstDot = path.indexOf('.');
            if (firstDot > 0 && firstDot != lastDot) {
                compName = path.substring(0, firstDot);
                paramKey = path.substring(firstDot + 1);
                comp = CircuitPatcher.findComponent(model, compName);
            }
        }
        if (comp == null || isIndexedParamKey(paramKey)
                || CircuitModel.ComponentData.resolveSemanticSlot(comp, paramKey) >= 0) {
            return path;
        }
        Integer slot = CircuitPatcher.catalogSlot(comp, paramKey);
        return slot != null ? compName + ".param" + slot : path;
    }

    private static boolean isIndexedParamKey(String key) {
        if (!key.startsWith("param") || key.length() <= 5) {
            return false;
        }
        for (int i = 5; i < key.length(); i++) {
            if (!Character.isDigit(key.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Runs the headless engine for the given circuit and argument map and
     * extracts the reporting (signal names, metadata, warnings).
     */
    static RunResult run(Path circuit, Map<String, Object> args) throws IOException {
        double maxMag = parseBlowupThreshold(args, "blowup_max_magnitude", DEFAULT_BLOWUP_MAX_MAGNITUDE);
        double maxLossW = parseBlowupThreshold(args, "blowup_max_loss_w", DEFAULT_BLOWUP_MAX_LOSS_W);
        SimulationResult result = runRaw(circuit, args);
        return toRunResult(result, maxMag, maxLossW);
    }

    /** Runs the engine and returns the raw result (for CSV-style extraction). */
    static SimulationResult runRaw(Path circuit, Map<String, Object> args) {
        return runRaw(circuit, args, null);
    }

    /**
     * Runs the engine using a deep copy of {@code templateModel}, avoiding repeated
     * {@code .ipes} parsing across parallel sweep points while keeping zero shared
     * mutable state between runs.
     */
    static SimulationResult runRaw(CircuitModel templateModel, Path circuit, Map<String, Object> args) {
        if (Thread.currentThread().isInterrupted()) {
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }
        CircuitModel isolatedCopy = templateModel != null ? templateModel.deepCopy() : null;
        SimulationConfig config = buildConfigInternal(circuit, args, isolatedCopy, isolatedCopy != null);
        return new HeadlessSimulationEngine().runSimulation(config);
    }

    /**
     * Runs the engine and returns the raw result, optionally publishing the live
     * {@link HeadlessSimulationEngine} instance to {@code engineRef} before starting
     * so callers can cancel it from a timeout handler.
     */
    static SimulationResult runRaw(
            Path circuit, Map<String, Object> args, AtomicReference<HeadlessSimulationEngine> engineRef) {
        return runRaw(circuit, args, engineRef, null, null);
    }

    /**
     * Runs the engine and returns the raw result with full pre-start and mid-run
     * cancellation support plus optional reuse of a pre-parsed {@link CircuitModel}.
     */
    static SimulationResult runRaw(
            Path circuit,
            Map<String, Object> args,
            AtomicReference<HeadlessSimulationEngine> engineRef,
            java.util.concurrent.atomic.AtomicBoolean cancelledFlag,
            CircuitModel cachedModel) {
        if ((cancelledFlag != null && cancelledFlag.get()) || Thread.currentThread().isInterrupted()) {
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }
        SimulationConfig config = buildConfig(circuit, args, cachedModel);
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        if (engineRef != null) {
            engineRef.set(engine);
        }
        if ((cancelledFlag != null && cancelledFlag.get()) || Thread.currentThread().isInterrupted()) {
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }
        return engine.runSimulation(config);
    }

    private static RunResult toRunResult(SimulationResult result, double maxMag, double maxLossW) {
        if (!result.isSuccess()) {
            throw new IllegalStateException("Simulation failed: " + result.getErrorMessage());
        }
        java.util.List<String> warnings = new java.util.ArrayList<>(result.getWarnings());
        warnings.addAll(detectNumericalBlowupWarnings(result, maxMag, maxLossW));
        return new RunResult(result.getTotalTimeSteps(),
                List.of(result.getSignalNames()),
                result.getExecutionTimeMs(),
                new LinkedHashMap<>(result.getMetadata()),
                List.copyOf(warnings));
    }

    /**
     * Parses a positive finite blowup threshold from an argument map, falling back
     * to {@code defaultVal} when omitted or {@code null}.
     */
    static double parseBlowupThreshold(Map<?, ?> args, String key, double defaultVal) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return defaultVal;
        }
        double val = parseFiniteDouble(args.get(key), key);
        if (val <= 0.0) {
            throw new IllegalArgumentException(key + " must be finite and > 0, got: " + args.get(key));
        }
        return val;
    }

    /**
     * Scans a finished simulation result for non-finite values, signal magnitudes
     * exceeding {@code maxMag}, or average loss power exceeding {@code maxLossW}.
     */
    static List<String> detectNumericalBlowupWarnings(
            SimulationResult result, double maxMag, double maxLossW) {
        List<String> warnings = new ArrayList<>();
        if (result == null || !result.isSuccess()) {
            return warnings;
        }
        double effMaxMag = Double.isFinite(maxMag) && maxMag > 0.0 ? maxMag : DEFAULT_BLOWUP_MAX_MAGNITUDE;
        double effMaxLossW = Double.isFinite(maxLossW) && maxLossW > 0.0 ? maxLossW : DEFAULT_BLOWUP_MAX_LOSS_W;

        String[] names = result.getSignalNames();
        List<String> nonFinite = new ArrayList<>();
        List<String> blownUp = new ArrayList<>();
        for (int s = 0; s < names.length; s++) {
            float[] data = result.getSignalData(s);
            if (data == null || data.length == 0) continue;
            boolean hasNanInf = false;
            boolean hasBlowup = false;
            for (float v : data) {
                if (!Float.isFinite(v)) {
                    hasNanInf = true;
                    break;
                }
                if (Math.abs((double) v) > effMaxMag) {
                    hasBlowup = true;
                }
            }
            if (hasNanInf) nonFinite.add(names[s]);
            else if (hasBlowup) blownUp.add(names[s]);
        }
        if (!nonFinite.isEmpty()) {
            warnings.add("NUMERICAL_BLOWUP: Non-finite (NaN/Inf) values detected in signals: " + nonFinite);
        }
        if (!blownUp.isEmpty()) {
            String magLabel = effMaxMag == DEFAULT_BLOWUP_MAX_MAGNITUDE
                    ? "1e6" : String.format(Locale.ROOT, "%.3g", effMaxMag);
            warnings.add("NUMERICAL_BLOWUP: Magnitude > " + magLabel + " detected in signals: " + blownUp);
        }
        double[] tArr = result.getTimeArray();
        Object energy = result.getMetadata().get("totalLossEnergy");
        if (energy instanceof Number eNum) {
            double eVal = eNum.doubleValue();
            if (!Double.isFinite(eVal)) {
                warnings.add("NUMERICAL_BLOWUP: Non-finite totalLossEnergy detected (NaN/Inf).");
            } else {
                double simTime = result.getSimulatedTime();
                double effectiveDur = 0.0;
                if (Double.isFinite(simTime) && simTime > 0.0) {
                    effectiveDur = simTime;
                } else if (tArr != null && tArr.length >= 2) {
                    double dur = tArr[tArr.length - 1] - tArr[0];
                    effectiveDur = tArr[tArr.length - 1] > 0.0 ? tArr[tArr.length - 1] : dur;
                }
                if (effectiveDur > 0.0 && eVal / effectiveDur > effMaxLossW) {
                    String lossLabel = effMaxLossW == DEFAULT_BLOWUP_MAX_LOSS_W
                            ? "1 MW" : String.format(Locale.ROOT, "%.3g W", effMaxLossW);
                    warnings.add(String.format(Locale.ROOT,
                            "NUMERICAL_BLOWUP: Average loss power %.3g W exceeds %s (possible solver/model divergence; try smaller dt or classic_pwl).",
                            eVal / effectiveDur, lossLabel));
                }
            }
        }
        return warnings;
    }

    /** Applies the shared optional arguments onto a config builder. */
    static void applyOptions(SimulationConfig.Builder builder, Map<String, Object> args) {
        if (args.get("signals") instanceof List<?> signalList) {
            builder.signals(signalList.stream().map(String::valueOf).toList());
        }
        if (args.get("data_logging_interval") instanceof Number interval) {
            builder.dataLoggingInterval(interval.intValue());
        }
        if (args.containsKey("record_start_time") && args.get("record_start_time") != null) {
            double recordStartTime = parseFiniteDouble(args.get("record_start_time"), "record_start_time");
            if (recordStartTime < 0.0) {
                throw new IllegalArgumentException(
                        "record_start_time must be finite and >= 0, got: " + args.get("record_start_time"));
            }
            builder.recordStartTime(recordStartTime);
        }
        applyParameterOverrides(builder, args);
        applyMatrixSolver(builder, args);
        applyMatrixADeadband(builder, args);
        applyEarlyStop(builder, args);
        applyAdaptive(builder, args);
        applySemiconductorModel(builder, args);
        applySwitchingLosses(builder, args);
        applyThermal(builder, args);
        applyMagnetic(builder, args);
    }

    private static void applySwitchingLosses(SimulationConfig.Builder builder, Map<String, Object> args) {
        if (!(args.get("switching_losses") instanceof Map<?, ?> swLosses) || swLosses.isEmpty()) {
            return;
        }
        if (Boolean.FALSE.equals(swLosses.get("enabled"))) {
            builder.switchingLossConfig(SwitchingLossConfig.disabled(SwitchingLossConfig.WILDCARD));
        }
        for (Map.Entry<?, ?> entry : swLosses.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if ("enabled".equals(key)) {
                continue;
            }
            Map<?, ?> spec = asMap(entry.getValue(), "switching_losses." + key);
            double eOn = optionalDouble(spec, "e_on_j", optionalDouble(spec, "e_on", 0.0));
            double eOff = optionalDouble(spec, "e_off_j", optionalDouble(spec, "e_off", 0.0));
            double iRef = optionalDouble(spec, "i_ref", optionalDouble(spec, "i_ref_a", 10.0));
            double vRef = optionalDouble(spec, "v_ref", optionalDouble(spec, "v_ref_v", 600.0));
            double tempCoeff = optionalDouble(spec, "temp_coeff", 0.0);
            builder.switchingLossConfig(new SwitchingLossConfig(key, eOn, eOff, iRef, vRef, tempCoeff));
        }
    }

    private static void applyParameterOverrides(SimulationConfig.Builder builder, Map<String, Object> args) {
        if (!(args.get("parameter_overrides") instanceof Map<?, ?> overrides)) {
            return;
        }
        Map<String, Double> parsed = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : overrides.entrySet()) {
            String cleanKey = stripSurroundingQuotes(String.valueOf(entry.getKey()));
            if (!(entry.getValue() instanceof Number number)) {
                throw new IllegalArgumentException(
                        "parameter_overrides values must be numbers: " + cleanKey);
            }
            parsed.put(cleanKey, number.doubleValue());
        }
        if (!parsed.isEmpty()) {
            builder.withParameters(parsed);
        }
    }

    static String stripSurroundingQuotes(String key) {
        if (key == null) {
            return null;
        }
        String trimmed = key.trim();
        while (trimmed.length() >= 2
                && ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
                || (trimmed.startsWith("'") && trimmed.endsWith("'")))) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private static void applyMatrixSolver(SimulationConfig.Builder builder, Map<String, Object> args) {
        String kind = str(args, "matrix_solver", "auto");
        switch (kind.toLowerCase(Locale.ROOT)) {
            case "auto" -> builder.matrixSolverKind(MatrixSolverKind.AUTO);
            case "dense" -> builder.matrixSolverKind(MatrixSolverKind.DENSE);
            case "sparse" -> builder.matrixSolverKind(MatrixSolverKind.SPARSE);
            default -> throw new IllegalArgumentException(
                    "matrix_solver must be auto | dense | sparse, got: " + kind);
        }
    }

    private static void applyMatrixADeadband(SimulationConfig.Builder builder, Map<String, Object> args) {
        Object raw = args.get("matrix_a_deadband");
        if (raw == null) {
            return;
        }
        double val = parseFiniteDouble(raw, "matrix_a_deadband");
        if (val < 0.0 || val >= 1.0) {
            throw new IllegalArgumentException(
                    "matrix_a_deadband must be finite and in [0, 1), got: " + raw);
        }
        builder.matrixAParameterDeadband(val);
    }

    private static double parseFiniteDouble(Object raw, String fieldName) {
        double val;
        if (raw instanceof Number n) {
            val = n.doubleValue();
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                val = Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(fieldName + " must be a finite number, got: " + raw, e);
            }
        } else {
            throw new IllegalArgumentException(fieldName + " must be a finite number, got: " + raw);
        }
        if (!Double.isFinite(val)) {
            throw new IllegalArgumentException(fieldName + " must be a finite number, got: " + raw);
        }
        return val;
    }

    private static void applyEarlyStop(SimulationConfig.Builder builder, Map<String, Object> args) {
        Object raw = args.get("early_stop");
        if (raw == null) {
            return;
        }
        if (raw instanceof Map<?, ?> single) {
            builder.earlyStopCondition(parseEarlyStopCondition(single));
            return;
        }
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                builder.earlyStopCondition(parseEarlyStopCondition(asMap(item, "early_stop entry")));
            }
            return;
        }
        throw new IllegalArgumentException("early_stop must be an object or array of objects");
    }

    private static EarlyStopCondition parseEarlyStopCondition(Map<?, ?> spec) {
        String signal = str(spec, "signal", "");
        if (signal.isBlank()) {
            throw new IllegalArgumentException("early_stop condition requires 'signal'");
        }
        String opRaw = str(spec, "operator", "ge").trim().toLowerCase(Locale.ROOT);
        EarlyStopCondition.Operator op = switch (opRaw) {
            case "ge", ">=" -> EarlyStopCondition.Operator.GE;
            case "le", "<=" -> EarlyStopCondition.Operator.LE;
            case "abs_ge", "abs>=" -> EarlyStopCondition.Operator.ABS_GE;
            case "abs_le", "abs<=" -> EarlyStopCondition.Operator.ABS_LE;
            case "within_band", "band" -> EarlyStopCondition.Operator.WITHIN_BAND;
            default -> throw new IllegalArgumentException(
                    "early_stop operator must be ge | le | abs_ge | abs_le | within_band, got: " + opRaw);
        };
        double threshold = spec.containsKey("threshold")
                ? optionalDouble(spec, "threshold", Double.NaN)
                : optionalDouble(spec, "target", Double.NaN);
        if (!Double.isFinite(threshold)) {
            throw new IllegalArgumentException(
                    "early_stop condition requires finite 'threshold' (or 'target')");
        }
        double tolerance = optionalDouble(spec, "tolerance", 0.0);
        if (op == EarlyStopCondition.Operator.WITHIN_BAND && (!Double.isFinite(tolerance) || tolerance <= 0.0)) {
            throw new IllegalArgumentException(
                    "early_stop 'within_band' requires tolerance > 0, got: " + tolerance);
        }
        double holdDuration = optionalDouble(spec, "hold_duration", 0.0);
        double minTime = optionalDouble(spec, "min_time", 0.0);
        String label = spec.get("label") instanceof String s ? s : null;
        return new EarlyStopCondition(signal, op, threshold, tolerance, holdDuration, minTime, label);
    }

    private static Boolean parseOptionalStrictBoolean(Object raw, String fieldName) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw instanceof String s) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(t)) {
                return Boolean.TRUE;
            }
            if ("false".equals(t)) {
                return Boolean.FALSE;
            }
        }
        throw new IllegalArgumentException(fieldName + " must be a boolean, got: " + raw);
    }

    private static void applyAdaptive(SimulationConfig.Builder builder, Map<String, Object> args) {
        Object adaptiveRaw = args.get("adaptive");
        if (adaptiveRaw == null) {
            return;
        }
        if (!(adaptiveRaw instanceof Map<?, ?> adaptive)) {
            throw new IllegalArgumentException(
                    "adaptive must be an object, got: " + adaptiveRaw);
        }
        Boolean enabledOpt = parseOptionalStrictBoolean(adaptive.get("enabled"), "adaptive.enabled");
        if (Boolean.FALSE.equals(enabledOpt)) {
            return;
        }
        Object modeRaw = adaptive.get("mode");
        String mode = "";
        if (modeRaw != null) {
            if (!(modeRaw instanceof String s)) {
                throw new IllegalArgumentException(
                        "adaptive.mode must be a string (lte | pwm_event), got: " + modeRaw);
            }
            mode = s.trim().toLowerCase(Locale.ROOT);
        }
        if (!mode.isEmpty() && !"lte".equals(mode) && !"pwm_event".equals(mode)) {
            throw new IllegalArgumentException(
                    "adaptive.mode must be lte | pwm_event, got: " + mode);
        }
        Boolean pwmEventFlag = parseOptionalStrictBoolean(adaptive.get("pwm_event"), "adaptive.pwm_event");
        if ("lte".equals(mode) && Boolean.TRUE.equals(pwmEventFlag)) {
            throw new IllegalArgumentException(
                    "Conflicting adaptive options: mode='lte' cannot be combined with pwm_event=true");
        }
        if ("pwm_event".equals(mode) && Boolean.FALSE.equals(pwmEventFlag)) {
            throw new IllegalArgumentException(
                    "Conflicting adaptive options: mode='pwm_event' cannot be combined with pwm_event=false");
        }
        boolean pwmEvent = "pwm_event".equals(mode) || Boolean.TRUE.equals(pwmEventFlag);
        if (pwmEvent) {
            builder.pwmEventStepping(true);
        } else if ("lte".equals(mode) || Boolean.TRUE.equals(enabledOpt)) {
            builder.adaptiveStepSize(true);
        }
        Object tolRaw = adaptive.get("relative_tolerance");
        if (tolRaw != null) {
            builder.relativeTolerance(parseFiniteDouble(tolRaw, "adaptive.relative_tolerance"));
        }
        Object minStepRaw = adaptive.get("min_step") != null ? adaptive.get("min_step") : adaptive.get("dt_min");
        if (minStepRaw != null) {
            builder.minStepWidth(parseFiniteDouble(minStepRaw, "adaptive.min_step"));
        }
        Object maxStepRaw = adaptive.get("max_step") != null ? adaptive.get("max_step") : adaptive.get("dt_max");
        if (maxStepRaw != null) {
            builder.maxStepWidth(parseFiniteDouble(maxStepRaw, "adaptive.max_step"));
        }
    }

    private static void applySemiconductorModel(SimulationConfig.Builder builder, Map<String, Object> args) {
        String model = str(args, "semiconductor_model", "classic_pwl");
        switch (model.toLowerCase(Locale.ROOT)) {
            case "classic_pwl", "classic" -> builder.semiconductorModel(
                    SemiconductorModelKind.CLASSIC_PIECEWISE_LINEAR);
            case "shockley_nr", "shockley" -> builder.semiconductorModel(
                    SemiconductorModelKind.SHOCKLEY_NEWTON_RAPHSON);
            default -> throw new IllegalArgumentException(
                    "semiconductor_model must be classic_pwl | shockley_nr, got: " + model);
        }
    }

    private static void applyThermal(SimulationConfig.Builder builder, Map<String, Object> args) {
        if (!(args.get("thermal") instanceof Map<?, ?> thermal)) {
            return;
        }
        double ambient = optionalDouble(thermal, "ambient_temperature", DEFAULT_AMBIENT_TEMPERATURE);
        builder.enableThermalDomain(true).ambientTemperature(ambient);
        if (!(thermal.get("couplings") instanceof List<?> couplings)) {
            return;
        }
        for (Object item : couplings) {
            builder.thermalCoupling(parseCoupling(asMap(item, "thermal coupling")));
        }
    }

    private static ThermalCoupling parseCoupling(Map<?, ?> coupling) {
        String device = str(coupling, "device", "");
        if (device.isBlank()) {
            throw new IllegalArgumentException("thermal coupling requires a 'device' component name");
        }
        Map<?, ?> modelMap = asMap(coupling.get("model"), "thermal model");
        ThermalRCModel model = parseThermalModel(modelMap, device);
        String kind = str(coupling, "kind", COUPLING_KIND_RESISTOR).toLowerCase(Locale.ROOT);
        return switch (kind) {
            case COUPLING_KIND_RESISTOR -> ThermalCoupling.forResistor(device, model,
                    optionalDouble(coupling, "temperature_coefficient", 0.0));
            case COUPLING_KIND_DIODE -> ThermalCoupling.forDiode(device, model,
                    optionalDouble(coupling, "forward_voltage_slope", 0.0));
            default -> throw new IllegalArgumentException(
                    "thermal coupling kind must be resistor | diode, got: " + kind);
        };
    }

    private static ThermalRCModel parseThermalModel(Map<?, ?> model, String device) {
        double[] rTh = doubleArray(model.get("r_th"), "r_th");
        String kind = str(model, "kind", MODEL_KIND_FOSTER).toLowerCase(Locale.ROOT);
        return switch (kind) {
            case MODEL_KIND_FOSTER -> ThermalRCModel.foster(rTh,
                    doubleArray(model.get("tau"), "tau"), DEFAULT_AMBIENT_TEMPERATURE);
            case MODEL_KIND_CAUER -> ThermalRCModel.cauer(rTh,
                    doubleArray(model.get("c_th"), "c_th"), DEFAULT_AMBIENT_TEMPERATURE);
            default -> throw new IllegalArgumentException(
                    "thermal model kind must be foster | cauer, got: " + kind + " (device " + device + ")");
        };
    }

    private static void applyMagnetic(SimulationConfig.Builder builder, Map<String, Object> args) {
        if (!(args.get("magnetic") instanceof Map<?, ?> magnetic)) {
            return;
        }
        if (!(magnetic.get("networks") instanceof List<?> networks) || networks.isEmpty()) {
            throw new IllegalArgumentException("magnetic.networks must list exactly one network");
        }
        if (networks.size() > 1) {
            throw new IllegalArgumentException(
                    "the engine supports one magnetic network per run, got " + networks.size());
        }
        Map<?, ?> network = asMap(networks.get(0), "magnetic network");
        MagneticNetworkSolver solver = new MagneticNetworkSolver(
                SolverType.SOLVER_BE);
        Map<String, Integer> magNodeIds = new LinkedHashMap<>();
        int[] nextMagNodeId = new int[]{1};
        if (network.get("windings") instanceof List<?> windings) {
            for (Object item : windings) {
                solver.addWinding(parseWinding(asMap(item, "magnetic winding"), magNodeIds, nextMagNodeId));
            }
        }
        if (network.get("branches") instanceof List<?> branches) {
            for (Object item : branches) {
                parseBranch(asMap(item, "magnetic branch"), solver, magNodeIds, nextMagNodeId);
            }
        }
        builder.enableMagneticDomain(true).magneticNetwork(solver);
    }

    private static MagneticNode resolveMagneticNode(
            Object raw, Map<String, Integer> nodeIds, int[] nextId) {
        if (raw == null) {
            return MagneticNode.of(0);
        }
        if (raw instanceof Number num) {
            return MagneticNode.of(num.intValue());
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || "0".equals(text) || "gnd".equalsIgnoreCase(text)
                || "ref".equalsIgnoreCase(text) || "m0".equalsIgnoreCase(text)) {
            return MagneticNode.of(0);
        }
        try {
            return MagneticNode.of(Integer.parseInt(text));
        } catch (NumberFormatException ignored) {
            return MagneticNode.of(nodeIds.computeIfAbsent(text.toLowerCase(Locale.ROOT), k -> {
                while (nodeIds.containsValue(nextId[0])) {
                    nextId[0]++;
                }
                return nextId[0]++;
            }));
        }
    }

    private static MagneticWinding parseWinding(
            Map<?, ?> winding, Map<String, Integer> nodeIds, int[] nextId) {
        String name = str(winding, "name", "");
        if (name.isBlank()) {
            throw new IllegalArgumentException("magnetic winding requires a 'name' (the bound LK_L inductor name)");
        }
        int turns = (int) optionalDouble(winding, "turns", 1.0);
        return new MagneticWinding(name, turns,
                resolveMagneticNode(winding.get("node_a"), nodeIds, nextId),
                resolveMagneticNode(winding.get("node_b"), nodeIds, nextId));
    }

    private static void parseBranch(
            Map<?, ?> branch, MagneticNetworkSolver solver,
            Map<String, Integer> nodeIds, int[] nextId) {
        String name = str(branch, "name", "");
        if (name.isBlank()) {
            throw new IllegalArgumentException("magnetic branch requires a 'name'");
        }
        MagneticNode nodeA = resolveMagneticNode(branch.get("node_a"), nodeIds, nextId);
        MagneticNode nodeB = resolveMagneticNode(branch.get("node_b"), nodeIds, nextId);
        if (branch.get("reluctance") instanceof Number reluctance) {
            solver.addReluctance(name, nodeA, nodeB, ReluctanceBranch.ofReluctance(reluctance.doubleValue()));
            return;
        }
        if (branch.get("air_gap") instanceof Map<?, ?> gap) {
            solver.addReluctance(name, nodeA, nodeB, ReluctanceBranch.ofAirGap(
                    optionalDouble(gap, "length_m", 1e-3),
                    optionalDouble(gap, "cross_section_m2", 1e-4)));
            return;
        }
        if (branch.get("core") instanceof Map<?, ?> core) {
            solver.addReluctance(name, nodeA, nodeB, ReluctanceBranch.ofCore(
                    optionalDouble(core, "length_m", 1e-1),
                    optionalDouble(core, "cross_section_m2", 1e-4),
                    optionalDouble(core, "relative_permeability", 1000.0)));
            return;
        }
        if (branch.get("nonlinear") instanceof Map<?, ?> nonlinear) {
            NonlinearReluctance.CurveKind curve = switch (str(nonlinear, "curve", "tanh")
                    .toUpperCase(Locale.ROOT)) {
                case "FROELICH" -> NonlinearReluctance.CurveKind.FROELICH;
                case "ARCTANGENT" -> NonlinearReluctance.CurveKind.ARCTANGENT;
                case "PIECEWISE_LINEAR", "PWL" -> NonlinearReluctance.CurveKind.PIECEWISE_LINEAR;
                default -> NonlinearReluctance.CurveKind.TANH;
            };
            if (nonlinear.get("ratio") instanceof Number ratio) {
                solver.addNonlinearReluctance(name, nodeA, nodeB, NonlinearReluctance.of(
                        curve, optionalDouble(nonlinear, "permeance", 1e-3),
                        optionalDouble(nonlinear, "saturation_flux", 1e-2), ratio.doubleValue()));
            } else {
                solver.addNonlinearReluctance(name, nodeA, nodeB, NonlinearReluctance.of(
                        curve, optionalDouble(nonlinear, "permeance", 1e-3),
                        optionalDouble(nonlinear, "saturation_flux", 1e-2)));
            }
            return;
        }
        throw new IllegalArgumentException(
                "magnetic branch '" + name + "' needs one of: reluctance | air_gap | core | nonlinear");
    }

    /**
     * Enumerates the recordable channels of a circuit without running it:
     * probe outputs, labeled control taps, net labels, semiconductor loss
     * channels and the multi-domain channels implied by the thermal/magnetic
     * configuration.
     */
    static List<Map<String, Object>> listSignals(Path circuit, Map<String, Object> args)
            throws IOException, CircuitFileParser.CircuitParseException {
        CircuitModel model = new CircuitFileParser().parse(circuit.toFile().getAbsolutePath());
        CircuitNetlist netlist = NetlistBuilder.buildFromCircuitModel(model);
        ControlCalculatorBuilder.ControlCoupling coupling =
                ControlCalculatorBuilder.build(model, netlist);

        List<Map<String, Object>> signals = new ArrayList<>();
        for (String name : coupling.probeSignalNames()) {
            signals.add(signal(name, "probe", "voltmeter/ammeter output"));
        }
        for (ControlCalculatorBuilder.SignalTap tap : coupling.signalTaps()) {
            signals.add(signal(tap.name(), "control_tap", "labeled control block output"));
        }
        if (netlist.getLabelResolver() != null) {
            for (String label : netlist.getLabelResolver().getAllLabels()) {
                signals.add(signal(label, "node_label", "power net label voltage"));
            }
        }
        for (CircuitNetlist.MachineBinding mb : netlist.getMachineBindings()) {
            String mName = mb.name();
            if (mName == null || mName.isBlank()) {
                continue;
            }
            for (String key : machineSignalKeys(mb.type())) {
                signals.add(signal(mName + "." + key, "machine", "electric machine telemetry signal"));
            }
        }

        SemiconductorLossEngine lossEngine = new SemiconductorLossEngine();
        lossEngine.initializeFromNetlist(netlist);
        signals.add(signal(SemiconductorLossEngine.SIGNAL_TOTAL_LOSS, "loss", "total power loss [W]"));
        signals.add(signal(SemiconductorLossEngine.SIGNAL_TOTAL_CONDUCTION, "loss", "total conduction loss [W]"));
        signals.add(signal(SemiconductorLossEngine.SIGNAL_TOTAL_SWITCHING, "loss", "total switching loss [W]"));
        signals.add(signal(SemiconductorLossEngine.SIGNAL_TOTAL_ENERGY, "loss", "cumulative loss energy [J]"));
        for (SemiconductorDeviceLossModel device : lossEngine.getDeviceList()) {
            String name = device.getName();
            signals.add(signal(SemiconductorLossEngine.PREFIX_DEVICE_LOSS + name, "loss",
                    "total loss of " + name + " [W]"));
            signals.add(signal(SemiconductorLossEngine.PREFIX_DEVICE_CONDUCTION + name, "loss",
                    "conduction loss of " + name + " [W]"));
            signals.add(signal(SemiconductorLossEngine.PREFIX_DEVICE_SWITCHING + name, "loss",
                    "switching loss of " + name + " [W]"));
        }

        if (args.get("thermal") instanceof Map<?, ?> thermal
                && thermal.get("couplings") instanceof List<?> couplings) {
            for (Object item : couplings) {
                Map<?, ?> c = asMap(item, "thermal coupling");
                signals.add(signal("Tj_" + str(c, "device", ""), "thermal",
                        "junction temperature of the coupled device [degC]"));
            }
        }
        if (args.get("magnetic") instanceof Map<?, ?> magnetic
                && magnetic.get("networks") instanceof List<?> networks) {
            for (Object item : networks) {
                Map<?, ?> network = asMap(item, "magnetic network");
                if (network.get("windings") instanceof List<?> windings) {
                    for (Object w : windings) {
                        signals.add(signal("Phi_" + str(asMap(w, "winding"), "name", ""), "magnetic",
                                "winding flux [Wb]"));
                    }
                }
            }
        }
        return signals;
    }

    /** Solver name mapping shared with the legacy string-based tool argument. */
    static SolverType solver(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "be", "backward-euler", "0" -> SolverType.SOLVER_BE;
            case "trz", "trapezoidal", "1" -> SolverType.SOLVER_TRZ;
            case "gs", "gear-shichman", "2" -> SolverType.SOLVER_GS;
            case "tr-bdf2", "trbdf2", "3" -> SolverType.SOLVER_TRBDF2;
            default -> throw new IllegalArgumentException("Unknown solver: " + name);
        };
    }

    private static Map<String, Object> signal(String name, String kind, String description) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", name);
        entry.put("kind", kind);
        entry.put("description", description);
        return entry;
    }

    private static Map<?, ?> asMap(Object value, String what) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(what + " must be an object");
        }
        return map;
    }

    private static double[] doubleArray(Object value, String what) {
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException(what + " must be an array of numbers");
        }
        return list.stream().mapToDouble(v -> {
            if (v instanceof Number number) {
                return number.doubleValue();
            }
            throw new IllegalArgumentException(what + " must contain only numbers, got: " + v);
        }).toArray();
    }

    private static String str(Map<?, ?> args, String key, String fallback) {
        Object value = args.get(key);
        return value != null ? String.valueOf(value) : fallback;
    }

    private static double optionalDouble(Map<?, ?> args, String key, double fallback) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Double.parseDouble(text);
        }
        return fallback;
    }
}
