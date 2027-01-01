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
import java.util.Locale;
import java.util.Map;

/**
 * Declarative engineering specification checker evaluating pass/fail criteria
 * against a single simulation run (DC average, RMS, min, max, ripple pp, THD %,
 * max junction temperature, and total loss metadata).
 */
final class SpecChecker {

    private SpecChecker() {
    }

    /**
     * Evaluates declarative pass/fail engineering specifications against a single simulation run.
     *
     * @param args tool arguments containing {@code circuit_path}, {@code specs}, and simulation options
     * @return report with overall status ({@code PASS}/{@code FAIL}), counts, and per-spec measurements
     */
    static Map<String, Object> checkSpecs(Map<String, Object> args) {
        Path path = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        Object rawSpecs = args.get("specs");
        if (!(rawSpecs instanceof List<?> specs) || specs.isEmpty()) {
            throw new IllegalArgumentException("specs must be a non-empty list of specification objects");
        }

        SimulationResult res = RunOptions.runRaw(path, args);
        if (!res.isSuccess()) {
            throw new IllegalStateException("Simulation failed: " + res.getErrorMessage());
        }

        String[] names = res.getSignalNames();
        double[] time = res.getTimeArray();
        Map<String, float[]> dataMap = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            dataMap.put(names[i].toLowerCase(Locale.ROOT), res.getSignalData(i));
        }

        List<Map<String, Object>> results = new ArrayList<>();
        int passed = 0;
        int failed = 0;

        double startTime = args.get("start_time") instanceof Number n ? n.doubleValue() : Double.NaN;
        for (Object raw : specs) {
            if (!(raw instanceof Map<?, ?> spec)) {
                throw new IllegalArgumentException("Each spec must be an object");
            }
            String metric = spec.get("metric") != null
                    ? String.valueOf(spec.get("metric")).toLowerCase(Locale.ROOT) : "dc_avg";
            String signal = spec.get("signal") != null ? String.valueOf(spec.get("signal")) : null;

            Double measured = measure(metric, signal, time, dataMap, res.getMetadata(), startTime);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("signal", signal);
            row.put("metric", metric);

            if (measured == null || !Double.isFinite(measured)) {
                row.put("passed", false);
                row.put("error", "Metric or signal not available in simulation output");
                failed++;
                results.add(row);
                continue;
            }
            row.put("measured", measured);

            boolean ok = true;
            if (spec.get("min") instanceof Number minN) {
                row.put("min", minN.doubleValue());
                if (measured < minN.doubleValue()) ok = false;
            }
            if (spec.get("max") instanceof Number maxN) {
                row.put("max", maxN.doubleValue());
                if (measured > maxN.doubleValue()) ok = false;
            }
            if (spec.get("target") instanceof Number tgtN) {
                double target = tgtN.doubleValue();
                row.put("target", target);
                double tol = spec.get("tolerance") instanceof Number tN
                        ? tN.doubleValue()
                        : spec.get("tolerance_pct") instanceof Number tpN
                                ? Math.abs(target) * (tpN.doubleValue() / 100.0)
                                : 0.0;
                row.put("tolerance", tol);
                row.put("margin", tol - Math.abs(measured - target));
                if (Math.abs(measured - target) > tol) ok = false;
            }
            row.put("passed", ok);
            if (ok) passed++;
            else failed++;
            results.add(row);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", failed == 0 ? "PASS" : "FAIL");
        out.put("passed_count", passed);
        out.put("failed_count", failed);
        out.put("results", results);
        return out;
    }

    private static Double measure(
            String metric, String signal, double[] time,
            Map<String, float[]> dataMap, Map<String, Object> metadata, double startTime) {
        if ("total_loss_w".equals(metric)) {
            if (signal != null) {
                float[] lossData = dataMap.get(signal.toLowerCase(Locale.ROOT));
                if (lossData != null && lossData.length > 0) {
                    int sIdx = resolveStartIndex(time, lossData.length, startTime);
                    double s = 0.0;
                    int c = 0;
                    for (int i = sIdx; i < lossData.length; i++) {
                        if (Double.isFinite(lossData[i])) {
                            s += lossData[i];
                            c++;
                        }
                    }
                    if (c > 0) {
                        return s / c;
                    }
                }
            }
            Object v = metadata.getOrDefault("total_losses_w", metadata.get("totalLossW"));
            if (v instanceof Number n) {
                return n.doubleValue();
            }
            // Prefer time-averaged cumulative energy (true average power) over instantaneous last-step loss
            Object energy = metadata.get("totalLossEnergy");
            if (energy instanceof Number eNum && time != null && time.length >= 2) {
                double dur = time[time.length - 1] - time[0];
                if (dur > 0.0) {
                    return eNum.doubleValue() / dur;
                }
            }
            Object cond = metadata.get("totalConductionLoss");
            Object sw = metadata.get("totalSwitchingLoss");
            if (cond instanceof Number || sw instanceof Number) {
                double cVal = cond instanceof Number n ? n.doubleValue() : 0.0;
                double sVal = sw instanceof Number n ? n.doubleValue() : 0.0;
                return cVal + sVal;
            }
            return null;
        }
        if ("max_tj_c".equals(metric) && signal == null) {
            Object v = metadata.getOrDefault("maxJunctionTemperature",
                    metadata.getOrDefault("max_junction_temp_c", metadata.get("maxTjC")));
            if (v instanceof Number n) {
                // HeadlessSimulationEngine reports 0.0 when no thermal couplings were configured
                if (metadata.containsKey("maxJunctionTemperature")
                        && !metadata.containsKey("max_junction_temp_c")
                        && !metadata.containsKey("maxTjC")
                        && n.doubleValue() == 0.0) {
                    return null;
                }
                return n.doubleValue();
            }
            return null;
        }
        if (signal == null) return null;
        float[] d = dataMap.get(signal.toLowerCase(Locale.ROOT));
        if (d == null || d.length == 0) return null;

        int start = resolveStartIndex(time, d.length, startTime);
        if ("thd_pct".equals(metric)) {
            double startFrac = d.length > 0 ? (double) start / d.length : 0.5;
            Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                    time, d, signal, startFrac, 2048, "hann", null);
            return fft.get("thd_pct") instanceof Number n ? n.doubleValue() : null;
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double sum = 0;
        double sumSq = 0;
        int cnt = 0;
        for (int i = start; i < d.length; i++) {
            double v = d[i];
            if (!Double.isFinite(v)) continue;
            if (v < min) min = v;
            if (v > max) max = v;
            sum += v;
            sumSq += v * v;
            cnt++;
        }
        if (cnt == 0) return null;
        return switch (metric) {
            case "dc_avg", "mean" -> sum / cnt;
            case "rms" -> Math.sqrt(sumSq / cnt);
            case "min" -> min;
            case "max", "max_tj_c" -> max;
            case "ripple_pp" -> max - min;
            default -> throw new IllegalArgumentException("Unsupported spec metric: " + metric);
        };
    }

    private static int resolveStartIndex(double[] time, int length, double startTime) {
        if (Double.isFinite(startTime) && startTime >= 0.0 && time != null && time.length == length) {
            for (int i = 0; i < time.length; i++) {
                if (time[i] >= startTime) {
                    return Math.min(i, Math.max(0, length - 2));
                }
            }
        }
        return length >= 4 ? length / 2 : 0;
    }
}
