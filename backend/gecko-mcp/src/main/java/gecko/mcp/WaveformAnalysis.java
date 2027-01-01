package gecko.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Power-electronics waveform metrics with optional {@code start_time} steady-state
 * slicing and accurate output-load power derivation (measured output current when
 * available, parsed {@code R_LOAD}/{@code R.LOAD} resistance otherwise, defaulting
 * to {@code 4.0} Ω only when neither exists).
 */
final class WaveformAnalysis {

    private static final Pattern ELEMENT_LK_BLOCK =
            Pattern.compile("<ElementLK>(.*?)<\\\\ElementLK>", Pattern.DOTALL);
    private static final Pattern ID_DIALOG =
            Pattern.compile("idStringDialog\\s+(\\S+)");
    private static final Pattern PARAM_FIRST =
            Pattern.compile("parameter\\[\\]\\s+([0-9eE.+-]+)");
    private static final Pattern ELEMENT_TYPE =
            Pattern.compile("typ\\s+(\\d+)");

    private WaveformAnalysis() {
    }

    private static double round(double value, int decimals) {
        return PyFormat.round(value, decimals);
    }

    static Map<String, Object> analyse(SimulationService.ParsedCsv csv, String circuitContent,
                                       List<String> signals, int maxPoints) {
        return analyse(csv, circuitContent, signals, maxPoints, Double.NaN, Map.of());
    }

    static Map<String, Object> analyse(SimulationService.ParsedCsv csv, String circuitContent,
                                       List<String> signals, int maxPoints,
                                       double startTime, Map<String, Object> paramOverrides) {
        return analyse(csv, circuitContent, signals, maxPoints, startTime, Double.NaN, paramOverrides);
    }

