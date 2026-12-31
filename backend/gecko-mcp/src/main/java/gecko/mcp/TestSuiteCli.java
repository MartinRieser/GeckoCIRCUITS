/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Standalone headless CLI wrapper around {@link TestSuiteRunner} and all registered
 * {@link GeckoTools} handlers. Allows Python, PowerShell, Bash, and CI scripts to
 * execute multi-topology test suites and inspect/validate circuits without any
 * MCP server or LLM involvement.
 *
 * <p>All relative paths passed on the CLI are resolved against the caller's current
 * working directory (never {@code GECKO_HOME}). Relative paths inside a suite JSON
 * file are resolved against that suite file's parent directory.</p>
 */
public final class TestSuiteCli {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private TestSuiteCli() {
    }

    public static void main(String[] args) {
        try {
            GeckoMcpServer.requireJdk25();
        } catch (IllegalStateException e) {
            System.err.println("[gecko-cli] " + e.getMessage());
            System.exit(2);
        }
        int exitCode = execute(args, System.in, System.out, System.err);
        System.exit(exitCode);
    }

    /**
     * Executes a CLI subcommand and returns its deterministic exit code:
     * {@code 0} success/pass, {@code 1} suite FAIL, {@code 2} usage/runtime error.
     */
    static int execute(String[] args, InputStream in, PrintStream out, PrintStream err) {
        if (args == null || args.length == 0) {
            printUsage(out);
            return 0;
        }
        String cmd = args[0].toLowerCase(Locale.ROOT);
        try {
            return switch (cmd) {
                case "help", "--help", "-h" -> {
                    printUsage(out);
                    yield 0;
                }
                case "suite" -> runSuiteCommand(args, in, out, err);
                case "call" -> runCallCommand(args, in, out, err);
                case "inspect" -> runShortcutCommand("gecko_inspect_circuit", args, out, err, false);
                case "validate" -> runShortcutCommand("gecko_validate_circuit", args, out, err, true);
                case "signals" -> runShortcutCommand("gecko_list_signals", args, out, err, false);
                case "tools" -> {
                    writeJsonOutput(GeckoMcpServer.buildToolsManifest(), null, out);
                    yield 0;
                }
                case "version", "--version" -> {
                    out.println(GeckoMcpServer.formatVersion());
                    yield 0;
                }
                default -> {
                    err.println("[gecko-cli] Unknown subcommand: " + args[0]);
                    printUsage(err);
                    yield 2;
                }
            };
        } catch (IllegalArgumentException e) {
            err.println("[gecko-cli] Error: " + e.getMessage());
            return 2;
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            err.println("[gecko-cli] Failed: " + msg);
            return 2;
        }
    }

