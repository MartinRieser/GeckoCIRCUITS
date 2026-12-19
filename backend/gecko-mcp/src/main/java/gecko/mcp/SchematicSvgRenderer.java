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

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.io.CircuitModel.ComponentData;
import gecko.core.io.CircuitModel.ConnectionData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Headless schematic vector renderer that translates a {@link CircuitModel} into
 * clean, publication-grade SVG diagrams with semantic component graphics, orthogonal
 * multi-domain wire routing, wire junction dots, net labels, and dark/light themes.
 */
public final class SchematicSvgRenderer {

    private static final double DEFAULT_GRID = 22.0;
    private static final double PADDING = 72.0;

    /** Directional bitmask flag: wire or lead extends East (+X). */
    private static final int DIR_EAST = 1;
    /** Directional bitmask flag: wire or lead extends West (-X). */
    private static final int DIR_WEST = 2;
    /** Directional bitmask flag: wire or lead extends South (+Y). */
    private static final int DIR_SOUTH = 4;
    /** Directional bitmask flag: wire or lead extends North (-Y). */
    private static final int DIR_NORTH = 8;

    /** Orientation code: terminals point South then North (501). */
    private static final int ORIENT_SOUTH_NORTH = 501;
    /** Orientation code: terminals point West then East (502). */
    private static final int ORIENT_WEST_EAST = 502;
    /** Orientation code: terminals point East then West (504). */
    private static final int ORIENT_EAST_WEST = 504;

    private SchematicSvgRenderer() {
    }

    /**
     * Renders a {@code .ipes} circuit file to an SVG diagram and optionally writes it to disk.
     *
     * @param ipesPath   path to the input {@code .ipes} file
     * @param outputPath optional destination path for the generated {@code .svg} file (may be {@code null})
     * @param theme      color theme ({@code "dark"} or {@code "light"})
     * @param scale      coordinate scale factor (defaults to {@code 1.0} if {@code <= 0.1})
     * @return map containing status, component/wire counts, active theme, and full SVG string
     * @throws IOException                           if reading or writing files fails
     * @throws CircuitFileParser.CircuitParseException if the {@code .ipes} file is malformed
     */
    public static Map<String, Object> exportSvg(
            Path ipesPath,
            Path outputPath,
            String theme,
            double scale
    ) throws IOException, CircuitFileParser.CircuitParseException {
        return exportSvg(ipesPath, outputPath, theme, scale, outputPath == null);
    }

    /**
     * Exports a circuit schematic to SVG, optionally suppressing the raw {@code svg} string
     * in the returned JSON map when {@code outputPath} is written to disk.
     *
     * @param ipesPath   source {@code .ipes} file path
     * @param outputPath optional output {@code .svg} file path
     * @param theme      visual theme ({@code "light"} or {@code "dark"})
     * @param scale      canvas scale factor
     * @param includeSvg whether to include the full SVG markup in the returned map
     * @return metadata map containing status, paths, counts, {@code svg_bytes}, and optionally {@code svg}
     * @throws IOException                               if reading or writing fails
     * @throws CircuitFileParser.CircuitParseException if the {@code .ipes} file is malformed
     */
    public static Map<String, Object> exportSvg(
            Path ipesPath,
            Path outputPath,
            String theme,
            double scale,
            boolean includeSvg
    ) throws IOException, CircuitFileParser.CircuitParseException {
        CircuitModel model = new CircuitFileParser().parse(ipesPath.toString());
        String svg = renderToSvg(model, ipesPath.getFileName().toString(), theme, scale);

        if (outputPath != null) {
            if (outputPath.getParent() != null) {
                Files.createDirectories(outputPath.getParent());
            }
            Files.writeString(outputPath, svg, StandardCharsets.UTF_8);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "SUCCESS");
        result.put("circuit_file", ipesPath.toString());
        if (outputPath != null) {
            result.put("output_path", outputPath.toString());
        }
        result.put("components_rendered", model.getAllComponents().size());
        result.put("wires_rendered", model.getConnections().size());
        result.put("theme", "dark".equalsIgnoreCase(theme) ? "dark" : "light");
        result.put("svg_bytes", svg.getBytes(StandardCharsets.UTF_8).length);
        if (includeSvg) {
            result.put("svg", svg);
        }
        return result;
    }