    static Map<String, Object> analyse(SimulationService.ParsedCsv csv, String circuitContent,
                                       List<String> signals, int maxPoints,
                                       double startTime, double endTime, Map<String, Object> paramOverrides) {
        Map<String, List<Double>> rawParsed = csv.columns();
        Map<String, Object> result = new LinkedHashMap<>();

        if (csv.rowCount() < 2) {
            result.put("status", "EMPTY_RESULTS");
            result.put("signals", Map.of());
            return result;
        }

        if (Double.isFinite(startTime) && startTime < 0.0) {
            throw new IllegalArgumentException("start_time must be >= 0, got: " + startTime);
        }
        if (Double.isFinite(endTime) && endTime < 0.0) {
            throw new IllegalArgumentException("end_time must be >= 0, got: " + endTime);
        }
        if (Double.isFinite(startTime) && Double.isFinite(endTime) && startTime >= endTime) {
            throw new IllegalArgumentException("start_time (" + startTime
                    + ") must be strictly less than end_time (" + endTime + ").");
        }

        int totalRows = csv.rowCount();
        List<Double> rawTime = rawParsed.get("time");
        boolean hasStartSlice = Double.isFinite(startTime) && startTime >= 0.0
                && rawTime != null && !rawTime.isEmpty();
        boolean hasEndSlice = Double.isFinite(endTime) && endTime > 0.0
                && rawTime != null && !rawTime.isEmpty();
        int sliceStart = 0;
        int sliceEnd = totalRows;
        if (hasStartSlice) {
            for (int i = 0; i < rawTime.size(); i++) {
                if (rawTime.get(i) >= startTime) {
                    sliceStart = i;
                    break;
                }
            }
            if (sliceStart >= totalRows - 1) {
                sliceStart = Math.max(0, totalRows - 2);
            }
        }
        if (hasEndSlice) {
            for (int i = rawTime.size() - 1; i >= sliceStart; i--) {
                if (rawTime.get(i) <= endTime) {
                    sliceEnd = i + 1;
                    break;
                }
            }
            if (sliceEnd <= sliceStart + 1) {
                sliceEnd = Math.min(totalRows, sliceStart + 2);
            }
        }

        Map<String, List<Double>> parsed;
        if (sliceStart > 0 || sliceEnd < totalRows) {
            parsed = new LinkedHashMap<>();
            for (Map.Entry<String, List<Double>> entry : rawParsed.entrySet()) {
                List<Double> col = entry.getValue();
                if (col.size() >= totalRows) {
                    parsed.put(entry.getKey(), col.subList(sliceStart, sliceEnd));
                } else {
                    parsed.put(entry.getKey(), col);
                }
            }
        } else {
            parsed = rawParsed;
        }

        int windowRows = sliceEnd - sliceStart;
        int downsample = Math.max(1, windowRows / Math.max(1, maxPoints));

        List<String> selected = signals != null && !signals.isEmpty() ? signals : csv.header();
        Map<String, List<Double>> filtered = new LinkedHashMap<>();
        for (String name : selected) {
            List<Double> column = parsed.get(name);
            if (column != null) {
                filtered.put(name, decimate(column, downsample));
            }
        }

        Map<String, Object> metrics = new LinkedHashMap<>();
        List<Double> time = parsed.get("time");

        String voutKey = firstOf(parsed, "uOUT", "u_out", "V_out", "v_out", "vout", "Vout", "v_dc", "V_dc");
        if (voutKey != null) {
            List<Double> vData = parsed.get(voutKey);
            int ssStart = hasStartSlice ? 0 : (int) (vData.size() * 0.8);
            List<Double> ssSlice = vData.subList(ssStart, vData.size());
            List<Double> ssTime = (time != null && time.size() >= vData.size())
                    ? time.subList(ssStart, vData.size()) : null;
            if (!ssSlice.isEmpty()) {
                double vMean = trapMean(ssTime, ssSlice);
                double vMin = minOf(ssSlice);
                double vMax = maxOf(ssSlice);
                double ripplePp = vMax - vMin;
                double ripplePct = Math.abs(vMean) > 1e-3 ? ripplePp / Math.abs(vMean) * 100 : 0.0;

                Double rLoad = null;
                Double pOutW = null;
                Double iOutA = null;
                String ioutKey = firstOf(parsed, "iOUT", "i_out", "I_out", "i_load", "I_load", "iout");
                if (ioutKey != null && parsed.get(ioutKey).size() == vData.size()) {
                    List<Double> iSlice = parsed.get(ioutKey).subList(ssStart, vData.size());
                    double iMean = trapMean(ssTime, iSlice);
                    if (Math.abs(iMean) > 1e-6) {
                        iOutA = iMean;
                        pOutW = trapMeanProduct(ssTime, ssSlice, iSlice);
                        rLoad = Math.abs(vMean / iMean);
                    } else {
                        rLoad = resolveLoadResistance(circuitContent, paramOverrides);
                        if (rLoad != null && rLoad > 0) {
                            pOutW = vMean * vMean / rLoad;
                            iOutA = vMean / rLoad;
                        }
                    }
                } else {
                    rLoad = resolveLoadResistance(circuitContent, paramOverrides);
                    if (rLoad != null && rLoad > 0) {
                        pOutW = vMean * vMean / rLoad;
                        iOutA = vMean / rLoad;
                    }
                }

                Map<String, Object> outputVoltage = new LinkedHashMap<>();
                outputVoltage.put("signal_name", voutKey);
                outputVoltage.put("steady_state_dc_volts", round(vMean, 3));
                outputVoltage.put("min_volts", round(vMin, 3));
                outputVoltage.put("max_volts", round(vMax, 3));
                outputVoltage.put("ripple_peak_to_peak_volts", round(ripplePp, 3));
                outputVoltage.put("ripple_percentage", round(ripplePct, 2));
                if (pOutW != null) outputVoltage.put("output_power_watts", round(pOutW, 2));
                if (iOutA != null) outputVoltage.put("output_current_amps", round(iOutA, 2));
                if (rLoad != null) outputVoltage.put("load_resistance_ohms", round(rLoad, 3));
                metrics.put("output_voltage", outputVoltage);
            }
        }

        // Fixed load-step analysis windows (30-48 ms pre-step, 70-98 ms post-step)
        // and 50 V target / 25 -> 12.5 Ohm loads belong specifically to the PFC
        // reference topology; keep them opt-in so unrelated circuits are unaffected.
        String topology = extractTopologyOption(paramOverrides);
        boolean allowHeuristics = Boolean.TRUE.equals(
                paramOverrides != null ? paramOverrides.get("include_topology_heuristics") : null);
        boolean enablePfcHeuristic = allowHeuristics
                || "pfc".equals(topology) || "pfc_reference".equals(topology);
        boolean enableLlcHeuristic = allowHeuristics
                || "llc".equals(topology) || "llc_resonant".equals(topology);

        if (enablePfcHeuristic && voutKey != null && time != null) {
            List<Double> vArr = parsed.get(voutKey);
            List<Double> preT = window(time, time, 0.03, 0.048);
            List<Double> preV = window(time, vArr, 0.03, 0.048);
            List<Double> postT = window(time, time, 0.07, 0.098);
            List<Double> postV = window(time, vArr, 0.07, 0.098);
            if (!preV.isEmpty() && !postV.isEmpty()) {
                double vPreMean = trapMean(preT, preV);
                double vPostMean = trapMean(postT, postV);
                double ripPre = maxOf(preV) - minOf(preV);
                double ripPost = maxOf(postV) - minOf(postV);
                Map<String, Object> dynamicLoad = new LinkedHashMap<>();
                dynamicLoad.put("pre_step_voltage_dc", round(vPreMean, 3));
                dynamicLoad.put("pre_step_power_watts", round(vPreMean * vPreMean / 25.0, 1));
                dynamicLoad.put("pre_step_ripple_pp", round(ripPre, 3));
                dynamicLoad.put("post_step_voltage_dc", round(vPostMean, 3));
                dynamicLoad.put("post_step_power_watts", round(vPostMean * vPostMean / 12.5, 1));
                dynamicLoad.put("post_step_ripple_pp", round(ripPost, 3));
                dynamicLoad.put("load_step_regulation_error_percent",
                        round(Math.abs(vPostMean - 50.0) / 50.0 * 100, 3));
                metrics.put("dynamic_load", dynamicLoad);
            }
        }

        String vnKey = firstOf(parsed, "uN", "Vin", "v_grid", "v_in");
        String inKey = firstOf(parsed, "iN", "iL", "iin", "I_in", "i_in");
        if (vnKey != null && inKey != null) {
            List<Double> vn = parsed.get(vnKey);
            List<Double> inn = parsed.get(inKey);
            // power-factor window: second half of the simulation
            int ssStart = (int) (vn.size() * 0.5);
            List<Double> vSs = vn.subList(ssStart, vn.size());
            List<Double> iSs = inn.subList(ssStart, inn.size());
            List<Double> tSs = (time != null && time.size() >= vn.size())
                    ? time.subList(ssStart, vn.size()) : null;
            if (!vSs.isEmpty() && vSs.size() == iSs.size()) {
                double vRms = trapRms(tSs, vSs);
                double iRms = trapRms(tSs, iSs);
                double pActive = trapMeanProduct(tSs, vSs, iSs);
                double sApparent = vRms * iRms;
                double pf = sApparent > 1e-4 ? pActive / sApparent : 0.0;
                Map<String, Object> acGrid = new LinkedHashMap<>();
                acGrid.put("v_rms", round(vRms, 2));
                acGrid.put("i_rms", round(iRms, 3));
                acGrid.put("active_power_watts", round(pActive, 2));
                acGrid.put("apparent_power_va", round(sApparent, 2));
                acGrid.put("power_factor", round(pf, 3));
                double freqHz = estimateFrequencyHz(tSs, vSs);
                if (Double.isFinite(freqHz) && freqHz > 0.0) {
                    acGrid.put("frequency_hz", round(freqHz, 2));
                }
                metrics.put("ac_grid", acGrid);
            }
        } else if (parsed.containsKey("1") && parsed.containsKey("2")) {
            List<Double> one = parsed.get("1");
            List<Double> two = parsed.get("2");
            List<Double> vn = new ArrayList<>();
            for (int i = 0; i < Math.min(one.size(), two.size()); i++) {
                vn.add(one.get(i) - two.get(i));
            }
            int ssStart = (int) (vn.size() * 0.5);
            if (ssStart < vn.size()) {
                List<Double> vSs = vn.subList(ssStart, vn.size());
                List<Double> tSs = (time != null && time.size() >= vn.size())
                        ? time.subList(ssStart, vn.size()) : null;
                if (!vSs.isEmpty()) {
                    Map<String, Object> acGrid = new LinkedHashMap<>();
                    acGrid.put("v_rms", round(trapRms(tSs, vSs), 2));
                    acGrid.put("peak_voltage", round(maxOf(vSs), 2));
                    double freqHz = estimateFrequencyHz(tSs, vSs);
                    if (Double.isFinite(freqHz) && freqHz > 0.0) {
                        acGrid.put("frequency_hz", round(freqHz, 2));
                    }
                    metrics.put("ac_grid", acGrid);
                }
            }
        }

        if (enableLlcHeuristic && parsed.containsKey("sw") && parsed.containsKey("i_lr")) {
            List<Double> sw = parsed.get("sw");
            List<Double> ilr = parsed.get("i_lr");
            int ssStart = (int) (sw.size() * 0.5);
            List<Double> swSs = sw.subList(ssStart, sw.size());
            List<Double> ilrSs = ilr.subList(ssStart, ilr.size());
            double swMin = swSs.isEmpty() ? 0.0 : minOf(swSs);
            double swMax = swSs.isEmpty() ? 0.0 : maxOf(swSs);
            double ilrPeak = ilrSs.isEmpty() ? 0.0
                    : Math.max(Math.abs(minOf(ilrSs)), Math.abs(maxOf(ilrSs)));
            // ZVS means the switch node swings (near-)full rail: <5 V low level,
            // >350 V high level for a 400 V input design
            boolean zvsOk = swMin < 5.0 && swMax > 350.0;
            Map<String, Object> llc = new LinkedHashMap<>();
            llc.put("zvs_soft_switching_achieved", zvsOk);
            llc.put("switch_node_min_volts", round(swMin, 3));
            llc.put("switch_node_max_volts", round(swMax, 3));
            llc.put("resonant_current_peak_amps", round(ilrPeak, 3));
            llc.put("operating_mode", zvsOk ? "Zero-Voltage Switching (ZVS) Resonance" : "Hard Switching");
            metrics.put("llc_resonant", llc);
        }

        // Generic per-signal statistics over the selected window (entire slice
        // when start_time is supplied, otherwise the steady-state second half).
        Map<String, Object> signalStats = new LinkedHashMap<>();
        for (Map.Entry<String, List<Double>> column : parsed.entrySet()) {
            if ("time".equals(column.getKey())) {
                continue;
            }
            List<Double> values = column.getValue();
            int ssStart = hasStartSlice ? 0 : values.size() / 2;
            List<Double> ss = values.subList(ssStart, values.size());
            List<Double> tSs = (time != null && time.size() >= values.size())
                    ? time.subList(ssStart, values.size()) : null;
            if (ss.isEmpty()) {
                continue;
            }
            double min = minOf(ss);
            double max = maxOf(ss);
            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("min", round(min, 4));
            stat.put("max", round(max, 4));
            stat.put("mean", round(trapMean(tSs, ss), 4));
            stat.put("rms", round(trapRms(tSs, ss), 4));
            stat.put("peak_to_peak", round(max - min, 4));
            signalStats.put(column.getKey(), stat);
        }

        result.put("status", "SUCCESS");
        result.put("total_time_steps", totalRows);
        int returnedPoints = filtered.containsKey("time")
                ? filtered.get("time").size()
                : filtered.values().stream().findFirst().map(List::size).orElse(0);
        result.put("returned_points", returnedPoints);
        if (hasStartSlice && time != null && !time.isEmpty()) {
            result.put("analysis_window_start_s", time.get(0));
            result.put("analysis_window_end_s", time.get(time.size() - 1));
        }
        result.put("metrics", metrics);
        result.put("signal_statistics", signalStats);
        result.put("waveforms", filtered);
        return result;
    }

