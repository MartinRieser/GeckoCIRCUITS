/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Windowed, event, harmonic, power, and comparison metric computation and
 * declarative pass/fail check evaluation for {@link TestSuiteRunner}.
 */
final class SuiteMetrics {

    private SuiteMetrics() {
    }

    /**
     * Evaluates a single declarative check specification against already computed
     * scenario metrics or directly against the recorded waveform data.
     */
    static Map<String, Object> evaluateCheck(
            Map<String, Object> spec,
            Map<String, Object> existingMetrics,
            Map<String, String> metricKinds,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata) {
        return evaluateCheck(spec, existingMetrics, metricKinds, time, dataMap, metadata, null);
    }

    /**
     * Evaluates a single declarative check specification, optionally reusing cached
     * FFT results across multiple metrics/checks in the same scenario.
     */
    static Map<String, Object> evaluateCheck(
            Map<String, Object> spec,
            Map<String, Object> existingMetrics,
            Map<String, String> metricKinds,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata,
            Map<String, Map<String, Object>> fftCache) {
        String label = metricLabel(spec);
        boolean isPureReference = spec.containsKey("name")
                && !spec.containsKey("signal")
                && !spec.containsKey("metric")
                && !spec.containsKey("t_start")
                && !spec.containsKey("t_end")
                && !spec.containsKey("ref_signal")
                && !spec.containsKey("threshold")
                && !spec.containsKey("scale")
                && !spec.containsKey("key");

        String metric;
        Double measured;
        if (isPureReference && existingMetrics.containsKey(label)) {
            metric = metricKinds.getOrDefault(label, "mean");
            measured = existingMetrics.get(label) instanceof Number n ? n.doubleValue() : null;
        } else {
            metric = str(spec, "metric", "mean").toLowerCase(Locale.ROOT);
            measured = computeMetric(spec, time, dataMap, metadata, fftCache);
        }

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", label);
        row.put("metric", metric);
        if (spec.get("signal") != null) {
            row.put("signal", String.valueOf(spec.get("signal")));
        }

        Double minBound;
        Double maxBound;
        Double targetVal;
        Double tolVal;
        Double tolPctVal;
        try {
            minBound = optFiniteDouble(spec, "min");
            maxBound = optFiniteDouble(spec, "max");
            targetVal = optFiniteDouble(spec, "target");
            tolVal = optFiniteDouble(spec, "tolerance");
            tolPctVal = optFiniteDouble(spec, "tolerance_pct");
        } catch (IllegalArgumentException e) {
            row.put("measured", measured);
            row.put("passed", false);
            row.put("error", e.getMessage());
            return row;
        }
        if (tolVal != null && tolVal < 0.0) {
            row.put("measured", measured);
            row.put("passed", false);
            row.put("error", "tolerance must be >= 0");
            return row;
        }
        if (tolPctVal != null && tolPctVal < 0.0) {
            row.put("measured", measured);
            row.put("passed", false);
            row.put("error", "tolerance_pct must be >= 0");
            return row;
        }

        boolean hasBounds = minBound != null || maxBound != null || targetVal != null;
        boolean hasMustReach = spec.containsKey("must_reach");
        Boolean mustReach = null;
        if (hasMustReach) {
            Object mrRaw = spec.get("must_reach");
            if (!(mrRaw instanceof Boolean b)) {
                row.put("measured", measured);
                row.put("passed", false);
                row.put("error", "must_reach must be a boolean, got: " + mrRaw);
                return row;
            }
            mustReach = b;
            if (!metric.startsWith("time_to_")) {
                row.put("measured", measured);
                row.put("passed", false);
                row.put("error", "must_reach is only valid for time_to_* metrics, got: " + metric);
                return row;
            }
            if (Boolean.FALSE.equals(mustReach) && hasBounds) {
                row.put("measured", measured);
                row.put("passed", false);
                row.put("error", "must_reach=false cannot be combined with min/max/target bounds");
                return row;
            }
        }
        if (!hasBounds && !hasMustReach) {
            row.put("measured", measured);
            row.put("passed", false);
            row.put("error", "Check must specify at least one of 'min', 'max', 'target', or 'must_reach'");
            return row;
        }

        if (measured == null || !Double.isFinite(measured)) {
            boolean validTimeToNoHit = false;
            if (metric.startsWith("time_to_") && Boolean.FALSE.equals(mustReach) && !isPureReference) {
                // Only pass when the signal exists, threshold is finite, and the window has >= 1 finite sample.
                String sig = str(spec, "signal", null);
                Double thr = null;
                try {
                    thr = optFiniteDouble(spec, "threshold");
                } catch (IllegalArgumentException ignored) {
                    thr = null;
                }
                float[] data = sig != null ? dataMap.get(sig.toLowerCase(Locale.ROOT)) : null;
                if (data != null && thr != null && time != null && time.length > 0) {
                    int[] w = findWindowBounds(time, spec);
                    if (w != null) {
                        for (int i = w[0]; i <= w[1] && i < data.length; i++) {
                            if (Float.isFinite(data[i])) {
                                validTimeToNoHit = true;
                                break;
                            }
                        }
                    }
                }
            }
            row.put("measured", null);
            row.put("passed", validTimeToNoHit);
            if (!validTimeToNoHit) {
                row.put("error", metric.startsWith("time_to_")
                        ? "Threshold was not reached or signal/window/threshold was missing"
                        : "Metric or signal not available");
            }
            return row;
        }

        row.put("measured", measured);
        boolean ok = true;
        if (metric.startsWith("time_to_") && Boolean.FALSE.equals(mustReach)) {
            ok = false;
            row.put("error", "Threshold was reached at t=" + measured + " s (must_reach=false)");
        }
        double minMargin = Double.POSITIVE_INFINITY;
        if (minBound != null) {
            row.put("min", minBound);
            minMargin = Math.min(minMargin, measured - minBound);
            if (measured < minBound) ok = false;
        }
        if (maxBound != null) {
            row.put("max", maxBound);
            minMargin = Math.min(minMargin, maxBound - measured);
            if (measured > maxBound) ok = false;
        }
        if (targetVal != null) {
            double tol = tolVal != null ? tolVal
                    : (tolPctVal != null ? Math.abs(targetVal) * (tolPctVal / 100.0) : 0.0);
            row.put("target", targetVal);
            row.put("tolerance", tol);
            minMargin = Math.min(minMargin, tol - Math.abs(measured - targetVal));
            if (Math.abs(measured - targetVal) > tol) ok = false;
        }
        if (Double.isFinite(minMargin)) {
            row.put("margin", minMargin);
        }
        row.put("passed", ok);
        return row;
    }

