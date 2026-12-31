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
import gecko.core.io.CircuitModel.ConnectionData;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JDK headless PNG rasterizer for schematics and simulation waveforms so
 * multimodal MCP clients receive native {@code ImageContent} alongside metrics.
 */
final class VisualRenderer {

    private static final Color[] TRACE_COLORS_DARK = {
            new Color(0x38, 0xbd, 0xf8),
            new Color(0x4a, 0xde, 0x80),
            new Color(0xf5, 0x9e, 0x0b),
            new Color(0xc0, 0x84, 0xfc),
            new Color(0xf4, 0x3f, 0x5e),
            new Color(0x06, 0xb6, 0xd4),
    };
    private static final Color[] TRACE_COLORS_LIGHT = {
            new Color(0x02, 0x84, 0xc7),
            new Color(0x16, 0xa3, 0x4a),
            new Color(0xd9, 0x77, 0x06),
            new Color(0x93, 0x33, 0xea),
            new Color(0xe1, 0x1d, 0x48),
            new Color(0x0f, 0x76, 0x6e),
    };

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private VisualRenderer() {
    }

    /**
     * Rasterizes a {@code .ipes} schematic into a PNG image for multimodal MCP inspection.
     *
     * @param ipesPath   source circuit file path
     * @param outputPath optional file path to persist the PNG (may be {@code null})
     * @param theme      color theme ({@code "light"} or {@code "dark"})
     * @param width      image width in pixels (clamped to 400..2400)
     * @param height     image height in pixels (clamped to 300..1800)
     * @return {@link GeckoTools.RichToolResult} bundling JSON metadata and base64 PNG data
     * @throws IOException                           if reading or writing fails
     * @throws CircuitFileParser.CircuitParseException if the circuit file is malformed
     */
    static GeckoTools.RichToolResult renderSchematicPng(
            Path ipesPath, Path outputPath, String theme, int width, int height)
            throws IOException, CircuitFileParser.CircuitParseException {
        boolean dark = "dark".equalsIgnoreCase(theme);
        int imgW = Math.max(400, Math.min(2400, width > 0 ? width : 1024));
        int imgH = Math.max(300, Math.min(1800, height > 0 ? height : 680));
        CircuitModel model = new CircuitFileParser().parse(ipesPath.toString());

        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            enableQuality(g);
            Color bg = dark ? new Color(0x0f, 0x17, 0x2a) : Color.WHITE;
            Color gridColor = dark ? new Color(0x1e, 0x29, 0x3b) : new Color(0xe2, 0xe8, 0xf0);
            Color textMain = dark ? new Color(0xf1, 0xf5, 0xf9) : new Color(0x0f, 0x17, 0x2a);
            Color textDim = dark ? new Color(0x94, 0xa3, 0xb8) : new Color(0x47, 0x55, 0x69);
            Color lkColor = dark ? new Color(0x38, 0xbd, 0xf8) : new Color(0x02, 0x84, 0xc7);
            Color ctrlColor = dark ? new Color(0x4a, 0xde, 0x80) : new Color(0x16, 0xa3, 0x4a);
            Color thermColor = dark ? new Color(0xfb, 0x92, 0x3c) : new Color(0xea, 0x58, 0x0c);

            g.setColor(bg);
            g.fillRect(0, 0, imgW, imgH);

            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;
            for (ComponentData c : model.getAllComponents()) {
                int[] p = c.getPosition();
                if (p != null && p.length >= 2) {
                    minX = Math.min(minX, p[0] - 6);
                    minY = Math.min(minY, p[1] - 4);
                    maxX = Math.max(maxX, p[0] + 6);
                    maxY = Math.max(maxY, p[1] + 5);
                }
            }
            for (ConnectionData w : model.getConnections()) {
                if (w.getPoints() == null) continue;
                for (int[] pt : w.getPoints()) {
                    if (pt != null && pt.length >= 2) {
                        minX = Math.min(minX, pt[0] - 2);
                        minY = Math.min(minY, pt[1] - 2);
                        maxX = Math.max(maxX, pt[0] + 2);
                        maxY = Math.max(maxY, pt[1] + 2);
                    }
                }
            }
            if (minX > maxX) {
                minX = 0;
                minY = 0;
                maxX = 40;
                maxY = 24;
            }

            double pad = 52.0;
            double spanX = Math.max(1, maxX - minX);
            double spanY = Math.max(1, maxY - minY);
            double scale = Math.min((imgW - 2 * pad) / spanX, (imgH - 2 * pad - 24) / spanY);
            double offX = pad + ((imgW - 2 * pad) - spanX * scale) / 2.0;
            double offY = pad + 24 + ((imgH - 2 * pad - 24) - spanY * scale) / 2.0;

            // Subtle grid dots
            g.setColor(gridColor);
            int step = Math.max(1, (int) Math.ceil(18.0 / Math.max(0.5, scale)));
            for (int gx = minX; gx <= maxX; gx += step) {
                int sx = (int) Math.round(offX + (gx - minX) * scale);
                for (int gy = minY; gy <= maxY; gy += step) {
                    int sy = (int) Math.round(offY + (gy - minY) * scale);
                    g.fillRect(sx, sy, 2, 2);
                }
            }

            // Domain separator when both power/thermal and control stages exist
            if (!model.getCircuitComponents().isEmpty() && !model.getControlComponents().isEmpty()) {
                int maxPowerGy = Integer.MIN_VALUE;
                for (ComponentData c : model.getCircuitComponents()) {
                    int[] p = c.getPosition();
                    if (p != null && p.length >= 2) maxPowerGy = Math.max(maxPowerGy, p[1] + 2);
                }
                for (ComponentData c : model.getThermalComponents()) {
                    int[] p = c.getPosition();
                    if (p != null && p.length >= 2) maxPowerGy = Math.max(maxPowerGy, p[1] + 2);
                }
                int minCtrlGy = Integer.MAX_VALUE;
                for (ComponentData c : model.getControlComponents()) {
                    int[] p = c.getPosition();
                    if (p != null && p.length >= 2) minCtrlGy = Math.min(minCtrlGy, p[1] - 2);
                }
                if (maxPowerGy < minCtrlGy && minCtrlGy < Integer.MAX_VALUE) {
                    int sepY = (int) Math.round(offY + ((maxPowerGy + minCtrlGy) * 0.5 - minY) * scale);
                    g.setColor(textDim);
                    g.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                            10f, new float[]{6f, 4f}, 0f));
                    g.drawLine((int) (pad * 0.6), sepY, imgW - (int) (pad * 0.6), sepY);
                    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
                    g.drawString("POWER STAGE", (int) (pad * 0.6), sepY - 6);
                    g.setColor(ctrlColor);
                    g.drawString("CONTROL & MODULATION", (int) (pad * 0.6), sepY + 13);
                }
            }

            // Orthogonalized wires + per-net direction bitmask for true T-junction dots + deduplicated net badges
            Map<String, Map<String, Integer>> dirMaskByNet = new HashMap<>();
            java.util.Set<String> renderedBadges = new java.util.HashSet<>();
            recordPngPinDirs(model.getAllComponents(), dirMaskByNet);
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Color badgeBg = dark ? new Color(0x0f, 0x17, 0x2a) : Color.WHITE;
            Color badgeBorder = dark ? new Color(0x47, 0x55, 0x69) : new Color(0x94, 0xa3, 0xb8);
            int unlabeledIdx = 0;

            for (ConnectionData w : model.getConnections()) {
                List<int[]> ortho = orthogonalizePngPoints(w.getPoints());
                if (ortho.size() < 2) continue;
                String wt = w.getType() != null ? w.getType().toUpperCase(Locale.ROOT) : "LK";
                Color wc = wt.contains("CONTROL") ? ctrlColor : wt.contains("THERM") ? thermColor : lkColor;
                g.setColor(wc);
                g.setStroke(wt.contains("THERM")
                        ? new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{4f, 3f}, 0f)
                        : new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int i = 0; i < ortho.size() - 1; i++) {
                    int x1 = (int) Math.round(offX + (ortho.get(i)[0] - minX) * scale);
                    int y1 = (int) Math.round(offY + (ortho.get(i)[1] - minY) * scale);
                    int x2 = (int) Math.round(offX + (ortho.get(i + 1)[0] - minX) * scale);
                    int y2 = (int) Math.round(offY + (ortho.get(i + 1)[1] - minY) * scale);
                    g.drawLine(x1, y1, x2, y2);
                }

                String rawLabel = w.getLabel();
                String clean = (rawLabel != null && !rawLabel.isBlank())
                        ? (rawLabel.startsWith("/") ? rawLabel.substring(1) : rawLabel) : "";
                String netKey = (!clean.isBlank() && !clean.equalsIgnoreCase("NIX_NIX_NIX"))
                        ? (wt + ":" + clean) : (wt + ":__u" + (unlabeledIdx++));
                recordPngSegmentDirs(ortho, dirMaskByNet.computeIfAbsent(netKey, k -> new HashMap<>()));

                if (!clean.isBlank() && !clean.equalsIgnoreCase("NIX_NIX_NIX")
                        && renderedBadges.add(wt + ":" + clean)) {
                    double[] anchor = findPngBadgeAnchor(ortho, minX, minY, scale, offX, offY);
                    g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
                    FontMetrics fm = g.getFontMetrics();
                    int bw = Math.max(22, fm.stringWidth(clean) + 10);
                    int bh = 14;
                    int bx = (int) Math.round(anchor[0] - bw / 2.0);
                    int by = (int) Math.round(anchor[1] - bh / 2.0);
                    g.setColor(badgeBg);
                    g.fillRoundRect(bx, by, bw, bh, 4, 4);
                    g.setStroke(new BasicStroke(1.0f));
                    g.setColor(badgeBorder);
                    g.drawRoundRect(bx, by, bw, bh, 4, 4);
                    g.setColor(wc);
                    g.drawString(clean, bx + (bw - fm.stringWidth(clean)) / 2, by + bh - 3);
                }
            }

            // Junction dots only where >= 3 orthogonal directions of the SAME net meet
            java.util.Set<String> junctionPts = new java.util.HashSet<>();
            for (Map<String, Integer> perNet : dirMaskByNet.values()) {
                for (Map.Entry<String, Integer> e : perNet.entrySet()) {
                    if (Integer.bitCount(e.getValue()) >= 3) {
                        junctionPts.add(e.getKey());
                    }
                }
            }
            g.setColor(textMain);
            for (String ptKey : junctionPts) {
                String[] parts = ptKey.split(",");
                int jx = (int) Math.round(offX + (Integer.parseInt(parts[0]) - minX) * scale);
                int jy = (int) Math.round(offY + (Integer.parseInt(parts[1]) - minY) * scale);
                g.fillOval(jx - 4, jy - 4, 8, 8);
            }

            // Schematic component symbols with orientation-aware labels
            double symS = Math.max(0.65, Math.min(1.25, scale / 22.0));
            for (ComponentData c : model.getAllComponents()) {
                drawPngComponent(g, c, minX, minY, scale, offX, offY, symS, bg, textMain, textDim, lkColor, ctrlColor, thermColor);
            }

            // Header bar
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(textMain);
            g.drawString("GeckoCIRCUITS — " + ipesPath.getFileName(), 16, 26);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            g.setColor(textDim);
            g.drawString(model.getAllComponents().size() + " components, " + model.getConnections().size() + " wires", 16, 42);
        } finally {
            g.dispose();
        }

        byte[] png = encodePng(img);
        if (outputPath != null) {
            if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
            Files.write(outputPath, png);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("status", "SUCCESS");
        meta.put("circuit_file", ipesPath.toString());
        if (outputPath != null) meta.put("output_path", outputPath.toString());
        meta.put("width", imgW);
        meta.put("height", imgH);
        meta.put("theme", dark ? "dark" : "light");
        meta.put("components_rendered", model.getAllComponents().size());
        meta.put("wires_rendered", model.getConnections().size());
        meta.put("bytes", png.length);
        return new GeckoTools.RichToolResult(meta, Base64.getEncoder().encodeToString(png), "image/png");
    }

    /**
     * Runs a headless simulation and plots selected signals into a stacked or overlay PNG image.
     *
     * @param ipesPath source circuit file path
     * @param args     simulation and layout options ({@code signals}, {@code layout}, {@code theme}, {@code width}, {@code height}, {@code parameter_overrides})
     * @return {@link GeckoTools.RichToolResult} bundling metrics JSON metadata and base64 PNG data
     * @throws IOException if saving the optional {@code output_path} fails
     */
    /** Styled waveform trace for multi-panel oscilloscope rendering. */
    record SeriesSpec(String label, double[] time, double[] values, float[] floatValues, Color color,
                      float strokeWidth, boolean wrapDeg, boolean dashed) {
        SeriesSpec(String label, double[] time, double[] values, Color color,
                   float strokeWidth, boolean wrapDeg, boolean dashed) {
            this(label, time, values, null, color, strokeWidth, wrapDeg, dashed);
        }

        int sampleCount() {
            int vLen = floatValues != null ? floatValues.length : (values != null ? values.length : 0);
            return Math.min(time.length, vLen);
        }

        double valueAt(int index) {
            return floatValues != null ? floatValues[index] : values[index];
        }
    }

    /** Dashed horizontal reference line rendered across a panel. */
    record HLineSpec(String label, double y, Color color) {}

    /** One stacked subplot inside a multi-panel oscilloscope PNG. */
    record PanelSpec(String title, String yLabel, double tStart, double tEnd,
                     List<SeriesSpec> series, List<HLineSpec> hlines,
                     Double yMin, Double yMax, String note) {}

    /** Compact scenario summary consumed by the campaign dashboard renderer. */
    record DashboardScenario(String name, String status, long executionTimeMs,
                             Map<String, Object> metrics) {}

    static GeckoTools.RichToolResult renderWaveformsPng(Path ipesPath, Map<String, Object> args) throws IOException {
        if (args.get("panels") instanceof List<?> panelList && !panelList.isEmpty()) {
            return renderMultiPanelFromSim(ipesPath, args, panelList);
        }
        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(ipesPath, args);
        boolean dark = "dark".equalsIgnoreCase(args.get("theme") != null ? String.valueOf(args.get("theme")) : "dark");
        int imgW = args.get("width") instanceof Number n ? Math.max(480, Math.min(2400, n.intValue())) : 1024;
        int imgH = args.get("height") instanceof Number n ? Math.max(320, Math.min(1800, n.intValue())) : 620;
        String layout = args.get("layout") != null ? String.valueOf(args.get("layout")).toLowerCase(Locale.ROOT) : "stacked";

        List<Double> rawTime = csv.columns().getOrDefault("time", List.of());
        List<String> missingSignals = new ArrayList<>();
        List<String> selected = selectSignals(csv.header(), args.get("signals"), missingSignals);
        if (selected.isEmpty() || rawTime.isEmpty()) {
            throw new IllegalStateException("No plottable signals produced by simulation.");
        }
        double reqStart = args.get("start_time") instanceof Number n ? n.doubleValue() : Double.NaN;
        double reqEnd = args.get("end_time") instanceof Number n ? n.doubleValue() : Double.NaN;
        int sliceStart = 0;
        int sliceEnd = rawTime.size();
        if (Double.isFinite(reqStart) && reqStart > 0.0) {
            for (int i = 0; i < rawTime.size(); i++) {
                if (rawTime.get(i) >= reqStart) {
                    sliceStart = i;
                    break;
                }
            }
            if (sliceStart >= rawTime.size() - 1) sliceStart = Math.max(0, rawTime.size() - 2);
        }
        if (Double.isFinite(reqEnd) && reqEnd > 0.0) {
            for (int i = rawTime.size() - 1; i >= sliceStart; i--) {
                if (rawTime.get(i) <= reqEnd) {
                    sliceEnd = i + 1;
                    break;
                }
            }
            if (sliceEnd <= sliceStart + 1) sliceEnd = Math.min(rawTime.size(), sliceStart + 2);
        }
        List<Double> time = (sliceStart > 0 || sliceEnd < rawTime.size())
                ? rawTime.subList(sliceStart, sliceEnd) : rawTime;
        Map<String, List<Double>> plottedCols = new LinkedHashMap<>();
        for (String sig : selected) {
            List<Double> col = csv.columns().get(sig);
            if (col == null) continue;
            plottedCols.put(sig, (sliceStart > 0 || sliceEnd < col.size()) && col.size() >= sliceEnd
                    ? col.subList(sliceStart, sliceEnd) : col);
        }

        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        Map<String, Object> signalStats = new LinkedHashMap<>();
        try {
            enableQuality(g);
            Color bg = dark ? new Color(0x0f, 0x17, 0x2a) : Color.WHITE;
            Color plotBg = dark ? new Color(0x08, 0x0d, 0x1a) : new Color(0xf8, 0xfa, 0xfc);
            Color grid = dark ? new Color(0x1e, 0x29, 0x3b) : new Color(0xe2, 0xe8, 0xf0);
            Color textMain = dark ? new Color(0xf1, 0xf5, 0xf9) : new Color(0x0f, 0x17, 0x2a);
            Color textDim = dark ? new Color(0x94, 0xa3, 0xb8) : new Color(0x47, 0x55, 0x69);
            Color[] palette = dark ? TRACE_COLORS_DARK : TRACE_COLORS_LIGHT;

            g.setColor(bg);
            g.fillRect(0, 0, imgW, imgH);

            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(textMain);
            g.drawString("Waveforms — " + ipesPath.getFileName(), 16, 24);

            int padL = 74;
            int padR = 20;
            int padT = 40;
            int padB = 34;
            int plotW = imgW - padL - padR;
            int totalH = imgH - padT - padB;
            double t0 = time.get(0);
            double t1 = time.get(time.size() - 1);
            double tSpan = Math.max(1e-18, t1 - t0);

            if ("overlay".equals(layout)) {
                double minY = Double.POSITIVE_INFINITY;
                double maxY = Double.NEGATIVE_INFINITY;
                for (String sig : selected) {
                    List<Double> vals = plottedCols.get(sig);
                    if (vals == null) continue;
                    for (double v : vals) {
                        if (Double.isFinite(v)) {
                            if (v < minY) minY = v;
                            if (v > maxY) maxY = v;
                        }
                    }
                }
                if (!Double.isFinite(minY)) {
                    minY = -1;
                    maxY = 1;
                }
                double padY = (maxY - minY) > 0 ? (maxY - minY) * 0.08 : 1.0;
                minY -= padY;
                maxY += padY;
                drawPlotFrame(g, plotBg, grid, textDim, padL, padT, plotW, totalH, minY, maxY, null);
                for (int s = 0; s < selected.size(); s++) {
                    String sig = selected.get(s);
                    List<Double> vals = plottedCols.get(sig);
                    Color c = palette[s % palette.length];
                    signalStats.put(sig, computeStats(vals));
                    drawTrace(g, time, vals, t0, tSpan, padL, padT, plotW, totalH, minY, maxY, c);
                    g.setColor(c);
                    g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
                    g.drawString(sig, padL + 8 + s * 110, padT - 6);
                }
            } else {
                int gap = 12;
                int laneH = Math.max(40, (totalH - gap * (selected.size() - 1)) / selected.size());
                for (int s = 0; s < selected.size(); s++) {
                    String sig = selected.get(s);
                    List<Double> vals = plottedCols.get(sig);
                    Map<String, Object> st = computeStats(vals);
                    signalStats.put(sig, st);
                    double minY = (Double) st.get("min");
                    double maxY = (Double) st.get("max");
                    double padY = (maxY - minY) > 0 ? (maxY - minY) * 0.1 : 1.0;
                    minY -= padY;
                    maxY += padY;
                    int yTop = padT + s * (laneH + gap);
                    Color c = palette[s % palette.length];
                    drawPlotFrame(g, plotBg, grid, textDim, padL, yTop, plotW, laneH, minY, maxY, sig);
                    drawTrace(g, time, vals, t0, tSpan, padL, yTop, plotW, laneH, minY, maxY, c);
                }
            }

            // Time axis labels
            g.setColor(textDim);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
            g.drawString(formatCompact(t0) + "s", padL, imgH - 12);
            String tEndLbl = formatCompact(t1) + "s";
            g.drawString(tEndLbl, padL + plotW - g.getFontMetrics().stringWidth(tEndLbl), imgH - 12);
        } finally {
            g.dispose();
        }

        byte[] png = encodePng(img);
        Path outputPath = args.get("output_path") != null ? IpesSupport.resolve(String.valueOf(args.get("output_path"))) : null;
        if (outputPath != null) {
            if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
            Files.write(outputPath, png);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("status", "SUCCESS");
        meta.put("circuit_file", ipesPath.toString());
        if (outputPath != null) meta.put("output_path", outputPath.toString());
        meta.put("layout", layout);
        meta.put("signals", selected);
        if (!missingSignals.isEmpty()) meta.put("missing_signals", missingSignals);
        meta.put("stats", signalStats);
        meta.put("total_samples", time.size());
        meta.put("bytes", png.length);
        return new GeckoTools.RichToolResult(meta, Base64.getEncoder().encodeToString(png), "image/png");
    }

    private static final int MAX_MULTI_PANELS = 12;

    private static GeckoTools.RichToolResult renderMultiPanelFromSim(
            Path ipesPath, Map<String, Object> args, List<?> rawPanels) throws IOException {
        if (rawPanels.size() > MAX_MULTI_PANELS) {
            throw new IllegalArgumentException(
                    "Too many panels: " + rawPanels.size() + " (max " + MAX_MULTI_PANELS + ")");
        }
        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(ipesPath, args);
        List<Double> rawTime = csv.columns().getOrDefault("time", List.of());
        if (rawTime.isEmpty()) {
            throw new IllegalStateException("No samples produced by simulation.");
        }
        double[] time = toDoubleArray(rawTime);
        Map<String, double[]> cols = new LinkedHashMap<>();
        for (Map.Entry<String, List<Double>> e : csv.columns().entrySet()) {
            if (!"time".equalsIgnoreCase(e.getKey())) {
                cols.put(e.getKey().toLowerCase(Locale.ROOT), toDoubleArray(e.getValue()));
            }
        }
        boolean dark = "dark".equalsIgnoreCase(args.get("theme") != null ? String.valueOf(args.get("theme")) : "dark");
        int imgW = args.get("width") instanceof Number n ? Math.max(600, Math.min(2400, n.intValue())) : 1440;
        int imgH = args.get("height") instanceof Number n
                ? Math.max(360, Math.min(2200, n.intValue()))
                : Math.max(360, Math.min(2200, 220 * rawPanels.size() + 80));
        String title = args.get("title") instanceof String s && !s.isBlank()
                ? s.trim() : "Waveforms — " + ipesPath.getFileName();
        String subtitle = args.get("subtitle") instanceof String s ? s.trim()
                : String.format(Locale.ROOT, "%d samples · t = [%.4g, %.4g] s", time.length, time[0], time[time.length - 1]);

        List<String> missingSignals = new ArrayList<>();
        List<PanelSpec> panels = buildPanelsFromSpecs(rawPanels, time, cols, dark, missingSignals);
        boolean anySeries = panels.stream().anyMatch(p -> !p.series().isEmpty());
        if (panels.isEmpty() || !anySeries) {
            throw new IllegalArgumentException("No plottable series could be constructed from 'panels' specification."
                    + (missingSignals.isEmpty() ? "" : " Missing signals: " + missingSignals));
        }
        byte[] png = renderMultiPanelPng(title, subtitle, panels, dark, imgW, imgH);

        Path outputPath = args.get("output_path") != null
                ? IpesSupport.resolve(String.valueOf(args.get("output_path"))) : null;
        if (outputPath != null) {
            if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
            Files.write(outputPath, png);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("status", "SUCCESS");
        meta.put("circuit_file", ipesPath.toString());
        if (outputPath != null) meta.put("output_path", outputPath.toString());
        meta.put("layout", "multi_panel");
        meta.put("panels_rendered", panels.size());
        if (!missingSignals.isEmpty()) meta.put("missing_signals", missingSignals);
        meta.put("width", imgW);
        meta.put("height", imgH);
        meta.put("theme", dark ? "dark" : "light");
        meta.put("total_samples", time.length);
        meta.put("bytes", png.length);
        return new GeckoTools.RichToolResult(meta, Base64.getEncoder().encodeToString(png), "image/png");
    }

    /** Builds panel specs from JSON definitions against live signal arrays. */
    static List<PanelSpec> buildPanelsFromSpecs(
            List<?> rawPanels, double[] time, Map<String, double[]> cols, boolean dark) {
        return buildPanelsFromSpecs(rawPanels, time, cols, dark, null);
    }

    static List<PanelSpec> buildPanelsFromSpecs(
            List<?> rawPanels, double[] time, Map<String, double[]> cols, boolean dark,
            List<String> missingSignals) {
        return buildPanelsInternal(rawPanels, time, dark, missingSignals,
                (sm, defaultCol) -> evaluateSeriesFromData(sm, time, cols, defaultCol));
    }

    /**
     * Builds panel specs directly from raw {@code float[]} signal arrays without
     * copying every recorded signal into an intermediate {@code double[]} map.
     */
    static List<PanelSpec> buildPanelsFromFloatSpecs(
            List<?> rawPanels, double[] time, Map<String, float[]> cols, boolean dark,
            List<String> missingSignals) {
        return buildPanelsInternal(rawPanels, time, dark, missingSignals,
                (sm, defaultCol) -> evaluateSeriesFromFloatData(sm, time, cols, defaultCol));
    }

    private static List<PanelSpec> buildPanelsInternal(
            List<?> rawPanels, double[] time, boolean dark, List<String> missingSignals,
            java.util.function.BiFunction<Map<?, ?>, Color, SeriesSpec> seriesEvaluator) {
        Color[] palette = dark ? TRACE_COLORS_DARK : TRACE_COLORS_LIGHT;
        double defaultT0 = time.length > 0 ? time[0] : 0.0;
        double defaultT1 = time.length > 0 ? time[time.length - 1] : 1.0;
        List<PanelSpec> out = new ArrayList<>();
        for (Object item : rawPanels) {
            if (!(item instanceof Map<?, ?> pm)) continue;
            String pTitle = pm.get("title") != null ? String.valueOf(pm.get("title")) : "Panel";
            String yLabel = pm.get("y_label") != null ? String.valueOf(pm.get("y_label")) : "";
            double tStart = pm.get("start_time") instanceof Number n ? n.doubleValue() : defaultT0;
            double tEnd = pm.get("end_time") instanceof Number n ? n.doubleValue() : defaultT1;
            Double yMin = pm.get("y_min") instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
            Double yMax = pm.get("y_max") instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
            String note = pm.get("note") != null ? String.valueOf(pm.get("note")) : null;

            List<SeriesSpec> series = new ArrayList<>();
            if (pm.get("series") instanceof List<?> sList) {
                int cIdx = 0;
                for (Object so : sList) {
                    if (!(so instanceof Map<?, ?> sm)) continue;
                    Color defaultCol = palette[cIdx++ % palette.length];
                    SeriesSpec spec = seriesEvaluator.apply(sm, defaultCol);
                    if (spec != null) {
                        series.add(spec);
                    } else if (missingSignals != null && sm.get("signal") != null) {
                        missingSignals.add(String.valueOf(sm.get("signal")));
                    }
                }
            }
            List<HLineSpec> hlines = new ArrayList<>();
            if (pm.get("hlines") instanceof List<?> hList) {
                for (Object ho : hList) {
                    if (!(ho instanceof Map<?, ?> hm)) continue;
                    if (!(hm.get("y") instanceof Number yn) || !Double.isFinite(yn.doubleValue())) continue;
                    String hLabel = hm.get("label") != null ? String.valueOf(hm.get("label")) : "";
                    Color hColor = parseColor(hm.get("color"), new Color(0xdc, 0x26, 0x26));
                    hlines.add(new HLineSpec(hLabel, yn.doubleValue(), hColor));
                }
            }
            out.add(new PanelSpec(pTitle, yLabel, tStart, tEnd, series, hlines, yMin, yMax, note));
        }
        return out;
    }

    /** Evaluates raw or derived series ({@code wrap_deg}, {@code angle_error_deg}, {@code diff}) directly from {@code float[]}. */
    static SeriesSpec evaluateSeriesFromFloatData(
            Map<?, ?> sm, double[] time, Map<String, float[]> cols, Color defaultColor) {
        String sigName = sm.get("signal") != null ? String.valueOf(sm.get("signal")) : null;
        if (sigName == null || sigName.isBlank()) {
            return null;
        }
        float[] raw = cols.get(sigName.toLowerCase(Locale.ROOT));
        if (raw == null || raw.length == 0) {
            return null;
        }
        String expr = sm.get("expr") != null
                ? String.valueOf(sm.get("expr")).trim().toLowerCase(Locale.ROOT) : "raw";
        double scale = sm.get("scale") instanceof Number n ? n.doubleValue() : 1.0;
        double offset = sm.get("offset") instanceof Number n ? n.doubleValue() : 0.0;
        boolean wrapDeg = Boolean.TRUE.equals(sm.get("wrap_deg")) || "wrap_deg".equals(expr);
        boolean dashed = Boolean.TRUE.equals(sm.get("dashed"));
        float width = sm.get("width") instanceof Number n ? Math.max(0.5f, Math.min(5.0f, n.floatValue())) : 1.5f;
        Color color = parseColor(sm.get("color"), defaultColor);
        String label = sm.get("label") != null ? String.valueOf(sm.get("label")) : sigName;

        if ("raw".equals(expr) && scale == 1.0 && offset == 0.0) {
            return new SeriesSpec(label, time, null, raw, color, width, wrapDeg, dashed);
        }

        int n = Math.min(time.length, raw.length);
        double[] y = new double[n];
        if ("wrap_deg".equals(expr)) {
            for (int i = 0; i < n; i++) {
                y[i] = Float.isFinite(raw[i]) ? Math.toDegrees(wrap2Pi(raw[i] * scale + offset)) : Double.NaN;
            }
        } else if ("angle_error_deg".equals(expr) || "diff".equals(expr)) {
            String refName = sm.get("ref_signal") != null ? String.valueOf(sm.get("ref_signal")) : null;
            if (refName == null || refName.isBlank()) {
                return null;
            }
            float[] ref = cols.get(refName.toLowerCase(Locale.ROOT));
            if (ref == null || ref.length < n) {
                return null;
            }
            boolean isAngleErr = "angle_error_deg".equals(expr);
            for (int i = 0; i < n; i++) {
                if (!Float.isFinite(raw[i]) || !Float.isFinite(ref[i])) {
                    y[i] = Double.NaN;
                } else {
                    double d = raw[i] - scale * ref[i];
                    y[i] = isAngleErr ? Math.toDegrees(wrapPi(d)) + offset : d + offset;
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                y[i] = raw[i] * scale + offset;
            }
        }
        return new SeriesSpec(label, time, y, color, width, wrapDeg, dashed);
    }

    /** Evaluates raw or derived series ({@code wrap_deg}, {@code angle_error_deg}, {@code diff}). */
    static SeriesSpec evaluateSeriesFromData(
            Map<?, ?> sm, double[] time, Map<String, double[]> cols, Color defaultColor) {
        String sigName = sm.get("signal") != null ? String.valueOf(sm.get("signal")) : null;
        if (sigName == null || sigName.isBlank()) {
            return null;
        }
        double[] raw = cols.get(sigName.toLowerCase(Locale.ROOT));
        if (raw == null || raw.length == 0) {
            return null;
        }
        String expr = sm.get("expr") != null
                ? String.valueOf(sm.get("expr")).trim().toLowerCase(Locale.ROOT) : "raw";
        double scale = sm.get("scale") instanceof Number n ? n.doubleValue() : 1.0;
        double offset = sm.get("offset") instanceof Number n ? n.doubleValue() : 0.0;
        boolean wrapDeg = Boolean.TRUE.equals(sm.get("wrap_deg")) || "wrap_deg".equals(expr);
        boolean dashed = Boolean.TRUE.equals(sm.get("dashed"));
        float width = sm.get("width") instanceof Number n ? Math.max(0.5f, Math.min(5.0f, n.floatValue())) : 1.5f;
        Color color = parseColor(sm.get("color"), defaultColor);
        String label = sm.get("label") != null ? String.valueOf(sm.get("label")) : sigName;

        int n = Math.min(time.length, raw.length);
        double[] y = new double[n];
        if ("wrap_deg".equals(expr)) {
            for (int i = 0; i < n; i++) {
                y[i] = Double.isFinite(raw[i]) ? Math.toDegrees(wrap2Pi(raw[i] * scale + offset)) : Double.NaN;
            }
        } else if ("angle_error_deg".equals(expr) || "diff".equals(expr)) {
            String refName = sm.get("ref_signal") != null ? String.valueOf(sm.get("ref_signal")) : null;
            if (refName == null || refName.isBlank()) {
                return null;
            }
            double[] ref = cols.get(refName.toLowerCase(Locale.ROOT));
            if (ref == null || ref.length < n) {
                return null;
            }
            boolean isAngleErr = "angle_error_deg".equals(expr);
            for (int i = 0; i < n; i++) {
                if (!Double.isFinite(raw[i]) || !Double.isFinite(ref[i])) {
                    y[i] = Double.NaN;
                } else {
                    double d = raw[i] - scale * ref[i];
                    y[i] = isAngleErr ? Math.toDegrees(wrapPi(d)) + offset : d + offset;
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                y[i] = raw[i] * scale + offset;
            }
        }
        return new SeriesSpec(label, time, y, color, width, wrapDeg, dashed);
    }

    /** Renders stacked high-DPI oscilloscope panels with min/max envelopes and wrap-aware angle traces. */
    static byte[] renderMultiPanelPng(
            String title, String subtitle, List<PanelSpec> panels,
            boolean dark, int width, int height) throws IOException {
        if (panels.size() > MAX_MULTI_PANELS) {
            throw new IllegalArgumentException(
                    "Too many panels: " + panels.size() + " (max " + MAX_MULTI_PANELS + ")");
        }
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            enableQuality(g);
            Color bg = dark ? new Color(0x0f, 0x17, 0x2a) : Color.WHITE;
            Color panelBg = dark ? new Color(0x08, 0x0d, 0x1a) : new Color(0xfc, 0xfd, 0xff);
            Color grid = dark ? new Color(0x1e, 0x29, 0x3b) : new Color(0xe2, 0xe8, 0xf0);
            Color border = dark ? new Color(0x47, 0x55, 0x69) : new Color(0x94, 0xa3, 0xb8);
            Color textMain = dark ? new Color(0xf1, 0xf5, 0xf9) : new Color(0x0f, 0x17, 0x2a);
            Color textDim = dark ? new Color(0x94, 0xa3, 0xb8) : new Color(0x47, 0x55, 0x69);

            g.setColor(bg);
            g.fillRect(0, 0, width, height);

            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
            g.setColor(textMain);
            g.drawString(title, 20, 26);
            if (subtitle != null && !subtitle.isBlank()) {
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
                g.setColor(textDim);
                g.drawString(subtitle, 20, 42);
            }

            int padL = 82;
            int padR = 24;
            int padT = 56;
            int padB = 28;
            int count = Math.max(1, panels.size());
            int availH = Math.max(count * 24, height - padT - padB);
            int gap = count > 1 ? Math.max(14, Math.min(28, availH / (count * 4))) : 0;
            int plotW = width - padL - padR;
            int panelH = Math.max(18, (availH - gap * (count - 1)) / count);

            for (int pIdx = 0; pIdx < panels.size(); pIdx++) {
                PanelSpec p = panels.get(pIdx);
                int yTop = padT + pIdx * (panelH + gap);
                double t0 = p.tStart();
                double t1 = Math.max(t0 + 1e-12, p.tEnd());
                double tSpan = t1 - t0;

                if (p.yMin() != null && p.yMax() != null && p.yMax() <= p.yMin()) {
                    throw new IllegalArgumentException(
                            "Panel '" + p.title() + "' has invalid y bounds: y_max (" + p.yMax() + ") <= y_min (" + p.yMin() + ")");
                }
                double minY = p.yMin() != null ? p.yMin() : Double.POSITIVE_INFINITY;
                double maxY = p.yMax() != null ? p.yMax() : Double.NEGATIVE_INFINITY;
                if (p.yMin() == null || p.yMax() == null) {
                    for (SeriesSpec s : p.series()) {
                        int n = s.sampleCount();
                        for (int i = 0; i < n; i++) {
                            double tv = s.time()[i];
                            if (tv < t0 || tv > t1) continue;
                            double yv = s.valueAt(i);
                            if (!Double.isFinite(yv)) continue;
                            if (p.yMin() == null && yv < minY) minY = yv;
                            if (p.yMax() == null && yv > maxY) maxY = yv;
                        }
                    }
                    for (HLineSpec hl : p.hlines()) {
                        if (p.yMin() == null && hl.y() < minY) minY = hl.y();
                        if (p.yMax() == null && hl.y() > maxY) maxY = hl.y();
                    }
                    if (!Double.isFinite(minY) && !Double.isFinite(maxY)) {
                        minY = -1.0;
                        maxY = 1.0;
                    } else if (!Double.isFinite(minY)) {
                        minY = maxY - (Math.abs(maxY) > 1e-6 ? Math.abs(maxY) * 0.2 : 1.0);
                    } else if (!Double.isFinite(maxY)) {
                        maxY = minY + (Math.abs(minY) > 1e-6 ? Math.abs(minY) * 0.2 : 1.0);
                    }
                    if (maxY <= minY) {
                        if (p.yMin() != null) maxY = minY + 1.0;
                        else if (p.yMax() != null) minY = maxY - 1.0;
                        else { minY -= 0.5; maxY += 0.5; }
                    }
                    double span = maxY - minY;
                    double padY = span > 0 ? span * 0.08 : 1.0;
                    if (p.yMin() == null) minY -= padY;
                    if (p.yMax() == null) maxY += padY;
                }
                double ySpan = Math.max(1e-12, maxY - minY);

                // Panel background & grid
                g.setColor(panelBg);
                g.fillRect(padL, yTop, plotW, panelH);
                g.setColor(grid);
                g.setStroke(new BasicStroke(1.0f));
                for (int k = 1; k < 5; k++) {
                    int gx = padL + (plotW * k) / 5;
                    g.drawLine(gx, yTop, gx, yTop + panelH);
                }
                for (int k = 1; k < 4; k++) {
                    int gy = yTop + (panelH * k) / 4;
                    g.drawLine(padL, gy, padL + plotW, gy);
                }
                g.setColor(border);
                g.drawRect(padL, yTop, plotW, panelH);

                // Panel title + y-axis ticks
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
                g.setColor(textMain);
                g.drawString(p.title(), padL, yTop - 6);
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
                g.setColor(textDim);
                FontMetrics fm = g.getFontMetrics();
                String topLbl = formatCompact(maxY);
                String midLbl = formatCompact(0.5 * (minY + maxY));
                String botLbl = formatCompact(minY);
                g.drawString(topLbl, padL - fm.stringWidth(topLbl) - 6, yTop + 10);
                g.drawString(midLbl, padL - fm.stringWidth(midLbl) - 6, yTop + panelH / 2 + 4);
                g.drawString(botLbl, padL - fm.stringWidth(botLbl) - 6, yTop + panelH - 2);
                if (p.yLabel() != null && !p.yLabel().isBlank()) {
                    AffineTransform orig = g.getTransform();
                    g.translate(16, yTop + panelH / 2.0);
                    g.rotate(-Math.PI / 2.0);
                    int lw = fm.stringWidth(p.yLabel());
                    g.drawString(p.yLabel(), -lw / 2, 0);
                    g.setTransform(orig);
                }

                // Clip traces inside plot area
                java.awt.Shape origClip = g.getClip();
                g.setClip(padL, yTop, plotW, panelH);

                // Reference hlines
                Stroke dashedStroke = new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                        8f, new float[]{5f, 4f}, 0f);
                for (HLineSpec hl : p.hlines()) {
                    int py = yTop + panelH - (int) Math.round(((hl.y() - minY) / ySpan) * panelH);
                    g.setColor(hl.color());
                    g.setStroke(dashedStroke);
                    g.drawLine(padL, py, padL + plotW, py);
                    if (hl.label() != null && !hl.label().isBlank()) {
                        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
                        g.drawString(hl.label(), padL + 6, Math.max(yTop + 10, py - 3));
                    }
                }

                // Traces
                for (SeriesSpec s : p.series()) {
                    if (s.wrapDeg()) {
                        drawWrappedAngleTrace(g, s, t0, tSpan, padL, yTop, plotW, panelH, minY, ySpan);
                    } else {
                        drawEnvelopeTrace(g, s, t0, tSpan, padL, yTop, plotW, panelH, minY, ySpan);
                    }
                }
                g.setClip(origClip);

                // Inline legend (right-aligned above plot)
                int legX = padL + plotW;
                g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
                FontMetrics lfm = g.getFontMetrics();
                for (int i = p.series().size() - 1; i >= 0; i--) {
                    SeriesSpec s = p.series().get(i);
                    int tw = lfm.stringWidth(s.label());
                    legX -= (tw + 18);
                    g.setColor(s.color());
                    g.fillRect(legX, yTop - 13, 10, 4);
                    g.setColor(textDim);
                    g.drawString(s.label(), legX + 13, yTop - 7);
                }

                if (p.note() != null && !p.note().isBlank()) {
                    g.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 10));
                    g.setColor(textDim);
                    g.drawString(p.note(), padL + 6, yTop + panelH - 5);
                }

                // X-axis ticks under each panel
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
                g.setColor(textDim);
                for (int k = 0; k <= 5; k++) {
                    double tv = t0 + (tSpan * k) / 5.0;
                    String tl = formatCompact(tv) + "s";
                    int gx = padL + (plotW * k) / 5;
                    int lw = g.getFontMetrics().stringWidth(tl);
                    int tx = k == 0 ? gx : (k == 5 ? gx - lw : gx - lw / 2);
                    g.drawString(tl, tx, yTop + panelH + 12);
                }
            }
        } finally {
            g.dispose();
        }
        return encodePng(img);
    }

    private static void drawEnvelopeTrace(
            Graphics2D g, SeriesSpec s, double t0, double tSpan,
            int x, int y, int w, int h, double minY, double ySpan) {
        int n = s.sampleCount();
        if (n == 0 || w <= 0) return;
        double[] colMin = new double[w];
        double[] colMax = new double[w];
        double[] colFirst = new double[w];
        double[] colLast = new double[w];
        boolean[] has = new boolean[w];
        for (int c = 0; c < w; c++) {
            colMin[c] = Double.POSITIVE_INFINITY;
            colMax[c] = Double.NEGATIVE_INFINITY;
        }
        double t1 = t0 + tSpan;
        for (int i = 0; i < n; i++) {
            double tv = s.time()[i];
            if (tv < t0 || tv > t1) continue;
            double v = s.valueAt(i);
            if (!Double.isFinite(v)) continue;
            int col = Math.max(0, Math.min(w - 1, (int) Math.floor(((tv - t0) / tSpan) * w)));
            if (!has[col]) {
                has[col] = true;
                colFirst[col] = v;
                colMin[col] = v;
                colMax[col] = v;
            } else {
                if (v < colMin[col]) colMin[col] = v;
                if (v > colMax[col]) colMax[col] = v;
            }
            colLast[col] = v;
        }
        g.setColor(s.color());
        g.setStroke(s.dashed()
                ? new BasicStroke(s.strokeWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                8f, new float[]{6f, 4f}, 0f)
                : new BasicStroke(s.strokeWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int prevX = -1;
        int prevY = -1;
        for (int c = 0; c < w; c++) {
            if (!has[c]) continue;
            int px = x + c;
            int pyFirst = y + h - (int) Math.round(((colFirst[c] - minY) / ySpan) * h);
            int pyMin = y + h - (int) Math.round(((colMin[c] - minY) / ySpan) * h);
            int pyMax = y + h - (int) Math.round(((colMax[c] - minY) / ySpan) * h);
            int pyLast = y + h - (int) Math.round(((colLast[c] - minY) / ySpan) * h);
            if (prevX >= 0) {
                g.drawLine(prevX, prevY, px, pyFirst);
            }
            if (pyMax != pyMin) {
                g.drawLine(px, pyMin, px, pyMax);
            }
            prevX = px;
            prevY = pyLast;
        }
    }

    private static void drawWrappedAngleTrace(
            Graphics2D g, SeriesSpec s, double t0, double tSpan,
            int x, int y, int w, int h, double minY, double ySpan) {
        int n = s.sampleCount();
        if (n == 0 || w <= 0) return;
        double t1 = t0 + tSpan;
        g.setColor(s.color());
        g.setStroke(s.dashed()
                ? new BasicStroke(s.strokeWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                8f, new float[]{6f, 4f}, 0f)
                : new BasicStroke(s.strokeWidth(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D path = new Path2D.Double();
        boolean penDown = false;
        double prevDeg = Double.NaN;
        for (int i = 0; i < n; i++) {
            double tv = s.time()[i];
            if (tv < t0 || tv > t1) {
                penDown = false;
                prevDeg = Double.NaN;
                continue;
            }
            double deg = s.valueAt(i);
            if (!Double.isFinite(deg)) {
                penDown = false;
                prevDeg = Double.NaN;
                continue;
            }
            double px = x + ((tv - t0) / tSpan) * w;
            double py = y + h - ((deg - minY) / ySpan) * h;
            if (!penDown || Math.abs(deg - prevDeg) > 180.0) {
                path.moveTo(px, py);
                penDown = true;
            } else {
                path.lineTo(px, py);
            }
            prevDeg = deg;
        }
        g.draw(path);
    }

    /** Renders a 4-panel campaign summary bar dashboard PNG for test-suite reports. */
    static byte[] renderCampaignDashboardPng(
            String title, List<DashboardScenario> scenarios, List<String> metricKeys,
            boolean dark, int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            enableQuality(g);
            Color bg = dark ? new Color(0x0f, 0x17, 0x2a) : Color.WHITE;
            Color cardBg = dark ? new Color(0x11, 0x1b, 0x2e) : new Color(0xf8, 0xfa, 0xfc);
            Color border = dark ? new Color(0x33, 0x41, 0x55) : new Color(0xe2, 0xe8, 0xf0);
            Color textMain = dark ? new Color(0xf1, 0xf5, 0xf9) : new Color(0x0f, 0x17, 0x2a);
            Color textDim = dark ? new Color(0x94, 0xa3, 0xb8) : new Color(0x47, 0x55, 0x69);
            Color cPass = new Color(0x16, 0xa3, 0x4a);
            Color cFail = new Color(0xdc, 0x26, 0x26);
            Color cMon = new Color(0x02, 0x84, 0xc7);
            Color cBar = new Color(0x25, 0x63, 0xeb);

            g.setColor(bg);
            g.fillRect(0, 0, width, height);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
            g.setColor(textMain);
            g.drawString(title + " — Campaign Dashboard", 20, 28);

            int pad = 20;
            int top = 46;
            int gap = 16;
            int colW = (width - 2 * pad - gap) / 2;
            int rowH = (height - top - pad - gap) / 2;

            // Card 1: Status breakdown horizontal stacked bar
            drawDashboardCard(g, cardBg, border, textMain, pad, top, colW, rowH, "Status Distribution");
            int pass = 0, fail = 0, mon = 0;
            for (DashboardScenario s : scenarios) {
                switch (s.status()) {
                    case "PASS" -> pass++;
                    case "FAIL" -> fail++;
                    default -> mon++;
                }
            }
            int tot = Math.max(1, scenarios.size());
            int bx = pad + 20, by = top + 56, bw = colW - 40, bh = 38;
            int wp = (int) Math.round(bw * (pass / (double) tot));
            int wf = (int) Math.round(bw * (fail / (double) tot));
            int wm = Math.max(0, bw - wp - wf);
            if (wp > 0) { g.setColor(cPass); g.fillRect(bx, by, wp, bh); }
            if (wf > 0) { g.setColor(cFail); g.fillRect(bx + wp, by, wf, bh); }
            if (wm > 0) { g.setColor(cMon); g.fillRect(bx + wp + wf, by, wm, bh); }
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
            g.setColor(textDim);
            g.drawString(String.format(Locale.ROOT, "PASS: %d   FAIL: %d   MONITORED: %d   TOTAL: %d",
                    pass, fail, mon, scenarios.size()), bx, by + bh + 28);

            // Card 2: Runtime per scenario
            double[] runtimes = scenarios.stream().mapToDouble(s -> s.executionTimeMs() / 1000.0).toArray();
            drawBarCard(g, cardBg, border, textMain, textDim, cMon,
                    pad + colW + gap, top, colW, rowH, "Runtime per Scenario [s]", scenarios, runtimes);

            // Card 3 & 4: Up to 2 numeric metric bar charts
            String m1 = metricKeys.size() >= 1 ? metricKeys.get(0) : null;
            String m2 = metricKeys.size() >= 2 ? metricKeys.get(1) : null;
            if (m1 != null) {
                double[] v1 = scenarios.stream().mapToDouble(s ->
                        s.metrics().get(m1) instanceof Number n ? n.doubleValue() : Double.NaN).toArray();
                drawBarCard(g, cardBg, border, textMain, textDim, cBar,
                        pad, top + rowH + gap, colW, rowH, m1, scenarios, v1);
            } else {
                drawDashboardCard(g, cardBg, border, textMain, pad, top + rowH + gap, colW, rowH, "Metric 1 (none)");
            }
            if (m2 != null) {
                double[] v2 = scenarios.stream().mapToDouble(s ->
                        s.metrics().get(m2) instanceof Number n ? n.doubleValue() : Double.NaN).toArray();
                drawBarCard(g, cardBg, border, textMain, textDim, new Color(0x7c, 0x3a, 0xed),
                        pad + colW + gap, top + rowH + gap, colW, rowH, m2, scenarios, v2);
            } else {
                drawDashboardCard(g, cardBg, border, textMain, pad + colW + gap, top + rowH + gap, colW, rowH, "Metric 2 (none)");
            }
        } finally {
            g.dispose();
        }
        return encodePng(img);
    }

    private static void drawDashboardCard(Graphics2D g, Color bg, Color border, Color textMain,
                                          int x, int y, int w, int h, String title) {
        g.setColor(bg);
        g.fillRoundRect(x, y, w, h, 8, 8);
        g.setColor(border);
        g.drawRoundRect(x, y, w, h, 8, 8);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        g.setColor(textMain);
        g.drawString(title, x + 14, y + 22);
    }

    private static void drawBarCard(Graphics2D g, Color bg, Color border, Color textMain, Color textDim,
                                    Color barColor, int x, int y, int w, int h, String title,
                                    List<DashboardScenario> scenarios, double[] values) {
        drawDashboardCard(g, bg, border, textMain, x, y, w, h, title);
        int n = scenarios.size();
        if (n == 0) return;
        double minV = 0.0;
        double maxV = 0.0;
        boolean anyFinite = false;
        for (double v : values) {
            if (Double.isFinite(v)) {
                minV = Math.min(minV, v);
                maxV = Math.max(maxV, v);
                anyFinite = true;
            }
        }
        if (!anyFinite || maxV == minV) {
            maxV = minV + 1.0;
        }
        double span = maxV - minV;
        int px = x + 16, py = y + 36, pw = w - 32, ph = h - 62;
        int zeroY = py + (int) Math.round((maxV / span) * ph);
        g.setColor(border);
        g.drawLine(px, zeroY, px + pw, zeroY);
        int slotW = Math.max(4, pw / n);
        int barW = Math.max(2, slotW - 4);
        for (int i = 0; i < n; i++) {
            double v = values[i];
            if (!Double.isFinite(v)) continue;
            int valY = py + (int) Math.round(((maxV - v) / span) * ph);
            int by = Math.min(zeroY, valY);
            int bh = Math.max(2, Math.abs(zeroY - valY));
            int bx = px + i * slotW + 2;
            g.setColor("FAIL".equals(scenarios.get(i).status()) ? new Color(0xdc, 0x26, 0x26) : barColor);
            g.fillRect(bx, by, barW, bh);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
        g.setColor(textDim);
        g.drawString("min: " + formatCompact(minV) + "  max: " + formatCompact(maxV), px, y + h - 8);
    }

    private static double[] toDoubleArray(List<Double> list) {
        double[] out = new double[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        return out;
    }

    private static double wrap2Pi(double a) {
        double twoPi = 2.0 * Math.PI;
        double r = a % twoPi;
        return r < 0.0 ? r + twoPi : r;
    }

    private static double wrapPi(double a) {
        double twoPi = 2.0 * Math.PI;
        double r = a % twoPi;
        if (r > Math.PI) r -= twoPi;
        if (r < -Math.PI) r += twoPi;
        return r;
    }

    private static Color parseColor(Object raw, Color fallback) {
        if (raw instanceof String s) {
            String t = s.trim();
            if (t.startsWith("#") && t.length() == 7) {
                try {
                    return new Color(Integer.parseInt(t.substring(1), 16));
                } catch (NumberFormatException ignored) {
                    return fallback;
                }
            }
            return switch (t.toLowerCase(Locale.ROOT)) {
                case "blue" -> new Color(0x1d, 0x4e, 0xd8);
                case "red" -> new Color(0xdc, 0x26, 0x26);
                case "green" -> new Color(0x16, 0xa3, 0x4a);
                case "amber", "orange" -> new Color(0xd9, 0x77, 0x06);
                case "purple" -> new Color(0x7c, 0x3a, 0xed);
                case "cyan" -> new Color(0x08, 0x91, 0xb2);
                default -> fallback;
            };
        }
        return fallback;
    }

    private static void drawPlotFrame(
            Graphics2D g, Color plotBg, Color grid, Color textDim,
            int x, int y, int w, int h, double minY, double maxY, String label) {
        g.setColor(plotBg);
        g.fillRect(x, y, w, h);
        g.setColor(grid);
        g.setStroke(new BasicStroke(1f));
        g.drawRect(x, y, w, h);
        for (int i = 1; i < 4; i++) {
            int gx = x + (w * i) / 4;
            g.drawLine(gx, y, gx, y + h);
        }
        int midY = y + h / 2;
        g.drawLine(x, midY, x + w, midY);

        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
        g.setColor(textDim);
        String topLbl = formatCompact(maxY);
        String botLbl = formatCompact(minY);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(topLbl, x - fm.stringWidth(topLbl) - 6, y + 10);
        g.drawString(botLbl, x - fm.stringWidth(botLbl) - 6, y + h - 2);
        if (label != null) {
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
            g.drawString(label, x + 6, y + 12);
        }
    }

    /** Draws a trace using O(N) min/max per-pixel column envelopes so narrow switching spikes are preserved. */
    private static void drawTrace(
            Graphics2D g, List<Double> time, List<Double> vals,
            double t0, double tSpan, int x, int y, int w, int h,
            double minY, double maxY, Color color) {
        if (vals == null || vals.isEmpty() || w <= 0) return;
        int n = Math.min(time.size(), vals.size());
        double ySpan = Math.max(1e-18, maxY - minY);
        double[] colMin = new double[w];
        double[] colMax = new double[w];
        double[] colFirst = new double[w];
        double[] colLast = new double[w];
        boolean[] hasVal = new boolean[w];
        for (int c = 0; c < w; c++) {
            colMin[c] = Double.POSITIVE_INFINITY;
            colMax[c] = Double.NEGATIVE_INFINITY;
        }
        for (int i = 0; i < n; i++) {
            double v = vals.get(i);
            if (!Double.isFinite(v)) continue;
            int col = Math.max(0, Math.min(w - 1, (int) Math.floor(((time.get(i) - t0) / tSpan) * w)));
            if (!hasVal[col]) {
                hasVal[col] = true;
                colFirst[col] = v;
                colMin[col] = v;
                colMax[col] = v;
            } else {
                if (v < colMin[col]) colMin[col] = v;
                if (v > colMax[col]) colMax[col] = v;
            }
            colLast[col] = v;
        }

        g.setColor(color);
        g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int prevX = -1;
        int prevY = -1;
        for (int c = 0; c < w; c++) {
            if (!hasVal[c]) continue;
            int px = x + c;
            int pyFirst = y + h - (int) Math.round(((colFirst[c] - minY) / ySpan) * h);
            int pyMin = y + h - (int) Math.round(((colMin[c] - minY) / ySpan) * h);
            int pyMax = y + h - (int) Math.round(((colMax[c] - minY) / ySpan) * h);
            int pyLast = y + h - (int) Math.round(((colLast[c] - minY) / ySpan) * h);
            if (prevX >= 0) {
                g.drawLine(prevX, prevY, px, pyFirst);
            }
            if (pyMax != pyMin) {
                g.drawLine(px, pyMin, px, pyMax);
            }
            prevX = px;
            prevY = pyLast;
        }
    }

    private static List<String> selectSignals(List<String> header, Object requested, List<String> missing) {
        if (requested instanceof List<?> req && !req.isEmpty()) {
            List<String> out = new ArrayList<>();
            for (Object o : req) {
                String s = String.valueOf(o);
                if ("time".equalsIgnoreCase(s)) continue;
                String match = null;
                for (String h : header) {
                    if (h.equalsIgnoreCase(s)) {
                        match = h;
                        break;
                    }
                }
                if (match != null) {
                    out.add(match);
                } else {
                    missing.add(s);
                }
            }
            if (out.isEmpty()) {
                throw new IllegalArgumentException("Requested signals not found: " + missing
                        + ". Available: " + header);
            }
            return out;
        }
        List<String> out = new ArrayList<>();
        for (String s : header) {
            if ("time".equalsIgnoreCase(s) || "0".equals(s) || "/0".equals(s) || "GND".equalsIgnoreCase(s)) continue;
            out.add(s);
            if (out.size() >= 6) break;
        }
        return out;
    }

    private static Map<String, Object> computeStats(List<Double> vals) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double sum = 0;
        double sumSq = 0;
        int count = 0;
        if (vals != null) {
            for (double v : vals) {
                if (!Double.isFinite(v)) continue;
                if (v < min) min = v;
                if (v > max) max = v;
                sum += v;
                sumSq += v * v;
                count++;
            }
        }
        if (count == 0) {
            return Map.of("min", 0.0, "max", 0.0, "mean", 0.0, "rms", 0.0);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("min", min);
        m.put("max", max);
        m.put("mean", sum / count);
        m.put("rms", Math.sqrt(sumSq / count));
        return m;
    }

    private static void enableQuality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    private static byte[] encodePng(BufferedImage img) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static List<int[]> orthogonalizePngPoints(int[][] raw) {
        List<int[]> out = new ArrayList<>();
        if (raw == null || raw.length == 0) return out;
        for (int[] pt : raw) {
            if (pt == null || pt.length < 2) continue;
            if (out.isEmpty()) {
                out.add(new int[]{pt[0], pt[1]});
                continue;
            }
            int[] prev = out.get(out.size() - 1);
            if (prev[0] == pt[0] && prev[1] == pt[1]) continue;
            if (prev[0] != pt[0] && prev[1] != pt[1]) {
                out.add(new int[]{pt[0], prev[1]});
            }
            out.add(new int[]{pt[0], pt[1]});
        }
        if (out.size() <= 2) return out;
        List<int[]> res = new ArrayList<>();
        res.add(out.get(0));
        for (int i = 1; i < out.size() - 1; i++) {
            int[] a = res.get(res.size() - 1);
            int[] b = out.get(i);
            int[] c = out.get(i + 1);
            if (Integer.compare(b[0], a[0]) != Integer.compare(c[0], b[0])
                    || Integer.compare(b[1], a[1]) != Integer.compare(c[1], b[1])) {
                res.add(b);
            }
        }
        res.add(out.get(out.size() - 1));
        return res;
    }

    private static void recordPngSegmentDirs(List<int[]> pts, Map<String, Integer> dirMask) {
        for (int i = 0; i < pts.size() - 1; i++) {
            int x1 = pts.get(i)[0], y1 = pts.get(i)[1];
            int x2 = pts.get(i + 1)[0], y2 = pts.get(i + 1)[1];
            int dx = Integer.compare(x2, x1), dy = Integer.compare(y2, y1);
            if (dx == 0 && dy == 0) continue;
            int fwd = dx > 0 ? 1 : dx < 0 ? 2 : dy > 0 ? 4 : 8;
            int rev = dx > 0 ? 2 : dx < 0 ? 1 : dy > 0 ? 8 : 4;
            int cx = x1, cy = y1;
            while (cx != x2 || cy != y2) {
                dirMask.merge(cx + "," + cy, fwd, (a, b) -> a | b);
                cx += dx;
                cy += dy;
                dirMask.merge(cx + "," + cy, rev, (a, b) -> a | b);
            }
        }
    }

    private static void recordPngPinForLabel(
            Map<String, Map<String, Integer>> dirMaskByNet,
            String domain, String rawLabel, int px, int py, int dirBit) {
        if (rawLabel == null || rawLabel.isBlank()) return;
        String clean = rawLabel.startsWith("/") ? rawLabel.substring(1) : rawLabel;
        if (clean.isBlank() || clean.equalsIgnoreCase("NIX_NIX_NIX")) return;
        dirMaskByNet.computeIfAbsent(domain + ":" + clean, k -> new HashMap<>())
                .merge(px + "," + py, dirBit, (a, b) -> a | b);
    }

    private static String pngPinLabel(String[] labels, int idx) {
        return (labels != null && idx >= 0 && idx < labels.length) ? labels[idx] : null;
    }

    private static void recordPngPinDirs(
            List<ComponentData> comps, Map<String, Map<String, Integer>> dirMaskByNet) {
        for (ComponentData c : comps) {
            String fam = c.getFamily() != null ? c.getFamily().toUpperCase(Locale.ROOT) : "LK";
            if (!"LK".equals(fam) && !"THERM".equals(fam)) continue;
            String domain = "THERM".equals(fam) ? "THERMAL" : "LK";
            int typ = c.getType();
            if (typ == 9 || typ == 14) continue;
            int[] pos = c.getPosition();
            if (pos == null || pos.length < 2) continue;
            int cx = pos[0], cy = pos[1], orient = c.getOrientation();
            String[] xLabels = c.getTerminalXLabels();
            String[] yLabels = c.getTerminalYLabels();
            if (typ == 31 || typ == 32 || typ == 50) {
                int px = cx, py = cy, dir;
                if (orient == 501) { py = cy + 2; dir = 8; }
                else if (orient == 502) { px = cx - 2; dir = 1; }
                else if (orient == 504) { px = cx + 2; dir = 2; }
                else { py = cy - 2; dir = 4; }
                recordPngPinForLabel(dirMaskByNet, domain, pngPinLabel(xLabels, 0), px, py, dir);
            } else {
                String lblA = pngPinLabel(xLabels, 0);
                String lblB = pngPinLabel(yLabels, 0);
                if (orient == 502) {
                    recordPngPinForLabel(dirMaskByNet, domain, lblA, cx - 2, cy, 1);
                    recordPngPinForLabel(dirMaskByNet, domain, lblB, cx + 2, cy, 2);
                } else if (orient == 504) {
                    recordPngPinForLabel(dirMaskByNet, domain, lblB, cx - 2, cy, 1);
                    recordPngPinForLabel(dirMaskByNet, domain, lblA, cx + 2, cy, 2);
                } else if (orient == 501) {
                    recordPngPinForLabel(dirMaskByNet, domain, lblB, cx, cy - 2, 4);
                    recordPngPinForLabel(dirMaskByNet, domain, lblA, cx, cy + 2, 8);
                } else {
                    recordPngPinForLabel(dirMaskByNet, domain, lblA, cx, cy - 2, 4);
                    recordPngPinForLabel(dirMaskByNet, domain, lblB, cx, cy + 2, 8);
                }
            }
        }
    }

    private static double[] findPngBadgeAnchor(
            List<int[]> pts, int minX, int minY, double scale, double offX, double offY) {
        int bestIdx = 0;
        double bestScore = -1.0;
        for (int i = 0; i < pts.size() - 1; i++) {
            int[] a = pts.get(i), b = pts.get(i + 1);
            double len = Math.abs(b[0] - a[0]) + Math.abs(b[1] - a[1]);
            double score = (a[1] == b[1]) ? len * 3.0 : len;
            if (score > bestScore) { bestScore = score; bestIdx = i; }
        }
        int[] a = pts.get(bestIdx), b = pts.get(bestIdx + 1);
        double mx = offX + ((a[0] + b[0]) * 0.5 - minX) * scale;
        double my = offY + ((a[1] + b[1]) * 0.5 - minY) * scale;
        return a[1] == b[1] ? new double[]{mx, my - 10.0} : new double[]{mx + 18.0, my};
    }

    private static void drawPngComponent(
            Graphics2D g, ComponentData c, int minX, int minY, double scale, double offX, double offY,
            double s, Color bg, Color textMain, Color textDim, Color lkColor, Color ctrlColor, Color thermColor) {
        int[] pos = c.getPosition();
        if (pos == null || pos.length < 2) return;
        double cx = offX + (pos[0] - minX) * scale;
        double cy = offY + (pos[1] - minY) * scale;
        int typ = c.getType();
        int orient = c.getOrientation();
        String fam = c.getFamily() != null ? c.getFamily().toUpperCase(Locale.ROOT) : "LK";
        String name = c.getName() != null ? c.getName() : "C" + typ;

        if ("CONTROL".equals(fam)) {
            drawPngControlComponent(g, c, cx, cy, scale, s, bg, textMain, ctrlColor);
            return;
        }

        double rotDeg = switch (orient) {
            case 501 -> 180.0;
            case 502 -> 270.0;
            case 504 -> 90.0;
            default -> 0.0;
        };
        if (typ == 9) rotDeg = 0.0;

        Color accent = "THERM".equals(fam) ? thermColor : textMain;
        double p = 2.0 * scale;
        AffineTransform saved = g.getTransform();
        g.translate(cx, cy);
        g.rotate(Math.toRadians(rotDeg));
        g.setStroke(new BasicStroke((float) (1.8 * Math.max(0.8, s)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(accent);

        switch (typ) {
            case 1 -> { // Resistor
                g.drawLine(0, (int) -p, 0, (int) (-12 * s));
                g.drawLine(0, (int) (12 * s), 0, (int) p);
                g.setColor(bg);
                g.fillRect((int) (-5.5 * s), (int) (-12 * s), (int) (11 * s), (int) (24 * s));
                g.setColor(accent);
                g.drawRect((int) (-5.5 * s), (int) (-12 * s), (int) (11 * s), (int) (24 * s));
            }
            case 2, 12, 13 -> { // Inductor + polarity dot for coupled LK_LKOP2 (12)
                g.drawLine(0, (int) -p, 0, (int) (-14 * s));
                g.drawLine(0, (int) (14 * s), 0, (int) p);
                Path2D path = new Path2D.Double();
                double w = 4.5 * s;
                for (int i = 0; i < 4; i++) {
                    double y0 = (-14 + i * 7) * s;
                    double y1 = y0 + 7 * s;
                    if (i == 0) path.moveTo(0, y0);
                    path.curveTo(w * 1.4, y0, w * 1.4, y1, 0, y1);
                }
                g.setStroke(new BasicStroke((float) (2.0 * Math.max(0.8, s)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path);
                if (typ == 12) {
                    int dr = Math.max(2, (int) Math.round(2.8 * s));
                    g.fillOval((int) Math.round(8.5 * s - dr), (int) Math.round(-12.5 * s - dr), dr * 2, dr * 2);
                }
            }
            case 3 -> { // Capacitor
                g.drawLine(0, (int) -p, 0, (int) (-3.5 * s));
                g.drawLine(0, (int) (3.5 * s), 0, (int) p);
                g.setStroke(new BasicStroke((float) (2.6 * Math.max(0.8, s)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) (-11 * s), (int) (-3.5 * s), (int) (11 * s), (int) (-3.5 * s));
                g.drawLine((int) (-11 * s), (int) (3.5 * s), (int) (11 * s), (int) (3.5 * s));
            }
            case 4 -> { // Voltage Source
                int r = (int) Math.round(13 * s);
                g.drawLine(0, (int) -p, 0, -r);
                g.drawLine(0, r, 0, (int) p);
                g.setColor(bg);
                g.fillOval(-r, -r, r * 2, r * 2);
                g.setColor(accent);
                g.drawOval(-r, -r, r * 2, r * 2);
                double[] raw = c.getRawParameters();
                boolean isAc = raw != null && raw.length > 0 && Math.abs(raw[0] - 402.0) < 0.5;
                if (isAc) {
                    Path2D wave = new Path2D.Double();
                    wave.moveTo(-6.5 * s, 0);
                    wave.quadTo(-3.2 * s, -6.5 * s, 0, 0);
                    wave.quadTo(3.2 * s, 6.5 * s, 6.5 * s, 0);
                    g.draw(wave);
                } else {
                    g.drawLine((int) (-3.5 * s), (int) (-5.5 * s), (int) (3.5 * s), (int) (-5.5 * s));
                    g.drawLine(0, (int) (-9.0 * s), 0, (int) (-2.0 * s));
                    g.drawLine((int) (-3.5 * s), (int) (6.0 * s), (int) (3.5 * s), (int) (6.0 * s));
                }
            }
            case 6, 8 -> { // Diode / Thyristor
                g.drawLine(0, (int) -p, 0, (int) (-7.5 * s));
                g.drawLine(0, (int) (7.5 * s), 0, (int) p);
                Polygon tri = new Polygon(
                        new int[]{(int) (-8 * s), (int) (8 * s), 0},
                        new int[]{(int) (-7.5 * s), (int) (-7.5 * s), (int) (7.5 * s)}, 3);
                g.setColor(bg);
                g.fillPolygon(tri);
                g.setColor(accent);
                g.drawPolygon(tri);
                g.setStroke(new BasicStroke((float) (2.2 * Math.max(0.8, s))));
                g.drawLine((int) (-8.5 * s), (int) (7.5 * s), (int) (8.5 * s), (int) (7.5 * s));
            }
            case 7 -> { // Ideal switch
                g.drawLine(0, (int) -p, 0, (int) (-8 * s));
                g.drawLine(0, (int) (8 * s), 0, (int) p);
                g.drawLine(0, (int) (8 * s), (int) (-7.5 * s), (int) (-6.5 * s));
                g.setColor(bg);
                g.fillOval((int) (-2.2 * s), (int) (-10.2 * s), (int) (4.4 * s), (int) (4.4 * s));
                g.fillOval((int) (-2.2 * s), (int) (5.8 * s), (int) (4.4 * s), (int) (4.4 * s));
                g.setColor(accent);
                g.drawOval((int) (-2.2 * s), (int) (-10.2 * s), (int) (4.4 * s), (int) (4.4 * s));
                g.drawOval((int) (-2.2 * s), (int) (5.8 * s), (int) (4.4 * s), (int) (4.4 * s));
            }
            case 9 -> { // Mutual inductance coupling badge (non-electrical)
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                        10f, new float[]{3f, 2f}, 0f));
                g.drawLine((int) (-17 * s), (int) (-7 * s), (int) (-17 * s), (int) (7 * s));
                g.drawLine((int) (17 * s), (int) (-7 * s), (int) (17 * s), (int) (7 * s));
                g.setStroke(new BasicStroke(1.6f));
                g.setColor(new Color(lkColor.getRed(), lkColor.getGreen(), lkColor.getBlue(), 35));
                g.fillRoundRect((int) (-14 * s), (int) (-9 * s), (int) (28 * s), (int) (18 * s), 6, 6);
                g.setColor(lkColor);
                g.drawRoundRect((int) (-14 * s), (int) (-9 * s), (int) (28 * s), (int) (18 * s), 6, 6);
                g.setColor(textMain);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
                FontMetrics fm = g.getFontMetrics();
                g.drawString("M", -fm.stringWidth("M") / 2, 4);
            }
            case 10, 11, 28 -> { // IGBT / MOSFET
                g.drawLine(0, (int) -p, 0, (int) (-11 * s));
                g.drawLine(0, (int) (11 * s), 0, (int) p);
                g.drawLine((int) (-14 * s), 0, (int) (-7.5 * s), 0);
                g.drawLine((int) (-7.5 * s), (int) (-9 * s), (int) (-7.5 * s), (int) (9 * s));
                g.drawLine((int) (-4 * s), (int) (-10 * s), (int) (-4 * s), (int) (-5 * s));
                g.drawLine((int) (-4 * s), (int) (-2.5 * s), (int) (-4 * s), (int) (2.5 * s));
                g.drawLine((int) (-4 * s), (int) (5 * s), (int) (-4 * s), (int) (10 * s));
                g.drawLine((int) (-4 * s), (int) (-7.5 * s), 0, (int) (-7.5 * s));
                g.drawLine(0, (int) (-11 * s), 0, (int) (-7.5 * s));
                g.drawLine((int) (-4 * s), 0, 0, 0);
                g.drawLine(0, 0, 0, (int) (11 * s));
                g.drawLine((int) (-4 * s), (int) (7.5 * s), 0, (int) (7.5 * s));
            }
            case 31, 32 -> { // Ground
                g.drawLine(0, (int) -p, 0, 0);
                g.drawLine((int) (-10 * s), 0, (int) (10 * s), 0);
                g.drawLine((int) (-6.5 * s), (int) (3.5 * s), (int) (6.5 * s), (int) (3.5 * s));
                g.drawLine((int) (-3 * s), (int) (7 * s), (int) (3 * s), (int) (7 * s));
            }
            default -> {
                g.drawLine(0, (int) -p, 0, (int) (-10 * s));
                g.drawLine(0, (int) (10 * s), 0, (int) p);
                g.setColor(bg);
                g.fillRoundRect((int) (-10 * s), (int) (-10 * s), (int) (20 * s), (int) (20 * s), 4, 4);
                g.setColor(accent);
                g.drawRoundRect((int) (-10 * s), (int) (-10 * s), (int) (20 * s), (int) (20 * s), 4, 4);
            }
        }
        g.setTransform(saved);

        // Orientation-aware labels
        String valStr = formatPngParam(c);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        FontMetrics fmName = g.getFontMetrics();
        boolean horiz = orient == 502 || orient == 504;
        if (typ == 9) {
            g.setColor(textMain);
            g.drawString(name, (int) Math.round(cx - fmName.stringWidth(name) / 2.0), (int) Math.round(cy - 13 * s));
            if (!valStr.isBlank()) {
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
                g.setColor(textDim);
                g.drawString(valStr, (int) Math.round(cx - g.getFontMetrics().stringWidth(valStr) / 2.0), (int) Math.round(cy + 20 * s));
            }
        } else if (typ == 31 || typ == 32) {
            g.setColor(textMain);
            g.drawString(name, (int) Math.round(cx - fmName.stringWidth(name) / 2.0), (int) Math.round(cy + 18 * s));
        } else if (horiz) {
            g.setColor(textMain);
            g.drawString(name, (int) Math.round(cx - fmName.stringWidth(name) / 2.0), (int) Math.round(cy - 15 * s));
            if (!valStr.isBlank()) {
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
                g.setColor(textDim);
                g.drawString(valStr, (int) Math.round(cx - g.getFontMetrics().stringWidth(valStr) / 2.0), (int) Math.round(cy + 23 * s));
            }
        } else {
            int lx = (int) Math.round(cx + 16 * s);
            if (!valStr.isBlank()) {
                g.setColor(textMain);
                g.drawString(name, lx, (int) Math.round(cy - 2 * s));
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
                g.setColor(textDim);
                g.drawString(valStr, lx, (int) Math.round(cy + 11 * s));
            } else {
                g.setColor(textMain);
                g.drawString(name, lx, (int) Math.round(cy + 4 * s));
            }
        }
    }

    private static void drawPngControlComponent(
            Graphics2D g, ComponentData c, double cx, double cy, double scale, double s,
            Color bg, Color textMain, Color ctrlColor) {
        int typ = c.getType();
        String name = c.getName() != null ? c.getName() : "CTRL";
        String target = "";
        String[] pstrs = c.getParameterStrings();
        if (pstrs != null && pstrs.length > 0 && pstrs[0] != null) {
            String t = pstrs[0].trim();
            if (t.startsWith("/")) t = t.substring(1);
            if (!t.isBlank() && !t.equalsIgnoreCase("NIX_NIX_NIX") && !t.equals("0")) target = t;
        }
        Color fill = new Color(ctrlColor.getRed(), ctrlColor.getGreen(), ctrlColor.getBlue(), 30);
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (typ == 1 || typ == 2 || typ == 5 || typ == 1001 || typ == 1002 || typ == 1003) {
            int r = (int) Math.round(12 * s);
            g.setColor(ctrlColor);
            g.drawLine((int) Math.round(cx + r), (int) Math.round(cy), (int) Math.round(cx + 2 * scale), (int) Math.round(cy));
            g.setColor(fill);
            g.fillOval((int) Math.round(cx - r), (int) Math.round(cy - r), r * 2, r * 2);
            g.setColor(ctrlColor);
            g.drawOval((int) Math.round(cx - r), (int) Math.round(cy - r), r * 2, r * 2);
            String badge = (typ == 1 || typ == 1001) ? "V" : (typ == 2 || typ == 1002) ? "A" : "OSC";
            g.setColor(textMain);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
            g.drawString(badge, (int) Math.round(cx - g.getFontMetrics().stringWidth(badge) / 2.0), (int) Math.round(cy + 4));
            String lbl = !target.isBlank() ? name + " (" + target + ")" : name;
            g.drawString(lbl, (int) Math.round(cx - r - 6 - g.getFontMetrics().stringWidth(lbl)), (int) Math.round(cy + 4));
        } else if (typ == 6 || typ == 1000) {
            g.setColor(ctrlColor);
            g.drawLine((int) Math.round(cx - 2 * scale), (int) Math.round(cy), (int) Math.round(cx - 10 * s), (int) Math.round(cy));
            Polygon tri = new Polygon(
                    new int[]{(int) Math.round(cx - 10 * s), (int) Math.round(cx + 10 * s), (int) Math.round(cx - 10 * s)},
                    new int[]{(int) Math.round(cy - 9 * s), (int) Math.round(cy), (int) Math.round(cy + 9 * s)}, 3);
            g.setColor(fill);
            g.fillPolygon(tri);
            g.setColor(ctrlColor);
            g.drawPolygon(tri);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
            g.drawString("G", (int) Math.round(cx - 6 * s), (int) Math.round(cy + 3));
            String lbl = !target.isBlank() ? name + " -> " + target : name;
            g.setColor(textMain);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
            g.drawString(lbl, (int) Math.round(cx + 14 * s), (int) Math.round(cy + 4));
        } else {
            int nIn = 0, nOut = 0;
            if (c.getTerminalXLabels() != null) for (String l : c.getTerminalXLabels()) if (l != null && !l.isBlank() && !"NIX_NIX_NIX".equals(l)) nIn++;
            if (c.getTerminalYLabels() != null) for (String l : c.getTerminalYLabels()) if (l != null && !l.isBlank() && !"NIX_NIX_NIX".equals(l)) nOut++;
            int maxPins = Math.max(1, Math.max(nIn, nOut));
            int bw = (int) Math.round(48 * s);
            int topY = (int) Math.round(cy - 14 * s);
            int botY = (int) Math.round(cy + (maxPins - 1) * scale + 14 * s);
            g.setColor(ctrlColor);
            for (int i = 0; i < Math.max(1, nIn); i++) {
                int py = (int) Math.round(cy + i * scale);
                g.drawLine((int) Math.round(cx - 2 * scale), py, (int) Math.round(cx - bw / 2.0), py);
            }
            for (int j = 0; j < Math.max(1, nOut); j++) {
                int py = (int) Math.round(cy + j * scale);
                g.drawLine((int) Math.round(cx + bw / 2.0), py, (int) Math.round(cx + 2 * scale), py);
            }
            g.setColor(bg);
            g.fillRoundRect((int) Math.round(cx - bw / 2.0), topY, bw, botY - topY, 6, 6);
            g.setColor(fill);
            g.fillRoundRect((int) Math.round(cx - bw / 2.0), topY, bw, botY - topY, 6, 6);
            g.setColor(ctrlColor);
            g.drawRoundRect((int) Math.round(cx - bw / 2.0), topY, bw, botY - topY, 6, 6);
            String badge = (typ == 61 || typ == 1016) ? "SCRIPT" : "CTRL";
            g.setColor(textMain);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
            g.drawString(badge, (int) Math.round(cx - g.getFontMetrics().stringWidth(badge) / 2.0), (topY + botY) / 2 + 3);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
            g.drawString(name, (int) Math.round(cx - g.getFontMetrics().stringWidth(name) / 2.0), topY - 5);
        }
    }

    private static String formatPngParam(ComponentData c) {
        double[] raw = c.getRawParameters();
        if (raw == null || raw.length == 0) return "";
        return switch (c.getType()) {
            case 1 -> formatCompact(raw[0]) + "Ω";
            case 2, 12, 13 -> formatCompact(raw[0]) + "H";
            case 3 -> formatCompact(raw[0]) + "F";
            case 4 -> raw.length > 1 ? formatCompact(raw[1]) + "V" : "";
            case 5 -> raw.length > 1 ? formatCompact(raw[1]) + "A" : "";
            case 9 -> String.format(Locale.ROOT, "k=%.3f", raw[0]);
            case 28 -> raw.length > 2 && raw[2] > 0 ? formatCompact(raw[2]) + "Ω" : "";
            default -> "";
        };
    }

    private static String formatCompact(double v) {
        if (!Double.isFinite(v)) return "NaN";
        double abs = Math.abs(v);
        if (abs == 0) return "0";
        if (abs >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (abs >= 1e3) return String.format(Locale.ROOT, "%.2fk", v / 1e3);
        if (abs >= 1) return String.format(Locale.ROOT, "%.3g", v);
        if (abs >= 1e-3) return String.format(Locale.ROOT, "%.2fm", v * 1e3);
        if (abs >= 1e-6) return String.format(Locale.ROOT, "%.2fu", v * 1e6);
        if (abs >= 1e-9) return String.format(Locale.ROOT, "%.2fn", v * 1e9);
        return String.format(Locale.ROOT, "%.2e", v);
    }
}