    private static Double resolveLoadResistance(
            String circuitContent, Map<String, Object> paramOverrides) {
        if (paramOverrides != null && !paramOverrides.isEmpty()) {
            for (Map.Entry<String, Object> e : paramOverrides.entrySet()) {
                String k = e.getKey().toUpperCase(Locale.ROOT);
                if ((k.equals("R_LOAD.RESISTANCE") || k.equals("R.LOAD.RESISTANCE")
                        || k.equals("RLOAD.RESISTANCE") || k.equals("R_LOAD.PARAM0")
                        || k.equals("R.LOAD.PARAM0") || k.equals("RLOAD.PARAM0"))
                        && e.getValue() instanceof Number n && n.doubleValue() > 0) {
                    return n.doubleValue();
                }
            }
        }
        if (circuitContent != null && !circuitContent.isBlank()) {
            Matcher blockMatcher = ELEMENT_LK_BLOCK.matcher(circuitContent);
            while (blockMatcher.find()) {
                String block = blockMatcher.group(1);
                Matcher typeMatcher = ELEMENT_TYPE.matcher(block);
                if (!typeMatcher.find() || !"1".equals(typeMatcher.group(1))) {
                    continue;
                }
                Matcher idMatcher = ID_DIALOG.matcher(block);
                if (!idMatcher.find()) {
                    continue;
                }
                String name = idMatcher.group(1).toUpperCase(Locale.ROOT);
                if (name.equals("R_LOAD") || name.equals("R.LOAD") || name.equals("RLOAD")) {
                    Matcher pMatcher = PARAM_FIRST.matcher(block);
                    if (pMatcher.find()) {
                        try {
                            double val = Double.parseDouble(pMatcher.group(1));
                            if (val > 0) return val;
                        } catch (NumberFormatException ignored) {
                            // fall through to default
                        }
                    }
                }
            }
        }
        return null;
    }

