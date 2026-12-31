/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationResult;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * General-purpose heterogeneous scenario test-suite runner with windowed/event
 * metrics ({@link SuiteMetrics}), declarative pass/fail assertions, bounded
 * virtual-thread parallelism, incremental JSONL checkpoint/resume, per-scenario
 * timeouts, dual-fidelity screening, and printable Markdown / self-contained
 * HTML5 campaign reports ({@link SuiteReportRenderer}).
 */
final class TestSuiteRunner {

    private static final int MAX_SPARKLINE_SIGNALS = 3;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private TestSuiteRunner() {
    }

    /**
     * Executes a list of named scenarios against one or more circuit files and optionally
     * writes JSONL checkpoints, CSV waveforms, Markdown, and/or HTML5 campaign reports.
     */
    public static Map<String, Object> runSuite(Map<String, Object> args) throws Exception {
        return runSuite(args, System.err);
    }

    /**
     * Executes a test suite, routing progress and checkpoint diagnostic output to {@code progressOut}.
     */
    public static Map<String, Object> runSuite(Map<String, Object> args, PrintStream progressOut) throws Exception {
        PrintStream outStream = progressOut != null ? progressOut : System.err;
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
        double baseBlowupMaxMag = RunOptions.parseBlowupThreshold(
                args, "blowup_max_magnitude", RunOptions.DEFAULT_BLOWUP_MAX_MAGNITUDE);
        double baseBlowupMaxLossW = RunOptions.parseBlowupThreshold(
                args, "blowup_max_loss_w", RunOptions.DEFAULT_BLOWUP_MAX_LOSS_W);
        double baseTimeoutSeconds = parseTimeoutSeconds(args.get("timeout_seconds"), "timeout_seconds");

        boolean resume = parseBooleanFlag(args.get("resume"), false, "resume");
        Path checkpointPath = null;
        if (args.get("checkpoint_path") instanceof String ckp && !ckp.isBlank()) {
            checkpointPath = IpesSupport.resolve(ckp.trim());
        }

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
                    baseFailOnBlowup, baseStrictOverrides,
                    baseBlowupMaxMag, baseBlowupMaxLossW, baseTimeoutSeconds));
        }

        Map<String, ScenarioOutcome> priorOutcomes = Map.of();
        if (checkpointPath != null) {
            if (resume && Files.isRegularFile(checkpointPath)) {
                priorOutcomes = loadCheckpointOutcomes(checkpointPath, outStream);
            } else if (!resume) {
                if (checkpointPath.getParent() != null) {
                    Files.createDirectories(checkpointPath.getParent());
                }
                Files.deleteIfExists(checkpointPath);
            }
        }
        Object checkpointLock = new Object();
        Path finalCheckpointPath = checkpointPath;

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
        int resumedCount = 0;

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
                if (!modelCache.containsKey(screenOverridePath)) {
                    modelCache.put(screenOverridePath, parser.parse(screenOverridePath.toString()));
                }
            }
            boolean promoteOnFail = parseBooleanFlag(screeningCfg.get("promote_on_fail"), true, "screening.promote_on_fail");
            int promoteTopK = screeningCfg.get("promote_top_k") instanceof Number n
                    ? Math.max(0, n.intValue()) : 0;
            String rankMetric = screeningCfg.get("rank_metric") instanceof String rm && !rm.isBlank()
                    ? rm.trim() : null;
            boolean rankAsc = "min".equalsIgnoreCase(String.valueOf(screeningCfg.get("rank_order")));
            Double marginThreshold = SuiteMetrics.optFiniteDouble(
                    toStringObjectMap(screeningCfg), "margin_threshold");

            long screenStartMs = System.currentTimeMillis();
            List<ScenarioOutcome> screenOutcomes = new ArrayList<>(specs.size());
            Set<Integer> resumedIndices = new LinkedHashSet<>();
            try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ScenarioOutcome>> futures = new ArrayList<>(specs.size());
                for (int i = 0; i < specs.size(); i++) {
                    ScenarioSpec spec = specs.get(i);
                    ScenarioOutcome prior = priorOutcomes.get(spec.name);
                    if (prior != null) {
                        resumedIndices.add(i);
                        resumedCount++;
                        ScenarioOutcome normalizedPrior = prior.withDefaults(spec.category, spec.circuitPath.toString());
                        if (progress) {
                            logProgress(outStream, completedCounter.incrementAndGet(), totalSpecs, normalizedPrior, "RESUMED");
                        }
                        futures.add(CompletableFuture.completedFuture(normalizedPrior));
                        continue;
                    }
                    Path screenPath = screenOverridePath != null ? screenOverridePath : spec.circuitPath;
                    CircuitModel screenModel = modelCache.get(screenPath);
                    Map<String, Object> screenRunArgs = new LinkedHashMap<>(spec.runArgs);
                    screenRunArgs.remove("early_stop");
                    boolean screenOverridesTiming = false;
                    for (String k : List.of("dt", "duration", "record_start_time", "data_logging_interval",
                            "matrix_a_deadband", "early_stop")) {
                        if (screeningCfg.containsKey(k) && screeningCfg.get(k) != null) {
                            screenRunArgs.put(k, screeningCfg.get(k));
                            if ("dt".equals(k) || "duration".equals(k) || "record_start_time".equals(k)) {
                                screenOverridesTiming = true;
                            }
                        }
                    }
                    List<String> screenAutoWarnings = new ArrayList<>(spec.autoWarnings);
                    boolean screenHasExplicitInterval = screeningCfg.containsKey("data_logging_interval")
                            && screeningCfg.get("data_logging_interval") != null;
                    if (screenHasExplicitInterval) {
                        screenRunArgs.put("data_logging_interval",
                                parseLoggingInterval(screeningCfg.get("data_logging_interval")));
                    } else if (screenOverridesTiming) {
                        screenRunArgs.remove("data_logging_interval");
                        screenAutoWarnings.removeIf(w -> w.startsWith("Auto-decimated data_logging_interval="));
                        applyAutoDecimation(screenRunArgs, screenModel, maxPoints, screenAutoWarnings);
                    } else if (screenRunArgs.containsKey("data_logging_interval")) {
                        screenRunArgs.put("data_logging_interval",
                                parseLoggingInterval(screenRunArgs.get("data_logging_interval")));
                    }
                    ScenarioSpec screenSpec = new ScenarioSpec(spec.index, spec.name, spec.category, screenPath, spec.overrides,
                            screenRunArgs, spec.metrics, spec.checks, screenAutoWarnings,
                            null, spec.failOnBlowup, spec.strictOverrides,
                            spec.blowupMaxMagnitude, spec.blowupMaxLossW, spec.timeoutSeconds);
                    futures.add(exec.submit(() -> {
                        sem.acquire();
                        try {
                            ScenarioOutcome o = executeScenarioWithTimeout(
                                    screenSpec, finalSparklines, figurePanels, figDark, figScenariosSpec,
                                    true, "SCREEN_ONLY", null, screenModel);
                            if (progress) {
                                logProgress(outStream, completedCounter.incrementAndGet(), totalSpecs, o, "SCREEN");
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
                if (resumedIndices.contains(i)) continue;
                ScenarioOutcome so = screenOutcomes.get(i);
                if (promoteOnFail && "FAIL".equals(so.status)) {
                    promoted.add(i);
                }
                if (marginThreshold != null) {
                    Double mm = SuiteMetrics.minCheckMargin(so.checks);
                    if (mm != null && mm < marginThreshold) {
                        promoted.add(i);
                    }
                }
            }
            if (promoteTopK > 0) {
                List<Integer> ranked = new ArrayList<>();
                for (int i = 0; i < screenOutcomes.size(); i++) {
                    if (!resumedIndices.contains(i)) ranked.add(i);
                }
                ranked.sort(Comparator.comparingDouble((Integer i) -> {
                    ScenarioOutcome so = screenOutcomes.get(i);
                    if (rankMetric != null) {
                        Object rv = so.metrics.get(rankMetric);
                        if (rv instanceof Number n && Double.isFinite(n.doubleValue())) {
                            return rankAsc ? n.doubleValue() : -n.doubleValue();
                        }
                        return Double.POSITIVE_INFINITY;
                    }
                    Double mm = SuiteMetrics.minCheckMargin(so.checks);
                    return mm != null ? mm : Double.POSITIVE_INFINITY;
                }));
                for (int k = 0; k < Math.min(promoteTopK, ranked.size()); k++) {
                    promoted.add(ranked.get(k));
                }
            }

            if (finalCheckpointPath != null) {
                for (int i = 0; i < screenOutcomes.size(); i++) {
                    if (!resumedIndices.contains(i) && !promoted.contains(i)) {
                        appendCheckpoint(finalCheckpointPath, checkpointLock, screenOutcomes.get(i));
                    }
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
                                ScenarioOutcome o = executeScenarioWithTimeout(
                                        spec, finalSparklines, figurePanels, figDark, figScenariosSpec,
                                        true, "FULL_VERIFIED", screenSnap, modelCache.get(spec.circuitPath));
                                if (finalCheckpointPath != null) {
                                    appendCheckpoint(finalCheckpointPath, checkpointLock, o);
                                }
                                if (progress) {
                                    logProgress(outStream, verifyDone.incrementAndGet(), pIdxList.size(), o, "VERIFY");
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
                    if (!SuiteReportRenderer.shouldRenderFigure(o.name, i, o.status, figurePanels, figScenariosSpec)) {
                        outcomes.set(i, o.withoutScopePng());
                    }
                }
            }
            screeningSummary = new LinkedHashMap<>();
            screeningSummary.put("screen_circuit_path", screenOverridePath != null
                    ? screenOverridePath.toString() : (reportPath != null ? reportPath.toString() : "per-scenario"));
            screeningSummary.put("total_screened", screenOutcomes.size() - resumedIndices.size());
            screeningSummary.put("promoted_count", promoted.size());
            screeningSummary.put("promoted_scenarios", promotedNames);
            screeningSummary.put("screen_wall_time_ms", screenWallMs);
            screeningSummary.put("verify_wall_time_ms", verifyWallMs);
        } else {
            try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ScenarioOutcome>> futures = new ArrayList<>(specs.size());
                for (int i = 0; i < specs.size(); i++) {
                    ScenarioSpec spec = specs.get(i);
                    ScenarioOutcome prior = priorOutcomes.get(spec.name);
                    if (prior != null) {
                        resumedCount++;
                        ScenarioOutcome normalizedPrior = prior.withDefaults(spec.category, spec.circuitPath.toString());
                        if (progress) {
                            logProgress(outStream, completedCounter.incrementAndGet(), totalSpecs, normalizedPrior, "RESUMED");
                        }
                        futures.add(CompletableFuture.completedFuture(normalizedPrior));
                        continue;
                    }
                    futures.add(exec.submit(() -> {
                        sem.acquire();
                        try {
                            ScenarioOutcome o = executeScenarioWithTimeout(
                                    spec, finalSparklines, figurePanels, figDark, figScenariosSpec,
                                    true, null, null, modelCache.get(spec.circuitPath));
                            if (finalCheckpointPath != null) {
                                appendCheckpoint(finalCheckpointPath, checkpointLock, o);
                            }
                            if (progress) {
                                logProgress(outStream, completedCounter.incrementAndGet(), totalSpecs, o, null);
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
                    if (!SuiteReportRenderer.shouldRenderFigure(o.name, i, o.status, figurePanels, figScenariosSpec)) {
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
        if (finalCheckpointPath != null) {
            out.put("checkpoint_path", finalCheckpointPath.toString());
        }
        if (resume) {
            out.put("resumed_scenarios", resumedCount);
        }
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
                String lbl = SuiteMetrics.metricLabel(m);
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
                dashboardMdLink = SuiteReportRenderer.relOrName(mdPathStr, p);
            }
            for (ScenarioOutcome o : outcomes) {
                if (o.scopePng != null) {
                    String baseName = SuiteReportRenderer.sanitizeFileName(o.name) + "_scope";
                    String fileName = baseName + ".png";
                    int suffix = 2;
                    while (!usedFileNames.add(fileName)) {
                        fileName = baseName + "_" + (suffix++) + ".png";
                    }
                    Path p = figDir.resolve(fileName);
                    Files.write(p, o.scopePng);
                    generatedFigures.add(p.toString());
                    mdFigureLinks.put(o.name, SuiteReportRenderer.relOrName(mdPathStr, p));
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
            Files.writeString(mdPath, SuiteReportRenderer.renderMarkdownReport(
                            title, reportPath, uniqueCircuitPaths.size(),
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
            Files.writeString(htmlPath, SuiteReportRenderer.renderHtmlReport(
                            title, reportPath, uniqueCircuitPaths.size(),
                            multiCircuit, effDt, effDuration, overallStatus,
                            passed, failed, monitored, wallMs, outcomes, dashboardPng),
                    StandardCharsets.UTF_8);
            out.put("report_html_path", htmlPath.toString());
        }
        return out;
    }

    private static void logProgress(PrintStream out, int done, int total, ScenarioOutcome o, String stage) {
        String prefix = stage != null ? "[gecko-suite:" + stage + "]" : "[gecko-suite]";
        String suffix = o.error != null ? " — " + o.error : "";
        out.printf(Locale.ROOT, "%s [%d/%d] %s %s (%.1f s)%s%n",
                prefix, done, total, o.status, o.name, o.executionTimeMs / 1000.0, suffix);
    }

    private record ScenarioSpec(
            int index,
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
            boolean strictOverrides,
            double blowupMaxMagnitude,
            double blowupMaxLossW,
            double timeoutSeconds
    ) {
    }

    /** Downsampled signal trace rendered as an inline SVG sparkline in HTML reports. */
    record SparklineTrace(String signal, double[] values) {
    }

    /** Serializable outcome of a single executed or resumed scenario. */
    record ScenarioOutcome(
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

        ScenarioOutcome withDefaults(String fallbackCategory, String fallbackCircuitPath) {
            String cat = (category != null && !category.isBlank())
                    ? category
                    : ((fallbackCategory != null && !fallbackCategory.isBlank()) ? fallbackCategory : "General");
            String ckt = (circuitPath != null && !circuitPath.isBlank()) ? circuitPath : fallbackCircuitPath;
            if (cat.equals(category) && (ckt == null ? circuitPath == null : ckt.equals(circuitPath))) {
                return this;
            }
            return new ScenarioOutcome(name, cat, ckt, status, overrides, executionTimeMs, totalSteps,
                    metrics, checks, warnings, metadata, error, sparklines, fidelity, screenSummary, scopePng, csvPath);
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

        static ScenarioOutcome fromJsonMap(Map<String, Object> m) {
            String name = m.get("name") instanceof String s && !s.isBlank() ? s.trim() : null;
            if (name == null) {
                return null;
            }
            String category = m.get("category") instanceof String s && !s.isBlank() ? s.trim() : null;
            String circuitPath = m.get("circuit_path") instanceof String s && !s.isBlank() ? s.trim() : null;
            String status = m.get("status") instanceof String s && !s.isBlank() ? s.trim() : "FAIL";
            Map<String, Object> overrides = m.get("parameter_overrides") instanceof Map<?, ?> rawOv
                    ? toStringObjectMap(rawOv) : Map.of();
            long execMs = m.get("execution_time_ms") instanceof Number n ? n.longValue() : 0L;
            int totalSteps = m.get("total_steps") instanceof Number n ? n.intValue() : 0;
            Map<String, Object> metrics = m.get("metrics") instanceof Map<?, ?> rawM
                    ? toStringObjectMap(rawM) : Map.of();
            List<Map<String, Object>> checks = new ArrayList<>();
            if (m.get("checks") instanceof List<?> rawChecks) {
                for (Object item : rawChecks) {
                    if (item instanceof Map<?, ?> cm) {
                        checks.add(toStringObjectMap(cm));
                    }
                }
            }
            List<String> warnings = new ArrayList<>();
            if (m.get("warnings") instanceof List<?> rawWarn) {
                for (Object item : rawWarn) {
                    if (item != null) {
                        warnings.add(String.valueOf(item));
                    }
                }
            }
            Map<String, Object> metadata = m.get("metadata") instanceof Map<?, ?> rawMeta
                    ? toStringObjectMap(rawMeta) : Map.of();
            String error = m.get("error") instanceof String s ? s : null;
            String fidelity = m.get("fidelity") instanceof String s ? s : null;
            Map<String, Object> screenSummary = m.get("screen_summary") instanceof Map<?, ?> rawScreen
                    ? toStringObjectMap(rawScreen) : null;
            String csvPath = m.get("csv_path") instanceof String s ? s : null;
            return new ScenarioOutcome(name, category, circuitPath, status, overrides, execMs, totalSteps,
                    metrics, checks, warnings, metadata, error, List.of(), fidelity, screenSummary, null, csvPath);
        }
    }

    /** Appends one scenario outcome as a JSONL line, repairing missing trailing newlines after a crash. */
    static void appendCheckpoint(Path checkpointPath, Object lock, ScenarioOutcome outcome) throws IOException {
        String line = JSON.writeValueAsString(outcome.toJsonMap(true)) + "\n";
        synchronized (lock) {
            if (checkpointPath.getParent() != null) {
                Files.createDirectories(checkpointPath.getParent());
            }
            String prefix = "";
            if (Files.isRegularFile(checkpointPath)) {
                long size = Files.size(checkpointPath);
                if (size > 0L) {
                    try (SeekableByteChannel ch = Files.newByteChannel(checkpointPath, StandardOpenOption.READ)) {
                        ch.position(size - 1L);
                        ByteBuffer last = ByteBuffer.allocate(1);
                        if (ch.read(last) == 1 && last.get(0) != '\n') {
                            prefix = "\n";
                        }
                    }
                }
            }
            Files.writeString(checkpointPath, prefix + line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        }
    }

    /** Loads prior scenario outcomes from a JSONL checkpoint file, ignoring malformed lines. */
    static Map<String, ScenarioOutcome> loadCheckpointOutcomes(Path checkpointPath) throws IOException {
        return loadCheckpointOutcomes(checkpointPath, System.err);
    }

    /** Loads prior scenario outcomes from a JSONL checkpoint file, logging skipped lines to {@code errOut}. */
    static Map<String, ScenarioOutcome> loadCheckpointOutcomes(Path checkpointPath, PrintStream errOut) throws IOException {
        Map<String, ScenarioOutcome> loaded = new LinkedHashMap<>();
        java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        List<String> lines = new ArrayList<>();
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(Files.newInputStream(checkpointPath), decoder))) {
            String l;
            while ((l = br.readLine()) != null) {
                lines.add(l);
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isBlank()) {
                continue;
            }
            String cleaned = (!line.isEmpty() && line.charAt(0) == '\uFEFF') ? line.substring(1) : line;
            try {
                LinkedHashMap<String, Object> parsed = JSON.readValue(cleaned, MAP_TYPE);
                if (parsed != null) {
                    ScenarioOutcome outcome = ScenarioOutcome.fromJsonMap(parsed);
                    if (outcome != null) {
                        loaded.put(outcome.name(), outcome);
                    }
                }
            } catch (Exception e) {
                if (errOut != null) {
                    errOut.printf(Locale.ROOT,
                            "[gecko-suite] Ignoring malformed checkpoint line %d in %s: %s%n",
                            i + 1, checkpointPath.getFileName(), e.getMessage());
                }
            }
        }
        return loaded;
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
            boolean baseStrictOverrides,
            double baseBlowupMaxMag,
            double baseBlowupMaxLossW,
            double baseTimeoutSeconds) {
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
            applyAutoDecimation(runArgs, model, maxPoints, autoWarnings);
        }

        Path csvOutPath = null;
        if (exportCsvDir != null && parseBooleanFlag(sm.get("export_csv"), true, "scenarios[" + index + "].export_csv")) {
            String baseName = SuiteReportRenderer.sanitizeFileName(name);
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
        double blowupMaxMag = RunOptions.parseBlowupThreshold(sm, "blowup_max_magnitude", baseBlowupMaxMag);
        double blowupMaxLossW = RunOptions.parseBlowupThreshold(sm, "blowup_max_loss_w", baseBlowupMaxLossW);
        double timeoutSeconds = sm.containsKey("timeout_seconds") && sm.get("timeout_seconds") != null
                ? parseTimeoutSeconds(sm.get("timeout_seconds"), "scenarios[" + index + "].timeout_seconds")
                : baseTimeoutSeconds;

        List<Map<String, Object>> metrics = new ArrayList<>(baseMetrics);
        if (sm.containsKey("metrics")) {
            metrics.addAll(normalizeMapList(sm.get("metrics"), "scenarios[" + index + "].metrics"));
        }
        List<Map<String, Object>> checks = new ArrayList<>(baseChecks);
        if (sm.containsKey("checks")) {
            checks.addAll(normalizeMapList(sm.get("checks"), "scenarios[" + index + "].checks"));
        }
        return new ScenarioSpec(index, name, category, circuitPath, overrides, runArgs, metrics, checks,
                autoWarnings, csvOutPath, failOnBlowup, strictOverrides,
                blowupMaxMag, blowupMaxLossW, timeoutSeconds);
    }

    private static void applyAutoDecimation(
            Map<String, Object> runArgs, CircuitModel model, int maxPoints, List<String> autoWarnings) {
        double effDuration = runArgs.get("duration") instanceof Number dn && dn.doubleValue() > 0.0
                ? dn.doubleValue() : (model != null ? model.getSimulationDuration() : 0.0);
        double effDt = runArgs.get("dt") instanceof Number dtn && dtn.doubleValue() > 0.0
                ? dtn.doubleValue() : (model != null ? model.getTimeStep() : 0.0);
        double recordStartVal = 0.0;
        Double parsedRecordStart = SuiteMetrics.optFiniteDouble(runArgs, "record_start_time");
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

    private static ScenarioOutcome executeScenarioWithTimeout(
            ScenarioSpec spec, List<String> sparklineSignals,
            List<?> figurePanels, boolean figDark, Object figScenariosSpec, boolean allowFigureRender,
            String fidelity, Map<String, Object> screenSummary, CircuitModel cachedModel) {
        if (spec.timeoutSeconds <= 0.0) {
            return executeScenario(spec, sparklineSignals, figurePanels, figDark,
                    figScenariosSpec, allowFigureRender, fidelity, screenSummary, null, null, cachedModel);
        }
        AtomicReference<HeadlessSimulationEngine> engineRef = new AtomicReference<>();
        AtomicBoolean timedOutFlag = new AtomicBoolean(false);
        return runWithTimeout(
                spec.name, spec.category, spec.circuitPath, spec.overrides, spec.autoWarnings,
                spec.timeoutSeconds, fidelity, screenSummary, engineRef, timedOutFlag,
                () -> executeScenario(spec, sparklineSignals, figurePanels, figDark,
                        figScenariosSpec, allowFigureRender, fidelity, screenSummary, engineRef, timedOutFlag, cachedModel));
    }

    /** Runs a scenario task on a virtual thread with cooperative engine cancellation on timeout or interrupt. */
    static ScenarioOutcome runWithTimeout(
            String name, String category, Path path, Map<String, Object> overrides,
            List<String> autoWarnings, double timeoutSeconds, String fidelity,
            Map<String, Object> screenSummary, Callable<ScenarioOutcome> task) {
        return runWithTimeout(name, category, path, overrides, autoWarnings, timeoutSeconds,
                fidelity, screenSummary, new AtomicReference<>(), new AtomicBoolean(false), task);
    }

    /** Runs a scenario task with shared {@code engineRef} and {@code timedOutFlag} for clean cancellation. */
    static ScenarioOutcome runWithTimeout(
            String name, String category, Path path, Map<String, Object> overrides,
            List<String> autoWarnings, double timeoutSeconds, String fidelity,
            Map<String, Object> screenSummary,
            AtomicReference<HeadlessSimulationEngine> engineRef,
            AtomicBoolean timedOutFlag,
            Callable<ScenarioOutcome> task) {
        long startMs = System.currentTimeMillis();
        CompletableFuture<ScenarioOutcome> cf = new CompletableFuture<>();
        Thread worker = Thread.ofVirtual().name("gecko-scenario-" + name).start(() -> {
            try {
                cf.complete(task.call());
            } catch (Throwable t) {
                cf.completeExceptionally(t);
            }
        });
        long timeoutMs = Math.max(1L, Math.round(timeoutSeconds * 1000.0));
        try {
            return cf.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException te) {
            if (timedOutFlag != null) {
                timedOutFlag.set(true);
            }
            HeadlessSimulationEngine eng = engineRef != null ? engineRef.get() : null;
            if (eng != null) {
                eng.cancel();
            }
            worker.interrupt();
            try {
                worker.join(2_000L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            long elapsed = System.currentTimeMillis() - startMs;
            String errMsg = String.format(Locale.ROOT,
                    "Scenario '%s' timed out after %.3g s (timeout_seconds=%.3g)",
                    name, elapsed / 1000.0, timeoutSeconds);
            List<String> warnings = new ArrayList<>(autoWarnings);
            warnings.add("TIMEOUT: " + errMsg);
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("timedOut", true);
            meta.put("timeoutSeconds", timeoutSeconds);
            return new ScenarioOutcome(name, category, path.toString(), "FAIL", overrides,
                    elapsed, 0, Map.of(), List.of(), warnings, meta, errMsg,
                    List.of(), fidelity, screenSummary, null, null);
        } catch (InterruptedException ie) {
            if (timedOutFlag != null) {
                timedOutFlag.set(true);
            }
            HeadlessSimulationEngine eng = engineRef != null ? engineRef.get() : null;
            if (eng != null) {
                eng.cancel();
            }
            worker.interrupt();
            try {
                worker.join(2_000L);
            } catch (InterruptedException joinInterrupted) {
                Thread.currentThread().interrupt();
            }
            Thread.currentThread().interrupt();
            long elapsed = System.currentTimeMillis() - startMs;
            return new ScenarioOutcome(name, category, path.toString(), "FAIL", overrides,
                    elapsed, 0, Map.of(), List.of(), new ArrayList<>(autoWarnings), Map.of(),
                    "Scenario interrupted", List.of(), fidelity, screenSummary, null, null);
        } catch (ExecutionException ee) {
            Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
            long elapsed = System.currentTimeMillis() - startMs;
            String errMsg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
            return new ScenarioOutcome(name, category, path.toString(), "FAIL", overrides,
                    elapsed, 0, Map.of(), List.of(), new ArrayList<>(autoWarnings), Map.of(),
                    errMsg, List.of(), fidelity, screenSummary, null, null);
        }
    }

    private static boolean isCancelledOrTimedOut(AtomicBoolean timedOutFlag) {
        return (timedOutFlag != null && timedOutFlag.get()) || Thread.currentThread().isInterrupted();
    }

    private static ScenarioOutcome executeScenario(
            ScenarioSpec spec, List<String> sparklineSignals,
            List<?> figurePanels, boolean figDark, Object figScenariosSpec, boolean allowFigureRender,
            String fidelity, Map<String, Object> screenSummary,
            AtomicReference<HeadlessSimulationEngine> engineRef,
            AtomicBoolean timedOutFlag,
            CircuitModel cachedModel) {
        long startMs = System.currentTimeMillis();
        Path path = spec.circuitPath;
        List<String> warnings = new ArrayList<>(spec.autoWarnings);
        try {
            SimulationResult res = RunOptions.runRaw(path, spec.runArgs, engineRef, timedOutFlag, cachedModel);
            if (isCancelledOrTimedOut(timedOutFlag)) {
                long elapsed = System.currentTimeMillis() - startMs;
                warnings.add("ABORTED: Scenario cancelled or timed out before post-processing");
                return new ScenarioOutcome(spec.name, spec.category, path.toString(), "FAIL", spec.overrides,
                        elapsed, res.getTotalTimeSteps(), Map.of(), List.of(),
                        warnings, new LinkedHashMap<>(res.getMetadata()), "Scenario cancelled or timed out",
                        List.of(), fidelity, screenSummary, null, null);
            }
            if (!res.getWarnings().isEmpty()) {
                warnings.addAll(res.getWarnings());
            }
            if (!res.isSuccess()) {
                return new ScenarioOutcome(spec.name, spec.category, path.toString(), "FAIL", spec.overrides,
                        res.getExecutionTimeMs(), res.getTotalTimeSteps(), Map.of(), List.of(),
                        warnings, new LinkedHashMap<>(res.getMetadata()), res.getErrorMessage(),
                        List.of(), fidelity, screenSummary, null, null);
            }
            warnings.addAll(RunOptions.detectNumericalBlowupWarnings(
                    res, spec.blowupMaxMagnitude, spec.blowupMaxLossW));

            String[] names = res.getSignalNames();
            double[] time = res.getTimeArray();
            Map<String, float[]> dataMap = new LinkedHashMap<>();
            for (int i = 0; i < names.length; i++) {
                dataMap.put(names[i].toLowerCase(Locale.ROOT), res.getSignalData(i));
            }

            String writtenCsvPath = null;
            if (spec.csvOutPath != null && time != null && time.length > 0 && !isCancelledOrTimedOut(timedOutFlag)) {
                SuiteReportRenderer.writeCsvWaveforms(spec.csvOutPath, names, time, res);
                writtenCsvPath = spec.csvOutPath.toString();
            }

            Map<String, Map<String, Object>> fftCache = new LinkedHashMap<>();
            Map<String, Object> computedMetrics = new LinkedHashMap<>();
            Map<String, String> metricKinds = new LinkedHashMap<>();
            for (Map<String, Object> mSpec : spec.metrics) {
                String label = SuiteMetrics.metricLabel(mSpec);
                Double val = SuiteMetrics.computeMetric(mSpec, time, dataMap, res.getMetadata(), fftCache);
                computedMetrics.put(label, val);
                metricKinds.put(label, SuiteMetrics.str(mSpec, "metric", "mean").toLowerCase(Locale.ROOT));
            }

            List<Map<String, Object>> evaluatedChecks = new ArrayList<>(spec.checks.size());
            boolean anyFailed = false;
            for (Map<String, Object> cSpec : spec.checks) {
                Map<String, Object> cr = SuiteMetrics.evaluateCheck(
                        cSpec, computedMetrics, metricKinds, time, dataMap, res.getMetadata(), fftCache);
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

            List<SparklineTrace> sparklines = SuiteReportRenderer.captureSparklines(names, dataMap, sparklineSignals);
            String status = (spec.checks.isEmpty() && !anyFailed)
                    ? "MONITORED"
                    : (anyFailed ? "FAIL" : "PASS");

            byte[] scopePng = null;
            if (allowFigureRender
                    && !isCancelledOrTimedOut(timedOutFlag)
                    && time != null && time.length > 0
                    && SuiteReportRenderer.shouldRenderFigure(
                            spec.name, spec.index, status, figurePanels, figScenariosSpec)) {
                List<String> missingFigSignals = new ArrayList<>();
                List<VisualRenderer.PanelSpec> panels = VisualRenderer.buildPanelsFromFloatSpecs(
                        figurePanels, time, dataMap, figDark, missingFigSignals);
                if (!missingFigSignals.isEmpty()) {
                    warnings.add("Scope figure missing signals: " + missingFigSignals);
                }
                boolean anySeries = panels.stream().anyMatch(p -> !p.series().isEmpty());
                if (!panels.isEmpty() && anySeries) {
                    int h = Math.max(360, Math.min(2000, 210 * panels.size() + 80));
                    String sub = status + " · " + SuiteReportRenderer.formatOverrides(spec.overrides);
                    scopePng = VisualRenderer.renderMultiPanelPng(spec.name, sub, panels, figDark, 1280, h);
                }
            }
            return new ScenarioOutcome(spec.name, spec.category, path.toString(), status, spec.overrides,
                    res.getExecutionTimeMs(), res.getTotalTimeSteps(),
                    computedMetrics, evaluatedChecks, warnings,
                    new LinkedHashMap<>(res.getMetadata()), errorMsg, sparklines,
                    fidelity, screenSummary, scopePng, writtenCsvPath);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - startMs;
            return new ScenarioOutcome(spec.name, spec.category, path.toString(), "FAIL", spec.overrides,
                    elapsed, 0, Map.of(), List.of(), warnings, Map.of(),
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                    List.of(), fidelity, screenSummary, null, null);
        }
    }

    private static double parseTimeoutSeconds(Object raw, String field) {
        if (raw == null) {
            return 0.0;
        }
        double val;
        if (raw instanceof Number n) {
            val = n.doubleValue();
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                val = Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(field + " must be a finite number >= 0, got: " + raw, e);
            }
        } else {
            throw new IllegalArgumentException(field + " must be a finite number >= 0, got: " + raw);
        }
        if (!Double.isFinite(val) || val < 0.0) {
            throw new IllegalArgumentException(field + " must be a finite number >= 0, got: " + raw);
        }
        return val;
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

    private static Map<String, Object> toStringObjectMap(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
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
}