    /**
     * Computes a named metric over a time window of recorded waveform data or metadata.
     */
    static Double computeMetric(
            Map<String, Object> spec,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata) {
        return computeMetric(spec, time, dataMap, metadata, null);
    }

    /**
     * Computes a named metric over a time window of recorded waveform data or metadata,
     * optionally reusing cached FFT results across metrics sharing the same signal/window/settings.
     */
    static Double computeMetric(
            Map<String, Object> spec,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata,
            Map<String, Map<String, Object>> fftCache) {
        String metric = str(spec, "metric", "mean").toLowerCase(Locale.ROOT);
        if ("metadata".equals(metric)) {
            String key = str(spec, "key", "");
            return metadata.get(key) instanceof Number n ? n.doubleValue() : null;
        }
        String signal = str(spec, "signal", null);
        if (signal == null || signal.isBlank()) {
            return null;
        }
        float[] data = dataMap.get(signal.toLowerCase(Locale.ROOT));
        if (data == null || data.length == 0 || time == null || time.length != data.length) {
            return null;
        }

        int[] bounds = findWindowBounds(time, spec);
        if (bounds == null) {
            return null;
        }
        int i0 = bounds[0];
        int i1 = bounds[1];

        if (metric.startsWith("angle_error_") || metric.startsWith("diff_")
                || "active_power".equals(metric) || "apparent_power".equals(metric)
                || "power_factor".equals(metric) || "ratio".equals(metric)) {
            return computeTwoSignalMetric(metric, spec, data, dataMap, i0, i1);
        }

        if ("thd_pct".equals(metric) || "fundamental_rms".equals(metric)
                || "fundamental_freq_hz".equals(metric) || "iec_61000_3_2_violations".equals(metric)) {
            return computeFftMetric(metric, spec, signal, time, data, i0, i1, fftCache);
        }

        if ("integral".equals(metric)) {
            return computeIntegral(time, data, i0, i1);
        }

        if ("in_range_pct".equals(metric)) {
            return computeInRangePct(spec, time, data, i0, i1);
        }

        if ("count_crossings_ge".equals(metric) || "count_crossings_le".equals(metric)) {
            return computeCrossingCount(metric, spec, data, i0, i1);
        }

        if ("time_to_ge".equals(metric) || "time_to_le".equals(metric)) {
            return computeTimeTo(metric, spec, time, data, i0, i1);
        }

        if ("time_above".equals(metric) || "time_below".equals(metric)) {
            return computeTimeThresholdDuration(metric, spec, time, data, i0, i1);
        }

        if ("settling_time".equals(metric)) {
            return computeSettlingTime(spec, time, data, i0, i1);
        }

        return computeSummaryMetric(metric, data, i0, i1);
    }

