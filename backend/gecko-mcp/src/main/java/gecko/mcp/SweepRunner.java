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

import gecko.core.simulation.SimulationResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Parallel parametric sweep & corner matrix runner executing Cartesian grids of
 * {@code parameter_overrides} across Java virtual threads bounded by a semaphore.
 */
final class SweepRunner {

    private SweepRunner() {
    }

    /**
     * Scales default sweep parallelism to host CPU count, clamped to {@code [2, 8]}.
     */
    static int defaultMaxParallel(int availableProcessors) {
        return Math.min(8, Math.max(2, availableProcessors / 2));
    }

    /**
     * Executes a Cartesian grid of {@code parameter_overrides} in parallel using
     * bounded virtual threads and summarizes tail-window signal metrics per point.
     *
     * @param args sweep specification containing {@code circuit_path}, {@code parameters},
     *             and optional {@code max_parallel}, {@code max_runs}, and simulation options
     * @return summary map with per-point rows, success/failure counts, and {@code best_by_signal}
     * @throws Exception if parallel execution fails unexpectedly
     */
    static Map<String, Object> runSweep(Map<String, Object> args) throws Exception {
        Path path = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        Object rawParams = args.get("parameters");
        if (!(rawParams instanceof Map<?, ?> paramMap) || paramMap.isEmpty()) {
            throw new IllegalArgumentException("parameters must be a non-empty map of 'Comp.param' -> list or {min,max,steps,scale}");
        }

        int maxRuns = args.get("max_runs") instanceof Number n ? Math.max(1, Math.min(256, n.intValue())) : 64;
        int maxParallel = args.get("max_parallel") instanceof Number n
                ? Math.max(1, Math.min(16, n.intValue()))
                : defaultMaxParallel(Runtime.getRuntime().availableProcessors());

        List<String> keys = new ArrayList<>();
        List<List<Double>> valueLists = new ArrayList<>();
        java.util.Set<String> seenKeys = new java.util.LinkedHashSet<>();
        for (Map.Entry<?, ?> entry : paramMap.entrySet()) {
            String key = RunOptions.stripSurroundingQuotes(String.valueOf(entry.getKey()));
            if (!seenKeys.add(key)) {
                throw new IllegalArgumentException(
                        "Duplicate sweep parameter key after normalization: '" + key + "'");
            }
            List<Double> vals = expandAxis(entry.getValue(), key);
            if (vals.isEmpty()) {
                throw new IllegalArgumentException("Sweep axis '" + key + "' produced no values");
            }
            keys.add(key);
            valueLists.add(vals);
        }

        List<Map<String, Object>> grid = new ArrayList<>();
        buildGrid(keys, valueLists, 0, new LinkedHashMap<>(), grid, maxRuns);

        Map<String, Object> baseArgs = new LinkedHashMap<>(args);
        baseArgs.remove("parameters");
        baseArgs.remove("max_runs");
        baseArgs.remove("max_parallel");
        int maxPoints = args.get("max_points") instanceof Number n
                ? Math.max(100, Math.min(2_000_000, n.intValue())) : 50_000;
        baseArgs.remove("max_points");

        Map<String, Object> existingOverrides = new LinkedHashMap<>();
        if (args.get("parameter_overrides") instanceof Map<?, ?> eo) {
            eo.forEach((k, v) -> existingOverrides.put(RunOptions.stripSurroundingQuotes(String.valueOf(k)), v));
        }

        // Fail fast if any swept component does not exist in the circuit
        gecko.core.io.CircuitModel parsedModel = new gecko.core.io.CircuitFileParser().parse(path.toString());

        List<String> warnings = new ArrayList<>();
        // Validate explicit data_logging_interval when supplied; otherwise auto-decimate
        // to prevent OOM on long parallel sweeps (e.g., 5 s at dt = 1 us).
        if (baseArgs.containsKey("data_logging_interval") && baseArgs.get("data_logging_interval") != null) {
            int parsedInterval = parseLoggingInterval(baseArgs.get("data_logging_interval"));
            baseArgs.put("data_logging_interval", parsedInterval);
        } else {
            double effDuration = baseArgs.get("duration") instanceof Number dn && dn.doubleValue() > 0.0
                    ? dn.doubleValue() : parsedModel.getSimulationDuration();
            double effDt = baseArgs.get("dt") instanceof Number dtn && dtn.doubleValue() > 0.0
                    ? dtn.doubleValue() : parsedModel.getTimeStep();
            if (effDuration > 0.0 && effDt > 0.0) {
                long expectedSteps = (long) Math.ceil(effDuration / effDt);
                if (expectedSteps > maxPoints) {
                    int interval = Math.max(1, (int) Math.ceil((double) expectedSteps / maxPoints));
                    baseArgs.put("data_logging_interval", interval);
                    if (interval > 1) {
                        warnings.add("Auto-decimated data_logging_interval=" + interval
                                + " to cap logged rows near max_points=" + maxPoints
                                + "; high-frequency switching peaks/ripple in metrics may be smoothed. "
                                + "Pass explicit data_logging_interval=1 or increase max_points for full resolution.");
                    }
                }
            }
        }
        for (String paramKey : keys) {
            int lastDot = paramKey.lastIndexOf('.');
            if (lastDot > 0) {
                String compName = paramKey.substring(0, lastDot);
                if (CircuitPatcher.findComponent(parsedModel, compName) == null) {
                    int firstDot = paramKey.indexOf('.');
                    String altName = firstDot > 0 ? paramKey.substring(0, firstDot) : compName;
                    if (CircuitPatcher.findComponent(parsedModel, altName) == null) {
                        throw new IllegalArgumentException(
                                "Swept parameter '" + paramKey + "' references unknown component '" + compName + "'");
                    }
                }
            }
        }

        java.util.Set<String> requestedSignals = new java.util.LinkedHashSet<>();
        if (args.get("signals") instanceof List<?> sigList) {
            for (Object s : sigList) {
                requestedSignals.add(String.valueOf(s).toLowerCase(java.util.Locale.ROOT));
            }
        }

        Semaphore sem = new Semaphore(maxParallel);
        List<Map<String, Object>> rows = new ArrayList<>(grid.size());
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Map<String, Object>>> futures = new ArrayList<>(grid.size());
            for (Map<String, Object> combo : grid) {
                futures.add(exec.submit(() -> {
                    sem.acquire();
                    try {
                        Map<String, Object> runArgs = new LinkedHashMap<>(baseArgs);
                        Map<String, Object> overrides = new LinkedHashMap<>(existingOverrides);
                        overrides.putAll(combo);
                        runArgs.put("parameter_overrides", overrides);
                        return executePoint(parsedModel, path, combo, runArgs, requestedSignals);
                    } finally {
                        sem.release();
                    }
                }));
            }
            for (Future<Map<String, Object>> f : futures) {
                rows.add(f.get());
            }
        }