    private static List<Double> decimate(List<Double> values, int step) {
        List<Double> out = new ArrayList<>();
        for (int i = 0; i < values.size(); i += step) {
            out.add(values.get(i));
        }
        return out;
    }

    private static List<Double> window(List<Double> time, List<Double> values,
                                       double from, double to) {
        List<Double> out = new ArrayList<>();
        for (int i = 0; i < Math.min(time.size(), values.size()); i++) {
            double t = time.get(i);
            if (t >= from && t <= to) {
                out.add(values.get(i));
            }
        }
        return out;
    }

    private static String firstOf(Map<String, List<Double>> parsed, String... keys) {
        for (String key : keys) {
            if (parsed.containsKey(key)) {
                return key;
            }
        }
        return null;
    }

    private static String extractTopologyOption(Map<String, Object> paramOverrides) {
        if (paramOverrides == null || paramOverrides.isEmpty()) {
            return "";
        }
        Object raw = paramOverrides.get("topology");
        return raw == null ? "" : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
    }

    private static double trapMean(List<Double> time, List<Double> values) {
        if (time != null && time.size() >= values.size() && values.size() >= 2) {
            double integral = 0.0;
            double duration = 0.0;
            for (int i = 0; i < values.size() - 1; i++) {
                double dt = time.get(i + 1) - time.get(i);
                if (dt > 0.0) {
                    integral += 0.5 * (values.get(i) + values.get(i + 1)) * dt;
                    duration += dt;
                }
            }
            if (duration > 0.0) {
                return integral / duration;
            }
        }
        return sum(values) / values.size();
    }

