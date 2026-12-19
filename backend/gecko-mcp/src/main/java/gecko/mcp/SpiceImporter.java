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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight importer converting SPICE netlists ({@code .cir}/{@code .sp}/{@code .net})
 * and LTspice schematics ({@code .asc}) into runnable GeckoCIRCUITS {@code .ipes} projects
 * via {@link CircuitBuilder}.
 */
final class SpiceImporter {

    private static final Pattern NUMBER_PREFIX = Pattern.compile(
            "^([+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?)(meg|mil|t|g|k|m|u|n|p|f)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SIN_PATTERN = Pattern.compile(
            "SIN\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PULSE_PATTERN = Pattern.compile(
            "PULSE\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);

    private SpiceImporter() {
    }

    /**
     * Imports a SPICE netlist ({@code .cir}/{@code .sp}/{@code .net}) or LTspice
     * schematic ({@code .asc}) from disk or inline text and writes a runnable
     * GeckoCIRCUITS {@code .ipes} file via {@link CircuitBuilder}.
     *
     * @param args tool arguments containing {@code output_path} plus {@code input_path} or {@code content}
     * @return status map with detected format, output path, imported count, skipped lines, and warnings
     * @throws IOException if reading the source file or writing the output file fails
     */
    static Map<String, Object> importSpice(Map<String, Object> args) throws IOException {
        String outputPathStr = args.get("output_path") != null ? String.valueOf(args.get("output_path")) : null;
        if (outputPathStr == null || outputPathStr.isBlank()) {
            throw new IllegalArgumentException("output_path is required");
        }
        String rawText;
        if (args.get("content") instanceof String content && !content.isBlank()) {
            rawText = content;
        } else if (args.get("input_path") instanceof String inPathStr && !inPathStr.isBlank()) {
            Path inPath = IpesSupport.resolve(inPathStr);
            if (!Files.exists(inPath)) {
                throw new IllegalArgumentException("Input SPICE/ASC file not found: " + inPath);
            }
            rawText = Files.readString(inPath, StandardCharsets.UTF_8);
        } else {
            throw new IllegalArgumentException("Either input_path or content must be provided");
        }

        double duration = args.get("duration") instanceof Number n ? n.doubleValue() : 0.01;
        double dt = args.get("dt") instanceof Number n ? n.doubleValue() : 1e-6;

        boolean isAsc = isLtspiceAsc(rawText);
        List<Map<String, Object>> components = new ArrayList<>();
        List<Map<String, Object>> coupledInductors = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (isAsc) {
            parseLtspiceAsc(rawText, components, skipped, warnings);
        } else {
            parseNetlist(rawText, components, coupledInductors, skipped, warnings);
        }

        if (components.isEmpty()) {
            throw new IllegalArgumentException("No supported circuit components found in "
                    + (isAsc ? "LTspice .asc" : "SPICE netlist") + " input");
        }

        Map<String, Object> builderArgs = new LinkedHashMap<>();
        builderArgs.put("output_path", outputPathStr);
        builderArgs.put("simulation", Map.of("duration", duration, "dt", dt));
        builderArgs.put("components", components);
        if (!coupledInductors.isEmpty()) {
            builderArgs.put("coupled_inductors", coupledInductors);
        }

        Map<String, Object> created = CircuitBuilder.create(builderArgs);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("format_detected", isAsc ? "ltspice_asc" : "spice_netlist");
        out.put("output_path", created.getOrDefault("output_path", IpesSupport.resolve(outputPathStr).toString()));
        out.put("imported_components", components.size());
        out.put("skipped_lines", skipped);
        out.put("warnings", warnings);
        out.put("builder_result", created);
        return out;
    }

    private static boolean isLtspiceAsc(String text) {
        return text.contains("Version 4") && (text.contains("\nSYMBOL ") || text.contains("\r\nSYMBOL ") || text.startsWith("SYMBOL "));
    }

    private static void parseNetlist(
            String text,
            List<Map<String, Object>> components,
            List<Map<String, Object>> coupledInductors,
            List<String> skipped,
            List<String> warnings) {
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("*") || line.startsWith(";")) {
                continue;
            }
            if (line.startsWith(".")) {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.startsWith(".model ") || lower.startsWith(".subckt ")) {
                    warnings.add("SPICE directive ignored (review device parameters manually): " + line);
                }
                continue;
            }
            if (i == 0 && !line.matches("^[RLCDVISMQKrlcdvismqk].*")) {
                // SPICE title line
                continue;
            }
            String[] tok = line.split("\\s+");
            if (tok.length < 3) {
                skipped.add(line);
                continue;
            }
            String name = tok[0];
            char prefix = Character.toUpperCase(name.charAt(0));
            switch (prefix) {
                case 'R' -> {
                    if (tok.length >= 4) {
                        double val = parseSpiceNumber(tok[3], 10.0, warnings, name);
                        components.add(comp(name, "RESISTOR", List.of(normNode(tok[1]), normNode(tok[2])),
                                Map.of("resistance", val)));
                    }
                }
                case 'L' -> {
                    if (tok.length >= 4) {
                        double val = parseSpiceNumber(tok[3], 100e-6, warnings, name);
                        components.add(comp(name, "INDUCTOR", List.of(normNode(tok[1]), normNode(tok[2])),
                                Map.of("inductance", val)));
                    }
                }
                case 'C' -> {
                    if (tok.length >= 4) {
                        double val = parseSpiceNumber(tok[3], 10e-6, warnings, name);
                        components.add(comp(name, "CAPACITOR", List.of(normNode(tok[1]), normNode(tok[2])),
                                Map.of("capacitance", val)));
                    }
                }
                case 'D' -> {
                    if (tok.length >= 3) {
                        components.add(comp(name, "DIODE", List.of(normNode(tok[1]), normNode(tok[2])), Map.of()));
                    }
                }
                case 'V' -> {
                    if (tok.length >= 4) {
                        String rest = tailAfterToken(line, 3);
                        Matcher sinM = SIN_PATTERN.matcher(rest);
                        Matcher pulseM = PULSE_PATTERN.matcher(rest);
                        if (sinM.find()) {
                            String[] p = sinM.group(1).trim().split("[\\s,]+");
                            double vOff = p.length > 0 ? parseSpiceNumber(p[0], 0.0, warnings, name) : 0.0;
                            double vAmp = p.length > 1 ? parseSpiceNumber(p[1], 10.0, warnings, name) : 10.0;
                            double freq = p.length > 2 ? parseSpiceNumber(p[2], 50.0, warnings, name) : 50.0;
                            double phiDeg = p.length > 5 ? parseSpiceNumber(p[5], 0.0, warnings, name) : 0.0;
                            Map<String, Object> sinParams = new LinkedHashMap<>();
                            sinParams.put("amplitude", vAmp);
                            sinParams.put("frequency", freq);
                            sinParams.put("offset", vOff);
                            if (phiDeg != 0.0) {
                                sinParams.put("phase_deg", phiDeg);
                            }
                            components.add(comp(name, "AC_VOLTAGE", List.of(normNode(tok[1]), normNode(tok[2])),
                                    sinParams));
                        } else if (pulseM.find()) {
                            String[] p = pulseM.group(1).trim().split("[\\s,]+");
                            double v2 = p.length > 1 ? parseSpiceNumber(p[1], 10.0, warnings, name) : 10.0;
                            warnings.add("PULSE source '" + name + "' imported as DC voltage (" + v2 + " V); configure switching gate explicitly.");
                            components.add(comp(name, "DC_VOLTAGE", List.of(normNode(tok[1]), normNode(tok[2])),
                                    Map.of("voltage", v2)));
                        } else {
                            String dcToken = "DC".equalsIgnoreCase(tok[3]) && tok.length >= 5 ? tok[4] : tok[3];
                            double v = parseSpiceNumber(dcToken, 10.0, warnings, name);
                            components.add(comp(name, "DC_VOLTAGE", List.of(normNode(tok[1]), normNode(tok[2])),
                                    Map.of("voltage", v)));
                        }
                    }
                }
                case 'I' -> {
                    if (tok.length >= 4) {
                        String dcToken = "DC".equalsIgnoreCase(tok[3]) && tok.length >= 5 ? tok[4] : tok[3];
                        double a = parseSpiceNumber(dcToken, 1.0, warnings, name);
                        components.add(comp(name, "CURRENT_SOURCE", List.of(normNode(tok[1]), normNode(tok[2])),
                                Map.of("current", a)));
                    }
                }
                case 'S', 'M', 'Q' -> {
                    if (tok.length >= 3) {
                        String geckoType = prefix == 'M' ? "MOSFET" : prefix == 'Q' ? "IGBT" : "SWITCH";
                        components.add(comp(name, geckoType, List.of(normNode(tok[1]), normNode(tok[2])), Map.of()));
                        warnings.add("Mapped '" + name + "' to ideal/power " + geckoType + "; review gate drive mapping.");
                    }
                }
                case 'K' -> {
                    if (tok.length >= 4) {
                        double k = parseSpiceNumber(tok[3], 0.99, warnings, name);
                        Map<String, Object> coupler = new LinkedHashMap<>();
                        coupler.put("name", name);
                        coupler.put("inductors", List.of(tok[1], tok[2]));
                        coupler.put("k", k);
                        coupledInductors.add(coupler);
                    } else {
                        skipped.add(line);
                    }
                }
                default -> skipped.add(line);
            }
        }
    }

    private static void parseLtspiceAsc(
            String text,
            List<Map<String, Object>> components,
            List<String> skipped,
            List<String> warnings) {
        String[] lines = text.split("\\r?\\n");
        String curSym = null;
        String curName = null;
        String curVal = null;
        int idx = 0;

        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("SYMBOL ")) {
                if (curSym != null) {
                    emitAscSymbol(curSym, curName, curVal, ++idx, components, skipped, warnings);
                }
                String[] parts = line.split("\\s+");
                curSym = parts.length >= 2 ? parts[1].toLowerCase(Locale.ROOT) : "";
                curName = null;
                curVal = null;
            } else if (line.startsWith("SYMATTR InstName ")) {
                curName = line.substring("SYMATTR InstName ".length()).trim();
            } else if (line.startsWith("SYMATTR Value ")) {
                curVal = line.substring("SYMATTR Value ".length()).trim();
            }
        }
        if (curSym != null) {
            emitAscSymbol(curSym, curName, curVal, ++idx, components, skipped, warnings);
        }
        warnings.add("LTspice .asc symbolic import synthesizes auto-routed topology; verify exact wire node connectivity.");
    }

    private static void emitAscSymbol(
            String sym,
            String name,
            String val,
            int idx,
            List<Map<String, Object>> components,
            List<String> skipped,
            List<String> warnings) {
        String n = name != null && !name.isBlank() ? name : "COMP_" + idx;
        List<String> defaultNodes = List.of("n" + idx, "0");
        if (sym.endsWith("res") || sym.equals("res2")) {
            double r = parseSpiceNumber(val != null ? val : "10", 10.0, warnings, n);
            components.add(comp(n, "RESISTOR", defaultNodes, Map.of("resistance", r)));
        } else if (sym.endsWith("ind") || sym.equals("ind2")) {
            double l = parseSpiceNumber(val != null ? val : "100u", 100e-6, warnings, n);
            components.add(comp(n, "INDUCTOR", defaultNodes, Map.of("inductance", l)));
        } else if (sym.endsWith("cap") || sym.equals("polcap")) {
            double c = parseSpiceNumber(val != null ? val : "10u", 10e-6, warnings, n);
            components.add(comp(n, "CAPACITOR", defaultNodes, Map.of("capacitance", c)));
        } else if (sym.endsWith("voltage")) {
            double v = parseSpiceNumber(val != null ? val : "12", 12.0, warnings, n);
            components.add(comp(n, "DC_VOLTAGE", List.of("vin", "0"), Map.of("voltage", v)));
        } else if (sym.endsWith("diode") || sym.endsWith("schottky")) {
            components.add(comp(n, "DIODE", defaultNodes, Map.of()));
        } else if (sym.contains("nmos") || sym.contains("pmos")) {
            components.add(comp(n, "MOSFET", defaultNodes, Map.of()));
        } else if (sym.equals("sw")) {
            components.add(comp(n, "SWITCH", defaultNodes, Map.of()));
        } else {
            skipped.add("SYMBOL " + sym + " (" + n + ")");
        }
    }

    private static Map<String, Object> comp(
            String name, String type, List<String> nodes, Map<String, Object> params) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("type", type);
        m.put("nodes", nodes);
        if (!params.isEmpty()) {
            m.put("parameters", params);
        }
        return m;
    }

    private static String normNode(String raw) {
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return ("0".equals(lower) || "gnd".equals(lower)) ? "0" : raw.trim();
    }

    private static String tailAfterToken(String line, int tokenIndex) {
        int i = 0;
        int len = line.length();
        for (int tok = 0; tok <= tokenIndex; tok++) {
            while (i < len && Character.isWhitespace(line.charAt(i))) i++;
            if (tok == tokenIndex) {
                return i < len ? line.substring(i) : "";
            }
            while (i < len && !Character.isWhitespace(line.charAt(i))) i++;
        }
        return "";
    }

    /**
     * Parses a SPICE engineering number with optional SI suffix ({@code f,p,n,u,m,k,meg,g,t,mil}).
     *
     * @param raw      raw token string
     * @param fallback fallback numeric value if unparseable
     * @param warnings collector list for parse warnings
     * @param name     component name used in warning messages
     * @return parsed numeric value in base SI units
     */
    static double parseSpiceNumber(String raw, double fallback, List<String> warnings, String name) {
        if (raw == null || raw.isBlank()) return fallback;
        Matcher m = NUMBER_PREFIX.matcher(raw.trim());
        if (!m.find()) {
            warnings.add("Could not parse value '" + raw + "' for " + name + "; using default " + fallback);
            return fallback;
        }
        double base = Double.parseDouble(m.group(1));
        String suffix = m.group(2) != null ? m.group(2).toLowerCase(Locale.ROOT) : "";
        double mult = switch (suffix) {
            case "f" -> 1e-15;
            case "p" -> 1e-12;
            case "n" -> 1e-9;
            case "u" -> 1e-6;
            case "m" -> 1e-3;
            case "k" -> 1e3;
            case "meg" -> 1e6;
            case "g" -> 1e9;
            case "t" -> 1e12;
            case "mil" -> 25.4e-6;
            default -> 1.0;
        };
        return base * mult;
    }
}
