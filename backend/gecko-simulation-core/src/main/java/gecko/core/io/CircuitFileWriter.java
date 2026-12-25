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
package gecko.core.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

/**
 * GUI-free serializer for GeckoCIRCUITS .ipes circuit files.
 * Serializes {@link CircuitModel} instances into gzip-compressed or plain ASCII .ipes format.
 *
 * <p>Emits the exact token grammar consumed by {@link CircuitFileParser} and GeckoCIRCUITS Swing UI.</p>
 */
public final class CircuitFileWriter {

    /**
     * Token language used when serializing a {@link CircuitModel} to .ipes text.
     * {@link #LEGACY_GERMAN} matches classic GeckoCIRCUITS for backward compatibility;
     * {@link #ENGLISH} emits English token names accepted by {@link CircuitFileParser}.
     */
    public enum TokenLanguage {
        LEGACY_GERMAN,
        ENGLISH
    }

    private static final String[] DEFAULT_DISPLAY_TOKENS = {
            "ANSICHT_SHOW_LK_NAME",
            "ANSICHT_SHOW_LK_PARAMETER",
            "ANSICHT_SHOW_LK_FLOWDIR",
            "ANSICHT_SHOW_LK_TEXTLINIE",
            "ANSICHT_SHOW_THERM_NAME",
            "ANSICHT_SHOW_THERM_PARAMETER",
            "ANSICHT_SHOW_THERM_FLOWDIR",
            "ANSICHT_SHOW_THERM_TEXTLINIE",
            "ANSICHT_SHOW_CONTROL_NAME",
            "ANSICHT_SHOW_CONTROL_PARAMETER",
            "ANSICHT_SHOW_CONTROL_TEXTLINIE"
    };

    private static final String[] ENGLISH_DISPLAY_TOKENS = {
            "VIEW_SHOW_LK_NAME",
            "VIEW_SHOW_LK_PARAMETER",
            "VIEW_SHOW_LK_FLOWDIR",
            "VIEW_SHOW_LK_TEXTLINE",
            "VIEW_SHOW_THERM_NAME",
            "VIEW_SHOW_THERM_PARAMETER",
            "VIEW_SHOW_THERM_FLOWDIR",
            "VIEW_SHOW_THERM_TEXTLINE",
            "VIEW_SHOW_CONTROL_NAME",
            "VIEW_SHOW_CONTROL_PARAMETER",
            "VIEW_SHOW_CONTROL_TEXTLINE"
    };

    private CircuitFileWriter() {
        // Utility class
    }

    /**
     * Serializes the given circuit model to gzip-compressed .ipes bytes.
     *
     * @param model circuit model to serialize
     * @return gzip-compressed byte array
     * @throws IOException if compression fails
     */
    public static byte[] write(CircuitModel model) throws IOException {
        return write(model, false);
    }

    /**
     * Serializes the given circuit model to byte array.
     *
     * @param model circuit model to serialize
     * @param gzip whether to apply gzip compression
     * @return byte array (gzip-compressed or UTF-8 ASCII)
     * @throws IOException if compression fails
     */
    public static byte[] write(CircuitModel model, boolean gzip) throws IOException {
        return write(model, gzip, TokenLanguage.LEGACY_GERMAN);
    }

    /**
     * Serializes the given circuit model to byte array using the specified token language.
     *
     * @param model circuit model to serialize
     * @param gzip whether to apply gzip compression
     * @param language token language ({@link TokenLanguage#LEGACY_GERMAN} or {@link TokenLanguage#ENGLISH})
     * @return byte array (gzip-compressed or UTF-8 ASCII)
     * @throws IOException if compression fails
     */
    public static byte[] write(CircuitModel model, boolean gzip, TokenLanguage language) throws IOException {
        if (model == null) {
            throw new IllegalArgumentException("CircuitModel must not be null");
        }
        String ascii = writeToString(model, language);
        byte[] rawBytes = ascii.getBytes(StandardCharsets.UTF_8);
        if (!gzip) {
            return rawBytes;
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            gzos.write(rawBytes);
        }
        return baos.toByteArray();
    }