    /** Finds inclusive {@code [i0, i1]} indices matching {@code t_start}/{@code t_end}, or {@code null} if empty. */
    static int[] findWindowBounds(double[] time, Map<String, Object> spec) {
        double tStart = num(spec, "t_start", Double.NEGATIVE_INFINITY);
        double tEnd = num(spec, "t_end", Double.POSITIVE_INFINITY);
        int i0 = 0;
        while (i0 < time.length && time[i0] < tStart) i0++;
        int i1 = time.length - 1;
        while (i1 >= i0 && time[i1] > tEnd) i1--;
        return i0 <= i1 ? new int[]{i0, i1} : null;
    }

    private static Double computeTwoSignalMetric(
            String metric, Map<String, Object> spec, float[] data,
            Map<String, float[]> dataMap, int i0, int i1) {
        String refSig = str(spec, "ref_signal", null);
        if (refSig == null || refSig.isBlank()) {
            return null;
        }
        float[] ref = dataMap.get(refSig.toLowerCase(Locale.ROOT));
        if (ref == null || ref.length != data.length) {
            return null;
        }
        double scale = num(spec, "scale", 1.0);
        if ("active_power".equals(metric) || "apparent_power".equals(metric)
                || "power_factor".equals(metric) || "ratio".equals(metric)) {
            double sumA = 0.0;
            double sumB = 0.0;
            double sumAB = 0.0;
            double sumASq = 0.0;
            double sumBSq = 0.0;
            int cnt = 0;
            for (int i = i0; i <= i1; i++) {
                double a = data[i];
                double b = ref[i];
                if (!Double.isFinite(a) || !Double.isFinite(b)) continue;
                sumA += a;
                sumB += b;
                sumAB += a * b;
                sumASq += a * a;
                sumBSq += b * b;
                cnt++;
            }
            if (cnt == 0) return null;
            double meanA = sumA / cnt;
            double meanB = sumB / cnt;
            double meanAB = sumAB / cnt;
            double rmsA = Math.sqrt(sumASq / cnt);
            double rmsB = Math.sqrt(sumBSq / cnt);
            return switch (metric) {
                case "active_power" -> meanAB * scale;
                case "apparent_power" -> rmsA * rmsB * scale;
                case "power_factor" -> (rmsA > 1e-12 && rmsB > 1e-12) ? (meanAB / (rmsA * rmsB)) : null;
                case "ratio" -> Math.abs(meanB) > 1e-12 ? (meanA / meanB) * scale : null;
                default -> null;
            };
        }
        boolean angle = metric.startsWith("angle_error_");
        double sum = 0.0;
        double sumSq = 0.0;
        double absMax = 0.0;
        int cnt = 0;
        for (int i = i0; i <= i1; i++) {
            double a = data[i];
            double b = ref[i];
            if (!Double.isFinite(a) || !Double.isFinite(b)) continue;
            double d = a - scale * b;
            if (angle) {
                d = wrapPi(d) * (180.0 / Math.PI);
            }
            sum += d;
            sumSq += d * d;
            absMax = Math.max(absMax, Math.abs(d));
            cnt++;
        }
        if (cnt == 0) return null;
        return switch (metric) {
            case "angle_error_max_deg", "diff_abs_max" -> absMax;
            case "angle_error_rms_deg", "diff_rms" -> Math.sqrt(sumSq / cnt);
            case "angle_error_mean_deg", "diff_mean" -> sum / cnt;
            default -> null;
        };
    }

