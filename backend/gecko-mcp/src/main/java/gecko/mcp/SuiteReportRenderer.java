/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import gecko.core.simulation.SimulationResult;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Report, CSV waveform, sparkline, and figure-link rendering helpers for
 * {@link TestSuiteRunner}.
 */
final class SuiteReportRenderer {

    private static final int MAX_SPARKLINE_POINTS = 120;

    private SuiteReportRenderer() {
    }

    /** Writes recorded waveform columns to a UTF-8 CSV file with proper header escaping. */
    static void writeCsvWaveforms(Path csvPath, String[] names, double[] time, SimulationResult res)
            throws IOException {
        if (csvPath.getParent() != null) {
            Files.createDirectories(csvPath.getParent());
        }
        float[][] cols = new float[names.length][];
        for (int s = 0; s < names.length; s++) {
            cols[s] = res.getSignalData(s);
        }
        try (BufferedWriter w = Files.newBufferedWriter(csvPath, StandardCharsets.UTF_8)) {
            w.write("time");
            for (String n : names) {
                w.write(',');
                w.write(csvCell(n));
            }
            w.newLine();
            for (int i = 0; i < time.length; i++) {
                w.write(Double.toString(time[i]));
                for (int s = 0; s < names.length; s++) {
                    w.write(',');
                    float[] col = cols[s];
                    if (col != null && i < col.length) {
                        w.write(Float.toString(col[i]));
                    }
                }
                w.newLine();
            }
        }
    }

