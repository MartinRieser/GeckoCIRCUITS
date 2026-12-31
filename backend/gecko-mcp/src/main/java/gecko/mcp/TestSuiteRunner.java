/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.SimulationResult;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * General-purpose heterogeneous scenario test-suite runner with windowed/event
 * metrics, declarative pass/fail assertions, bounded virtual-thread parallelism,
 * and printable Markdown / self-contained HTML5 campaign reports.
 */
final class TestSuiteRunner {

    private static final int MAX_SPARKLINE_POINTS = 120;
    private static final int MAX_SPARKLINE_SIGNALS = 3;

    private TestSuiteRunner() {
    }

    /**
     * Executes a list of named scenarios against one or more circuit files and optionally
     * writes CSV waveforms, Markdown, and/or HTML5 campaign reports.
     */
    public static Map<String, Object> runSuite(Map<String, Object> args) throws Exception {
        long wallStart = System.currentTimeMillis();
        Path defaultPath = null;
        if (args.get("circuit_path") instanceof String cp && !cp.isBlank()) {
            defaultPath = IpesSupport.resolve(cp.trim());
            if (!Files.exists(defaultPath)) {
                throw new IllegalArgumentException("Circuit file not found: " + defaultPath);
            }
        }
        if (!(args.get("scenarios") instanceof List<?> rawScenarios) || rawScenarios.isEmpty()) {
            throw new IllegalArgumentException("'scenarios' must be a non-empty list of scenario objects");
        }

        int maxScenarios = args.get("max_scenarios") instanceof Number n
                ? Math.max(1, Math.min(256, n.intValue())) : 64;
        if (rawScenarios.size() > maxScenarios) {
            throw new IllegalArgumentException(
                    "Scenario count " + rawScenarios.size() + " exceeds max_scenarios=" + maxScenarios);
        }
        int defaultParallel = Math.min(8, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        int maxParallel = args.get("max_parallel") instanceof Number n
                ? Math.max(1, Math.min(16, n.intValue())) : defaultParallel;
        int maxPoints = args.get("max_points") instanceof Number n
                ? Math.max(100, Math.min(2_000_000, n.intValue())) : 50_000;

        boolean progress = parseBooleanFlag(args.get("progress"), false, "progress");
        boolean baseFailOnBlowup = parseBooleanFlag(args.get("fail_on_blowup"), true, "fail_on_blowup");
        boolean baseStrictOverrides = parseBooleanFlag(args.get("strict_overrides"), false, "strict_overrides");

        Path exportCsvDir = null;
        if (args.get("export_csv_dir") instanceof String cd && !cd.isBlank()) {
            exportCsvDir = IpesSupport.resolve(cd.trim());
            Files.createDirectories(exportCsvDir);
        }

        CircuitFileParser parser = new CircuitFileParser();
        Map<Path, CircuitModel> modelCache = new LinkedHashMap<>();
        if (defaultPath != null) {
            modelCache.put(defaultPath, parser.parse(defaultPath.toString()));
        }

        Map<String, Object> baseOverrides = normalizeOverrideMap(args.get("parameter_overrides"));
        List<Map<String, Object>> baseMetrics = normalizeMapList(args.get("metrics"), "metrics");
        List<Map<String, Object>> baseChecks = normalizeMapList(args.get("checks"), "checks");
        List<String> sparklineSignals = parseStringList(args.get("sparkline_signals"));
        if (sparklineSignals.size() > MAX_SPARKLINE_SIGNALS) {
            sparklineSignals = sparklineSignals.subList(0, MAX_SPARKLINE_SIGNALS);
        }

        List<ScenarioSpec> specs = new ArrayList<>(rawScenarios.size());
        Set<String> seenNames = new LinkedHashSet<>();
        Set<String> usedCsvNames = new LinkedHashSet<>();
        Set<Path> uniqueCircuitPaths = new LinkedHashSet<>();
        for (int i = 0; i < rawScenarios.size(); i++) {
            Object raw = rawScenarios.get(i);
            if (!(raw instanceof Map<?, ?> sm)) {
                throw new IllegalArgumentException("scenarios[" + i + "] must be an object");
            }
            Path scenarioPath = defaultPath;
            if (sm.get("circuit_path") instanceof String sp && !sp.isBlank()) {
                scenarioPath = IpesSupport.resolve(sp.trim());
                if (!Files.exists(scenarioPath)) {
                    throw new IllegalArgumentException("Circuit file not found for scenarios[" + i + "]: " + scenarioPath);
                }
            }
            if (scenarioPath == null) {
                throw new IllegalArgumentException(
                        "scenarios[" + i + "] must specify 'circuit_path' when top-level 'circuit_path' is omitted");
            }
            CircuitModel parsedModel = modelCache.get(scenarioPath);
            if (parsedModel == null) {
                parsedModel = parser.parse(scenarioPath.toString());
                modelCache.put(scenarioPath, parsedModel);
            }
            uniqueCircuitPaths.add(scenarioPath);
            specs.add(buildScenarioSpec(i, sm, args, scenarioPath, parsedModel, baseOverrides, baseMetrics,
                    baseChecks, maxPoints, seenNames, exportCsvDir, usedCsvNames,
                    baseFailOnBlowup, baseStrictOverrides));
        }

        boolean multiCircuit = uniqueCircuitPaths.size() > 1;
        Path reportPath = defaultPath != null ? defaultPath
                : (uniqueCircuitPaths.size() == 1 ? uniqueCircuitPaths.iterator().next() : null);
        String defaultTitle = reportPath != null
                ? reportPath.getFileName().toString() + " Test Suite"
                : "Multi-Circuit Test Suite (" + uniqueCircuitPaths.size() + " circuits)";
        String title = args.get("title") instanceof String s && !s.isBlank()
                ? s.trim() : defaultTitle;

        Semaphore sem = new Semaphore(maxParallel);
        List<ScenarioOutcome> outcomes = new ArrayList<>(specs.size());
        List<String> finalSparklines = sparklineSignals;
        AtomicInteger completedCounter = new AtomicInteger(0);
        int totalSpecs = specs.size();

        // C9 figure configuration
        List<?> figurePanels = args.get("figure_panels") instanceof List<?> fp && !fp.isEmpty() ? fp : null;
        String figureTheme = args.get("theme") instanceof String s && !s.isBlank() ? s.trim() : "light";
        boolean figDark = "dark".equalsIgnoreCase(figureTheme);
        Object figScenariosSpec = args.get("figure_scenarios");
        String figDirStr = args.get("figures_dir") instanceof String s && !s.isBlank() ? s.trim() : null;
        String mdPathStr = args.get("report_markdown_path") instanceof String s && !s.isBlank() ? s.trim() : null;
        String htmlPathStr = args.get("report_html_path") instanceof String s && !s.isBlank() ? s.trim() : null;
        boolean includeDashboard = args.get("include_dashboard") instanceof Boolean b
                ? b : ((htmlPathStr != null || mdPathStr != null) && specs.size() >= 2);

        // A3 dual-fidelity screening configuration
        Map<?, ?> screeningCfg = args.get("screening") instanceof Map<?, ?> sm && !sm.isEmpty() ? sm : null;
        Map<String, Object> screeningSummary = null;

        if (screeningCfg != null) {
            Path screenOverridePath = null;
            if (screeningCfg.get("circuit_path") instanceof String sp && !sp.isBlank()) {
                screenOverridePath = IpesSupport.resolve(sp.trim());
                if (!Files.exists(screenOverridePath)) {
                    throw new IllegalArgumentException("Screening circuit file not found: " + screenOverridePath);
                }
            }
            boolean promoteOnFail = parseBooleanFlag(screeningCfg.get("promote_on_fail"), true, "screening.promote_on_fail");
            int promoteTopK = screeningCfg.get("promote_top_k") instanceof Number n
                    ? Math.max(0, n.intValue()) : 0;
            String rankMetric = screeningCfg.get("rank_metric") instanceof String rm && !rm.isBlank()
                    ? rm.trim() : null;
            boolean rankAsc = "min".equalsIgnoreCase(String.valueOf(screeningCfg.get("rank_order")));
            Double marginThreshold = optFiniteDouble(
                    toStringObjectMap(screeningCfg), "margin_threshold");

            long screenStartMs = System.currentTimeMillis();
            List<ScenarioOutcome> screenOutcomes = new ArrayList<>(specs.size());
            try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ScenarioOutcome>> futures = new ArrayList<>(specs.size());
                for (int i = 0; i < specs.size(); i++) {
                    ScenarioSpec spec = specs.get(i);
                    Path screenPath = screenOverridePath != null ? screenOverridePath : spec.circuitPath;
                    Map<String, Object> screenRunArgs = new LinkedHashMap<>(spec.runArgs);
                    screenRunArgs.remove("early_stop");
                    for (String k : List.of("dt", "duration", "record_start_time", "data_logging_interval",
                            "matrix_a_deadband", "early_stop")) {
                        if (screeningCfg.containsKey(k) && screeningCfg.get(k) != null) {
                            screenRunArgs.put(k, screeningCfg.get(k));
                        }
                    }
                    if (screenRunArgs.containsKey("data_logging_interval")) {
                        screenRunArgs.put("data_logging_interval", parseLoggingInterval(screenRunArgs.get("data_logging_interval")));
                    }
                    ScenarioSpec screenSpec = new ScenarioSpec(spec.name, spec.category, screenPath, spec.overrides,
                            screenRunArgs, spec.metrics, spec.checks, spec.autoWarnings,
                            null, spec.failOnBlowup, spec.strictOverrides);
                    futures.add(exec.submit(() -> {
                        sem.acquire();
                        try {
                            ScenarioOutcome o = executeScenario(screenPath, screenSpec, finalSparklines, figurePanels, figDark, "SCREEN_ONLY", null);
                            if (progress) {
                                logProgress(completedCounter.incrementAndGet(), totalSpecs, o, "SCREEN");
                            }
                            return o;
                        } finally {
                            sem.release();
                        }
                    }));
                }
                for (Future<ScenarioOutcome> f : futures) {
                    screenOutcomes.add(f.get());
                }
            }
            long screenWallMs = System.currentTimeMillis() - screenStartMs;

            Set<Integer> promoted = new LinkedHashSet<>();
            for (int i = 0; i < screenOutcomes.size(); i++) {
                ScenarioOutcome so = screenOutcomes.get(i);
                if (promoteOnFail && "FAIL".equals(so.status)) {
                    promoted.add(i);
                }
                if (marginThreshold != null) {
                    Double mm = minCheckMargin(so.checks);
                    if (mm != null && mm < marginThreshold) {
                        promoted.add(i);
                    }
                }
            }
            if (promoteTopK > 0) {
                List<Integer> ranked = new ArrayList<>();
                for (int i = 0; i < screenOutcomes.size(); i++) ranked.add(i);
                ranked.sort(Comparator.comparingDouble((Integer i) -> {
                    ScenarioOutcome so = screenOutcomes.get(i);
                    if (rankMetric != null) {
                        Object rv = so.metrics.get(rankMetric);
                        if (rv instanceof Number n && Double.isFinite(n.doubleValue())) {
                            return rankAsc ? n.doubleValue() : -n.doubleValue();
                        }
                        return Double.POSITIVE_INFINITY;
                    }
                    Double mm = minCheckMargin(so.checks);
                    return mm != null ? mm : Double.POSITIVE_INFINITY;
                }));
                for (int k = 0; k < Math.min(promoteTopK, ranked.size()); k++) {
                    promoted.add(ranked.get(k));
                }
            }

            long verifyStartMs = System.currentTimeMillis();
            List<String> promotedNames = new ArrayList<>();
            Map<Integer, ScenarioOutcome> fullResults = new LinkedHashMap<>();
            if (!promoted.isEmpty()) {
                try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                    List<Integer> pIdxList = new ArrayList<>(promoted);
                    List<Future<ScenarioOutcome>> futures = new ArrayList<>(pIdxList.size());
                    AtomicInteger verifyDone = new AtomicInteger(0);
                    for (int idx : pIdxList) {
                        ScenarioSpec spec = specs.get(idx);
                        ScenarioOutcome so = screenOutcomes.get(idx);
                        promotedNames.add(spec.name);
                        Map<String, Object> screenSnap = Map.of(
                                "status", so.status,
                                "execution_time_ms", so.executionTimeMs,
                                "metrics", so.metrics);
                        futures.add(exec.submit(() -> {
                            sem.acquire();
                            try {
                                ScenarioOutcome o = executeScenario(spec.circuitPath, spec, finalSparklines, figurePanels, figDark, "FULL_VERIFIED", screenSnap);
                                if (progress) {
                                    logProgress(verifyDone.incrementAndGet(), pIdxList.size(), o, "VERIFY");
                                }
                                return o;
                            } finally {
                                sem.release();
                            }
                        }));
                    }
                    for (int k = 0; k < pIdxList.size(); k++) {
                        fullResults.put(pIdxList.get(k), futures.get(k).get());
                    }
                }
            }
            long verifyWallMs = System.currentTimeMillis() - verifyStartMs;
            for (int i = 0; i < screenOutcomes.size(); i++) {
                outcomes.add(fullResults.getOrDefault(i, screenOutcomes.get(i)));
            }
            if (figurePanels != null) {
                for (int i = 0; i < outcomes.size(); i++) {
                    ScenarioOutcome o = outcomes.get(i);
                    if (!shouldRenderFigure(o.name, i, o.status, figurePanels, figScenariosSpec)) {
                        outcomes.set(i, o.withoutScopePng());
                    }
                }
            }
            screeningSummary = new LinkedHashMap<>();
            screeningSummary.put("screen_circuit_path", screenOverridePath != null
                    ? screenOverridePath.toString() : (reportPath != null ? reportPath.toString() : "per-scenario"));
            screeningSummary.put("total_screened", screenOutcomes.size());
            screeningSummary.put("promoted_count", promoted.size());
            screeningSummary.put("promoted_scenarios", promotedNames);
            screeningSummary.put("screen_wall_time_ms", screenWallMs);
            screeningSummary.put("verify_wall_time_ms", verifyWallMs);
        } else {
            try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ScenarioOutcome>> futures = new ArrayList<>(specs.size());
                for (int i = 0; i < specs.size(); i++) {
                    ScenarioSpec spec = specs.get(i);
                    futures.add(exec.submit(() -> {
                        sem.acquire();
                        try {
                            ScenarioOutcome o = executeScenario(spec.circuitPath, spec, finalSparklines, figurePanels, figDark, null, null);
                            if (progress) {
                                logProgress(completedCounter.incrementAndGet(), totalSpecs, o, null);
                            }
                            return o;
                        } finally {
                            sem.release();
                        }
                    }));
                }
                for (Future<ScenarioOutcome> f : futures) {
                    outcomes.add(f.get());
                }
            }
            // Trim scope PNGs to only scenarios matching figure_scenarios policy
            if (figurePanels != null) {
                for (int i = 0; i < outcomes.size(); i++) {
                    ScenarioOutcome o = outcomes.get(i);
                    if (!shouldRenderFigure(o.name, i, o.status, figurePanels, figScenariosSpec)) {
                        outcomes.set(i, o.withoutScopePng());
                    }
                }
            }
        }

        int passed = 0;
        int failed = 0;
        int monitored = 0;
        List<Map<String, Object>> scenarioMaps = new ArrayList<>(outcomes.size());
        List<String> exportedCsvs = new ArrayList<>();
        for (ScenarioOutcome o : outcomes) {
            switch (o.status) {
                case "PASS" -> passed++;
                case "FAIL" -> failed++;
                default -> monitored++;
            }
            scenarioMaps.add(o.toJsonMap(multiCircuit));
            if (o.csvPath != null) {
                exportedCsvs.add(o.csvPath);
            }
        }

        String overallStatus = failed > 0 ? "FAIL" : (passed > 0 ? "PASS" : "MONITORED");
        long wallMs = System.currentTimeMillis() - wallStart;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", overallStatus);
        out.put("title", title);
        out.put("circuit_path", reportPath != null ? reportPath.toString() : "multiple");
        if (multiCircuit) {
            out.put("circuit_paths", uniqueCircuitPaths.stream().map(Path::toString).toList());
        }
        out.put("total_scenarios", outcomes.size());
        out.put("passed", passed);
        out.put("failed", failed);
        out.put("monitored", monitored);
        out.put("wall_time_ms", wallMs);
        if (screeningSummary != null) {
            out.put("screening", screeningSummary);
        }
        if (!exportedCsvs.isEmpty()) {
            out.put("exported_csvs", exportedCsvs);
        }
        out.put("scenarios", scenarioMaps);

        // Render optional C9 campaign dashboard PNG + save figures if directory/markdown requested
        byte[] dashboardPng = null;
        if (includeDashboard && !outcomes.isEmpty()) {
            List<VisualRenderer.DashboardScenario> dList = outcomes.stream()
                    .map(o -> new VisualRenderer.DashboardScenario(o.name, o.status, o.executionTimeMs, o.metrics))
                    .toList();
            List<String> metricKeys = new ArrayList<>();
            for (Map<String, Object> m : baseMetrics) {
                String lbl = metricLabel(m);
                if (!metricKeys.contains(lbl)) metricKeys.add(lbl);
                if (metricKeys.size() >= 2) break;
            }
            if (metricKeys.size() < 2) {
                for (ScenarioOutcome o : outcomes) {
                    for (Map.Entry<String, Object> me : o.metrics.entrySet()) {
                        if (me.getValue() instanceof Number n && Double.isFinite(n.doubleValue())
                                && !metricKeys.contains(me.getKey())) {
                            metricKeys.add(me.getKey());
                            if (metricKeys.size() >= 2) break;
                        }
                    }
                    if (metricKeys.size() >= 2) break;
                }
            }
            dashboardPng = VisualRenderer.renderCampaignDashboardPng(title, dList, metricKeys, figDark, 1280, 720);
        }

        List<String> generatedFigures = new ArrayList<>();
        String dashboardMdLink = null;
        Map<String, String> mdFigureLinks = new LinkedHashMap<>();
        Path figDir = null;
        if (figDirStr != null) {
            figDir = IpesSupport.resolve(figDirStr);
        } else if (mdPathStr != null && (dashboardPng != null || outcomes.stream().anyMatch(o -> o.scopePng != null))) {
            Path mdParent = IpesSupport.resolve(mdPathStr).getParent();
            figDir = (mdParent != null ? mdParent : Path.of(".")).resolve("figures");
        }
        if (figDir != null && (dashboardPng != null || outcomes.stream().anyMatch(o -> o.scopePng != null))) {
            Files.createDirectories(figDir);
            Set<String> usedFileNames = new LinkedHashSet<>();
            if (dashboardPng != null) {
                Path p = figDir.resolve("dashboard.png");
                usedFileNames.add("dashboard.png");
                Files.write(p, dashboardPng);
                generatedFigures.add(p.toString());
                dashboardMdLink = relOrName(mdPathStr, p);
            }
            for (ScenarioOutcome o : outcomes) {
                if (o.scopePng != null) {
                    String baseName = sanitizeFileName(o.name) + "_scope";
                    String fileName = baseName + ".png";
                    int suffix = 2;
                    while (!usedFileNames.add(fileName)) {
                        fileName = baseName + "_" + (suffix++) + ".png";
                    }
                    Path p = figDir.resolve(fileName);
                    Files.write(p, o.scopePng);
                    generatedFigures.add(p.toString());
                    mdFigureLinks.put(o.name, relOrName(mdPathStr, p));
                }
            }
        }
        if (!generatedFigures.isEmpty()) {
            out.put("generated_figures", generatedFigures);
        }

        CircuitModel defaultModel = reportPath != null ? modelCache.get(reportPath) : null;
        double effDt = args.get("dt") instanceof Number dn && dn.doubleValue() > 0.0
                ? dn.doubleValue() : (defaultModel != null ? defaultModel.getTimeStep() : Double.NaN);
        double effDuration = args.get("duration") instanceof Number dn && dn.doubleValue() > 0.0
                ? dn.doubleValue() : (defaultModel != null ? defaultModel.getSimulationDuration() : Double.NaN);

        if (mdPathStr != null) {
            Path mdPath = IpesSupport.resolve(mdPathStr);
            if (mdPath.getParent() != null) {
                Files.createDirectories(mdPath.getParent());
            }
            Files.writeString(mdPath, renderMarkdownReport(title, reportPath, uniqueCircuitPaths.size(),
                    multiCircuit, effDt, effDuration, overallStatus,
                    passed, failed, monitored, wallMs, outcomes, dashboardMdLink, mdFigureLinks),
                    StandardCharsets.UTF_8);
            out.put("report_markdown_path", mdPath.toString());
        }

        if (htmlPathStr != null) {
            Path htmlPath = IpesSupport.resolve(htmlPathStr);
            if (htmlPath.getParent() != null) {
                Files.createDirectories(htmlPath.getParent());
            }
            Files.writeString(htmlPath, renderHtmlReport(title, reportPath, uniqueCircuitPaths.size(),
                    multiCircuit, effDt, effDuration, overallStatus,
                    passed, failed, monitored, wallMs, outcomes, dashboardPng), StandardCharsets.UTF_8);
            out.put("report_html_path", htmlPath.toString());
        }
        return out;
    }

    private static void logProgress(int done, int total, ScenarioOutcome o, String stage) {
        String prefix = stage != null ? "[gecko-suite:" + stage + "]" : "[gecko-suite]";
        String suffix = o.error != null ? " — " + o.error : "";
        System.err.printf(Locale.ROOT, "%s [%d/%d] %s %s (%.1f s)%s%n",
                prefix, done, total, o.status, o.name, o.executionTimeMs / 1000.0, suffix);
    }

    private record ScenarioSpec(
            String name,
            String category,
            Path circuitPath,
            Map<String, Object> overrides,
            Map<String, Object> runArgs,
            List<Map<String, Object>> metrics,
            List<Map<String, Object>> checks,
            List<String> autoWarnings,
            Path csvOutPath,
            boolean failOnBlowup,
            boolean strictOverrides
    ) {
    }

    private record SparklineTrace(String signal, double[] values) {
    }

    private record ScenarioOutcome(
            String name,
            String category,
            String circuitPath,
            String status,
            Map<String, Object> overrides,
            long executionTimeMs,
            int totalSteps,
            Map<String, Object> metrics,
            List<Map<String, Object>> checks,
            List<String> warnings,
            Map<String, Object> metadata,
            String error,
            List<SparklineTrace> sparklines,
            String fidelity,
            Map<String, Object> screenSummary,
            byte[] scopePng,
            String csvPath
    ) {
        ScenarioOutcome withoutScopePng() {
            return scopePng == null ? this : new ScenarioOutcome(name, category, circuitPath, status, overrides,
                    executionTimeMs, totalSteps, metrics, checks, warnings, metadata, error,
                    sparklines, fidelity, screenSummary, null, csvPath);
        }

        Map<String, Object> toJsonMap(boolean includeCircuitPath) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("category", category);
            if (includeCircuitPath && circuitPath != null) {
                m.put("circuit_path", circuitPath);
            }
            m.put("status", status);
            if (fidelity != null) {
                m.put("fidelity", fidelity);
            }
            if (screenSummary != null) {
                m.put("screen_summary", screenSummary);
            }
            if (csvPath != null) {
                m.put("csv_path", csvPath);
            }
            m.put("parameter_overrides", overrides);
            m.put("execution_time_ms", executionTimeMs);
            m.put("total_steps", totalSteps);
            m.put("metrics", metrics);
            if (!checks.isEmpty()) {
                m.put("checks", checks);
            }
            if (!warnings.isEmpty()) {
                m.put("warnings", warnings);
            }
            if (!metadata.isEmpty()) {
                m.put("metadata", metadata);
            }
            if (error != null) {
                m.put("error", error);
            }
            return m;
        }
    }

    private static ScenarioSpec buildScenarioSpec(
            int index,
            Map<?, ?> sm,
            Map<String, Object> topArgs,
            Path circuitPath,
            CircuitModel model,
            Map<String, Object> baseOverrides,
            List<Map<String, Object>> baseMetrics,
            List<Map<String, Object>> baseChecks,
            int maxPoints,
            Set<String> seenNames,
            Path exportCsvDir,
            Set<String> usedCsvNames,
            boolean baseFailOnBlowup,
            boolean baseStrictOverrides) {
        String name = sm.get("name") instanceof String s && !s.isBlank()
                ? s.trim() : "scenario_" + (index + 1);
        if (!seenNames.add(name)) {
            throw new IllegalArgumentException("Duplicate scenario name: '" + name + "'");
        }
        String category = sm.get("category") instanceof String s && !s.isBlank()
                ? s.trim() : "General";

        Map<String, Object> overrides = new LinkedHashMap<>(baseOverrides);
        overrides.putAll(normalizeOverrideMap(sm.get("parameter_overrides")));

        Map<String, Object> runArgs = new LinkedHashMap<>();
        for (String key : List.of("duration", "dt", "record_start_time", "solver", "matrix_solver", "matrix_a_deadband",
                "early_stop", "signals", "data_logging_interval", "adaptive", "semiconductor_model",
                "switching_losses", "thermal", "magnetic")) {
            if (topArgs.containsKey(key) && topArgs.get(key) != null) {
                runArgs.put(key, topArgs.get(key));
            }
            if (sm.containsKey(key) && sm.get(key) != null) {
                runArgs.put(key, sm.get(key));
            }
        }
        if (!overrides.isEmpty()) {
            runArgs.put("parameter_overrides", overrides);
        }

        List<String> autoWarnings = new ArrayList<>();
        if (runArgs.containsKey("data_logging_interval") && runArgs.get("data_logging_interval") != null) {
            runArgs.put("data_logging_interval", parseLoggingInterval(runArgs.get("data_logging_interval")));
        } else {
            double effDuration = runArgs.get("duration") instanceof Number dn && dn.doubleValue() > 0.0
                    ? dn.doubleValue() : model.getSimulationDuration();
            double effDt = runArgs.get("dt") instanceof Number dtn && dtn.doubleValue() > 0.0
                    ? dtn.doubleValue() : model.getTimeStep();
            double recordStartVal = 0.0;
            Double parsedRecordStart = optFiniteDouble(runArgs, "record_start_time");
            if (parsedRecordStart != null && parsedRecordStart > 0.0) {
                recordStartVal = parsedRecordStart;
            }
            double recordWindow = Math.max(0.0, effDuration - recordStartVal);
            if (recordWindow > 0.0 && effDt > 0.0) {
                long expectedSteps = (long) Math.ceil(recordWindow / effDt);
                if (expectedSteps > maxPoints) {
                    int interval = Math.max(1, (int) Math.ceil((double) expectedSteps / maxPoints));
                    runArgs.put("data_logging_interval", interval);
                    if (interval > 1) {
                        autoWarnings.add("Auto-decimated data_logging_interval=" + interval
                                + " (max_points=" + maxPoints + ")");
                    }
                }
            }
        }

        Path csvOutPath = null;
        if (exportCsvDir != null && parseBooleanFlag(sm.get("export_csv"), true, "scenarios[" + index + "].export_csv")) {
            String baseName = sanitizeFileName(name);
            String fileName = baseName + ".csv";
            int suffix = 2;
            while (!usedCsvNames.add(fileName)) {
                fileName = baseName + "_" + (suffix++) + ".csv";
            }
            csvOutPath = exportCsvDir.resolve(fileName);
        }

        boolean failOnBlowup = parseBooleanFlag(sm.get("fail_on_blowup"), baseFailOnBlowup,
                "scenarios[" + index + "].fail_on_blowup");
        boolean strictOverrides = parseBooleanFlag(sm.get("strict_overrides"), baseStrictOverrides,
                "scenarios[" + index + "].strict_overrides");

        List<Map<String, Object>> metrics = new ArrayList<>(baseMetrics);
        if (sm.containsKey("metrics")) {
            metrics.addAll(normalizeMapList(sm.get("metrics"), "scenarios[" + index + "].metrics"));
        }
        List<Map<String, Object>> checks = new ArrayList<>(baseChecks);
        if (sm.containsKey("checks")) {
            checks.addAll(normalizeMapList(sm.get("checks"), "scenarios[" + index + "].checks"));
        }
        return new ScenarioSpec(name, category, circuitPath, overrides, runArgs, metrics, checks,
                autoWarnings, csvOutPath, failOnBlowup, strictOverrides);
    }

    private static ScenarioOutcome executeScenario(
            Path path, ScenarioSpec spec, List<String> sparklineSignals,
            List<?> figurePanels, boolean figDark,
            String fidelity, Map<String, Object> screenSummary) {
        List<String> warnings = new ArrayList<>(spec.autoWarnings);
        try {
            SimulationResult res = RunOptions.runRaw(path, spec.runArgs);
            if (!res.isSuccess()) {
                return new ScenarioOutcome(spec.name, spec.category, path.toString(), "FAIL", spec.overrides,
                        res.getExecutionTimeMs(), res.getTotalTimeSteps(), Map.of(), List.of(),
                        warnings, new LinkedHashMap<>(res.getMetadata()), res.getErrorMessage(),
                        List.of(), fidelity, screenSummary, null, null);
            }
            if (!res.getWarnings().isEmpty()) {
                warnings.addAll(res.getWarnings());
            }
            warnings.addAll(RunOptions.detectNumericalBlowupWarnings(res));

            String[] names = res.getSignalNames();
            double[] time = res.getTimeArray();
            Map<String, float[]> dataMap = new LinkedHashMap<>();
            for (int i = 0; i < names.length; i++) {
                dataMap.put(names[i].toLowerCase(Locale.ROOT), res.getSignalData(i));
            }

            String writtenCsvPath = null;
            if (spec.csvOutPath != null && time != null && time.length > 0) {
                writeCsvWaveforms(spec.csvOutPath, names, time, res);
                writtenCsvPath = spec.csvOutPath.toString();
            }

            Map<String, Object> computedMetrics = new LinkedHashMap<>();
            Map<String, String> metricKinds = new LinkedHashMap<>();
            for (Map<String, Object> mSpec : spec.metrics) {
                String label = metricLabel(mSpec);
                Double val = computeMetric(mSpec, time, dataMap, res.getMetadata());
                computedMetrics.put(label, val);
                metricKinds.put(label, str(mSpec, "metric", "mean").toLowerCase(Locale.ROOT));
            }

            List<Map<String, Object>> evaluatedChecks = new ArrayList<>(spec.checks.size());
            boolean anyFailed = false;
            for (Map<String, Object> cSpec : spec.checks) {
                Map<String, Object> cr = evaluateCheck(
                        cSpec, computedMetrics, metricKinds, time, dataMap, res.getMetadata());
                if (!Boolean.TRUE.equals(cr.get("passed"))) {
                    anyFailed = true;
                }
                evaluatedChecks.add(cr);
            }

            String errorMsg = null;
            if (spec.failOnBlowup) {
                for (String w : warnings) {
                    if (w != null && w.startsWith("NUMERICAL_BLOWUP:")) {
                        anyFailed = true;
                        errorMsg = w;
                        break;
                    }
                }
            }
            if (spec.strictOverrides) {
                Object unmatched = res.getMetadata().get("parameterOverridesUnmatched");
                if (unmatched instanceof java.util.Collection<?> uCol && !uCol.isEmpty()) {
                    anyFailed = true;
                    String msg = "Unmatched parameter overrides: " + uCol;
                    errorMsg = errorMsg == null ? msg : errorMsg + "; " + msg;
                } else {
                    for (String w : warnings) {
                        if (w != null && w.contains("NATIVEC_OVERRIDE_ERROR")) {
                            anyFailed = true;
                            errorMsg = errorMsg == null ? w : errorMsg + "; " + w;
                            break;
                        }
                    }
                }
            }

            List<SparklineTrace> sparklines = captureSparklines(names, dataMap, sparklineSignals);
            String status = (spec.checks.isEmpty() && !anyFailed)
                    ? "MONITORED"
                    : (anyFailed ? "FAIL" : "PASS");

            byte[] scopePng = null;
            if (figurePanels != null && !figurePanels.isEmpty() && time.length > 0) {
                Map<String, double[]> dCols = new LinkedHashMap<>();
                for (Map.Entry<String, float[]> e : dataMap.entrySet()) {
                    float[] f = e.getValue();
                    double[] d = new double[f.length];
                    for (int k = 0; k < f.length; k++) d[k] = f[k];
                    dCols.put(e.getKey(), d);
                }
                List<String> missingFigSignals = new ArrayList<>();
                List<VisualRenderer.PanelSpec> panels = VisualRenderer.buildPanelsFromSpecs(
                        figurePanels, time, dCols, figDark, missingFigSignals);
                if (!missingFigSignals.isEmpty()) {
                    warnings.add("Scope figure missing signals: " + missingFigSignals);
                }
                boolean anySeries = panels.stream().anyMatch(p -> !p.series().isEmpty());
                if (!panels.isEmpty() && anySeries) {
                    int h = Math.max(360, Math.min(2000, 210 * panels.size() + 80));
                    String sub = status + " · " + formatOverrides(spec.overrides);
                    scopePng = VisualRenderer.renderMultiPanelPng(spec.name, sub, panels, figDark, 1280, h);
                }
            }
            return new ScenarioOutcome(spec.name, spec.category, path.toString(), status, spec.overrides,
                    res.getExecutionTimeMs(), res.getTotalTimeSteps(),
                    computedMetrics, evaluatedChecks, warnings,
                    new LinkedHashMap<>(res.getMetadata()), errorMsg, sparklines,
                    fidelity, screenSummary, scopePng, writtenCsvPath);
        } catch (Exception e) {
            return new ScenarioOutcome(spec.name, spec.category, path.toString(), "FAIL", spec.overrides,
                    0L, 0, Map.of(), List.of(), warnings, Map.of(),
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                    List.of(), fidelity, screenSummary, null, null);
        }
    }

    private static void writeCsvWaveforms(Path csvPath, String[] names, double[] time, SimulationResult res)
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

    private static String csvCell(String s) {
        if (s == null) return "";
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static List<SparklineTrace> captureSparklines(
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
        List<SparklineTrace> traces = new ArrayList<>(targets.size());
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
            traces.add(new SparklineTrace(sig, ds));
        }
        return traces;
    }

    private static Map<String, Object> evaluateCheck(
            Map<String, Object> spec,
            Map<String, Object> existingMetrics,
            Map<String, String> metricKinds,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata) {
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
            measured = computeMetric(spec, time, dataMap, metadata);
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
        if (!hasBounds && !hasMustReach) {
            row.put("measured", measured);
            row.put("passed", false);
            row.put("error", "Check must specify at least one of 'min', 'max', 'target', or 'must_reach'");
            return row;
        }

        if (measured == null || !Double.isFinite(measured)) {
            boolean validTimeToNoHit = false;
            if (metric.startsWith("time_to_") && !hasBounds && Boolean.FALSE.equals(spec.get("must_reach"))) {
                // Only pass when the signal exists and threshold is valid (i.e. genuinely not reached).
                String sig = str(spec, "signal", null);
                Double thr = null;
                try {
                    thr = optFiniteDouble(spec, "threshold");
                } catch (IllegalArgumentException ignored) {
                    thr = null;
                }
                if (isPureReference && existingMetrics.containsKey(label)) {
                    validTimeToNoHit = true;
                } else if (sig != null && dataMap.containsKey(sig.toLowerCase(Locale.ROOT)) && thr != null) {
                    validTimeToNoHit = true;
                }
            }
            row.put("measured", null);
            row.put("passed", validTimeToNoHit);
            if (!validTimeToNoHit) {
                row.put("error", metric.startsWith("time_to_")
                        ? "Threshold was not reached or signal/threshold was missing"
                        : "Metric or signal not available");
            }
            return row;
        }

        row.put("measured", measured);
        boolean ok = true;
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

    private static Double computeMetric(
            Map<String, Object> spec,
            double[] time,
            Map<String, float[]> dataMap,
            Map<String, Object> metadata) {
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

        double tStart = num(spec, "t_start", Double.NEGATIVE_INFINITY);
        double tEnd = num(spec, "t_end", Double.POSITIVE_INFINITY);
        int i0 = 0;
        while (i0 < time.length && time[i0] < tStart) i0++;
        int i1 = time.length - 1;
        while (i1 >= i0 && time[i1] > tEnd) i1--;
        if (i0 > i1) {
            return null;
        }

        if (metric.startsWith("angle_error_") || metric.startsWith("diff_")
                || "active_power".equals(metric) || "apparent_power".equals(metric)
                || "power_factor".equals(metric) || "ratio".equals(metric)) {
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

        if ("thd_pct".equals(metric) || "fundamental_rms".equals(metric)
                || "fundamental_freq_hz".equals(metric) || "iec_61000_3_2_violations".equals(metric)) {
            int len = (i1 - i0) + 1;
            if (len < 16) {
                return null;
            }
            double[] subT = Arrays.copyOfRange(time, i0, i1 + 1);
            float[] subData = Arrays.copyOfRange(data, i0, i1 + 1);
            int requestedN = spec.get("fft_size") instanceof Number n ? n.intValue() : 2048;
            int nFft = FrequencyAnalysis.nearestPow2(Math.max(256, Math.min(16384, requestedN)));
            String window = str(spec, "window", "hann").toLowerCase(Locale.ROOT);
            String standard = "iec_61000_3_2_violations".equals(metric)
                    ? "iec61000-3-2" : str(spec, "standard", null);
            if (standard != null) {
                standard = standard.toLowerCase(Locale.ROOT);
            }
            Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                    subT, subData, signal, 0.0, nFft, window, standard);
            return switch (metric) {
                case "thd_pct" -> fft.get("thd_pct") instanceof Number n ? n.doubleValue() : null;
                case "fundamental_rms" -> fft.get("fundamental_rms") instanceof Number n ? n.doubleValue() : null;
                case "fundamental_freq_hz" -> fft.get("fundamental_hz") instanceof Number n ? n.doubleValue() : null;
                case "iec_61000_3_2_violations" -> fft.get("violations") instanceof List<?> v ? (double) v.size() : 0.0;
                default -> null;
            };
        }

        if ("integral".equals(metric)) {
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

        if ("in_range_pct".equals(metric)) {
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

        if ("count_crossings_ge".equals(metric) || "count_crossings_le".equals(metric)) {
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
            return (double) crossings;
        }

        if ("time_to_ge".equals(metric) || "time_to_le".equals(metric)) {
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

        if ("time_above".equals(metric) || "time_below".equals(metric)) {
            double threshold = num(spec, "threshold", Double.NaN);
            if (!Double.isFinite(threshold)) return null;
            boolean above = "time_above".equals(metric);
            double accum = 0.0;
            for (int i = i0; i < i1; i++) {
                double v = data[i];
                if (!Double.isFinite(v)) continue;
                if (above ? v > threshold : v < threshold) {
                    accum += Math.max(0.0, time[i + 1] - time[i]);
                }
            }
            return accum;
        }

        if ("settling_time".equals(metric)) {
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

    private static double wrapPi(double angle) {
        double twoPi = 2.0 * Math.PI;
        double r = angle % twoPi;
        if (r > Math.PI) r -= twoPi;
        if (r < -Math.PI) r += twoPi;
        return r;
    }

    private static String metricLabel(Map<String, Object> spec) {
        if (spec.get("name") instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        String sig = str(spec, "signal", "meta");
        String metric = str(spec, "metric", "mean");
        return sig + "." + metric;
    }

    private static String renderMarkdownReport(
            String title, Path path, int uniqueCircuits, boolean multiCircuit,
            double effDt, double effDuration, String overallStatus,
            int passed, int failed, int monitored, long wallMs, List<ScenarioOutcome> outcomes,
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

        Map<String, List<ScenarioOutcome>> byCat = groupByCategory(outcomes);
        for (Map.Entry<String, List<ScenarioOutcome>> entry : byCat.entrySet()) {
            md.append("## ").append(mdCell(entry.getKey())).append("\n\n");
            md.append("| Scenario | Status | Runtime | Overrides | Metrics |\n");
            md.append("|---|---|---:|---|---|\n");
            for (ScenarioOutcome o : entry.getValue()) {
                String st = o.fidelity != null ? o.status + " (" + o.fidelity + ")" : o.status;
                String scName = multiCircuit && o.circuitPath != null
                        ? o.name + " [" + Path.of(o.circuitPath).getFileName() + "]" : o.name;
                md.append("| ").append(mdCell(scName))
                        .append(" | **").append(mdCell(st)).append("**")
                        .append(" | ").append(String.format(Locale.ROOT, "%.1f s", o.executionTimeMs / 1000.0))
                        .append(" | `").append(mdCell(formatOverrides(o.overrides))).append("`")
                        .append(" | ").append(mdCell(formatMetricsCompact(o.metrics)))
                        .append(" |\n");
            }
            md.append("\n");
        }

        List<ScenarioOutcome> withFigs = outcomes.stream()
                .filter(o -> mdFigureLinks.containsKey(o.name)).toList();
        if (!withFigs.isEmpty()) {
            md.append("## Scope Figures\n\n");
            for (ScenarioOutcome o : withFigs) {
                md.append("### ").append(mdCell(o.name)).append("\n\n");
                md.append("![").append(mdAlt(o.name)).append("](<").append(mdLinkDest(mdFigureLinks.get(o.name))).append(">)\n\n");
            }
        }

        List<ScenarioOutcome> failedList = outcomes.stream().filter(o -> "FAIL".equals(o.status)).toList();
        if (!failedList.isEmpty()) {
            md.append("## Failed Scenarios\n\n");
            for (ScenarioOutcome o : failedList) {
                md.append("### ").append(mdCell(o.name)).append("\n");
                if (o.error != null) {
                    md.append("- Error: `").append(mdCell(o.error)).append("`\n");
                }
                for (Map<String, Object> c : o.checks) {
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

    private static String renderHtmlReport(
            String title, Path path, int uniqueCircuits, boolean multiCircuit,
            double effDt, double effDuration, String overallStatus,
            int passed, int failed, int monitored, long wallMs, List<ScenarioOutcome> outcomes,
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

        for (Map.Entry<String, List<ScenarioOutcome>> entry : groupByCategory(outcomes).entrySet()) {
            h.append("<section class=\"card\"><h2>").append(esc(entry.getKey())).append("</h2>")
                    .append("<table><thead><tr><th>Scenario</th><th>Status</th><th>Time</th><th>Overrides</th><th>Metrics</th><th>Sparkline</th></tr></thead><tbody>");
            for (ScenarioOutcome o : entry.getValue()) {
                String fid = o.fidelity != null ? " <span class=\"mono\">(" + esc(o.fidelity) + ")</span>" : "";
                String ckt = multiCircuit && o.circuitPath != null
                        ? "<div class=\"mono\">" + esc(Path.of(o.circuitPath).getFileName().toString()) + "</div>" : "";
                h.append("<tr><td><strong>").append(esc(o.name)).append("</strong>").append(ckt).append("</td>")
                        .append("<td><span class=\"pill ").append(esc(o.status)).append("\">").append(esc(o.status)).append("</span>").append(fid).append("</td>")
                        .append("<td class=\"mono\">").append(String.format(Locale.ROOT, "%.1f s", o.executionTimeMs / 1000.0)).append("</td>")
                        .append("<td class=\"mono\">").append(esc(formatOverrides(o.overrides))).append("</td>")
                        .append("<td class=\"mono\">").append(esc(formatMetricsCompact(o.metrics))).append("</td>")
                        .append("<td>").append(renderSparklinesSvg(o.sparklines)).append("</td></tr>");
            }
            h.append("</tbody></table></section>");
        }

        List<ScenarioOutcome> withPng = outcomes.stream().filter(o -> o.scopePng != null).toList();
        if (!withPng.isEmpty()) {
            for (ScenarioOutcome o : withPng) {
                h.append("<section class=\"card\"><h2>Scope Figure — ").append(esc(o.name)).append("</h2>")
                        .append("<img alt=\"").append(esc(o.name)).append("\" src=\"data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(o.scopePng)).append("\"/></section>");
            }
        }

        List<ScenarioOutcome> failedList = outcomes.stream().filter(o -> "FAIL".equals(o.status)).toList();
        if (!failedList.isEmpty()) {
            h.append("<section class=\"card\"><h2>Failed Scenarios &amp; Check Details</h2><ul>");
            for (ScenarioOutcome o : failedList) {
                h.append("<li><strong>").append(esc(o.name)).append("</strong>");
                if (o.error != null) {
                    h.append(" — Error: <span class=\"mono\">").append(esc(o.error)).append("</span>");
                }
                List<Map<String, Object>> badChecks = o.checks.stream()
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

    private static boolean shouldRenderFigure(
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

    private static Double minCheckMargin(List<Map<String, Object>> checks) {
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

    private static boolean parseBooleanFlag(Object raw, boolean defaultVal, String field) {
        if (raw == null) return defaultVal;
        if (raw instanceof Boolean b) return b;
        if (raw instanceof String s) {
            if ("true".equalsIgnoreCase(s.trim())) return true;
            if ("false".equalsIgnoreCase(s.trim())) return false;
        }
        throw new IllegalArgumentException(field + " must be a boolean, got: " + raw);
    }

    private static String mdAlt(String s) {
        if (s == null) return "";
        return mdCell(s).replace("[", "\\[").replace("]", "\\]");
    }

    private static String mdLinkDest(String path) {
        if (path == null) return "";
        return path.replace("<", "%3C").replace(">", "%3E").replace("\r", "").replace("\n", "");
    }

    private static Map<String, Object> toStringObjectMap(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static String sanitizeFileName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]+", "_");
    }

    private static String relOrName(String mdPathStr, Path figPath) {
        if (mdPathStr == null) return figPath.getFileName().toString();
        Path mdParent = IpesSupport.resolve(mdPathStr).getParent();
        if (mdParent == null) return figPath.getFileName().toString();
        try {
            return mdParent.relativize(figPath).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return figPath.toString().replace('\\', '/');
        }
    }

    private static String kpiCard(String label, String val) {
        return "<div class=\"kpi\"><div>" + esc(label) + "</div><div class=\"val\">" + esc(val) + "</div></div>";
    }

    private static String renderSparklinesSvg(List<SparklineTrace> traces) {
        if (traces.isEmpty()) return "";
        String[] colors = {"#2563eb", "#16a34a", "#dc2626"};
        StringBuilder sb = new StringBuilder();
        for (int t = 0; t < traces.size(); t++) {
            double[] vals = traces.get(t).values;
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
                    .append(esc(traces.get(t).signal)).append("\"><polyline fill=\"none\" stroke=\"")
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

    private static Map<String, List<ScenarioOutcome>> groupByCategory(List<ScenarioOutcome> outcomes) {
        Map<String, List<ScenarioOutcome>> map = new LinkedHashMap<>();
        for (ScenarioOutcome o : outcomes) {
            map.computeIfAbsent(o.category, k -> new ArrayList<>()).add(o);
        }
        return map;
    }

    private static String formatOverrides(Map<String, Object> ov) {
        if (ov.isEmpty()) return "(nominal)";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : ov.entrySet()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static String formatMetricsCompact(Map<String, Object> metrics) {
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

    private static Map<String, Object> normalizeOverrideMap(Object raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (raw instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                out.put(RunOptions.stripSurroundingQuotes(String.valueOf(e.getKey())), e.getValue());
            }
        }
        return out;
    }

    private static List<Map<String, Object>> normalizeMapList(Object raw, String field) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("'" + field + "' must be a list of objects");
        }
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (!(item instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException(field + "[" + i + "] must be an object");
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            m.forEach((k, v) -> copy.put(String.valueOf(k), v));
            out.add(copy);
        }
        return out;
    }

    private static List<String> parseStringList(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o != null && !String.valueOf(o).isBlank()) {
                out.add(String.valueOf(o).trim());
            }
        }
        return out;
    }

    private static int parseLoggingInterval(Object raw) {
        double parsed;
        if (raw instanceof Number n) {
            parsed = n.doubleValue();
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                parsed = Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid 'data_logging_interval': '" + s + "' (expected integer in 1.." + Integer.MAX_VALUE + ")", e);
            }
        } else {
            throw new IllegalArgumentException("Invalid 'data_logging_interval': " + raw);
        }
        if (!Double.isFinite(parsed) || parsed != Math.rint(parsed)
                || parsed < 1.0 || parsed > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Invalid 'data_logging_interval': must be an integer in 1.." + Integer.MAX_VALUE + ", got " + raw);
        }
        return (int) parsed;
    }

    private static Double optFiniteDouble(Map<String, Object> m, String key) {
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

    private static String mdCell(String s) {
        if (s == null) return "";
        return s.replace("|", "\\|").replace("\r\n", " ").replace("\r", " ").replace("\n", " ");
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        return v instanceof String s ? s : (v != null ? String.valueOf(v) : def);
    }

    private static double num(Map<String, Object> m, String key, double def) {
        Object v = m.get(key);
        return v instanceof Number n ? n.doubleValue() : def;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
