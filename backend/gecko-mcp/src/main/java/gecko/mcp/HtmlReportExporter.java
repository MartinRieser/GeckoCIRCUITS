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

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.io.CircuitModel.ComponentData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Generates a self-contained, printable HTML5 Engineering Report directly from
 * the MCP server, embedding the vector schematic SVG, BOM, optional simulation
 * waveform metrics with inline SVG sparklines, and validation diagnostics.
 */
final class HtmlReportExporter {

    private HtmlReportExporter() {
    }

    /**
     * Generates a self-contained printable HTML5 Engineering Report for a circuit file.
     *
     * @param args tool arguments containing {@code circuit_path}, {@code output_path},
     *             optional {@code include_simulation}, and simulation options
     * @return status map containing output path, byte count, component count, signal count, and diagnostic count
     * @throws IOException                           if reading or writing files fails
     * @throws CircuitFileParser.CircuitParseException if the circuit file is malformed
     */
    static Map<String, Object> exportReport(Map<String, Object> args)
            throws IOException, CircuitFileParser.CircuitParseException {
        Path ipesPath = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(ipesPath)) {
            throw new IllegalArgumentException("Circuit file not found: " + ipesPath);
        }
        String outStr = args.get("output_path") != null ? String.valueOf(args.get("output_path")) : null;
        if (outStr == null || outStr.isBlank()) {
            throw new IllegalArgumentException("output_path is required");
        }
        Path outputPath = IpesSupport.resolve(outStr);
        boolean runSim = !Boolean.FALSE.equals(args.get("include_simulation"));

        CircuitModel model = new CircuitFileParser().parse(ipesPath.toString());
        String svg = SchematicSvgRenderer.renderToSvg(model, ipesPath.getFileName().toString(), "light", 1.0);
        Map<String, Object> validation = CircuitValidator.validate(ipesPath, "lint");

        SimulationService.ParsedCsv csv = null;
        if (runSim) {
            csv = SimulationService.simulateToCsv(ipesPath, args);
        }