    /** Quotes a CSV cell per RFC 4180 when it contains comma, quote, CR, or LF. */
    static String csvCell(String s) {
        if (s == null) return "";
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    /** Downsamples up to three requested (or first non-ground) signals into compact sparkline traces. */
    static List<TestSuiteRunner.SparklineTrace> captureSparklines(
            String[] names, Map<String, float[]> dataMap, List<String> requested) {
        List<String> targets = new ArrayList<>();
        if (!requested.isEmpty()) {
            targets.addAll(requested);
        } else {
            for (String n : names) {
                if (!"0".equals(n) && !"/0".equals(n)) {
                    targets.add(n);
                    break;
                }
            }
        }
        List<TestSuiteRunner.SparklineTrace> traces = new ArrayList<>(targets.size());
        for (String sig : targets) {
            float[] arr = dataMap.get(sig.toLowerCase(Locale.ROOT));
            if (arr == null || arr.length == 0) {
                continue;
            }
            int outLen = Math.min(arr.length, MAX_SPARKLINE_POINTS);
            double[] ds = new double[outLen];
            if (outLen == arr.length) {
                for (int i = 0; i < outLen; i++) {
                    ds[i] = arr[i];
                }
            } else {
                double step = (double) (arr.length - 1) / (outLen - 1);
                for (int i = 0; i < outLen; i++) {
                    ds[i] = arr[(int) Math.round(i * step)];
                }
            }
            traces.add(new TestSuiteRunner.SparklineTrace(sig, ds));
        }
        return traces;
    }

    /** Renders the Markdown campaign report with optional dashboard and scope figure links. */
    static String renderMarkdownReport(
            String title, Path path, int uniqueCircuits, boolean multiCircuit,
            double effDt, double effDuration, String overallStatus,
            int passed, int failed, int monitored, long wallMs,
            List<TestSuiteRunner.ScenarioOutcome> outcomes,
            String dashboardMdLink, Map<String, String> mdFigureLinks) {
        String circuitLabel = path != null ? path.getFileName().toString()
                : "Multiple circuits (" + uniqueCircuits + ")";
        StringBuilder md = new StringBuilder(4096);
        md.append("# ").append(mdCell(title)).append("\n\n");
        md.append("- **Circuit:** `").append(mdCell(circuitLabel)).append("`\n");
        md.append("- **Generated:** ").append(Instant.now()).append("\n");
        md.append("- **Overall Status:** **").append(overallStatus).append("**\n");
        md.append("- **Summary:** ").append(outcomes.size()).append(" scenarios — ")
                .append(passed).append(" PASS, ").append(failed).append(" FAIL, ")
                .append(monitored).append(" MONITORED (wall time: ")
                .append(String.format(Locale.ROOT, "%.1f s", wallMs / 1000.0)).append(")\n");
        if (Double.isFinite(effDt) && Double.isFinite(effDuration)) {
            md.append("- **Defaults:** `dt=").append(effDt)
                    .append(" s`, `t_end=").append(effDuration).append(" s`\n\n");
        } else {
            md.append("- **Defaults:** per-circuit\n\n");
        }

        if (dashboardMdLink != null) {
            md.append("![Campaign Dashboard](<").append(mdLinkDest(dashboardMdLink)).append(">)\n\n");
        }

        Map<String, List<TestSuiteRunner.ScenarioOutcome>> byCat = groupByCategory(outcomes);
        for (Map.Entry<String, List<TestSuiteRunner.ScenarioOutcome>> entry : byCat.entrySet()) {
            md.append("## ").append(mdCell(entry.getKey())).append("\n\n");
            md.append("| Scenario | Status | Runtime | Overrides | Metrics |\n");
            md.append("|---|---|---:|---|---|\n");
            for (TestSuiteRunner.ScenarioOutcome o : entry.getValue()) {
                String st = o.fidelity() != null ? o.status() + " (" + o.fidelity() + ")" : o.status();
                String scName = multiCircuit && o.circuitPath() != null
                        ? o.name() + " [" + fileNameOrPath(o.circuitPath()) + "]" : o.name();
                md.append("| ").append(mdCell(scName))
                        .append(" | **").append(mdCell(st)).append("**")
                        .append(" | ").append(String.format(Locale.ROOT, "%.1f s", o.executionTimeMs() / 1000.0))
                        .append(" | `").append(mdCell(formatOverrides(o.overrides()))).append("`")
                        .append(" | ").append(mdCell(formatMetricsCompact(o.metrics())))
                        .append(" |\n");
            }
            md.append("\n");
        }

        List<TestSuiteRunner.ScenarioOutcome> withFigs = outcomes.stream()
                .filter(o -> mdFigureLinks.containsKey(o.name())).toList();
        if (!withFigs.isEmpty()) {
            md.append("## Scope Figures\n\n");
            for (TestSuiteRunner.ScenarioOutcome o : withFigs) {
                md.append("### ").append(mdCell(o.name())).append("\n\n");
                md.append("![").append(mdAlt(o.name())).append("](<")
                        .append(mdLinkDest(mdFigureLinks.get(o.name()))).append(">)\n\n");
            }
        }

        List<TestSuiteRunner.ScenarioOutcome> failedList = outcomes.stream()
                .filter(o -> "FAIL".equals(o.status())).toList();
        if (!failedList.isEmpty()) {
            md.append("## Failed Scenarios\n\n");
            for (TestSuiteRunner.ScenarioOutcome o : failedList) {
                md.append("### ").append(mdCell(o.name())).append("\n");
                if (o.error() != null) {
                    md.append("- Error: `").append(mdCell(o.error())).append("`\n");
                }
                for (Map<String, Object> c : o.checks()) {
                    if (!Boolean.TRUE.equals(c.get("passed"))) {
                        md.append("- Check failed: `").append(mdCell(String.valueOf(c.get("name")))).append("` = `")
                                .append(c.get("measured")).append("` (").append(mdCell(String.valueOf(c))).append(")\n");
                    }
                }
                md.append("\n");
            }
        }
        return md.toString();
    }

    /** Renders the self-contained HTML5 campaign report with embedded base64 PNG figures and SVG sparklines. */
    static String renderHtmlReport(
            String title, Path path, int uniqueCircuits, boolean multiCircuit,
            double effDt, double effDuration, String overallStatus,
            int passed, int failed, int monitored, long wallMs,
            List<TestSuiteRunner.ScenarioOutcome> outcomes,
            byte[] dashboardPng) {
        String circuitLabel = path != null ? path.getFileName().toString()
                : "Multiple circuits (" + uniqueCircuits + ")";
        String defaultsLabel = (Double.isFinite(effDt) && Double.isFinite(effDuration))
                ? " · dt=" + effDt + " s · t_end=" + effDuration + " s"
                : " · per-circuit defaults";
        StringBuilder h = new StringBuilder(8192);
        h.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"/>")
                .append("<title>").append(esc(title)).append("</title>")
                .append("<style>")
                .append("*{box-sizing:border-box}body{font-family:-apple-system,Segoe UI,Roboto,sans-serif;color:#1e293b;background:#f8fafc;margin:0;padding:24px}")
                .append(".shell{max-width:1240px;margin:0 auto;display:flex;flex-direction:column;gap:16px}")
                .append("header{background:#0f172a;color:#f8fafc;padding:18px 24px;border-radius:10px;display:flex;justify-content:space-between;align-items:center}")
                .append(".cards{display:grid;grid-template-columns:repeat(5,1fr);gap:12px}")
                .append(".kpi{background:#fff;border:1px solid #e2e8f0;border-radius:8px;padding:12px 16px}.kpi .val{font-size:22px;font-weight:700}")
                .append(".card{background:#fff;border:1px solid #e2e8f0;border-radius:10px;padding:16px 20px;break-inside:avoid}")
                .append(".card img{max-width:100%;height:auto;border:1px solid #e2e8f0;border-radius:6px;margin-top:8px}")
                .append("h1{margin:0;font-size:20px}h2{margin:0 0 10px;font-size:15px;border-bottom:1px solid #e2e8f0;padding-bottom:6px}")
                .append("table{width:100%;border-collapse:collapse;font-size:12px}th,td{padding:6px 8px;border-bottom:1px solid #f1f5f9;text-align:left;vertical-align:top}")
                .append(".mono{font-family:ui-monospace,Consolas,monospace;font-size:11px}")
                .append(".pill{display:inline-block;padding:2px 8px;border-radius:999px;font-weight:600;font-size:11px}")
                .append(".PASS{background:#dcfce7;color:#166534}.FAIL{background:#fee2e2;color:#991b1b}.MONITORED{background:#e0f2fe;color:#075985}")
                .append("@media print{body{background:#fff;padding:0}}")
                .append("</style></head><body><div class=\"shell\">")
                .append("<header><div><h1>").append(esc(title)).append("</h1><div>")
                .append(esc(circuitLabel))
                .append(esc(defaultsLabel))
                .append("</div></div><div><span class=\"pill ").append(esc(overallStatus)).append("\">")
                .append(esc(overallStatus)).append("</span></div></header>");

        h.append("<div class=\"cards\">")
                .append(kpiCard("Total", String.valueOf(outcomes.size())))
                .append(kpiCard("PASS", String.valueOf(passed)))
                .append(kpiCard("FAIL", String.valueOf(failed)))
                .append(kpiCard("MONITORED", String.valueOf(monitored)))
                .append(kpiCard("Wall Time", String.format(Locale.ROOT, "%.1f s", wallMs / 1000.0)))
                .append("</div>");

        if (dashboardPng != null) {
            h.append("<section class=\"card\"><h2>Campaign Dashboard</h2>")
                    .append("<img alt=\"Campaign Dashboard\" src=\"data:image/png;base64,")
                    .append(Base64.getEncoder().encodeToString(dashboardPng)).append("\"/></section>");
        }

        for (Map.Entry<String, List<TestSuiteRunner.ScenarioOutcome>> entry : groupByCategory(outcomes).entrySet()) {
            h.append("<section class=\"card\"><h2>").append(esc(entry.getKey())).append("</h2>")
                    .append("<table><thead><tr><th>Scenario</th><th>Status</th><th>Time</th><th>Overrides</th><th>Metrics</th><th>Sparkline</th></tr></thead><tbody>");
            for (TestSuiteRunner.ScenarioOutcome o : entry.getValue()) {
                String fid = o.fidelity() != null ? " <span class=\"mono\">(" + esc(o.fidelity()) + ")</span>" : "";
                String ckt = multiCircuit && o.circuitPath() != null
                        ? "<div class=\"mono\">" + esc(fileNameOrPath(o.circuitPath())) + "</div>" : "";
                h.append("<tr><td><strong>").append(esc(o.name())).append("</strong>").append(ckt).append("</td>")
                        .append("<td><span class=\"pill ").append(esc(o.status())).append("\">").append(esc(o.status())).append("</span>").append(fid).append("</td>")
                        .append("<td class=\"mono\">").append(String.format(Locale.ROOT, "%.1f s", o.executionTimeMs() / 1000.0)).append("</td>")
                        .append("<td class=\"mono\">").append(esc(formatOverrides(o.overrides()))).append("</td>")
                        .append("<td class=\"mono\">").append(esc(formatMetricsCompact(o.metrics()))).append("</td>")
                        .append("<td>").append(renderSparklinesSvg(o.sparklines())).append("</td></tr>");
            }
            h.append("</tbody></table></section>");
        }

        List<TestSuiteRunner.ScenarioOutcome> withPng = outcomes.stream()
                .filter(o -> o.scopePng() != null).toList();
        if (!withPng.isEmpty()) {
            for (TestSuiteRunner.ScenarioOutcome o : withPng) {
                h.append("<section class=\"card\"><h2>Scope Figure — ").append(esc(o.name())).append("</h2>")
                        .append("<img alt=\"").append(esc(o.name())).append("\" src=\"data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(o.scopePng())).append("\"/></section>");
            }
        }

        List<TestSuiteRunner.ScenarioOutcome> failedList = outcomes.stream()
                .filter(o -> "FAIL".equals(o.status())).toList();
        if (!failedList.isEmpty()) {
            h.append("<section class=\"card\"><h2>Failed Scenarios &amp; Check Details</h2><ul>");
            for (TestSuiteRunner.ScenarioOutcome o : failedList) {
                h.append("<li><strong>").append(esc(o.name())).append("</strong>");
                if (o.error() != null) {
                    h.append(" — Error: <span class=\"mono\">").append(esc(o.error())).append("</span>");
                }
                List<Map<String, Object>> badChecks = o.checks().stream()
                        .filter(c -> !Boolean.TRUE.equals(c.get("passed"))).toList();
                if (!badChecks.isEmpty()) {
                    h.append("<ul>");
                    for (Map<String, Object> c : badChecks) {
                        h.append("<li class=\"mono\">").append(esc(String.valueOf(c.get("name"))))
                                .append(" = ").append(esc(String.valueOf(c.get("measured"))))
                                .append(" (").append(esc(String.valueOf(c))).append(")</li>");
                    }
                    h.append("</ul>");
                }
                h.append("</li>");
            }
            h.append("</ul></section>");
        }
        h.append("</div></body></html>");
        return h.toString();
    }