        int succeeded = 0;
        int failed = 0;
        Map<String, Object> bestBySignal = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            if ("COMPLETED".equals(row.get("status"))) {
                succeeded++;
                if (row.get("metrics") instanceof Map<?, ?> m) {
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        String sig = String.valueOf(e.getKey());
                        if (e.getValue() instanceof Map<?, ?> sm && sm.get("rms") instanceof Number rmsN) {
                            double rms = rmsN.doubleValue();
                            @SuppressWarnings("unchecked")
                            Map<String, Object> cur = (Map<String, Object>) bestBySignal.get(sig);
                            if (cur == null || rms > ((Number) cur.get("max_rms")).doubleValue()) {
                                bestBySignal.put(sig, Map.of(
                                        "max_rms", rms,
                                        "parameters", row.get("parameters")));
                            }
                        }
                    }
                }
            } else {
                failed++;
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", failed == 0 ? "COMPLETED" : (succeeded > 0 ? "PARTIAL" : "FAILED"));
        out.put("total_runs", rows.size());
        out.put("succeeded", succeeded);
        out.put("failed", failed);
        out.put("parameters_swept", keys);
        if (baseArgs.get("data_logging_interval") instanceof Number dli) {
            out.put("data_logging_interval", dli.intValue());
        }
        if (!warnings.isEmpty()) {
            out.put("warnings", warnings);
        }
        out.put("rows", rows);
        out.put("best_by_signal", bestBySignal);
        return out;
    }

    private static int parseLoggingInterval(Object raw) {
        double parsed;
        if (raw instanceof Number n) {
            parsed = n.doubleValue();
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                parsed = Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid 'data_logging_interval': '" + s + "' (expected positive integer)", e);
            }
        } else {
            throw new IllegalArgumentException(
                    "Invalid 'data_logging_interval': expected positive integer, got " + raw);
        }
        if (!Double.isFinite(parsed) || parsed < 1.0) {
            throw new IllegalArgumentException(
                    "Invalid 'data_logging_interval': must be >= 1, got " + raw);
        }
        return (int) Math.round(parsed);
    }

    private static Map<String, Object> executePoint(
            gecko.core.io.CircuitModel templateModel,
            Path path, Map<String, Object> combo, Map<String, Object> runArgs,
            java.util.Set<String> requestedSignals) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("parameters", combo);
        try {
            SimulationResult res = RunOptions.runRaw(templateModel, path, runArgs);
            if (!res.isSuccess()) {
                row.put("status", "FAILED");
                row.put("error", res.getErrorMessage());
                return row;
            }
            row.put("status", "COMPLETED");
            row.put("execution_time_ms", res.getExecutionTimeMs());
            row.put("total_steps", res.getTotalTimeSteps());
            double startTime = runArgs.get("start_time") instanceof Number n ? n.doubleValue() : Double.NaN;
            double[] time = res.getTimeArray();
            Map<String, Object> metrics = new LinkedHashMap<>();
            String[] names = res.getSignalNames();
            for (int s = 0; s < names.length; s++) {
                float[] data = res.getSignalData(s);
                if (data == null || data.length == 0 || "0".equals(names[s]) || "/0".equals(names[s])) continue;
                if (!requestedSignals.isEmpty()
                        && !requestedSignals.contains(names[s].toLowerCase(java.util.Locale.ROOT))) continue;
                metrics.put(names[s], summarizeTail(time, data, startTime));
            }
            row.put("metrics", metrics);
            if (!res.getMetadata().isEmpty()) {
                row.put("metadata", new LinkedHashMap<>(res.getMetadata()));
            }
            if (!res.getWarnings().isEmpty()) {
                row.put("warnings", List.copyOf(res.getWarnings()));
            }
            return row;
        } catch (Exception e) {
            row.put("status", "FAILED");
            row.put("error", e.getMessage());
            return row;
        }
    }

    private static Map<String, Object> summarizeTail(double[] time, float[] data, double startTime) {
        int start = data.length >= 4 ? data.length / 2 : 0;
        if (Double.isFinite(startTime) && startTime > 0.0 && time != null && time.length == data.length) {
            for (int i = 0; i < time.length; i++) {
                if (time[i] >= startTime) {
                    start = Math.min(i, Math.max(0, data.length - 2));
                    break;
                }
            }
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double sum = 0;
        double sumSq = 0;
        int cnt = 0;
        for (int i = start; i < data.length; i++) {
            double v = data[i];
            if (!Double.isFinite(v)) continue;
            if (v < min) min = v;
            if (v > max) max = v;
            sum += v;
            sumSq += v * v;
            cnt++;
        }
        if (cnt == 0) return Map.of("dc_avg", 0.0, "rms", 0.0, "ripple_pp", 0.0);
        return Map.of(
                "dc_avg", sum / cnt,
                "rms", Math.sqrt(sumSq / cnt),
                "min", min,
                "max", max,
                "ripple_pp", max - min);
    }

    private static List<Double> expandAxis(Object spec, String key) {
        if (spec instanceof List<?> list) {
            List<Double> out = new ArrayList<>();
            for (Object item : list) {
                out.add(item instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(item)));
            }
            return out;
        }
        if (spec instanceof Map<?, ?> m) {
            double min = toDouble(m.get("min"), key + ".min");
            double max = toDouble(m.get("max"), key + ".max");
            int steps = m.get("steps") instanceof Number n ? Math.max(1, n.intValue()) : 3;
            String scale = m.get("scale") != null ? String.valueOf(m.get("scale")).toLowerCase() : "linear";
            List<Double> out = new ArrayList<>(steps);
            if (steps == 1) {
                out.add(min);
                return out;
            }
            if ("log".equals(scale) && min > 0 && max > 0) {
                double logMin = Math.log10(min);
                double logMax = Math.log10(max);
                for (int i = 0; i < steps; i++) {
                    out.add(Math.pow(10, logMin + (logMax - logMin) * (i / (double) (steps - 1))));
                }
            } else {
                for (int i = 0; i < steps; i++) {
                    out.add(min + (max - min) * (i / (double) (steps - 1)));
                }
            }
            return out;
        }
        throw new IllegalArgumentException("Axis '" + key + "' must be a list of numbers or {min, max, steps, scale}");
    }

    private static void buildGrid(
            List<String> keys,
            List<List<Double>> valueLists,
            int depth,
            Map<String, Object> current,
            List<Map<String, Object>> out,
            int maxRuns) {
        if (out.size() >= maxRuns) return;
        if (depth == keys.size()) {
            out.add(new LinkedHashMap<>(current));
            return;
        }
        String k = keys.get(depth);
        for (Double v : valueLists.get(depth)) {
            current.put(k, v);
            buildGrid(keys, valueLists, depth + 1, current, out, maxRuns);
            if (out.size() >= maxRuns) return;
        }
        current.remove(k);
    }

    private static double toDouble(Object v, String field) {
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s && !s.isBlank()) return Double.parseDouble(s);
        throw new IllegalArgumentException("Missing numeric field '" + field + "'");
    }
}