        StringBuilder html = new StringBuilder(16_384);
        String title = escape(ipesPath.getFileName().toString());
        html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"/>")
                .append("<title>GeckoCIRCUITS Report — ").append(title).append("</title>")
                .append("<style>")
                .append("*{box-sizing:border-box}body{font-family:-apple-system,Segoe UI,Roboto,sans-serif;color:#1e293b;background:#f8fafc;margin:0;padding:24px}")
                .append(".shell{max-width:1080px;margin:0 auto;display:flex;flex-direction:column;gap:16px}")
                .append("header{background:#0f172a;color:#f8fafc;padding:18px 24px;border-radius:10px;display:flex;justify-content:space-between}")
                .append(".card{background:#fff;border:1px solid #e2e8f0;border-radius:10px;padding:16px 20px;break-inside:avoid}")
                .append("h1{margin:0;font-size:20px}h2{margin:0 0 10px;font-size:15px;border-bottom:1px solid #e2e8f0;padding-bottom:6px}")
                .append("table{width:100%;border-collapse:collapse;font-size:12.5px}th,td{padding:6px 10px;border-bottom:1px solid #f1f5f9;text-align:left}")
                .append(".mono{font-family:ui-monospace,Consolas,monospace}.svg-box svg{max-width:100%;height:auto}")
                .append("@media print{body{background:#fff;padding:0}header{background:#1e293b!important;-webkit-print-color-adjust:exact;print-color-adjust:exact}}")
                .append("</style></head><body><div class=\"shell\">")
                .append("<header><div><h1>GeckoCIRCUITS Engineering Report: ").append(title)
                .append("</h1><div>t_end: ").append(model.getSimulationDuration())
                .append(" s · dt: ").append(model.getTimeStep())
                .append(" s · Solver: ").append(escape(String.valueOf(model.getSolverType())))
                .append("</div></div><div>").append(escape(Instant.now().toString())).append("</div></header>");

        html.append("<section class=\"card\"><h2>Schematic Snapshot</h2><div class=\"svg-box\">")
                .append(svg).append("</div></section>");

        List<ComponentData> allComps = model.getAllComponents();
        html.append("<section class=\"card\"><h2>Bill of Materials (").append(allComps.size())
                .append(" components, ").append(model.getConnections().size()).append(" wires)</h2>")
                .append("<table><thead><tr><th>Component</th><th>Family</th><th>Type</th><th>Parameters</th></tr></thead><tbody>");
        for (ComponentData c : allComps) {
            ComponentCatalog.ComponentDef def = lookupDef(c);
            String typeLabel = def != null ? def.id() : String.valueOf(c.getType());
            html.append("<tr><td><strong>").append(escape(String.valueOf(c.getName()))).append("</strong></td>")
                    .append("<td>").append(escape(String.valueOf(c.getFamily()))).append("</td>")
                    .append("<td>").append(escape(typeLabel)).append("</td>")
                    .append("<td class=\"mono\">").append(escape(summarizeParams(c, def))).append("</td></tr>");
        }
        html.append("</tbody></table></section>");

        int signalCount = 0;
        if (csv != null) {
            List<Double> time = csv.columns().getOrDefault("time", List.of());
            html.append("<section class=\"card\"><h2>Waveform Summary Metrics (").append(time.size())
                    .append(" samples)</h2><table><thead><tr><th>Signal</th><th>Min</th><th>Max</th><th>Mean</th><th>RMS</th><th>Sparkline</th></tr></thead><tbody>");
            for (String sig : csv.header()) {
                if ("time".equalsIgnoreCase(sig) || "0".equals(sig) || "/0".equals(sig)) continue;
                signalCount++;
                List<Double> vals = csv.columns().get(sig);
                double min = Double.POSITIVE_INFINITY;
                double max = Double.NEGATIVE_INFINITY;
                double sum = 0;
                double sumSq = 0;
                int cnt = 0;
                if (vals != null) {
                    for (double v : vals) {
                        if (!Double.isFinite(v)) continue;
                        if (v < min) min = v;
                        if (v > max) max = v;
                        sum += v;
                        sumSq += v * v;
                        cnt++;
                    }
                }
                if (cnt == 0) continue;
                double mean = sum / cnt;
                double rms = Math.sqrt(sumSq / cnt);
                html.append("<tr><td><strong>").append(escape(sig)).append("</strong></td>")
                        .append("<td class=\"mono\">").append(fmt(min)).append("</td>")
                        .append("<td class=\"mono\">").append(fmt(max)).append("</td>")
                        .append("<td class=\"mono\">").append(fmt(mean)).append("</td>")
                        .append("<td class=\"mono\">").append(fmt(rms)).append("</td>")
                        .append("<td>").append(sparkline(vals, min, max)).append("</td></tr>");
            }
            html.append("</tbody></table></section>");
        }

        int diagCount = 0;
        html.append("<section class=\"card\"><h2>Validation Diagnostics</h2>");
        Object issuesObj = validation.containsKey("diagnostics")
                ? validation.get("diagnostics") : validation.get("issues");
        if (issuesObj instanceof List<?> issues && !issues.isEmpty()) {
            diagCount = issues.size();
            html.append("<ul>");
            for (Object issue : issues) {
                html.append("<li>").append(escape(String.valueOf(issue))).append("</li>");
            }
            html.append("</ul>");
        } else {
            html.append("<p>No lint issues detected.</p>");
        }
        html.append("</section></div></body></html>");

        if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
        byte[] bytes = html.toString().getBytes(StandardCharsets.UTF_8);
        Files.write(outputPath, bytes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "SUCCESS");
        result.put("output_path", outputPath.toString());
        result.put("size_bytes", bytes.length);
        result.put("components_count", allComps.size());
        result.put("signals_count", signalCount);
        result.put("diagnostics_count", diagCount);
        return result;
    }

    private static String sparkline(List<Double> vals, double min, double max) {
        if (vals == null || vals.size() < 2) return "";
        int w = 180;
        int h = 36;
        double span = max - min;
        int n = vals.size();
        int buckets = Math.min(w, n);
        StringBuilder pts = new StringBuilder();
        for (int b = 0; b < buckets; b++) {
            int i0 = (int) ((b * (long) n) / buckets);
            int i1 = Math.max(i0 + 1, (int) (((b + 1L) * n) / buckets));
            double bMin = Double.POSITIVE_INFINITY;
            double bMax = Double.NEGATIVE_INFINITY;
            for (int i = i0; i < Math.min(n, i1); i++) {
                double v = vals.get(i);
                if (!Double.isFinite(v)) continue;
                if (v < bMin) bMin = v;
                if (v > bMax) bMax = v;
            }
            if (!Double.isFinite(bMin)) continue;
            double x = (b / (double) Math.max(1, buckets - 1)) * w;
            double yMin = span > 0 ? h - 3 - ((bMin - min) / span) * (h - 6) : h / 2.0;
            double yMax = span > 0 ? h - 3 - ((bMax - min) / span) * (h - 6) : h / 2.0;
            pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", x, yMin));
            if (Math.abs(yMax - yMin) > 0.5) {
                pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", x, yMax));
            }
        }
        return "<svg width=\"" + w + "\" height=\"" + h + "\" viewBox=\"0 0 " + w + " " + h
                + "\"><polyline fill=\"none\" stroke=\"#0284c7\" stroke-width=\"1.4\" points=\""
                + pts.toString().trim() + "\"/></svg>";
    }

    private static ComponentCatalog.ComponentDef lookupDef(ComponentData c) {
        String fam = c.getFamily() != null ? c.getFamily().toUpperCase(Locale.ROOT) : "";
        double[] raw = c.getRawParameters();
        if (("LK".equals(fam) || fam.isEmpty()) && c.getType() == 4 && raw != null && raw.length > 0 && raw[0] == 402.0) {
            ComponentCatalog.ComponentDef ac = ComponentCatalog.get("VOLTAGE_SOURCE_AC");
            if (ac != null) return ac;
        }
        for (ComponentCatalog.ComponentDef def : ComponentCatalog.all().values()) {
            if (def.typeNumber() != c.getType()) continue;
            if ("CONTROL".equals(fam) && "CONTROL".equals(def.domain())) return def;
            if ("THERM".equals(fam) && "THERM".equals(def.domain())) return def;
            if (("LK".equals(fam) || fam.isEmpty()) && "POWER_LK".equals(def.domain())) return def;
        }
        return null;
    }

    private static String summarizeParams(ComponentData c, ComponentCatalog.ComponentDef def) {
        StringBuilder sb = new StringBuilder();
        double[] raw = c.getRawParameters();
        if (def != null && !def.parameters().isEmpty() && raw != null) {
            int shown = 0;
            for (ComponentCatalog.ParameterDef p : def.parameters()) {
                int slot = p.targetSlot();
                if (slot < 0 || slot >= raw.length) continue;
                if (shown > 0) sb.append(", ");
                sb.append(p.name()).append("=").append(fmt(raw[slot]));
                if (!p.unit().isEmpty()) sb.append(" ").append(p.unit());
                if (++shown >= 4) break;
            }
            if (!sb.isEmpty()) return sb.toString();
        }
        if (c.getParameters() == null || c.getParameters().isEmpty()) return "—";
        int shown = 0;
        java.util.List<String> keys = new java.util.ArrayList<>(c.getParameters().keySet());
        keys.sort(String::compareTo);
        for (String key : keys) {
            if (key.startsWith("_")) continue;
            Object val = c.getParameters().get(key);
            if (val instanceof Number n && n.doubleValue() == 0.0 && key.startsWith("param")) continue;
            if (shown > 0) sb.append(", ");
            sb.append(key).append("=").append(val);
            if (++shown >= 4) break;
        }
        return sb.isEmpty() ? "—" : sb.toString();
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4g", v);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