    /**
     * Serializes the circuit model to a file (gzip-compressed).
     *
     * @param model circuit model to serialize
     * @param file target file path
     * @throws IOException if writing fails
     */
    public static void write(CircuitModel model, Path file) throws IOException {
        write(model, file, true);
    }

    /**
     * Serializes the circuit model to a file.
     *
     * @param model circuit model to serialize
     * @param file target file path
     * @param gzip whether to apply gzip compression
     * @throws IOException if writing fails
     */
    public static void write(CircuitModel model, Path file, boolean gzip) throws IOException {
        write(model, file, gzip, TokenLanguage.LEGACY_GERMAN);
    }

    /**
     * Serializes the circuit model to a file using the specified token language.
     *
     * @param model circuit model to serialize
     * @param file target file path
     * @param gzip whether to apply gzip compression
     * @param language token language ({@link TokenLanguage#LEGACY_GERMAN} or {@link TokenLanguage#ENGLISH})
     * @throws IOException if writing fails
     */
    public static void write(CircuitModel model, Path file, boolean gzip, TokenLanguage language) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("Target file path must not be null");
        }
        byte[] bytes = write(model, gzip, language);
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.write(file, bytes);
    }

    /**
     * Generates the line-oriented ASCII representation of the circuit model
     * using legacy GeckoCIRCUITS tokens.
     *
     * @param model circuit model to convert
     * @return ASCII string matching .ipes file format
     */
    public static String writeToString(CircuitModel model) {
        return writeToString(model, TokenLanguage.LEGACY_GERMAN);
    }

    /**
     * Generates the line-oriented ASCII representation of the circuit model
     * using the specified token language.
     *
     * @param model circuit model to convert
     * @param language token language ({@link TokenLanguage#LEGACY_GERMAN} or {@link TokenLanguage#ENGLISH})
     * @return ASCII string matching .ipes file format
     */
    public static String writeToString(CircuitModel model, TokenLanguage language) {
        if (model == null) {
            throw new IllegalArgumentException("CircuitModel must not be null");
        }
        boolean english = language == TokenLanguage.ENGLISH;

        StringBuilder sb = new StringBuilder();
        int elementCounter = 0;

        // 1. Wire Connections
        String connTag = english ? "Connection" : "Verbindung";
        for (CircuitModel.ConnectionData conn : model.getConnections()) {
            String connHeader = switch (conn.getType()) {
                case "CONTROL" -> english ? "connectionCONTROL" : "verbindungCONTROL";
                case "THERMAL" -> english ? "connectionTHERM" : "verbindungTHERM";
                default -> english ? "connectionLK" : "verbindungLK";
            };

            sb.append("\n").append(connHeader).append(" (").append(elementCounter).append(")\n");
            sb.append("<").append(connTag).append(">");

            sb.append("\nlabel");
            SerializationUtils.appendAsString(sb, conn.getLabel());

            int[][] points = conn.getPoints();
            int[] xPoints = new int[points.length];
            int[] yPoints = new int[points.length];
            for (int i = 0; i < points.length; i++) {
                xPoints[i] = points[i][0];
                yPoints[i] = points[i][1];
            }
            sb.append("\nx");
            SerializationUtils.appendIntArray(sb, xPoints);
            sb.append("\ny");
            SerializationUtils.appendIntArray(sb, yPoints);

            sb.append("\nenabledShorted");
            SerializationUtils.appendAsString(sb, conn.getEnabledShorted());

            sb.append("\nparentSheetIdentifier");
            SerializationUtils.appendAsString(sb, conn.getParentSheetIdentifier());

            sb.append("\nconnectorType");
            SerializationUtils.appendAsString(sb, conn.getConnectorType());

            if (conn.getUniqueObjectIdentifier() != 0) {
                sb.append("\nuniqueObjectIdentifier");
                SerializationUtils.appendAsString(sb, conn.getUniqueObjectIdentifier());
            }

            sb.append("\n<\\").append(connTag).append(">\n");
            elementCounter++;
        }

        // 2. Components across all domains
        List<CircuitModel.ComponentData> allComponents = new ArrayList<>();
        allComponents.addAll(model.getCircuitComponents());
        allComponents.addAll(model.getControlComponents());
        allComponents.addAll(model.getThermalComponents());
        allComponents.addAll(model.getSpecialComponents());

        for (CircuitModel.ComponentData comp : allComponents) {
            String exportChar;
            String saveId;
            switch (comp.getFamily()) {
                case "CONTROL" -> {
                    exportChar = "c";
                    saveId = "ElementCONTROL";
                }
                case "THERM" -> {
                    exportChar = "eTH";
                    saveId = "ElementTHERM";
                }
                case "SPECIAL" -> {
                    exportChar = "sp";
                    saveId = "ElementSPECIAL";
                }
                default -> {
                    exportChar = "e";
                    saveId = "ElementLK";
                }
            }

            sb.append("\n").append(exportChar).append(" (").append(elementCounter).append(")\n");
            sb.append("<").append(saveId).append(">");

            sb.append(english ? "\nlabelStartNode" : "\nlabelAnfangsKnoten");
            SerializationUtils.appendStringArray(sb, comp.getRawTerminalXLabels());

            sb.append(english ? "\nlabelEndNode" : "\nlabelEndKnoten");
            SerializationUtils.appendStringArray(sb, comp.getRawTerminalYLabels());

            sb.append("\nenabledShorted");
            SerializationUtils.appendAsString(sb, comp.getEnabledShorted());

            sb.append("\nparentSheetIdentifier");
            SerializationUtils.appendAsString(sb, comp.getParentSheetIdentifier());

            sb.append(english ? "\ntype" : "\ntyp");
            SerializationUtils.appendAsString(sb, comp.getType());

            sb.append("\nuniqueObjectIdentifier");
            SerializationUtils.appendAsString(sb, comp.getUniqueObjectIdentifier());

            if (comp.getCoupledReferenceID() != 0) {
                sb.append("\ncoupledReferenceID[]");
                SerializationUtils.appendAsString(sb, comp.getCoupledReferenceID());
                sb.append(" ");
            }

            sb.append("\nx");
            SerializationUtils.appendAsString(sb, comp.getPosition()[0]);

            sb.append("\ny");
            SerializationUtils.appendAsString(sb, comp.getPosition()[1]);

            sb.append("\nparameter");
            SerializationUtils.appendDoubleArray(sb, comp.getRawParameters());

            final String[] effectiveParameterStrings = ComponentNamedParams.effectiveParameterStrings(comp);
            sb.append("\nparameterString");
            SerializationUtils.appendStringArray(sb, effectiveParameterStrings);

            sb.append("\nnameOpt");
            SerializationUtils.appendStringArray(sb, comp.getNameOpt());

            sb.append(english ? "\norientation" : "\norientierung");
            SerializationUtils.appendAsString(sb, comp.getOrientation());

            sb.append(english ? "\nname" : "\nidStringDialog");
            SerializationUtils.appendAsString(sb, comp.getName());

            // Script block source (ScriptBlockCalculator / Java function
            // blocks): the parser reads these sub-blocks into the parameter
            // map, so a round-trip must emit them again — but only for
            // programmatically-created blocks; classic files carry the script
            // in their preserved extraLines already.
            Map<String, Object> parameters = comp.getParameters();
            boolean scriptInExtraLines = comp.getExtraLines().stream()
                    .anyMatch(line -> line.trim().startsWith("<sourceCode>"));
            boolean emittedTerminalCounts = false;
            if (parameters.containsKey("sourceCode") && !scriptInExtraLines) {
                sb.append("\n<sourceCode>\n").append(parameters.getOrDefault("sourceCode", ""))
                        .append("\n<\\sourceCode>");
                sb.append("\n<staticCode>\n").append(parameters.getOrDefault("staticCode", ""))
                        .append("\n<\\staticCode>");
                sb.append("\n<importCode>\n").append(parameters.getOrDefault("importCode", ""))
                        .append("\n<\\importCode>");
                sb.append("\n<staticVariables>\n").append(parameters.getOrDefault("staticVariables", ""))
                        .append("\n<\\staticVariables>");
                appendIntParam(sb, parameters, "anzXIN");
                appendIntParam(sb, parameters, "anzYOUT");
                emittedTerminalCounts = true;
            }

            // Persist named string parameters that do not fit cleanly into
            // parameterString[] (notably multiline FEM LUT CSVs).
            List<String[]> namedEntries = ComponentNamedParams.persistedEntries(comp);
            if (!namedEntries.isEmpty()) {
                boolean namedInExtraLines = comp.getExtraLines().stream()
                        .anyMatch(line -> line.trim().startsWith(ComponentNamedParams.BLOCK_START));
                if (!namedInExtraLines) {
                    sb.append("\n").append(ComponentNamedParams.BLOCK_START);
                    for (String[] entry : namedEntries) {
                        sb.append("\n").append(ComponentNamedParams.encodeLine(entry[0], entry[1]));
                    }
                    sb.append("\n").append(ComponentNamedParams.BLOCK_END);
                }
            }

            // NativeC C-library block (typ 88): emit libraryPath and terminal counts
            // when not already preserved in extraLines.
            if (comp.getType() == 88 || parameters.containsKey("libraryPath")) {
                if (!emittedTerminalCounts) {
                    appendIntParam(sb, parameters, "anzXIN");
                    appendIntParam(sb, parameters, "anzYOUT");
                }
                for (String nativeKey : new String[]{"libraryPath", "nativeCLibrary", "nativeCLibraries"}) {
                    Object nativeVal = parameters.get(nativeKey);
                    boolean inExtra = comp.getExtraLines().stream()
                            .anyMatch(line -> line.trim().startsWith(nativeKey + " "));
                    if (nativeVal != null && !String.valueOf(nativeVal).isBlank() && !inExtra) {
                        sb.append("\n").append(nativeKey).append(" ").append(nativeVal);
                    }
                }
            }

            // Per-scope display settings, emitted in ScopeSettingsKeys.ORDERED_KEYS
            // order. hiddenSignals is a comma-separated signal-name list, so
            // signal names containing commas would corrupt the round trip
            // (net labels never contain commas). The extra-lines guard prevents
            // double emission when a parsed model still carries the raw block.
            boolean scopeInExtraLines = comp.getExtraLines().stream()
                    .anyMatch(line -> line.trim().startsWith(ScopeSettingsKeys.BLOCK_START));
            boolean hasScopeSetting = ScopeSettingsKeys.ALL_KEYS.stream().anyMatch(parameters::containsKey);
            if (hasScopeSetting && !scopeInExtraLines) {
                sb.append("\n").append(ScopeSettingsKeys.BLOCK_START);
                for (String key : ScopeSettingsKeys.ORDERED_KEYS) {
                    if (parameters.containsKey(key)) {
                        sb.append("\n").append(key).append(" ").append(parameters.get(key));
                    }
                }
                sb.append("\n").append(ScopeSettingsKeys.BLOCK_END);
            }

            if (parameters.containsKey("width")) {
                sb.append("\nboxWidth ").append(parameters.get("width"));
            }
            if (parameters.containsKey("height")) {
                sb.append("\nboxHeight ").append(parameters.get("height"));
            }

            boolean markdownInExtraLines = comp.getExtraLines().stream()
                    .anyMatch(line -> line.trim().startsWith("<markdownText>"));
            if (parameters.containsKey("text") && !markdownInExtraLines) {
                sb.append("\n<markdownText>\n").append(parameters.get("text"))
                        .append("\n<\\markdownText>");
            }

            for (String extraLine : comp.getExtraLines()) {
                sb.append("\n").append(extraLine);
            }

            sb.append("\n\n<\\").append(saveId).append(">\n");
            elementCounter++;
        }

        // 3. Optimizer section
        sb.append("\noptimizerName");
        SerializationUtils.appendStringArray(sb, model.getOptimizerNames());
        sb.append("\noptimizerValue");
        SerializationUtils.appendDoubleArray(sb, model.getOptimizerValues());

        // 4. Scripter section
        sb.append("\n<scripterCode>\n").append(model.getScripterCode()).append("\n<\\scripterCode>");
        sb.append("\n<scripterImports>\n").append(model.getScripterImports()).append("\n<\\scripterImports>");
        sb.append("\n<scripterDeclarations>\n").append(model.getScripterDeclarations()).append(" \n<\\scripterDeclarations>");
        sb.append("\n<extraScriptSourceFiles>\n").append(model.getScripterExtraFiles()).append(" \n<\\extraScriptSourceFiles>");

        // 5. File Manager block (if present)
        sb.append("\n");
        if (model.getFileManagerBlock() != null && !model.getFileManagerBlock().isEmpty()) {
            sb.append("\n<GeckoFileManager>\n").append(model.getFileManagerBlock()).append("\n<\\GeckoFileManager>\n");
        }
        sb.append("\n\n");

        // 6. Metadata and Simulation parameters
        String dateStr = model.getCreationDate() != null && !model.getCreationDate().isEmpty()
                ? model.getCreationDate()
                : LocalDate.now().toString();
        sb.append("\nDtStor ").append(dateStr);
        sb.append("\ntDURATION ").append(model.getSimulationDuration());
        sb.append("\ndt ").append(model.getTimeStep());
        sb.append("\ntPAUSE ").append(model.getPauseTime());
        sb.append("\nT_pre ").append(model.getPreSimulationTime());
        sb.append("\ndt_pre ").append(model.getPreSimulationTimeStep());
        sb.append("\nsolverType ").append(model.getSolverType() != null ? model.getSolverType().getOldGeckoIndex() : 0);
        sb.append("\npath ").append(model.getPath() != null ? model.getPath() : "");

        // 7. Display settings
        sb.append("\n\ndpix ").append(model.getDisplayPixels());
        sb.append("\nfontSize ").append(model.getFontSize());
        sb.append(english ? "\nfontType " : "\nfontTyp ").append(model.getFontType() != null ? model.getFontType() : "Arial");
        sb.append(english ? "\nwindowWidth " : "\nfensterWidth ").append(model.getWindowWidth());
        sb.append(english ? "\nwindowHeight " : "\nfensterHeight ").append(model.getWindowHeight());
        if (model.getWorksheetSize() != null && !model.getWorksheetSize().isEmpty()) {
            sb.append("\nworksheetSize ").append(model.getWorksheetSize());
        }

        // 8. Display mode flags
        Map<String, String> extra = model.getExtraTokens();
        String[] targetTokens = english ? ENGLISH_DISPLAY_TOKENS : DEFAULT_DISPLAY_TOKENS;
        String[] altTokens = english ? DEFAULT_DISPLAY_TOKENS : ENGLISH_DISPLAY_TOKENS;
        for (int i = 0; i < targetTokens.length; i++) {
            String tokenName = targetTokens[i];
            String altName = altTokens[i];
            if (extra.containsKey(tokenName)) {
                sb.append("\n").append(tokenName).append(" ").append(extra.get(tokenName));
            } else if (extra.containsKey(altName)) {
                sb.append("\n").append(tokenName).append(" ").append(extra.get(altName));
            } else {
                boolean defVal = !tokenName.contains("FLOWDIR");
                sb.append("\n").append(tokenName).append(" ").append(defVal);
            }
        }
        for (Map.Entry<String, String> entry : extra.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("ANSICHT_SHOW_") && !key.startsWith("VIEW_SHOW_") && !key.equals("worksheetSize")) {
                sb.append("\n").append(key).append(" ").append(entry.getValue());
            }
        }

        // 9. Version metadata
        int fileVer = model.getFileVersion() > 0 ? model.getFileVersion() : 175;
        sb.append("\nFileVersion ").append(fileVer);
        sb.append("\nUniqueFileId ").append(model.getUniqueFileId());

        // Sync dataContainerSignals with union of signals from graphRegisters if graphRegisters exist
        if (model.getGraphRegisters() != null && !model.getGraphRegisters().isEmpty()) {
            Set<String> allSigs = new LinkedHashSet<>();
            if (model.getDataContainerSignals() != null) {
                for (String s : model.getDataContainerSignals()) {
                    if (s != null && !s.isBlank()) {
                        allSigs.add(s.trim());
                    }
                }
            }
            for (GraphRegisterData reg : model.getGraphRegisters()) {
                if (reg.signals() != null) {
                    for (String s : reg.signals()) {
                        if (s != null && !s.isBlank()) {
                            allSigs.add(s.trim());
                        }
                    }
                }
            }
            model.setDataContainerSignals(allSigs.toArray(new String[0]));
        }

        // 10. Signal names
        sb.append("\ndataContainerSignals");
        SerializationUtils.appendStringArray(sb, model.getDataContainerSignals());

        // 10b. Osci / Graph view registers
        if (model.getGraphRegisters() != null && !model.getGraphRegisters().isEmpty()) {
            sb.append("\n<graphRegisters>\ncount ").append(model.getGraphRegisters().size());
            for (GraphRegisterData reg : model.getGraphRegisters()) {
                sb.append("\n<graphRegister>");
                sb.append("\nid ").append(reg.id());
                sb.append("\nname ").append(reg.name());
                sb.append("\nnumGraphs ").append(reg.numGraphs());
                sb.append("\nsignals ").append(String.join(",", reg.signals()));
                if (reg.signalGraphs() != null && !reg.signalGraphs().isEmpty()) {
                    List<String> pairs = new ArrayList<>();
                    for (Map.Entry<String, Integer> e : reg.signalGraphs().entrySet()) {
                        pairs.add(e.getKey() + ":" + e.getValue());
                    }
                    sb.append("\nsignalGraphs ").append(String.join(",", pairs));
                } else {
                    sb.append("\nsignalGraphs ");
                }
                sb.append("\nhiddenSignals ").append(String.join(",", reg.hiddenSignals()));
                sb.append("\nyScaleMode ").append(reg.yScaleMode());
                sb.append("\ncursorsEnabled ").append(reg.cursorsEnabled());
                if (reg.defaultTStart() != null && reg.defaultTEnd() != null
                        && Double.isFinite(reg.defaultTStart()) && Double.isFinite(reg.defaultTEnd())
                        && reg.defaultTEnd() > reg.defaultTStart()) {
                    sb.append("\ndefaultTStart ").append(reg.defaultTStart());
                    sb.append("\ndefaultTEnd ").append(reg.defaultTEnd());
                }
                sb.append("\n<\\graphRegister>");
            }
            sb.append("\n<\\graphRegisters>");
        }

        // 11. Footer
        sb.append("\n\n=======================\n ");

        return sb.toString();
    }

    private static void appendIntParam(StringBuilder sb, Map<String, Object> parameters, String key) {
        Object val = parameters.get(key);
        if (val instanceof Number n) {
            sb.append("\n").append(key).append(" ").append(n.intValue());
        }
    }
}