    private static double sum(List<Double> values) {
        double total = 0;
        for (double value : values) {
            total += value;
        }
        return total;
    }

    private static double trapRms(List<Double> time, List<Double> values) {
        if (time != null && time.size() >= values.size() && values.size() >= 2) {
            double integral = 0.0;
            double duration = 0.0;
            for (int i = 0; i < values.size() - 1; i++) {
                double dt = time.get(i + 1) - time.get(i);
                if (dt > 0.0) {
                    double y0 = values.get(i);
                    double y1 = values.get(i + 1);
                    integral += 0.5 * (y0 * y0 + y1 * y1) * dt;
                    duration += dt;
                }
            }
            if (duration > 0.0) {
                return Math.sqrt(Math.max(0.0, integral / duration));
            }
        }
        return Math.sqrt(Math.max(0.0, sumProducts(values, values) / values.size()));
    }

    private static double trapMeanProduct(List<Double> time, List<Double> a, List<Double> b) {
        int n = Math.min(a.size(), b.size());
        if (time != null && time.size() >= n && n >= 2) {
            double integral = 0.0;
            double duration = 0.0;
            for (int i = 0; i < n - 1; i++) {
                double dt = time.get(i + 1) - time.get(i);
                if (dt > 0.0) {
                    integral += 0.5 * (a.get(i) * b.get(i) + a.get(i + 1) * b.get(i + 1)) * dt;
                    duration += dt;
                }
            }
            if (duration > 0.0) {
                return integral / duration;
            }
        }
        return sumProducts(a, b) / n;
    }

    private static double sumProducts(List<Double> a, List<Double> b) {
        double total = 0;
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            total += a.get(i) * b.get(i);
        }
        return total;
    }

    private static double minOf(List<Double> values) {
        double min = Double.MAX_VALUE;
        for (double value : values) {
            min = Math.min(min, value);
        }
        return min;
    }

    private static double estimateFrequencyHz(List<Double> time, List<Double> values) {
        if (time == null || values == null || values.size() < 4 || time.size() < values.size()) {
            return Double.NaN;
        }
        int n = values.size();
        double mean = trapMean(time, values);
        double firstCross = Double.NaN;
        double lastCross = Double.NaN;
        int crossings = 0;
        for (int i = 1; i < n; i++) {
            double y0 = values.get(i - 1) - mean;
            double y1 = values.get(i) - mean;
            if (!Double.isFinite(y0) || !Double.isFinite(y1)) {
                continue;
            }
            if (y0 <= 0.0 && y1 > 0.0) {
                double t0 = time.get(i - 1);
                double t1 = time.get(i);
                double dt = t1 - t0;
                if (dt > 0.0) {
                    double frac = (-y0) / (y1 - y0);
                    double tCross = t0 + frac * dt;
                    if (crossings == 0) {
                        firstCross = tCross;
                    }
                    lastCross = tCross;
                    crossings++;
                }
            }
        }
        if (crossings >= 2 && lastCross > firstCross) {
            return (crossings - 1) / (lastCross - firstCross);
        }
        return Double.NaN;
    }

    private static double maxOf(List<Double> values) {
        double max = -Double.MAX_VALUE;
        for (double value : values) {
            max = Math.max(max, value);
        }
        return max;
    }
}