    private static Double computeFftMetric(
            String metric, Map<String, Object> spec, String signal,
            double[] time, float[] data, int i0, int i1,
            Map<String, Map<String, Object>> fftCache) {
        int len = (i1 - i0) + 1;
        if (len < 16) {
            return null;
        }
        int requestedN = spec.get("fft_size") instanceof Number n ? n.intValue() : 2048;
        int nFft = FrequencyAnalysis.nearestPow2(Math.max(256, Math.min(16384, requestedN)));
        String window = str(spec, "window", "hann").toLowerCase(Locale.ROOT);
        String standard = "iec_61000_3_2_violations".equals(metric)
                ? "iec61000-3-2" : str(spec, "standard", null);
        if (standard != null) {
            standard = standard.toLowerCase(Locale.ROOT);
        }
        String cacheKey = signal.toLowerCase(Locale.ROOT) + "|" + i0 + "|" + i1 + "|"
                + nFft + "|" + window + "|" + (standard != null ? standard : "");
        Map<String, Object> fft = fftCache != null ? fftCache.get(cacheKey) : null;
        if (fft == null) {
            double[] subT = (i0 == 0 && i1 == time.length - 1) ? time : Arrays.copyOfRange(time, i0, i1 + 1);
            float[] subData = (i0 == 0 && i1 == data.length - 1) ? data : Arrays.copyOfRange(data, i0, i1 + 1);
            fft = FrequencyAnalysis.computeFftMetrics(
                    subT, subData, signal, 0.0, nFft, window, standard);
            if (fftCache != null) {
                fftCache.put(cacheKey, fft);
            }
        }
        return switch (metric) {
            case "thd_pct" -> fft.get("thd_pct") instanceof Number n ? n.doubleValue() : null;
            case "fundamental_rms" -> fft.get("fundamental_rms") instanceof Number n ? n.doubleValue() : null;
            case "fundamental_freq_hz" -> fft.get("fundamental_hz") instanceof Number n ? n.doubleValue() : null;
            case "iec_61000_3_2_violations" -> fft.get("violations") instanceof List<?> v ? (double) v.size() : 0.0;
            default -> null;
        };
    }

    private static Double computeIntegral(double[] time, float[] data, int i0, int i1) {
        double accum = 0.0;
        boolean any = false;
        for (int i = i0; i < i1; i++) {
            double v0 = data[i];
            double v1 = data[i + 1];
            if (!Double.isFinite(v0) || !Double.isFinite(v1)) continue;
            double dtSeg = Math.max(0.0, time[i + 1] - time[i]);
            accum += 0.5 * (v0 + v1) * dtSeg;
            any = true;
        }
        return any ? accum : null;
    }

    private static Double computeInRangePct(
            Map<String, Object> spec, double[] time, float[] data, int i0, int i1) {
        Double low = optFiniteDouble(spec, "low");
        if (low == null) low = optFiniteDouble(spec, "min_val");
        Double high = optFiniteDouble(spec, "high");
        if (high == null) high = optFiniteDouble(spec, "max_val");
        if (low == null && high == null) {
            return null;
        }
        double totalDt = 0.0;
        double inRangeDt = 0.0;
        for (int i = i0; i < i1; i++) {
            double v = data[i];
            if (!Double.isFinite(v)) continue;
            double dtSeg = Math.max(0.0, time[i + 1] - time[i]);
            totalDt += dtSeg;
            boolean okLow = low == null || v >= low;
            boolean okHigh = high == null || v <= high;
            if (okLow && okHigh) {
                inRangeDt += dtSeg;
            }
        }
        return totalDt > 0.0 ? (inRangeDt / totalDt) * 100.0 : null;
    }

    private static Double computeCrossingCount(
            String metric, Map<String, Object> spec, float[] data, int i0, int i1) {
        double threshold = num(spec, "threshold", Double.NaN);
        if (!Double.isFinite(threshold)) return null;
        boolean ge = "count_crossings_ge".equals(metric);
        int crossings = 0;
        double prev = Double.NaN;
        boolean hasPrev = false;
        for (int i = i0; i <= i1; i++) {
            double curr = data[i];
            if (!Double.isFinite(curr)) continue;
            if (hasPrev) {
                if (ge ? (prev < threshold && curr >= threshold) : (prev > threshold && curr <= threshold)) {
                    crossings++;
                }
            }
            prev = curr;
            hasPrev = true;
        }
        return hasPrev ? (double) crossings : null;
    }

    private static Double computeTimeTo(
            String metric, Map<String, Object> spec, double[] time, float[] data, int i0, int i1) {
        double threshold = num(spec, "threshold", Double.NaN);
        if (!Double.isFinite(threshold)) return null;
        boolean ge = "time_to_ge".equals(metric);
        for (int i = i0; i <= i1; i++) {
            double v = data[i];
            if (!Double.isFinite(v)) continue;
            if (ge ? v >= threshold : v <= threshold) {
                return time[i];
            }
        }
        return null;
    }

    private static Double computeTimeThresholdDuration(
            String metric, Map<String, Object> spec, double[] time, float[] data, int i0, int i1) {
        double threshold = num(spec, "threshold", Double.NaN);
        if (!Double.isFinite(threshold)) return null;
        boolean above = "time_above".equals(metric);
        double accum = 0.0;
        boolean anyFinite = false;
        for (int i = i0; i < i1; i++) {
            double v = data[i];
            if (!Double.isFinite(v)) continue;
            anyFinite = true;
            if (above ? v > threshold : v < threshold) {
                accum += Math.max(0.0, time[i + 1] - time[i]);
            }
        }
        return anyFinite ? accum : null;
    }