    /**
     * Renders a {@link CircuitModel} directly to an SVG string.
     *
     * @param model parsed circuit model containing LK, CONTROL, and THERMAL components and connections
     * @param title header title displayed in the top-left watermark
     * @param theme color theme ({@code "dark"} or {@code "light"})
     * @param scale coordinate scale factor
     * @return complete UTF-8 SVG document string
     */
    public static String renderToSvg(CircuitModel model, String title, String theme, double scale) {
        boolean dark = "dark".equalsIgnoreCase(theme);
        double s = scale > 0.1 ? scale : 1.0;
        double grid = DEFAULT_GRID * s;

        // 1. Calculate bounding box
        int minGx = Integer.MAX_VALUE;
        int minGy = Integer.MAX_VALUE;
        int maxGx = Integer.MIN_VALUE;
        int maxGy = Integer.MIN_VALUE;

        List<ComponentData> allComps = model.getAllComponents();
        for (ComponentData c : allComps) {
            int[] pos = c.getPosition();
            if (pos != null && pos.length >= 2) {
                minGx = Math.min(minGx, pos[0] - 4);
                minGy = Math.min(minGy, pos[1] - 4);
                maxGx = Math.max(maxGx, pos[0] + 6);
                maxGy = Math.max(maxGy, pos[1] + 5);
            }
        }

        List<ConnectionData> conns = model.getConnections();
        for (ConnectionData conn : conns) {
            int[][] pts = conn.getPoints();
            if (pts != null) {
                for (int[] pt : pts) {
                    if (pt != null && pt.length >= 2) {
                        minGx = Math.min(minGx, pt[0] - 2);
                        minGy = Math.min(minGy, pt[1] - 2);
                        maxGx = Math.max(maxGx, pt[0] + 2);
                        maxGy = Math.max(maxGy, pt[1] + 2);
                    }
                }
            }
        }

        if (minGx > maxGx) {
            minGx = 0;
            minGy = 0;
            maxGx = 30;
            maxGy = 20;
        }

        double pad = PADDING * s;
        double width = (maxGx - minGx) * grid + 2 * pad;
        double height = (maxGy - minGy) * grid + 2 * pad;

        if (width < 460 * s) width = 460 * s;
        if (height < 320 * s) height = 320 * s;

        StringBuilder sb = new StringBuilder(20480);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append(String.format(Locale.ROOT,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 %.1f %.1f\" width=\"%.1f\" height=\"%.1f\" class=\"gecko-schematic %s\">\n",
                width, height, width, height, dark ? "theme-dark" : "theme-light"));

        appendStyles(sb, dark);

        // Background & subtle grid pattern
        sb.append(String.format(Locale.ROOT, "  <rect width=\"%.1f\" height=\"%.1f\" fill=\"var(--bg)\" />\n", width, height));
        appendGrid(sb, width, height, grid);

        // Header watermark
        long distinctNets = conns.stream()
                .map(ConnectionData::getLabel)
                .filter(l -> l != null && !l.isBlank() && !l.equalsIgnoreCase("NIX_NIX_NIX"))
                .map(l -> l.startsWith("/") ? l.substring(1) : l)
                .distinct()
                .count();
        appendHeader(sb, title, allComps.size(), distinctNets > 0 ? (int) distinctNets : conns.size(), pad);

        // Domain separator if both Power/Thermal and Control stages exist
        appendDomainSeparator(sb, model, minGy, grid, pad, width, s);

        // 2. Render Connections / Wires (Orthogonalized + Per-Net True T-Junction detection)
        Map<String, Map<String, Integer>> dirMaskByNet = new HashMap<>();
        recordComponentPinDirections(allComps, dirMaskByNet);
        sb.append("  <g class=\"connections\">\n");

        Set<String> renderedBadges = new HashSet<>();
        int unlabeledIdx = 0;
        for (ConnectionData conn : conns) {
            String domain = conn.getType() != null ? conn.getType().toUpperCase(Locale.ROOT) : "LK";
            String strokeClass = "wire-lk";
            if ("CONTROL".equals(domain)) strokeClass = "wire-control";
            else if ("THERMAL".equals(domain)) strokeClass = "wire-thermal";

            List<int[]> orthoPts = orthogonalizePoints(conn.getPoints());
            if (orthoPts.size() > 1) {
                sb.append("    <polyline class=\"").append(strokeClass).append("\" points=\"");
                for (int i = 0; i < orthoPts.size(); i++) {
                    int[] pt = orthoPts.get(i);
                    double cx = pad + (pt[0] - minGx) * grid;
                    double cy = pad + (pt[1] - minGy) * grid;
                    if (i > 0) sb.append(" ");
                    sb.append(String.format(Locale.ROOT, "%.1f,%.1f", cx, cy));
                }
                sb.append("\" />\n");

                // Accumulate unit step direction bitmask per net so orthogonal crossovers never draw false dots
                String label = conn.getLabel();
                String clean = (label != null && !label.isBlank())
                        ? (label.startsWith("/") ? label.substring(1) : label) : "";
                String netKey = (!clean.isBlank() && !clean.equalsIgnoreCase("NIX_NIX_NIX"))
                        ? (domain + ":" + clean) : (domain + ":__u" + (unlabeledIdx++));
                recordSegmentDirections(orthoPts, dirMaskByNet.computeIfAbsent(netKey, k -> new HashMap<>()));

                // Render Net Label Badge on longest horizontal segment
                if (!clean.isBlank() && !clean.equalsIgnoreCase("NIX_NIX_NIX")
                        && renderedBadges.add(domain + ":" + clean)) {
                    double[] anchor = findBestBadgeAnchor(orthoPts, minGx, minGy, grid, pad, s);
                    renderNetBadge(sb, clean, anchor[0], anchor[1]);
                }
            }
        }

        // Render junction dots where >= 3 orthogonal directions of the SAME net meet
        Set<String> junctionPoints = new HashSet<>();
        for (Map<String, Integer> perNet : dirMaskByNet.values()) {
            for (Map.Entry<String, Integer> e : perNet.entrySet()) {
                if (Integer.bitCount(e.getValue()) >= 3) {
                    junctionPoints.add(e.getKey());
                }
            }
        }
        for (String ptKey : junctionPoints) {
            String[] parts = ptKey.split(",");
            int gx = Integer.parseInt(parts[0]);
            int gy = Integer.parseInt(parts[1]);
            double cx = pad + (gx - minGx) * grid;
            double cy = pad + (gy - minGy) * grid;
            sb.append(String.format(Locale.ROOT,
                    "    <circle class=\"junction-dot\" cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" />\n",
                    cx, cy, 3.6 * s));
        }
        sb.append("  </g>\n");

        // 3. Render Components
        sb.append("  <g class=\"components\">\n");
        for (ComponentData comp : allComps) {
            renderComponent(sb, comp, minGx, minGy, grid, pad, s);
        }
        sb.append("  </g>\n");

        sb.append("</svg>\n");
        return sb.toString();
    }

    /**
     * Converts raw polyline points into strictly orthogonal corner points so diagonal slashes
     * can never appear even on legacy or hand-edited files.
     */
    private static List<int[]> orthogonalizePoints(int[][] raw) {
        List<int[]> out = new ArrayList<>();
        if (raw == null || raw.length == 0) return out;
        for (int[] pt : raw) {
            if (pt == null || pt.length < 2) continue;
            if (out.isEmpty()) {
                out.add(new int[]{pt[0], pt[1]});
                continue;
            }
            int[] prev = out.get(out.size() - 1);
            if (prev[0] == pt[0] && prev[1] == pt[1]) {
                continue;
            }
            if (prev[0] != pt[0] && prev[1] != pt[1]) {
                // Insert orthogonal L-elbow
                out.add(new int[]{pt[0], prev[1]});
            }
            out.add(new int[]{pt[0], pt[1]});
        }
        return simplifyCollinear(out);
    }

    /**
     * Collapses intermediate collinear unit-step points into clean segment endpoints.
     */
    private static List<int[]> simplifyCollinear(List<int[]> pts) {
        if (pts.size() <= 2) return pts;
        List<int[]> res = new ArrayList<>();
        res.add(pts.get(0));
        for (int i = 1; i < pts.size() - 1; i++) {
            int[] a = res.get(res.size() - 1);
            int[] b = pts.get(i);
            int[] c = pts.get(i + 1);
            int dx1 = Integer.compare(b[0], a[0]);
            int dy1 = Integer.compare(b[1], a[1]);
            int dx2 = Integer.compare(c[0], b[0]);
            int dy2 = Integer.compare(c[1], b[1]);
            if (dx1 != dx2 || dy1 != dy2) {
                res.add(b);
            }
        }
        res.add(pts.get(pts.size() - 1));
        return res;
    }

    /**
     * Records directional bitmask ({@link #DIR_EAST}, {@link #DIR_WEST}, {@link #DIR_SOUTH}, {@link #DIR_NORTH})
     * along every unit grid step of an orthogonal polyline.
     */
    private static void recordSegmentDirections(List<int[]> pts, Map<String, Integer> dirMaskByPoint) {
        for (int i = 0; i < pts.size() - 1; i++) {
            int x1 = pts.get(i)[0];
            int y1 = pts.get(i)[1];
            int x2 = pts.get(i + 1)[0];
            int y2 = pts.get(i + 1)[1];
            int dx = Integer.compare(x2, x1);
            int dy = Integer.compare(y2, y1);
            if (dx == 0 && dy == 0) continue;
            int fwdBit = dx > 0 ? DIR_EAST : dx < 0 ? DIR_WEST : dy > 0 ? DIR_SOUTH : DIR_NORTH;
            int revBit = dx > 0 ? DIR_WEST : dx < 0 ? DIR_EAST : dy > 0 ? DIR_NORTH : DIR_SOUTH;
            int cx = x1;
            int cy = y1;
            while (cx != x2 || cy != y2) {
                String k1 = cx + "," + cy;
                dirMaskByPoint.put(k1, dirMaskByPoint.getOrDefault(k1, 0) | fwdBit);
                cx += dx;
                cy += dy;
                String k2 = cx + "," + cy;
                dirMaskByPoint.put(k2, dirMaskByPoint.getOrDefault(k2, 0) | revBit);
            }
        }
    }