    private static int runSuiteCommand(String[] args, InputStream in, PrintStream out, PrintStream err)
            throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: suite <suite.json|-> [--out <file>] "
                    + "[--max-parallel N] [--max-points N] [--export-csv-dir <dir>] "
                    + "[--checkpoint <file.jsonl>] [--resume] [--timeout-seconds <N>] "
                    + "[--strict-overrides] [--quiet]");
        }
        String suiteSource = args[1];
        Path outFile = null;
        Integer maxParallel = null;
        Integer maxPoints = null;
        Path exportCsvDir = null;
        Path checkpointPath = null;
        boolean resume = false;
        Double timeoutSeconds = null;
        boolean strictOverrides = false;
        boolean quiet = false;

        for (int i = 2; i < args.length; i++) {
            String flag = args[i];
            switch (flag) {
                case "--out" -> outFile = resolveCwd(requireValue(args, ++i, "--out"));
                case "--max-parallel" -> maxParallel = parsePositiveInt(requireValue(args, ++i, "--max-parallel"), "--max-parallel");
                case "--max-points" -> maxPoints = parsePositiveInt(requireValue(args, ++i, "--max-points"), "--max-points");
                case "--export-csv-dir" -> exportCsvDir = resolveCwd(requireValue(args, ++i, "--export-csv-dir"));
                case "--checkpoint" -> checkpointPath = resolveCwd(requireValue(args, ++i, "--checkpoint"));
                case "--resume" -> resume = true;
                case "--timeout-seconds" -> timeoutSeconds = parseNonNegativeDouble(requireValue(args, ++i, "--timeout-seconds"), "--timeout-seconds");
                case "--strict-overrides" -> strictOverrides = true;
                case "--quiet" -> quiet = true;
                default -> throw new IllegalArgumentException("Unknown flag for 'suite': " + flag);
            }
        }

        Path suiteDir = null;
        String jsonText;
        if ("-".equals(suiteSource)) {
            jsonText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } else {
            Path suitePath = resolveCwd(suiteSource);
            if (!Files.isRegularFile(suitePath)) {
                throw new IllegalArgumentException("Suite JSON file not found: " + suitePath);
            }
            suiteDir = suitePath.getParent();
            jsonText = Files.readString(suitePath, StandardCharsets.UTF_8);
        }

        LinkedHashMap<String, Object> suiteArgs = parseJsonMap(jsonText);
        Path baseDir = suiteDir != null ? suiteDir : Path.of("").toAbsolutePath().normalize();
        resolveRelativeSuitePaths(suiteArgs, baseDir);
        if (maxParallel != null) {
            suiteArgs.put("max_parallel", maxParallel);
        }
        if (maxPoints != null) {
            suiteArgs.put("max_points", maxPoints);
        }
        if (exportCsvDir != null) {
            suiteArgs.put("export_csv_dir", exportCsvDir.toString());
        }
        if (checkpointPath != null) {
            suiteArgs.put("checkpoint_path", checkpointPath.toString());
        }
        if (resume) {
            suiteArgs.put("resume", true);
        }
        if (timeoutSeconds != null) {
            suiteArgs.put("timeout_seconds", timeoutSeconds);
        }
        if (strictOverrides) {
            suiteArgs.put("strict_overrides", true);
        }
        if (quiet) {
            suiteArgs.put("progress", false);
        } else if (!suiteArgs.containsKey("progress") || suiteArgs.get("progress") == null) {
            suiteArgs.put("progress", true);
        }

        Map<String, Object> result = TestSuiteRunner.runSuite(suiteArgs, err);
        writeJsonOutput(result, outFile, out);

        if (!quiet) {
            double wallSec = result.get("wall_time_ms") instanceof Number n ? n.doubleValue() / 1000.0 : 0.0;
            err.printf(Locale.ROOT, "[gecko-suite] DONE status=%s passed=%s failed=%s monitored=%s wall=%.1fs%n",
                    result.get("status"), result.get("passed"), result.get("failed"),
                    result.get("monitored"), wallSec);
        }

        return "FAIL".equals(result.get("status")) ? 1 : 0;
    }

    private static int runCallCommand(String[] args, InputStream in, PrintStream out, PrintStream err)
            throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: call <tool_name> [<args.json|->] [--out <file>] [--image-out <file.png>]");
        }
        String toolName = args[1];
        String argsSource = null;
        Path outFile = null;
        Path imageOutFile = null;

        int i = 2;
        if (i < args.length && (!args[i].startsWith("--") || "-".equals(args[i]))) {
            argsSource = args[i++];
        }
        for (; i < args.length; i++) {
            String flag = args[i];
            switch (flag) {
                case "--out" -> outFile = resolveCwd(requireValue(args, ++i, "--out"));
                case "--image-out" -> imageOutFile = resolveCwd(requireValue(args, ++i, "--image-out"));
                default -> throw new IllegalArgumentException("Unknown flag for 'call': " + flag);
            }
        }

        GeckoTools.ToolSpec spec = findTool(toolName);
        if (spec == null) {
            List<String> names = GeckoTools.all().stream().map(GeckoTools.ToolSpec::name).toList();
            err.println("[gecko-cli] Unknown tool: " + toolName);
            err.println("[gecko-cli] Available tools: " + names);
            return 2;
        }

        Map<String, Object> toolArgs = new LinkedHashMap<>();
        Path argsBaseDir = Path.of("").toAbsolutePath().normalize();
        if (argsSource != null) {
            String jsonText;
            if ("-".equals(argsSource)) {
                jsonText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } else {
                Path argsPath = resolveCwd(argsSource);
                if (!Files.isRegularFile(argsPath)) {
                    throw new IllegalArgumentException("Tool args JSON file not found: " + argsPath);
                }
                if (argsPath.getParent() != null) {
                    argsBaseDir = argsPath.getParent();
                }
                jsonText = Files.readString(argsPath, StandardCharsets.UTF_8);
            }
            toolArgs = parseJsonMap(jsonText);
        }
        if ("gecko_run_test_suite".equals(toolName)) {
            resolveRelativeSuitePaths(toolArgs, argsBaseDir);
        } else {
            resolveRelativeCallPaths(toolArgs, argsBaseDir);
        }

        Object result = spec.handler().apply(toolArgs);
        if (result instanceof GeckoTools.RichToolResult rich) {
            if (imageOutFile != null) {
                if (imageOutFile.getParent() != null) {
                    Files.createDirectories(imageOutFile.getParent());
                }
                Files.write(imageOutFile, Base64.getDecoder().decode(rich.base64Data()));
            }
            writeJsonOutput(rich.metadata(), outFile, out);
        } else {
            writeJsonOutput(result, outFile, out);
        }
        return 0;
    }

    private static int runShortcutCommand(
            String toolName, String[] args, PrintStream out, PrintStream err, boolean allowLevel)
            throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: " + args[0] + " <circuit.ipes>"
                    + (allowLevel ? " [--level lint|compile]" : "") + " [--out <file>]");
        }
        Path circuitPath = resolveCwd(args[1]);
        Path outFile = null;
        String level = null;

        for (int i = 2; i < args.length; i++) {
            String flag = args[i];
            if ("--out".equals(flag)) {
                outFile = resolveCwd(requireValue(args, ++i, "--out"));
            } else if (allowLevel && "--level".equals(flag)) {
                level = requireValue(args, ++i, "--level");
            } else {
                throw new IllegalArgumentException("Unknown flag for '" + args[0] + "': " + flag);
            }
        }

        GeckoTools.ToolSpec spec = findTool(toolName);
        if (spec == null) {
            err.println("[gecko-cli] Internal error: missing tool " + toolName);
            return 2;
        }
        Map<String, Object> toolArgs = new LinkedHashMap<>();
        toolArgs.put("circuit_path", circuitPath.toString());
        if (level != null) {
            toolArgs.put("level", level);
        }
        Object result = spec.handler().apply(toolArgs);
        writeJsonOutput(result, outFile, out);
        return 0;
    }

    private static void resolveRelativeSuitePaths(Map<String, Object> suiteArgs, Path suiteDir) {
        resolveInputPathField(suiteArgs, "circuit_path", suiteDir);
        for (String outKey : List.of("report_markdown_path", "report_html_path", "figures_dir",
                "export_csv_dir", "checkpoint_path")) {
            resolveOutputPathField(suiteArgs, outKey, suiteDir);
        }
        if (suiteArgs.get("screening") instanceof Map<?, ?> rawScreen) {
            @SuppressWarnings("unchecked")
            Map<String, Object> screen = new LinkedHashMap<>((Map<String, Object>) rawScreen);
            resolveInputPathField(screen, "circuit_path", suiteDir);
            suiteArgs.put("screening", screen);
        }
        if (suiteArgs.get("scenarios") instanceof List<?> scenarios) {
            List<Object> updated = new java.util.ArrayList<>(scenarios.size());
            for (Object item : scenarios) {
                if (item instanceof Map<?, ?> rawScenario) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> scenario = new LinkedHashMap<>((Map<String, Object>) rawScenario);
                    resolveInputPathField(scenario, "circuit_path", suiteDir);
                    updated.add(scenario);
                } else {
                    updated.add(item);
                }
            }
            suiteArgs.put("scenarios", updated);
        }
    }

    private static void resolveRelativeCallPaths(Map<String, Object> args, Path baseDir) {
        for (String inKey : List.of("circuit_path", "spice_path", "input_path")) {
            resolveInputPathField(args, inKey, baseDir);
        }
        for (String outKey : List.of("output_path", "report_markdown_path", "report_html_path",
                "figures_dir", "export_csv_dir", "checkpoint_path")) {
            resolveOutputPathField(args, outKey, baseDir);
        }
    }

    private static void resolveInputPathField(Map<String, Object> map, String key, Path suiteDir) {
        if (!(map.get(key) instanceof String s) || s.isBlank()) {
            return;
        }
        Path p = Path.of(s.trim());
        if (p.isAbsolute()) {
            return;
        }
        Path suiteRel = suiteDir.resolve(p).normalize();
        if (Files.exists(suiteRel)) {
            map.put(key, suiteRel.toString());
            return;
        }
        Path cwdRel = Path.of("").toAbsolutePath().normalize().resolve(p).normalize();
        if (Files.exists(cwdRel)) {
            map.put(key, cwdRel.toString());
            return;
        }
        // Always resolve against suiteDir/baseDir rather than leaving relative for GECKO_HOME fallback
        map.put(key, suiteRel.toString());
    }

    private static void resolveOutputPathField(Map<String, Object> map, String key, Path suiteDir) {
        if (!(map.get(key) instanceof String s) || s.isBlank()) {
            return;
        }
        Path p = Path.of(s.trim());
        if (!p.isAbsolute()) {
            map.put(key, suiteDir.resolve(p).normalize().toString());
        }
    }

    private static GeckoTools.ToolSpec findTool(String name) {
        for (GeckoTools.ToolSpec spec : GeckoTools.all()) {
            if (spec.name().equals(name)) {
                return spec;
            }
        }
        return null;
    }

    private static LinkedHashMap<String, Object> parseJsonMap(String jsonText) {
        if (jsonText == null) {
            return new LinkedHashMap<>();
        }
        String cleaned = (!jsonText.isEmpty() && jsonText.charAt(0) == '\uFEFF')
                ? jsonText.substring(1) : jsonText;
        if (cleaned.isBlank()) {
            return new LinkedHashMap<>();
        }
        LinkedHashMap<String, Object> parsed = JSON.readValue(cleaned, MAP_TYPE);
        return parsed != null ? parsed : new LinkedHashMap<>();
    }

    private static void writeJsonOutput(Object payload, Path outFile, PrintStream out) throws IOException {
        String formatted = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
        if (outFile != null) {
            if (outFile.getParent() != null) {
                Files.createDirectories(outFile.getParent());
            }
            Files.writeString(outFile, formatted + System.lineSeparator(), StandardCharsets.UTF_8);
        } else {
            out.println(formatted);
        }
    }

    private static Path resolveCwd(String raw) {
        return Path.of(raw).toAbsolutePath().normalize();
    }

    private static String requireValue(String[] args, int idx, String flag) {
        if (idx >= args.length) {
            throw new IllegalArgumentException("Missing value for flag: " + flag);
        }
        return args[idx];
    }

    private static int parsePositiveInt(String raw, String flag) {
        try {
            int val = Integer.parseInt(raw.trim());
            if (val <= 0) {
                throw new IllegalArgumentException(flag + " must be a positive integer, got: " + raw);
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(flag + " must be a positive integer, got: " + raw, e);
        }
    }

    private static double parseNonNegativeDouble(String raw, String flag) {
        try {
            double val = Double.parseDouble(raw.trim());
            if (!Double.isFinite(val) || val < 0.0) {
                throw new IllegalArgumentException(flag + " must be a non-negative number, got: " + raw);
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(flag + " must be a non-negative number, got: " + raw, e);
        }
    }

    private static void printUsage(PrintStream out) {
        out.println("""
                GeckoCIRCUITS Headless CLI (JDK 25 required)
                Usage:
                  gecko-cli suite <suite.json|-> [--out <results.json>] [--max-parallel N]
                                  [--max-points N] [--export-csv-dir <dir>]
                                  [--checkpoint <file.jsonl>] [--resume] [--timeout-seconds <N>]
                                  [--strict-overrides] [--quiet]
                  gecko-cli call <tool_name> [<args.json|->] [--out <result.json>] [--image-out <file.png>]
                  gecko-cli inspect <circuit.ipes> [--out <result.json>]
                  gecko-cli validate <circuit.ipes> [--level lint|compile] [--out <result.json>]
                  gecko-cli signals <circuit.ipes> [--out <result.json>]
                  gecko-cli tools
                  gecko-cli version
                  gecko-cli mcp
                Exit codes: 0 = PASS/OK, 1 = suite FAIL, 2 = CLI/config/runtime error
                """);
    }
}