    /** Decides whether a scenario's oscilloscope PNG figure should be rendered under {@code figScenariosSpec}. */
    static boolean shouldRenderFigure(
            String name, int index, String status, List<?> figurePanels, Object figScenariosSpec) {
        if (figurePanels == null || figurePanels.isEmpty()) {
            return false;
        }
        if (figScenariosSpec instanceof List<?> list) {
            for (Object o : list) {
                if (name.equalsIgnoreCase(String.valueOf(o).trim())) {
                    return true;
                }
            }
            return false;
        }
        String mode = figScenariosSpec instanceof String s && !s.isBlank()
                ? s.trim().toLowerCase(Locale.ROOT) : "first_and_failed";
        return switch (mode) {
            case "all" -> true;
            case "failed" -> "FAIL".equals(status);
            default -> index == 0 || "FAIL".equals(status);
        };
    }

    /** Replaces filesystem-unsafe characters in a scenario name with underscores. */
    static String sanitizeFileName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]+", "_");
    }

    /** Computes a Markdown-friendly path relative to {@code mdPathStr}, falling back to the filename. */
    static String relOrName(String mdPathStr, Path figPath) {
        if (mdPathStr == null) return figPath.getFileName().toString();
        Path mdParent = IpesSupport.resolve(mdPathStr).getParent();
        if (mdParent == null) return figPath.getFileName().toString();
        try {
            return mdParent.relativize(figPath).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return figPath.toString().replace('\\', '/');
        }
    }

    /** Renders inline SVG polylines for up to three sparkline traces. */
    static String renderSparklinesSvg(List<TestSuiteRunner.SparklineTrace> traces) {
        if (traces.isEmpty()) return "";
        String[] colors = {"#2563eb", "#16a34a", "#dc2626"};
        StringBuilder sb = new StringBuilder();
        for (int t = 0; t < traces.size(); t++) {
            double[] vals = traces.get(t).values();
            if (vals.length < 2) continue;
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            boolean anyFinite = false;
            for (double v : vals) {
                if (Double.isFinite(v)) {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                    anyFinite = true;
                }
            }
            if (!anyFinite) {
                continue;
            }
            double span = Math.max(1e-12, max - min);
            sb.append("<svg width=\"120\" height=\"24\" viewBox=\"0 0 120 24\" title=\"")
                    .append(esc(traces.get(t).signal())).append("\"><polyline fill=\"none\" stroke=\"")
                    .append(colors[t % colors.length]).append("\" stroke-width=\"1.2\" points=\"");
            for (int i = 0; i < vals.length; i++) {
                double x = 118.0 * i / (vals.length - 1) + 1.0;
                double v = Double.isFinite(vals[i]) ? vals[i] : min;
                double y = 22.0 - 20.0 * (v - min) / span;
                if (i > 0) sb.append(' ');
                sb.append(String.format(Locale.ROOT, "%.1f,%.1f", x, y));
            }
            sb.append("\"/></svg>");
        }
        return sb.toString();
    }

    /** Groups scenario outcomes by category while preserving encounter order. */
    static Map<String, List<TestSuiteRunner.ScenarioOutcome>> groupByCategory(
            List<TestSuiteRunner.ScenarioOutcome> outcomes) {
        Map<String, List<TestSuiteRunner.ScenarioOutcome>> map = new LinkedHashMap<>();
        for (TestSuiteRunner.ScenarioOutcome o : outcomes) {
            map.computeIfAbsent(o.category(), k -> new ArrayList<>()).add(o);
        }
        return map;
    }

    /** Formats parameter overrides compactly for table cells and figure subtitles. */
    static String formatOverrides(Map<String, Object> ov) {
        if (ov.isEmpty()) return "(nominal)";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : ov.entrySet()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** Formats computed metrics compactly for Markdown/HTML summary tables. */
    static String formatMetricsCompact(Map<String, Object> metrics) {
        if (metrics.isEmpty()) return "—";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : metrics.entrySet()) {
            if (!sb.isEmpty()) sb.append("; ");
            sb.append(e.getKey()).append('=');
            if (e.getValue() instanceof Number n) {
                sb.append(String.format(Locale.ROOT, "%.4g", n.doubleValue()));
            } else {
                sb.append(e.getValue());
            }
        }
        return sb.toString();
    }

    private static String fileNameOrPath(String pathStr) {
        Path fileName = Path.of(pathStr).getFileName();
        return fileName != null ? fileName.toString() : pathStr;
    }

    private static String kpiCard(String label, String val) {
        return "<div class=\"kpi\"><div>" + esc(label) + "</div><div class=\"val\">" + esc(val) + "</div></div>";
    }

    private static String mdCell(String s) {
        if (s == null) return "";
        return s.replace("|", "\\|").replace("\r\n", " ").replace("\r", " ").replace("\n", " ");
    }

    private static String mdAlt(String s) {
        if (s == null) return "";
        return mdCell(s).replace("[", "\\[").replace("]", "\\]");
    }

    private static String mdLinkDest(String path) {
        if (path == null) return "";
        return path.replace("<", "%3C").replace(">", "%3E").replace("\r", "").replace("\n", "");
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