    private static Double computeSettlingTime(
            Map<String, Object> spec, double[] time, float[] data, int i0, int i1) {
        Double targetOpt = optFiniteDouble(spec, "target");
        Double tolOpt = optFiniteDouble(spec, "tolerance");
        if (targetOpt == null || tolOpt == null || tolOpt < 0.0) return null;
        double target = targetOpt;
        double tol = tolOpt;
        for (int i = i1; i >= i0; i--) {
            double v = data[i];
            if (!Double.isFinite(v) || Math.abs(v - target) > tol) {
                return i < i1 ? time[i + 1] : null;
            }
        }
        return time[i0];
    }

    private static Double computeSummaryMetric(String metric, float[] data, int i0, int i1) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double absMax = 0.0;
        double sum = 0.0;
        double sumSq = 0.0;
        int cnt = 0;
        double first = Double.NaN;
        double last = Double.NaN;
        for (int i = i0; i <= i1; i++) {
            double v = data[i];
            if (!Double.isFinite(v)) continue;
            if (cnt == 0) first = v;
            last = v;
            if (v < min) min = v;
            if (v > max) max = v;
            absMax = Math.max(absMax, Math.abs(v));
            sum += v;
            sumSq += v * v;
            cnt++;
        }
        if (cnt == 0) return null;
        double mean = sum / cnt;
        double rms = Math.sqrt(sumSq / cnt);
        return switch (metric) {
            case "min" -> min;
            case "max" -> max;
            case "abs_max" -> absMax;
            case "mean", "dc_avg" -> mean;
            case "rms" -> rms;
            case "ripple_pp" -> max - min;
            case "ripple_pct" -> Math.abs(mean) > 1e-12 ? ((max - min) / Math.abs(mean)) * 100.0 : null;
            case "crest_factor" -> rms > 1e-12 ? absMax / rms : null;
            case "first" -> first;
            case "last" -> last;
            case "std" -> Math.sqrt(Math.max(0.0, sumSq / cnt - mean * mean));
            default -> throw new IllegalArgumentException("Unsupported test-suite metric: '" + metric + "'");
        };
    }

    /** Wraps an angle in radians to the principal interval {@code [-pi, pi]}. */
    static double wrapPi(double angle) {
        double twoPi = 2.0 * Math.PI;
        double r = angle % twoPi;
        if (r > Math.PI) r -= twoPi;
        if (r < -Math.PI) r += twoPi;
        return r;
    }

    /** Returns the display/map label for a metric or check specification. */
    static String metricLabel(Map<String, Object> spec) {
        if (spec.get("name") instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        String sig = str(spec, "signal", "meta");
        String metric = str(spec, "metric", "mean");
        return sig + "." + metric;
    }

    /** Returns the minimum finite margin across evaluated checks, or {@code null} if none exist. */
    static Double minCheckMargin(List<Map<String, Object>> checks) {
        double min = Double.POSITIVE_INFINITY;
        boolean found = false;
        for (Map<String, Object> c : checks) {
            if (c.get("margin") instanceof Number n && Double.isFinite(n.doubleValue())) {
                min = Math.min(min, n.doubleValue());
                found = true;
            }
        }
        return found ? min : null;
    }

    /** Parses an optional finite double from a number or numeric string; returns {@code null} when absent. */
    static Double optFiniteDouble(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) {
            return null;
        }
        double d;
        if (v instanceof Number n) {
            d = n.doubleValue();
        } else if (v instanceof String s && !s.isBlank()) {
            try {
                d = Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid numeric value for '" + key + "': '" + s + "'", e);
            }
        } else {
            throw new IllegalArgumentException("Expected finite number for '" + key + "', got: " + v);
        }
        if (!Double.isFinite(d)) {
            throw new IllegalArgumentException("Expected finite number for '" + key + "', got: " + v);
        }
        return d;
    }

    /** Returns a string value for {@code key}, falling back to {@code def} when absent. */
    static String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        return v instanceof String s ? s : (v != null ? String.valueOf(v) : def);
    }

    /** Returns a finite double value for {@code key} (accepting numbers or numeric strings), else {@code def}. */
    static double num(Map<String, Object> m, String key, double def) {
        try {
            Double parsed = optFiniteDouble(m, key);
            return parsed != null ? parsed : def;
        } catch (IllegalArgumentException ignored) {
            return def;
        }
    }
}