    private static void recordPinDirForLabel(
            Map<String, Map<String, Integer>> dirMaskByNet,
            String domain, String rawLabel, int px, int py, int dirBit) {
        if (rawLabel == null || rawLabel.isBlank()) return;
        String clean = rawLabel.startsWith("/") ? rawLabel.substring(1) : rawLabel;
        if (clean.isBlank() || clean.equalsIgnoreCase("NIX_NIX_NIX")) return;
        String netKey = domain + ":" + clean;
        String ptKey = px + "," + py;
        dirMaskByNet.computeIfAbsent(netKey, k -> new HashMap<>())
                .merge(ptKey, dirBit, (a, b) -> a | b);
    }

    private static String pinLabelAt(String[] labels, int idx) {
        return (labels != null && idx >= 0 && idx < labels.length) ? labels[idx] : null;
    }

    /**
     * Records the inward component-lead direction at each LK/THERM pin keyed by its
     * net label so T-junctions receive a junction dot only when the pin and wires
     * share the same net.
     */
    private static void recordComponentPinDirections(
            List<ComponentData> comps, Map<String, Map<String, Integer>> dirMaskByNet) {
        for (ComponentData c : comps) {
            String fam = c.getFamily() != null ? c.getFamily().toUpperCase(Locale.ROOT) : "LK";
            if (!"LK".equals(fam) && !"THERM".equals(fam)) continue;
            String domain = "THERM".equals(fam) ? "THERMAL" : "LK";
            int typ = c.getType();
            if (typ == 9 || typ == 14) continue;
            int[] pos = c.getPosition();
            if (pos == null || pos.length < 2) continue;
            int cx = pos[0];
            int cy = pos[1];
            int orient = c.getOrientation();
            String[] xLabels = c.getTerminalXLabels();
            String[] yLabels = c.getTerminalYLabels();
            if (typ == 31 || typ == 32 || typ == 50) {
                int px = cx;
                int py = cy;
                int inwardDir;
                if (orient == ORIENT_SOUTH_NORTH) {
                    py = cy + 2;
                    inwardDir = DIR_NORTH;
                } else if (orient == ORIENT_WEST_EAST) {
                    px = cx - 2;
                    inwardDir = DIR_EAST;
                } else if (orient == ORIENT_EAST_WEST) {
                    px = cx + 2;
                    inwardDir = DIR_WEST;
                } else {
                    py = cy - 2;
                    inwardDir = DIR_SOUTH;
                }
                recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 0), px, py, inwardDir);
                continue;
            }
            if (typ == 23) { // Ideal Transformer (4 pins: 2 primary, 2 secondary)
                if (orient == ORIENT_WEST_EAST || orient == ORIENT_EAST_WEST) {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 0), cx - 2, cy - 1, DIR_EAST);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx - 2, cy + 1, DIR_EAST);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(yLabels, 0), cx + 2, cy - 1, DIR_WEST);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(yLabels, 1), cx + 2, cy + 1, DIR_WEST);
                } else {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 0), cx - 1, cy - 2, DIR_SOUTH);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx + 1, cy - 2, DIR_SOUTH);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(yLabels, 0), cx - 1, cy + 2, DIR_NORTH);
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(yLabels, 1), cx + 1, cy + 2, DIR_NORTH);
                }
                continue;
            }
            String lblA = pinLabelAt(xLabels, 0);
            String lblB = pinLabelAt(yLabels, 0);
            if (orient == ORIENT_WEST_EAST) {
                recordPinDirForLabel(dirMaskByNet, domain, lblA, cx - 2, cy, DIR_EAST);
                recordPinDirForLabel(dirMaskByNet, domain, lblB, cx + 2, cy, DIR_WEST);
                if (typ == 33) {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx, cy + 2, DIR_NORTH);
                }
            } else if (orient == ORIENT_EAST_WEST) {
                recordPinDirForLabel(dirMaskByNet, domain, lblB, cx - 2, cy, DIR_EAST);
                recordPinDirForLabel(dirMaskByNet, domain, lblA, cx + 2, cy, DIR_WEST);
                if (typ == 33) {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx, cy - 2, DIR_SOUTH);
                }
            } else if (orient == ORIENT_SOUTH_NORTH) {
                recordPinDirForLabel(dirMaskByNet, domain, lblB, cx, cy - 2, DIR_SOUTH);
                recordPinDirForLabel(dirMaskByNet, domain, lblA, cx, cy + 2, DIR_NORTH);
                if (typ == 33) {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx + 2, cy, DIR_WEST);
                }
            } else {
                recordPinDirForLabel(dirMaskByNet, domain, lblA, cx, cy - 2, DIR_SOUTH);
                recordPinDirForLabel(dirMaskByNet, domain, lblB, cx, cy + 2, DIR_NORTH);
                if (typ == 33) {
                    recordPinDirForLabel(dirMaskByNet, domain, pinLabelAt(xLabels, 1), cx - 2, cy, DIR_EAST);
                }
            }
        }
    }

    /**
     * Selects the midpoint of the longest segment of an orthogonal wire polyline
     * (strongly preferring horizontal segments) to anchor its net label badge.
     */
    private static double[] findBestBadgeAnchor(
            List<int[]> pts,
            int minGx,
            int minGy,
            double grid,
            double pad,
            double s
    ) {
        int bestIdx = 0;
        double bestScore = -1.0;
        for (int i = 0; i < pts.size() - 1; i++) {
            int[] a = pts.get(i);
            int[] b = pts.get(i + 1);
            double len = Math.abs(b[0] - a[0]) + Math.abs(b[1] - a[1]);
            // Prefer horizontal segments strongly over vertical segments
            double score = (a[1] == b[1]) ? len * 3.0 : len;
            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        int[] a = pts.get(bestIdx);
        int[] b = pts.get(bestIdx + 1);
        double mx = pad + ((a[0] + b[0]) * 0.5 - minGx) * grid;
        double my = pad + ((a[1] + b[1]) * 0.5 - minGy) * grid;
        if (a[1] == b[1]) {
            return new double[]{mx, my - 9.0 * s};
        } else {
            return new double[]{mx + 14.0 * s, my};
        }
    }

    private static void appendDomainSeparator(
            StringBuilder sb,
            CircuitModel model,
            int minGy,
            double grid,
            double pad,
            double width,
            double s
    ) {
        if (model.getCircuitComponents().isEmpty() || model.getControlComponents().isEmpty()) {
            return;
        }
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
            double sepY = pad + ((maxPowerGy + minCtrlGy) * 0.5 - minGy) * grid;
            sb.append("  <g class=\"domain-separator\" opacity=\"0.65\">\n");
            sb.append(String.format(Locale.ROOT,
                    "    <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"var(--badge-stroke)\" stroke-width=\"1\" stroke-dasharray=\"6 4\" />\n",
                    pad * 0.6, sepY, width - pad * 0.6, sepY));
            sb.append(String.format(Locale.ROOT,
                    "    <text x=\"%.1f\" y=\"%.1f\" font-size=\"9\" font-weight=\"700\" fill=\"var(--text-muted)\" letter-spacing=\"0.8\">POWER STAGE</text>\n",
                    pad * 0.6, sepY - 6 * s));
            sb.append(String.format(Locale.ROOT,
                    "    <text x=\"%.1f\" y=\"%.1f\" font-size=\"9\" font-weight=\"700\" fill=\"var(--wire-ctrl)\" letter-spacing=\"0.8\">CONTROL &amp; MODULATION</text>\n",
                    pad * 0.6, sepY + 13 * s));
            sb.append("  </g>\n");
        }
    }

    private static void appendStyles(StringBuilder sb, boolean dark) {
        sb.append("  <style>\n");
        if (dark) {
            sb.append("    :root {\n");
            sb.append("      --bg: #090d16;\n");
            sb.append("      --grid-dot: #1e293b;\n");
            sb.append("      --wire-lk: #60a5fa;\n");
            sb.append("      --wire-ctrl: #34d399;\n");
            sb.append("      --wire-therm: #fbbf24;\n");
            sb.append("      --comp-stroke: #f1f5f9;\n");
            sb.append("      --comp-fill: #1e293b;\n");
            sb.append("      --comp-accent: #1e1b4b;\n");
            sb.append("      --text-main: #f8fafc;\n");
            sb.append("      --text-muted: #94a3b8;\n");
            sb.append("      --badge-bg: #0f172a;\n");
            sb.append("      --badge-stroke: #475569;\n");
            sb.append("      --badge-text: #93c5fd;\n");
            sb.append("      --pin-dot: #60a5fa;\n");
            sb.append("    }\n");
        } else {
            sb.append("    :root {\n");
            sb.append("      --bg: #f8fafc;\n");
            sb.append("      --grid-dot: #cbd5e1;\n");
            sb.append("      --wire-lk: #2563eb;\n");
            sb.append("      --wire-ctrl: #059669;\n");
            sb.append("      --wire-therm: #d97706;\n");
            sb.append("      --comp-stroke: #0f172a;\n");
            sb.append("      --comp-fill: #ffffff;\n");
            sb.append("      --comp-accent: #eff6ff;\n");
            sb.append("      --text-main: #0f172a;\n");
            sb.append("      --text-muted: #475569;\n");
            sb.append("      --badge-bg: #ffffff;\n");
            sb.append("      --badge-stroke: #94a3b8;\n");
            sb.append("      --badge-text: #1d4ed8;\n");
            sb.append("      --pin-dot: #2563eb;\n");
            sb.append("    }\n");
        }
        sb.append("    text { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; }\n");
        sb.append("    .wire-lk { fill: none; stroke: var(--wire-lk); stroke-width: 2.3; stroke-linecap: round; stroke-linejoin: round; }\n");
        sb.append("    .wire-control { fill: none; stroke: var(--wire-ctrl); stroke-width: 2.0; stroke-linecap: round; stroke-linejoin: round; }\n");
        sb.append("    .wire-thermal { fill: none; stroke: var(--wire-therm); stroke-width: 2.0; stroke-dasharray: 4 2; stroke-linecap: round; stroke-linejoin: round; }\n");
        sb.append("    .junction-dot { fill: var(--wire-lk); stroke: var(--bg); stroke-width: 1.0; }\n");
        sb.append("    .comp-body { fill: var(--comp-fill); stroke: var(--comp-stroke); stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }\n");
        sb.append("    .comp-lead { fill: none; stroke: var(--comp-stroke); stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }\n");
        sb.append("    .comp-name { font-size: 11px; font-weight: 700; fill: var(--text-main); }\n");
        sb.append("    .comp-val { font-size: 9.5px; font-weight: 500; fill: var(--text-muted); }\n");
        sb.append("    .net-badge { fill: var(--badge-bg); stroke: var(--badge-stroke); stroke-width: 1.0; rx: 4px; }\n");
        sb.append("    .net-text { font-size: 9px; font-weight: 600; fill: var(--badge-text); text-anchor: middle; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }\n");
        sb.append("  </style>\n");
    }

    private static void appendGrid(StringBuilder sb, double w, double h, double grid) {
        sb.append("  <defs>\n");
        sb.append(String.format(Locale.ROOT,
                "    <pattern id=\"grid\" width=\"%.1f\" height=\"%.1f\" patternUnits=\"userSpaceOnUse\">\n",
                grid, grid));
        sb.append(String.format(Locale.ROOT,
                "      <circle cx=\"%.1f\" cy=\"%.1f\" r=\"0.8\" fill=\"var(--grid-dot)\" />\n",
                grid / 2.0, grid / 2.0));
        sb.append("    </pattern>\n");
        sb.append("  </defs>\n");
        sb.append(String.format(Locale.ROOT,
                "  <rect width=\"%.1f\" height=\"%.1f\" fill=\"url(#grid)\" />\n", w, h));
    }

    private static void appendHeader(StringBuilder sb, String title, int compCount, int wireCount, double pad) {
        String t = (title != null && !title.isBlank()) ? title : "GeckoCIRCUITS Schematic";
        sb.append("  <g class=\"header\" opacity=\"0.9\">\n");
        sb.append(String.format(Locale.ROOT,
                "    <text x=\"%.1f\" y=\"%.1f\" font-size=\"13\" font-weight=\"700\" fill=\"var(--text-main)\">%s</text>\n",
                pad * 0.6, pad * 0.40, escapeXml(t)));
        sb.append(String.format(Locale.ROOT,
                "    <text x=\"%.1f\" y=\"%.1f\" font-size=\"10\" font-weight=\"500\" fill=\"var(--text-muted)\">%d components • %d nets</text>\n",
                pad * 0.6, pad * 0.62, compCount, wireCount));
        sb.append("  </g>\n");
    }

    private static void renderNetBadge(StringBuilder sb, String name, double x, double y) {
        double bw = Math.max(26.0, name.length() * 6.2 + 10.0);
        double bh = 14.0;
        sb.append(String.format(Locale.ROOT,
                "    <g transform=\"translate(%.1f, %.1f)\">\n", x - bw / 2.0, y - bh / 2.0));
        sb.append(String.format(Locale.ROOT,
                "      <rect class=\"net-badge\" width=\"%.1f\" height=\"%.1f\" />\n", bw, bh));
        sb.append(String.format(Locale.ROOT,
                "      <text class=\"net-text\" x=\"%.1f\" y=\"10\">%s</text>\n", bw / 2.0, escapeXml(name)));
        sb.append("    </g>\n");
    }

    private static void renderComponent(
            StringBuilder sb,
            ComponentData comp,
            int minGx,
            int minGy,
            double grid,
            double pad,
            double s
    ) {
        int[] pos = comp.getPosition();
        if (pos == null || pos.length < 2) return;

        double cx = pad + (pos[0] - minGx) * grid;
        double cy = pad + (pos[1] - minGy) * grid;
        int orient = comp.getOrientation();
        double rotDeg = orientationToAngle(orient);

        String name = comp.getName();
        String paramVal = formatPrimaryParam(comp);
        int typ = comp.getType();
        String family = comp.getFamily() != null ? comp.getFamily() : "LK";

        sb.append(String.format(Locale.ROOT,
                "    <!-- %s (%s typ %d) -->\n", escapeXml(name), family, typ));

        if ("CONTROL".equals(family)) {
            sb.append(String.format(Locale.ROOT,
                    "    <g transform=\"translate(%.1f, %.1f)\">\n", cx, cy));
            renderControlBlock(sb, comp, s, grid);
            sb.append("    </g>\n");
            renderControlLabels(sb, comp, cx, cy, s);
            return;
        }

        sb.append(String.format(Locale.ROOT,
                "    <g transform=\"translate(%.1f, %.1f) rotate(%.1f)\">\n", cx, cy, typ == 9 ? 0.0 : rotDeg));
        if ("THERM".equals(family)) {
            renderThermalComponent(sb, comp, s);
        } else {
            renderPowerComponent(sb, comp, s);
        }
        sb.append("    </g>\n");

        // Orientation-aware label placement: vertical components place labels to the right
        // of the symbol so text never collides with vertical wire leads.
        boolean isHorizontal = orient == 502 || orient == 504;
        if (typ == 9) {
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx, cy - 14.0 * s, escapeXml(name)));
            if (!paramVal.isBlank()) {
                sb.append(String.format(Locale.ROOT,
                        "    <text class=\"comp-val\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                        cx, cy + 20.0 * s, escapeXml(paramVal)));
            }
        } else if (typ == 31 || typ == 32 || typ == 50) {
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx, cy + 18.0 * s, escapeXml(name)));
        } else if (isHorizontal) {
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx, cy - 16.0 * s, escapeXml(name)));
            if (!paramVal.isBlank()) {
                sb.append(String.format(Locale.ROOT,
                        "    <text class=\"comp-val\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                        cx, cy + 23.0 * s, escapeXml(paramVal)));
            }
        } else {
            double labelX = cx + 16.0 * s;
            if (!paramVal.isBlank()) {
                sb.append(String.format(Locale.ROOT,
                        "    <text class=\"comp-name\" text-anchor=\"start\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                        labelX, cy - 2.0 * s, escapeXml(name)));
                sb.append(String.format(Locale.ROOT,
                        "    <text class=\"comp-val\" text-anchor=\"start\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                        labelX, cy + 11.0 * s, escapeXml(paramVal)));
            } else {
                sb.append(String.format(Locale.ROOT,
                        "    <text class=\"comp-name\" text-anchor=\"start\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                        labelX, cy + 4.0 * s, escapeXml(name)));
            }
        }
    }

    private static void renderControlLabels(StringBuilder sb, ComponentData comp, double cx, double cy, double s) {
        int typ = comp.getType();
        String name = comp.getName();
        String target = extractCoupledTarget(comp);

        if (typ == 1 || typ == 2 || typ == 1001 || typ == 1002 || typ == 1003) {
            // Probe: label to the left or above so output wire to the right is clear
            String title = !target.isBlank() ? (name + " (" + target + ")") : name;
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"end\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx - 16.0 * s, cy + 4.0 * s, escapeXml(title)));
        } else if (typ == 6 || typ == 1000) {
            // Gate driver: label to the right with target switch arrow
            String title = !target.isBlank() ? (name + " → " + target) : name;
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"start\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx + 14.0 * s, cy + 4.0 * s, escapeXml(title)));
        } else {
            sb.append(String.format(Locale.ROOT,
                    "    <text class=\"comp-name\" text-anchor=\"middle\" x=\"%.1f\" y=\"%.1f\">%s</text>\n",
                    cx, cy - 18.0 * s, escapeXml(name)));
        }
    }

    private static String extractCoupledTarget(ComponentData comp) {
        String[] pstrs = comp.getParameterStrings();
        if (pstrs != null && pstrs.length > 0 && pstrs[0] != null) {
            String t = pstrs[0].trim();
            if (t.startsWith("/")) t = t.substring(1);
            if (!t.isBlank() && !t.equalsIgnoreCase("NIX_NIX_NIX") && !t.equals("0")) {
                return t;
            }
        }
        return "";
    }

    private static double orientationToAngle(int orientation) {
        return switch (orientation) {
            case 501 -> 180.0; // SOUTH_NORTH
            case 502 -> 270.0; // WEST_EAST: local -p (top) rotates to -p (left), +p (bottom) to +p (right)
            case 504 -> 90.0;  // EAST_WEST: local -p (top) rotates to +p (right), +p (bottom) to -p (left)
            default -> 0.0;    // NORTH_SOUTH
        };
    }

    private static void renderPowerComponent(StringBuilder sb, ComponentData comp, double s) {
        int typ = comp.getType();
        double p = 2.0 * DEFAULT_GRID * s; // 2 grid units half-pitch (44px from center to each terminal, 88px total)

        switch (typ) {
            case 1 -> { // Resistor (IEC rectangle)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -12.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 12.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <rect class=\"comp-body\" x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"1.5\" />\n",
                        -5.5 * s, -12.0 * s, 11.0 * s, 24.0 * s));
            }
            case 2, 12, 13 -> { // Inductor (4 smooth coil arches + polarity dot for coupled LK_LKOP2)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -14.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 14.0 * s, p));
                sb.append(String.format(Locale.ROOT,
                        "      <path class=\"comp-lead\" d=\"M 0,%.1f A %.1f,%.1f 0 0,1 0,%.1f A %.1f,%.1f 0 0,1 0,%.1f A %.1f,%.1f 0 0,1 0,%.1f A %.1f,%.1f 0 0,1 0,%.1f\" stroke-width=\"2.0\" />\n",
                        -14.0 * s,
                        4.2 * s, 3.5 * s, -7.0 * s,
                        4.2 * s, 3.5 * s, 0.0,
                        4.2 * s, 3.5 * s, 7.0 * s,
                        4.2 * s, 3.5 * s, 14.0 * s));
                if (typ == 12) {
                    // Dotted polarity marker adjacent to terminal A (nodes[0])
                    sb.append(String.format(Locale.ROOT,
                            "      <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"var(--comp-stroke)\" />\n",
                            8.5 * s, -12.5 * s, 2.6 * s));
                }
            }
            case 9 -> { // Mutual inductance coupling badge (LK_M: non-electrical)
                sb.append(String.format(Locale.ROOT,
                        "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-dasharray=\"3 2\" />\n",
                        -17.0 * s, -7.0 * s, -17.0 * s, 7.0 * s));
                sb.append(String.format(Locale.ROOT,
                        "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-dasharray=\"3 2\" />\n",
                        17.0 * s, -7.0 * s, 17.0 * s, 7.0 * s));
                sb.append(String.format(Locale.ROOT,
                        "      <rect class=\"comp-body\" x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"4\" fill=\"var(--comp-accent)\" />\n",
                        -14.0 * s, -9.0 * s, 28.0 * s, 18.0 * s));
                sb.append(String.format(Locale.ROOT,
                        "      <text font-size=\"9\" font-weight=\"700\" fill=\"var(--text-main)\" text-anchor=\"middle\" x=\"0\" y=\"%.1f\">M</text>\n",
                        3.2 * s));
            }
            case 3 -> { // Capacitor (parallel plates)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -3.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 3.5 * s, p));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.6\" />\n",
                        -11.0 * s, -3.5 * s, 11.0 * s, -3.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.6\" />\n",
                        -11.0 * s, 3.5 * s, 11.0 * s, 3.5 * s));
            }
            case 4 -> { // Voltage Source (AC or DC)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -13.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 13.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <circle class=\"comp-body\" cx=\"0\" cy=\"0\" r=\"%.1f\" />\n", 13.0 * s));
                double[] raw = comp.getRawParameters();
                boolean isAc = (raw != null && raw.length > 0 && Math.abs(raw[0] - 402.0) < 0.5)
                        || comp.getName().toUpperCase(Locale.ROOT).contains("AC");
                if (isAc) {
                    sb.append(String.format(Locale.ROOT,
                            "      <path class=\"comp-lead\" d=\"M %.1f,0 Q %.1f,%.1f 0,0 Q %.1f,%.1f %.1f,0\" stroke-width=\"1.8\" />\n",
                            -6.5 * s, -3.2 * s, -6.5 * s, 3.2 * s, 6.5 * s, 6.5 * s));
                } else {
                    // Plus at -y (termA), Minus at +y (termB)
                    sb.append(String.format(Locale.ROOT,
                            "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.6\" />\n",
                            -3.5 * s, -5.5 * s, 3.5 * s, -5.5 * s));
                    sb.append(String.format(Locale.ROOT,
                            "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.6\" />\n",
                            -9.0 * s, -2.0 * s));
                    sb.append(String.format(Locale.ROOT,
                            "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.6\" />\n",
                            -3.5 * s, 6.0 * s, 3.5 * s, 6.0 * s));
                }
            }
            case 5 -> { // Current Source
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -13.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 13.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <circle class=\"comp-body\" cx=\"0\" cy=\"0\" r=\"%.1f\" />\n", 13.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.8\" />\n", -7.0 * s, 7.0 * s));
                sb.append(String.format(Locale.ROOT, "      <polygon points=\"0,%.1f %.1f,%.1f %.1f,%.1f\" fill=\"var(--comp-stroke)\" />\n",
                        7.5 * s, -3.5 * s, 2.5 * s, 3.5 * s, 2.5 * s));
            }
            case 6, 8 -> { // Diode (6) / Thyristor (8)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -7.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 7.5 * s, p));
                sb.append(String.format(Locale.ROOT,
                        "      <polygon class=\"comp-body\" points=\"%.1f,%.1f %.1f,%.1f 0,%.1f\" />\n",
                        -8.0 * s, -7.5 * s, 8.0 * s, -7.5 * s, 7.5 * s));
                sb.append(String.format(Locale.ROOT,
                        "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.2\" />\n",
                        -8.5 * s, 7.5 * s, 8.5 * s, 7.5 * s));
                if (typ == 8) { // Thyristor gate lead
                    sb.append(String.format(Locale.ROOT,
                            "      <polyline class=\"comp-lead\" points=\"0,%.1f %.1f,%.1f %.1f,%.1f\" />\n",
                            7.5 * s, -6.0 * s, 11.5 * s, -11.0 * s, 11.5 * s));
                }
            }
            case 10, 11 -> { // IGBT (typ 10)
                // Collector (-p) and Emitter (+p) leads scaled to match resistor/diode proportion
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 11.0 * s, p));
                // Gate stub & plate (insulated gate)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" />\n", -14.0 * s, -7.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.0\" />\n",
                        -7.5 * s, -9.0 * s, -7.5 * s, 9.0 * s));
                // Solid channel bar
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.4\" />\n",
                        -4.0 * s, -10.0 * s, -4.0 * s, 10.0 * s));
                // Collector diagonal & Emitter diagonal with arrow
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.8\" />\n",
                        -4.0 * s, -4.5 * s, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.8\" />\n",
                        -4.0 * s, 4.5 * s, 11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <polygon points=\"0,%.1f %.1f,%.1f %.1f,%.1f\" fill=\"var(--comp-stroke)\" />\n",
                        11.0 * s, -4.5 * s, 8.2 * s, -0.6 * s, 5.5 * s));
            }
            case 23 -> { // Ideal Transformer (4-pin: primary at -grid, secondary at +grid)
                double wx = DEFAULT_GRID * s; // 1 grid unit offset left/right
                // Primary winding (-wx)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n", -wx, -p, -wx, -14.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n", -wx, 14.0 * s, -wx, p));
                sb.append(String.format(Locale.ROOT,
                        "      <path class=\"comp-lead\" d=\"M %.1f,%.1f A %.1f,%.1f 0 0,1 %.1f,%.1f A %.1f,%.1f 0 0,1 %.1f,0 A %.1f,%.1f 0 0,1 %.1f,%.1f A %.1f,%.1f 0 0,1 %.1f,%.1f\" stroke-width=\"2.0\" />\n",
                        -wx, -14.0 * s,
                        4.2 * s, 3.5 * s, -wx, -7.0 * s,
                        4.2 * s, 3.5 * s, -wx,
                        4.2 * s, 3.5 * s, -wx, 7.0 * s,
                        4.2 * s, 3.5 * s, -wx, 14.0 * s));
                // Core lines
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.6\" />\n",
                        -2.0 * s, -14.0 * s, -2.0 * s, 14.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.6\" />\n",
                        2.0 * s, -14.0 * s, 2.0 * s, 14.0 * s));
                // Secondary winding (+wx)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n", wx, -p, wx, -14.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n", wx, 14.0 * s, wx, p));
                sb.append(String.format(Locale.ROOT,
                        "      <path class=\"comp-lead\" d=\"M %.1f,%.1f A %.1f,%.1f 0 0,0 %.1f,%.1f A %.1f,%.1f 0 0,0 %.1f,0 A %.1f,%.1f 0 0,0 %.1f,%.1f A %.1f,%.1f 0 0,0 %.1f,%.1f\" stroke-width=\"2.0\" />\n",
                        wx, -14.0 * s,
                        4.2 * s, 3.5 * s, wx, -7.0 * s,
                        4.2 * s, 3.5 * s, wx,
                        4.2 * s, 3.5 * s, wx, 7.0 * s,
                        4.2 * s, 3.5 * s, wx, 14.0 * s));
            }
            case 28 -> { // MOSFET (typ 28)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 11.0 * s, p));
                // Gate plate
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" />\n", -14.0 * s, -7.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.0\" />\n",
                        -7.5 * s, -9.0 * s, -7.5 * s, 9.0 * s));
                // 3-segment channel bar
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.0\" />\n",
                        -4.0 * s, -10.0 * s, -4.0 * s, -5.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.0\" />\n",
                        -4.0 * s, -2.5 * s, -4.0 * s, 2.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.0\" />\n",
                        -4.0 * s, 5.0 * s, -4.0 * s, 10.0 * s));
                // Drain/Source connections
                sb.append(String.format(Locale.ROOT, "      <polyline class=\"comp-lead\" points=\"%.1f,%.1f 0,%.1f 0,%.1f\" />\n",
                        -4.0 * s, -7.5 * s, -7.5 * s, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <polyline class=\"comp-lead\" points=\"%.1f,0 0,0 0,%.1f %.1f,%.1f\" />\n",
                        -4.0 * s, 7.5 * s, -4.0 * s, 7.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 7.5 * s, 11.0 * s));
            }
            case 33 -> { // BJT (typ 33: 3-pin with base terminal at (-p, 0))
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 11.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" />\n", -p, -4.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.4\" />\n",
                        -4.0 * s, -10.0 * s, -4.0 * s, 10.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.8\" />\n",
                        -4.0 * s, -4.5 * s, -11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke-width=\"1.8\" />\n",
                        -4.0 * s, 4.5 * s, 11.0 * s));
                sb.append(String.format(Locale.ROOT, "      <polygon points=\"0,%.1f %.1f,%.1f %.1f,%.1f\" fill=\"var(--comp-stroke)\" />\n",
                        11.0 * s, -4.5 * s, 8.2 * s, -0.6 * s, 5.5 * s));
            }
            case 7 -> { // Ideal Switch (contact blade)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -8.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 8.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <circle class=\"comp-body\" cx=\"0\" cy=\"%.1f\" r=\"%.1f\" />\n", -8.0 * s, 2.2 * s));
                sb.append(String.format(Locale.ROOT, "      <circle class=\"comp-body\" cx=\"0\" cy=\"%.1f\" r=\"%.1f\" />\n", 8.0 * s, 2.2 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"2.2\" />\n",
                        8.0 * s, -7.5 * s, -6.5 * s));
            }
            case 31, 32 -> { // Global Terminal / Ground
                // Lead runs from pin at (0, -p) to ground bars starting at (0, 0)
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"0\" />\n", -p));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" stroke-width=\"2.4\" />\n",
                        -10.0 * s, 10.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.9\" />\n",
                        -6.5 * s, 3.5 * s, 6.5 * s, 3.5 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke-width=\"1.5\" />\n",
                        -3.0 * s, 7.0 * s, 3.0 * s, 7.0 * s));
            }
            default -> { // Generic 2-terminal block
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", -p, -10.0 * s));
                sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" />\n", 10.0 * s, p));
                sb.append(String.format(Locale.ROOT, "      <rect class=\"comp-body\" x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"3\" />\n",
                        -10.0 * s, -10.0 * s, 20.0 * s, 20.0 * s));
            }
        }
    }

    private static void renderControlBlock(StringBuilder sb, ComponentData comp, double s, double grid) {
        int typ = comp.getType();
        double twoGrid = 2.0 * grid;

        if (typ == 1 || typ == 2 || typ == 5 || typ == 1001 || typ == 1002 || typ == 1003) { // Probes & Scope
            // Output pin is at +2 grid units right
            sb.append(String.format(Locale.ROOT, "      <line class=\"wire-control\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" />\n", 12.0 * s, twoGrid));
            sb.append(String.format(Locale.ROOT, "      <circle class=\"comp-body\" cx=\"0\" cy=\"0\" r=\"%.1f\" fill=\"var(--comp-accent)\" stroke=\"var(--wire-ctrl)\" />\n", 12.0 * s));
            String badge = (typ == 1 || typ == 1001) ? "V" : (typ == 2 || typ == 1002) ? "A" : "OSC";
            sb.append(String.format(Locale.ROOT,
                    "      <text font-size=\"10\" font-weight=\"bold\" fill=\"var(--text-main)\" text-anchor=\"middle\" x=\"0\" y=\"3.5\">%s</text>\n", badge));
        } else if (typ == 6 || typ == 1000) { // Gate driver block
            // Input pin is at -2 grid units left
            sb.append(String.format(Locale.ROOT, "      <line class=\"wire-control\" x1=\"%.1f\" y1=\"0\" x2=\"%.1f\" y2=\"0\" />\n", -twoGrid, -10.0 * s));
            sb.append(String.format(Locale.ROOT,
                    "      <polygon class=\"comp-body\" points=\"%.1f,%.1f %.1f,0 %.1f,%.1f\" fill=\"var(--comp-accent)\" stroke=\"var(--wire-ctrl)\" />\n",
                    -10.0 * s, -9.0 * s, 10.0 * s, -10.0 * s, 9.0 * s));
            sb.append("      <text font-size=\"7.5\" font-weight=\"bold\" fill=\"var(--wire-ctrl)\" text-anchor=\"middle\" x=\"-3.5\" y=\"2.5\">G</text>\n");
        } else { // Script / IC / Math block
            String[] xLabels = comp.getTerminalXLabels();
            String[] yLabels = comp.getTerminalYLabels();
            int nIn = countValidLabels(xLabels);
            int nOut = countValidLabels(yLabels);
            Object anzXin = comp.getParameters().get("anzXIN");
            Object anzYout = comp.getParameters().get("anzYOUT");
            if (anzXin instanceof Number n) nIn = Math.max(nIn, n.intValue());
            if (anzYout instanceof Number n) nOut = Math.max(nOut, n.intValue());
            int maxPins = Math.max(1, Math.max(nIn, nOut));

            double topY = -14.0 * s;
            double bottomY = (maxPins - 1) * grid + 14.0 * s;
            double boxH = bottomY - topY;
            double boxW = 48.0 * s;

            // Input leads & pin dots
            for (int i = 0; i < Math.max(1, nIn); i++) {
                double py = i * grid;
                sb.append(String.format(Locale.ROOT, "      <line class=\"wire-control\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n",
                        -twoGrid, py, -boxW / 2.0, py));
                sb.append(String.format(Locale.ROOT, "      <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"var(--wire-ctrl)\" />\n",
                        -boxW / 2.0, py, 2.2 * s));
            }
            // Output leads & pin dots
            for (int j = 0; j < Math.max(1, nOut); j++) {
                double py = j * grid;
                sb.append(String.format(Locale.ROOT, "      <line class=\"wire-control\" x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" />\n",
                        boxW / 2.0, py, twoGrid, py));
                sb.append(String.format(Locale.ROOT, "      <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"var(--wire-ctrl)\" />\n",
                        boxW / 2.0, py, 2.2 * s));
            }

            sb.append(String.format(Locale.ROOT,
                    "      <rect class=\"comp-body\" x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"5\" fill=\"var(--comp-accent)\" stroke=\"var(--wire-ctrl)\" />\n",
                    -boxW / 2.0, topY, boxW, boxH));

            String label = resolveControlBadgeLabel(comp);
            double midY = (topY + bottomY) * 0.5 + 3.5 * s;
            sb.append(String.format(Locale.ROOT,
                    "      <text font-size=\"8.5\" font-weight=\"bold\" fill=\"var(--text-main)\" text-anchor=\"middle\" x=\"0\" y=\"%.1f\">%s</text>\n",
                    midY, escapeXml(label)));
        }
    }

    /**
     * Resolves a concise schematic symbol badge for a control block based on its
     * component type code, falling back to name-based heuristics for script blocks.
     */
    private static String resolveControlBadgeLabel(ComponentData comp) {
        int typ = comp.getType();
        return switch (typ) {
            case 3, 1005 -> "CONST";
            case 4, 1004 -> "SIG";
            case 7, 1006 -> "GAIN";
            case 8, 1008 -> "PT1";
            case 9, 1031 -> "PT2";
            case 10, 1007 -> "PI";
            case 11, 1030 -> "HYS";
            case 12, 1018 -> "+";
            case 13, 1017 -> "−";
            case 14, 1019 -> "×";
            case 15, 1020 -> "÷";
            case 18, 1013 -> "NOT";
            case 19, 1011 -> "AND";
            case 20, 1012 -> "OR";
            case 21, 1035 -> "XOR";
            case 25, 1015 -> "Z⁻¹";
            case 26, 1033 -> "S/H";
            case 27, 1021 -> "LIMIT";
            case 29, 1032 -> "PD";
            case 32, 1022 -> "|x|";
            case 33, 1044 -> "ROUND";
            case 34, 1026 -> "SIN";
            case 35, 1038 -> "ASIN";
            case 36, 1027 -> "COS";
            case 37, 1039 -> "ACOS";
            case 38, 1040 -> "TAN";
            case 39, 1041 -> "ATAN";
            case 40, 1024 -> "EXP";
            case 41, 1025 -> "LN";
            case 42, 1042 -> "x²";
            case 43, 1023 -> "√x";
            case 44, 1043 -> "xʸ";
            case 45, 1036 -> ">=";
            case 46, 1010 -> "CMP";
            case 47, 1046 -> "==";
            case 48, 1047 -> "!=";
            case 49, 1028 -> "MIN";
            case 50, 1029 -> "MAX";
            case 51, 1045 -> "SIGN";
            case 53, 1048 -> "CNT";
            case 58, 1034 -> "TIME";
            case 59, 1058 -> "SM";
            case 61, 1016 -> "SCRIPT";
            case 63, 1055 -> "SV";
            case 64, 1009 -> "INT";
            case 65, 1049 -> "dq";
            case 66, 1050 -> "abc";
            case 72, 1051 -> "THYR";
            case 76, 1052 -> "PMSM";
            case 77, 1053 -> "SVPWM";
            case 82, 1056 -> "SDFT";
            case 84, 1014 -> "MUX";
            case 85, 1054 -> "DEMUX";
            case 88 -> "C/C++";
            case 1037 -> "DT";
            default -> {
                String upper = comp.getName() != null ? comp.getName().toUpperCase(Locale.ROOT) : "";
                if (upper.contains("SPWM")) yield "SPWM";
                if (upper.contains("PI")) yield "PI / PWM";
                yield "MCU";
            }
        };
    }

    private static int countValidLabels(String[] labels) {
        if (labels == null) return 0;
        int c = 0;
        for (String l : labels) {
            if (l != null && !l.isBlank() && !l.equalsIgnoreCase("NIX_NIX_NIX")) {
                c++;
            }
        }
        return c;
    }

    private static void renderThermalComponent(StringBuilder sb, ComponentData comp, double s) {
        int typ = comp.getType();
        double p = 2.0 * DEFAULT_GRID * s;
        if (typ == 50) { // Thermal Ground
            sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"0\" stroke=\"var(--wire-therm)\" />\n", -p));
            sb.append(String.format(Locale.ROOT, "      <circle cx=\"0\" cy=\"0\" r=\"%.1f\" fill=\"var(--wire-therm)\" />\n", 4.0 * s));
            sb.append("      <text font-size=\"8\" font-weight=\"bold\" fill=\"var(--wire-therm)\" text-anchor=\"middle\" x=\"0\" y=\"12\">T_amb</text>\n");
        } else {
            sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke=\"var(--wire-therm)\" />\n", -p, -12.0 * s));
            sb.append(String.format(Locale.ROOT, "      <line class=\"comp-lead\" x1=\"0\" y1=\"%.1f\" x2=\"0\" y2=\"%.1f\" stroke=\"var(--wire-therm)\" />\n", 12.0 * s, p));
            sb.append(String.format(Locale.ROOT,
                    "      <rect class=\"comp-body\" x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"3\" stroke=\"var(--wire-therm)\" />\n",
                    -12.0 * s, -12.0 * s, 24.0 * s, 24.0 * s));
            sb.append("      <text font-size=\"8\" font-weight=\"bold\" fill=\"var(--wire-therm)\" text-anchor=\"middle\" x=\"0\" y=\"3\">TH</text>\n");
        }
    }

    private static String formatPrimaryParam(ComponentData comp) {
        int typ = comp.getType();
        double[] raw = comp.getRawParameters();
        if (raw == null || raw.length == 0) {
            String[] pstrs = comp.getParameterStrings();
            if (pstrs != null && pstrs.length > 0 && !pstrs[0].equals("NIX_NIX_NIX")) {
                return pstrs[0];
            }
            return "";
        }

        return switch (typ) {
            case 1 -> formatEng(raw[0], "Ω");
            case 2, 12, 13 -> formatEng(raw[0], "H");
            case 3 -> formatEng(raw[0], "F");
            case 4 -> {
                boolean isAc = Math.abs(raw[0] - 402.0) < 0.5;
                if (isAc && raw.length > 2) {
                    yield String.format(Locale.ROOT, "%.0fV %.0fHz", raw[1], raw[2]);
                } else if (raw.length > 1) {
                    yield String.format(Locale.ROOT, "%.0fV", raw[1]);
                }
                yield "";
            }
            case 5 -> raw.length > 1 ? String.format(Locale.ROOT, "%.2fA", raw[1]) : "";
            case 9 -> raw.length > 0 ? String.format(Locale.ROOT, "k=%.3f", raw[0]) : "";
            case 10, 11 -> {
                if (raw.length > 2 && raw[1] > 0 && raw[2] > 0) {
                    yield String.format(Locale.ROOT, "%.1fV / %s", raw[1], formatEng(raw[2], "Ω"));
                }
                yield "";
            }
            case 28 -> raw.length > 2 && raw[2] > 0 ? formatEng(raw[2], "Ω") : "";
            default -> "";
        };
    }

    private static String formatEng(double val, String unit) {
        if (Math.abs(val) < 1e-15) return "0 " + unit;
        double abs = Math.abs(val);
        if (abs >= 1e6) return trimZeros(val / 1e6) + " M" + unit;
        if (abs >= 1e3) return trimZeros(val / 1e3) + " k" + unit;
        if (abs >= 1.0) return trimZeros(val) + " " + unit;
        if (abs >= 1e-3) return trimZeros(val * 1e3) + " m" + unit;
        if (abs >= 1e-6) return trimZeros(val * 1e6) + " µ" + unit;
        if (abs >= 1e-9) return trimZeros(val * 1e9) + " n" + unit;
        return String.format(Locale.ROOT, "%.1e %s", val, unit);
    }

    private static String trimZeros(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) {
            return String.format(Locale.ROOT, "%.0f", v);
        }
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) {
            if (s.endsWith(".")) {
                s = s.substring(0, s.length() - 1);
                break;
            }
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
