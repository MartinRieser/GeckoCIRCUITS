package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Self-contained tests for {@link TestSuiteRunner} covering script-variable overrides,
 * PMSM semantic overrides, windowed/event metrics, PASS/MONITORED/FAIL statuses,
 * and Markdown/HTML5 campaign report generation.
 */
class TestSuiteRunnerTest {

    private static Path createTestFixture(Path out) throws Exception {
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.004, "dt", 1e-5, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_DC", "type", "DC_VOLTAGE", "nodes", List.of("dc_p", "0"),
                                "parameters", Map.of("voltage", 100.0)),
                        Map.of("name", "INV", "type", "AVG_INVERTER",
                                "nodes", List.of("dc_p", "0", "u_inv", "v_inv", "w_inv"),
                                "parameters", Map.of("r_on", 1e-3,
                                        "duty_signals", List.of("d_u", "d_v", "d_w"))),
                        Map.of("name", "R_U", "type", "RESISTOR", "nodes", List.of("u_inv", "u_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_V", "type", "RESISTOR", "nodes", List.of("v_inv", "v_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_W", "type", "RESISTOR", "nodes", List.of("w_inv", "w_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "M_PMSM", "type", "PMSM_MOTOR", "nodes", List.of("u_m", "v_m", "w_m"),
                                "parameters", Map.of(
                                        "flux_linkage", 0.05, "friction", 1e-4, "inertia", 5e-4,
                                        "pole_pairs", 4.0, "rs", 1.0, "ld", 2e-3, "lq", 2e-3))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_DC", "type", "VOLTMETER", "node_a", "dc_p", "node_b", "0",
                                        "signal_name", "v_dc"),
                                Map.of("name", "MP_TH", "type", "MOTOR_PROBE", "target_component", "M_PMSM",
                                        "signal_key", "theta_m", "signal_name", "th_m")),
                        "script_blocks", List.of(Map.of(
                                "name", "CTRL_MCU",
                                "in_signals", List.of("v_dc"),
                                "out_signals", List.of("d_u", "d_v", "d_w", "cfg_out"),
                                "static_variables", "double cfg_scale = 1.0;",
                                "code", "yOUT[0] = 0.5; yOUT[1] = 0.5; yOUT[2] = 0.5; yOUT[3] = cfg_scale * xIN[0]; return yOUT;"))));

        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        return out;
    }

    @Test
    @SuppressWarnings("unchecked")
    void runSuiteEvaluatesChecksOverridesAndWritesReports(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("suite_fixture.ipes"));
        Path mdReport = tempDir.resolve("campaign_report.md");
        Path htmlReport = tempDir.resolve("campaign_report.html");

        Map<String, Object> result = TestSuiteRunner.runSuite(Map.of(
                "title", "Stage 1 Smoke Suite",
                "circuit_path", fixture.toString(),
                "duration", 0.002,
                "dt", 1e-5,
                "signals", List.of("v_dc", "cfg_out", "th_m", "M_PMSM.theta_m"),
                "sparkline_signals", List.of("cfg_out"),
                "report_markdown_path", mdReport.toString(),
                "report_html_path", htmlReport.toString(),
                "scenarios", List.of(
                        Map.of(
                                "name", "pass_override",
                                "category", "Nominal",
                                "parameter_overrides", Map.of(
                                        "CTRL_MCU.cfg_scale", 2.0,
                                        "M_PMSM.t_stator", 120.0),
                                "metrics", List.of(
                                        Map.of("name", "cfg_abs_max", "signal", "cfg_out", "metric", "abs_max", "t_start", 0.0005),
                                        Map.of("name", "t_reach", "signal", "cfg_out", "metric", "time_to_ge", "threshold", 150.0),
                                        Map.of("name", "th_err_deg", "signal", "th_m", "ref_signal", "M_PMSM.theta_m", "metric", "angle_error_max_deg")),
                                "checks", List.of(
                                        Map.of("name", "cfg_mean", "signal", "cfg_out", "metric", "mean", "t_start", 0.0005,
                                                "target", 200.0, "tolerance", 1.0),
                                        Map.of("name", "t_reach", "signal", "cfg_out", "metric", "time_to_ge",
                                                "threshold", 150.0, "must_reach", true, "max", 0.001),
                                        Map.of("name", "th_err_deg", "max", 0.01))),
                        Map.of(
                                "name", "monitored_locked",
                                "category", "Locked Rotor",
                                "parameter_overrides", Map.of("M_PMSM.lock_mode", 1.0),
                                "metrics", List.of(
                                        Map.of("name", "vdc_mean", "signal", "v_dc", "metric", "mean"))),
                        Map.of(
                                "name", "intentional_fail",
                                "category", "Negative Test",
                                "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 0.5),
                                "checks", List.of(
                                        Map.of("name", "cfg_too_low", "signal", "cfg_out", "metric", "mean", "min", 90.0))))));

        assertEquals("FAIL", result.get("status"));
        assertEquals(3, result.get("total_scenarios"));
        assertEquals(1, result.get("passed"));
        assertEquals(1, result.get("monitored"));
        assertEquals(1, result.get("failed"));

        List<Map<String, Object>> scenarios = (List<Map<String, Object>>) result.get("scenarios");
        assertEquals("PASS", scenarios.get(0).get("status"));
        assertEquals("MONITORED", scenarios.get(1).get("status"));
        assertEquals("FAIL", scenarios.get(2).get("status"));

        Map<String, Object> passMeta = (Map<String, Object>) scenarios.get(0).get("metadata");
        assertEquals(2, passMeta.get("parameterOverridesApplied"));

        assertTrue(Files.exists(mdReport));
        assertTrue(Files.exists(htmlReport));
        String md = Files.readString(mdReport);
        String html = Files.readString(htmlReport);
        assertTrue(md.contains("# Stage 1 Smoke Suite"));
        assertTrue(md.contains("pass_override"));
        assertTrue(md.contains("Failed Scenarios"));
        assertTrue(md.contains("dt=1.0E-5 s"));
        assertTrue(md.contains("t_end=0.002 s"));
        assertTrue(html.contains("<svg"));
        assertTrue(html.contains("MONITORED"));
        assertTrue(html.contains("Failed Scenarios &amp; Check Details"));
        assertTrue(html.contains("cfg_too_low"));
        assertTrue(html.contains("dt=1.0E-5 s"));
        assertTrue(html.contains("t_end=0.002 s"));
        assertFalse(html.contains("NaN"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void settlingTimeFailClosedChecksIntervalValidationAndCheckNameIsolation(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("suite_edge_fixture.ipes"));

        // Invalid fractional / overflowing data_logging_interval rejected
        assertThrows(IllegalArgumentException.class, () -> TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "data_logging_interval", 1.4,
                "scenarios", List.of(Map.of("name", "bad_frac")))));
        assertThrows(IllegalArgumentException.class, () -> TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "data_logging_interval", 1e20,
                "scenarios", List.of(Map.of("name", "bad_overflow")))));

        Map<String, Object> result = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.002,
                "dt", 1e-5,
                "signals", List.of("v_dc", "cfg_out"),
                "scenarios", List.of(Map.of(
                        "name", "edge_checks",
                        "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 1.0),
                        "metrics", List.of(
                                Map.of("name", "never_settles", "signal", "cfg_out", "metric", "settling_time",
                                        "target", 500.0, "tolerance", 1.0),
                                Map.of("name", "shared_name", "signal", "cfg_out", "metric", "mean")),
                        "checks", List.of(
                                // Never settled -> measured is null and fails
                                Map.of("name", "never_settles", "max", 0.002),
                                // Bare check with no bounds -> fails closed
                                Map.of("name", "bare_no_bounds", "signal", "v_dc", "metric", "mean"),
                                // String numeric bound works
                                Map.of("name", "string_bound_ok", "signal", "v_dc", "metric", "mean", "min", "90"),
                                // Non-finite bound fails closed
                                Map.of("name", "nan_bound", "signal", "v_dc", "metric", "mean", "max", "NaN"),
                                // Missing signal on time_to_ge fails even without must_reach=true
                                Map.of("name", "missing_sig", "signal", "does_not_exist", "metric", "time_to_ge",
                                        "threshold", 1.0, "must_reach", false),
                                // Same name as metric 'shared_name' but specifies its own metric/bounds -> must NOT reuse mean=100
                                Map.of("name", "shared_name", "signal", "cfg_out", "metric", "min", "max", 50.0))))));

        assertEquals("FAIL", result.get("status"));
        List<Map<String, Object>> scenarios = (List<Map<String, Object>>) result.get("scenarios");
        Map<String, Object> s0 = scenarios.get(0);
        Map<String, Object> metrics = (Map<String, Object>) s0.get("metrics");
        assertNull(metrics.get("never_settles"), "never-settling waveform must return null, not t_end");

        List<Map<String, Object>> checks = (List<Map<String, Object>>) s0.get("checks");
        assertEquals(false, checks.get(0).get("passed"), "never_settles must fail");
        assertEquals(false, checks.get(1).get("passed"), "bare check without bounds must fail");
        assertEquals(true, checks.get(2).get("passed"), "string numeric min bound should pass");
        assertEquals(false, checks.get(3).get("passed"), "NaN bound must fail closed");
        assertEquals(false, checks.get(4).get("passed"), "missing signal on time_to_ge must fail");
        assertEquals(true, checks.get(5).get("passed"), "check with explicit metric='min' should compute min (0.0) instead of mean (100.0)");
        assertEquals("min", checks.get(5).get("metric"));
        assertTrue(((Number) checks.get(5).get("measured")).doubleValue() < 1.0,
                "Expected min near 0.0 rather than reused mean, got " + checks.get(5).get("measured"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void dualFidelityScreeningEarlyStopAndEmbeddedScopeFigures(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("suite_screen_fixture.ipes"));
        Path figDir = tempDir.resolve("figs");
        Path mdReport = tempDir.resolve("screen_report.md");
        Path htmlReport = tempDir.resolve("screen_report.html");

        java.util.Map<String, Object> req = new java.util.LinkedHashMap<>();
        req.put("title", "Screening & Figures Test");
        req.put("circuit_path", fixture.toString());
        req.put("duration", 0.004);
        req.put("dt", 1e-5);
        req.put("signals", List.of("v_dc", "cfg_out"));
        req.put("metrics", List.of(Map.of("name", "cfg_mean", "signal", "cfg_out", "metric", "mean", "t_start", 0.0005)));
        req.put("screening", Map.of(
                "dt", 5e-5,
                "promote_on_fail", true,
                "promote_top_k", 1,
                "rank_metric", "cfg_mean",
                "rank_order", "max"));
        req.put("include_dashboard", true);
        req.put("figures_dir", figDir.toString());
        req.put("figure_scenarios", "first_and_failed");
        req.put("figure_panels", List.of(Map.of(
                "title", "DC Bus & Scaled Output",
                "y_label", "V",
                "series", List.of(
                        Map.of("signal", "v_dc", "label", "v_dc", "color", "blue"),
                        Map.of("signal", "cfg_out", "label", "cfg_out", "color", "red", "dashed", true)))));
        req.put("report_markdown_path", mdReport.toString());
        req.put("report_html_path", htmlReport.toString());
        req.put("scenarios", List.of(
                Map.of(
                        "name", "nom_pass",
                        "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 2.0),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 150.0))),
                Map.of(
                        "name", "early_stop_ok",
                        "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 1.0),
                        "early_stop", Map.of("signal", "cfg_out", "operator", "ge", "threshold", 95.0,
                                "hold_duration", 0.0002, "min_time", 0.001, "label", "cfg_hit_95"),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 50.0))),
                Map.of(
                        "name", "fail_promoted",
                        "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 0.4),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 90.0)))));
        Map<String, Object> result = TestSuiteRunner.runSuite(req);

        Map<String, Object> screenInfo = (Map<String, Object>) result.get("screening");
        assertNotNull(screenInfo);
        assertEquals(3, screenInfo.get("total_screened"));
        assertTrue(((Number) screenInfo.get("promoted_count")).intValue() >= 2);
        assertNotNull(screenInfo.get("screen_wall_time_ms"));
        assertNotNull(screenInfo.get("verify_wall_time_ms"));

        List<Map<String, Object>> scenarios = (List<Map<String, Object>>) result.get("scenarios");
        assertEquals("FULL_VERIFIED", scenarios.get(0).get("fidelity"));
        assertEquals("SCREEN_ONLY", scenarios.get(1).get("fidelity"));
        assertEquals("FULL_VERIFIED", scenarios.get(2).get("fidelity"));
        assertNotNull(scenarios.get(0).get("screen_summary"));

        // Finding #6: early_stop is stripped from coarse SCREEN_ONLY runs so metrics/ranking stay intact
        Map<String, Object> earlyMeta = (Map<String, Object>) scenarios.get(1).get("metadata");
        assertEquals(Boolean.FALSE, earlyMeta.get("earlyStopped"));

        assertTrue(Files.exists(figDir.resolve("dashboard.png")));
        assertTrue(Files.exists(figDir.resolve("nom_pass_scope.png")));
        assertTrue(Files.exists(figDir.resolve("fail_promoted_scope.png")));

        String md = Files.readString(mdReport);
        String html = Files.readString(htmlReport);
        assertTrue(md.contains("dashboard.png"));
        assertTrue(md.contains("nom_pass_scope.png"));
        assertTrue(html.contains("data:image/png;base64,"));
        assertTrue(html.contains("Campaign Dashboard"));

        // Invalid string boolean for promote_on_fail rejected
        req.put("screening", Map.of("dt", 5e-5, "promote_on_fail", "maybe"));
        assertThrows(IllegalArgumentException.class, () -> TestSuiteRunner.runSuite(req));
    }

    private static Path createAcSineFixture(Path out) throws Exception {
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.06, "dt", 5e-5, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_AC", "type", "AC_VOLTAGE", "nodes", List.of("ac_p", "0"),
                                "parameters", Map.of("amplitude", 100.0, "frequency", 50.0)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR", "nodes", List.of("ac_p", "0"),
                                "parameters", Map.of("resistance", 10.0))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_AC", "type", "VOLTMETER", "node_a", "ac_p", "node_b", "0",
                                        "signal_name", "v_ac"),
                                Map.of("name", "AM_AC", "type", "AMMETER", "target_component", "R_LOAD",
                                        "signal_name", "i_ac"))));
        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        return out;
    }

    @Test
    @SuppressWarnings("unchecked")
    void multiCircuitDomainAgnosticMetricsCsvAndStrictOverrides(@TempDir Path tempDir) throws Exception {
        Path acFixture = createAcSineFixture(tempDir.resolve("ac_fixture.ipes"));
        Path motorFixture = createTestFixture(tempDir.resolve("motor_fixture.ipes"));
        Path csvDir = tempDir.resolve("exports");
        Path mdReport = tempDir.resolve("multi_report.md");
        Path htmlReport = tempDir.resolve("multi_report.html");

        Map<String, Object> result = TestSuiteRunner.runSuite(Map.of(
                "title", "Multi-Topology Suite (AC + Motor)",
                "export_csv_dir", csvDir.toString(),
                "progress", true,
                "report_markdown_path", mdReport.toString(),
                "report_html_path", htmlReport.toString(),
                "scenarios", List.of(
                        Map.of(
                                "name", "ac_metrics",
                                "category", "AC / PFC Metrics",
                                "circuit_path", acFixture.toString(),
                                "duration", 0.06,
                                "dt", 5e-5,
                                "record_start_time", 0.02,
                                "metrics", List.of(
                                        Map.of("name", "v_rms", "signal", "v_ac", "metric", "rms"),
                                        Map.of("name", "v_cf", "signal", "v_ac", "metric", "crest_factor"),
                                        Map.of("name", "v_thd", "signal", "v_ac", "metric", "thd_pct", "fft_size", 512),
                                        Map.of("name", "v_f1_rms", "signal", "v_ac", "metric", "fundamental_rms", "fft_size", 512),
                                        Map.of("name", "v_f1_hz", "signal", "v_ac", "metric", "fundamental_freq_hz", "fft_size", 512),
                                        Map.of("name", "iec_viol", "signal", "i_ac", "metric", "iec_61000_3_2_violations", "fft_size", 512),
                                        Map.of("name", "p_act", "signal", "v_ac", "ref_signal", "i_ac", "metric", "active_power"),
                                        Map.of("name", "p_app", "signal", "v_ac", "ref_signal", "i_ac", "metric", "apparent_power"),
                                        Map.of("name", "pf", "signal", "v_ac", "ref_signal", "i_ac", "metric", "power_factor"),
                                        Map.of("name", "v_in_range", "signal", "v_ac", "metric", "in_range_pct", "low", -105.0, "high", 105.0),
                                        Map.of("name", "pos_cross", "signal", "v_ac", "metric", "count_crossings_ge", "threshold", 50.0),
                                        Map.of("name", "neg_cross", "signal", "v_ac", "metric", "count_crossings_le", "threshold", -50.0),
                                        Map.of("name", "v_int", "signal", "v_ac", "metric", "integral")),
                                "checks", List.of(
                                        Map.of("name", "pf", "min", 0.99),
                                        Map.of("name", "v_cf", "target", Math.sqrt(2.0), "tolerance", 0.08),
                                        Map.of("name", "v_f1_hz", "target", 50.0, "tolerance", 2.0),
                                        Map.of("name", "v_thd", "max", 2.0),
                                        Map.of("name", "v_in_range", "min", 99.0),
                                        Map.of("name", "pos_cross", "min", 1.0),
                                        Map.of("name", "neg_cross", "min", 1.0))),
                        Map.of(
                                "name", "motor_ratio_ripple",
                                "category", "Motor Drive",
                                "circuit_path", motorFixture.toString(),
                                "duration", 0.002,
                                "dt", 1e-5,
                                "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 2.0),
                                "metrics", List.of(
                                        Map.of("name", "vdc_ripple_pct", "signal", "v_dc", "metric", "ripple_pct", "t_start", 0.0005),
                                        Map.of("name", "gain_pct", "signal", "cfg_out", "ref_signal", "v_dc", "metric", "ratio", "scale", 100.0, "t_start", 0.0005)),
                                "checks", List.of(
                                        Map.of("name", "vdc_ripple_pct", "max", 1.0),
                                        Map.of("name", "gain_pct", "target", 200.0, "tolerance", 1.0))))));

        assertEquals("PASS", result.get("status"), "Result: " + result);
        assertEquals(2, ((List<?>) result.get("circuit_paths")).size());
        assertEquals(2, ((List<?>) result.get("exported_csvs")).size());

        Path acCsv = csvDir.resolve("ac_metrics.csv");
        assertTrue(Files.exists(acCsv));
        List<String> lines = Files.readAllLines(acCsv);
        assertTrue(lines.get(0).startsWith("time,"));
        double firstT = Double.parseDouble(lines.get(1).split(",")[0]);
        assertTrue(firstT >= 0.02 - 1e-9, "Expected record_start_time >= 0.02, got " + firstT);

        assertTrue(Files.readString(mdReport).contains("Multiple circuits (2)"));
        assertTrue(Files.readString(htmlReport).contains("Multiple circuits (2)"));

        // strict_overrides fails on unmatched override; non-strict passes
        Map<String, Object> strictRes = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", motorFixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "strict_overrides", true,
                "scenarios", List.of(Map.of(
                        "name", "bad_override",
                        "parameter_overrides", Map.of("NO_SUCH_BLOCK.param0", 1.0)))));
        assertEquals("FAIL", strictRes.get("status"));
        List<Map<String, Object>> strictScenarios = (List<Map<String, Object>>) strictRes.get("scenarios");
        assertTrue(String.valueOf(strictScenarios.get(0).get("error")).contains("Unmatched parameter overrides"));

        Map<String, Object> lenientRes = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", motorFixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "strict_overrides", false,
                "scenarios", List.of(Map.of(
                        "name", "bad_override_lenient",
                        "parameter_overrides", Map.of("NO_SUCH_BLOCK.param0", 1.0)))));
        assertEquals("MONITORED", lenientRes.get("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void checkpointingAndResumeSkipsPriorScenariosAndMergesReports(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("ckpt_fixture.ipes"));
        Path ckptFile = tempDir.resolve("progress.jsonl");
        Path mdReport = tempDir.resolve("resumed.md");
        Path htmlReport = tempDir.resolve("resumed.html");

        // Initial run of 2 scenarios writes 2 JSONL lines
        Map<String, Object> first = TestSuiteRunner.runSuite(Map.of(
                "title", "Checkpoint Suite",
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "signals", List.of("v_dc", "cfg_out"),
                "checkpoint_path", ckptFile.toString(),
                "scenarios", List.of(
                        Map.of("name", "sc_a", "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 1.0),
                                "metrics", List.of(Map.of("name", "cfg_mean", "signal", "cfg_out", "metric", "mean")),
                                "checks", List.of(Map.of("name", "cfg_mean", "min", 50.0))),
                        Map.of("name", "sc_b", "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 2.0),
                                "metrics", List.of(Map.of("name", "cfg_mean", "signal", "cfg_out", "metric", "mean")),
                                "checks", List.of(Map.of("name", "cfg_mean", "min", 100.0))))));
        assertEquals("PASS", first.get("status"));
        assertEquals(ckptFile.toString(), first.get("checkpoint_path"));
        List<String> lines = Files.readAllLines(ckptFile);
        assertEquals(2, lines.size(), "Expected 2 JSONL lines in checkpoint");

        // Append a malformed trailing line + a sentinel pre-completed scenario to prove resume skips re-execution
        String sentinelJson = "{\"name\":\"sc_preseeded\",\"category\":\"Resumed\",\"status\":\"PASS\","
                + "\"parameter_overrides\":{},\"execution_time_ms\":7,\"total_steps\":10,"
                + "\"metrics\":{\"cfg_mean\":999.25}}";
        Files.writeString(ckptFile,
                String.join("\n", lines) + "\n" + sentinelJson + "\n{truncated-corrupt-line\n");

        Map<String, Object> resumeReq = new java.util.LinkedHashMap<>();
        resumeReq.put("title", "Resumed Suite");
        resumeReq.put("circuit_path", fixture.toString());
        resumeReq.put("duration", 0.001);
        resumeReq.put("dt", 1e-5);
        resumeReq.put("signals", List.of("v_dc", "cfg_out"));
        resumeReq.put("checkpoint_path", ckptFile.toString());
        resumeReq.put("resume", true);
        resumeReq.put("progress", true);
        resumeReq.put("report_markdown_path", mdReport.toString());
        resumeReq.put("report_html_path", htmlReport.toString());
        resumeReq.put("scenarios", List.of(
                Map.of("name", "sc_a", "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 0.01),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 50.0))),
                Map.of("name", "sc_preseeded", "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 0.01),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 900.0))),
                Map.of("name", "sc_new", "parameter_overrides", Map.of("CTRL_MCU.cfg_scale", 1.5),
                        "metrics", List.of(Map.of("name", "cfg_mean", "signal", "cfg_out", "metric", "mean")),
                        "checks", List.of(Map.of("name", "cfg_mean", "min", 100.0)))));
        Map<String, Object> resumed = TestSuiteRunner.runSuite(resumeReq);

        assertEquals("PASS", resumed.get("status"));
        assertEquals(3, resumed.get("total_scenarios"));
        assertEquals(3, resumed.get("passed"));
        assertEquals(2, resumed.get("resumed_scenarios"));
        List<Map<String, Object>> scList = (List<Map<String, Object>>) resumed.get("scenarios");
        Map<String, Object> preseededOut = scList.get(1);
        assertEquals("sc_preseeded", preseededOut.get("name"));
        assertEquals(999.25, ((Number) ((Map<String, Object>) preseededOut.get("metrics")).get("cfg_mean")).doubleValue(), 1e-6);

        assertTrue(Files.readString(mdReport).contains("sc_preseeded"));
        assertTrue(Files.readString(mdReport).contains("999.3"));
        assertTrue(Files.readString(htmlReport).contains("sc_new"));

        // Fresh run with resume=false clears stale checkpoint and writes only the new scenario
        Map<String, Object> fresh = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "checkpoint_path", ckptFile.toString(),
                "resume", false,
                "scenarios", List.of(Map.of("name", "only_one"))));
        assertEquals("MONITORED", fresh.get("status"));
        assertEquals(1, Files.readAllLines(ckptFile).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void perScenarioTimeoutAndConfigurableBlowupThresholds(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("timeout_blowup_fixture.ipes"));

        // Deterministic unit test of runWithTimeout on an interruptible blocking task
        TestSuiteRunner.ScenarioOutcome timedOut = TestSuiteRunner.runWithTimeout(
                "slow_task", "Timeout", fixture, Map.of(), List.of(), 0.05, null, null,
                () -> {
                    Thread.sleep(5_000L);
                    return new TestSuiteRunner.ScenarioOutcome(
                            "slow_task", "Timeout", fixture.toString(), "PASS", Map.of(),
                            10L, 1, Map.of(), List.of(), List.of(), Map.of(), null,
                            List.of(), null, null, null, null);
                });
        assertEquals("FAIL", timedOut.status());
        assertNotNull(timedOut.error());
        assertTrue(timedOut.error().contains("timed out"), "Error: " + timedOut.error());
        assertEquals(Boolean.TRUE, timedOut.metadata().get("timedOut"));
        assertTrue(timedOut.warnings().stream().anyMatch(w -> w.startsWith("TIMEOUT:")));

        // Fast task succeeds inside timeout
        TestSuiteRunner.ScenarioOutcome fastOk = TestSuiteRunner.runWithTimeout(
                "fast_task", "Timeout", fixture, Map.of(), List.of(), 5.0, null, null,
                () -> new TestSuiteRunner.ScenarioOutcome(
                        "fast_task", "Timeout", fixture.toString(), "PASS", Map.of(),
                        5L, 10, Map.of(), List.of(), List.of(), Map.of(), null,
                        List.of(), null, null, null, null));
        assertEquals("PASS", fastOk.status());

        // Negative timeout rejected
        assertThrows(IllegalArgumentException.class, () -> TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "timeout_seconds", -1.0,
                "scenarios", List.of(Map.of("name", "bad_to")))));

        // Configurable blowup_max_magnitude: v_dc=100V fails when threshold=50V, passes when threshold=500V
        Map<String, Object> blowupRes = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "signals", List.of("v_dc", "cfg_out"),
                "timeout_seconds", 30.0,
                "blowup_max_magnitude", 50.0,
                "scenarios", List.of(
                        Map.of("name", "strict_50v",
                                "checks", List.of(Map.of("name", "v_ok", "signal", "v_dc", "metric", "mean", "min", 90.0))),
                        Map.of("name", "relaxed_500v",
                                "blowup_max_magnitude", 500.0,
                                "checks", List.of(Map.of("name", "v_ok", "signal", "v_dc", "metric", "mean", "min", 90.0))))));
        assertEquals("FAIL", blowupRes.get("status"));
        assertEquals(1, blowupRes.get("passed"));
        assertEquals(1, blowupRes.get("failed"));
        List<Map<String, Object>> bScenarios = (List<Map<String, Object>>) blowupRes.get("scenarios");
        assertEquals("FAIL", bScenarios.get(0).get("status"));
        assertTrue(String.valueOf(bScenarios.get(0).get("error")).contains("NUMERICAL_BLOWUP: Magnitude > 50.0"));
        assertEquals("PASS", bScenarios.get(1).get("status"));

        // Configurable blowup_max_loss_w via RunOptions.detectNumericalBlowupWarnings
        gecko.core.simulation.SimulationResult rawForLoss = RunOptions.runRaw(fixture, Map.of(
                "duration", 0.001, "dt", 1e-5, "signals", List.of("v_dc")));
        gecko.core.simulation.SimulationResult synth = gecko.core.simulation.SimulationResult.builder()
                .status(gecko.core.simulation.SimulationResult.Status.SUCCESS)
                .dataContainer(rawForLoss.getDataContainer())
                .metadata("totalLossEnergy", 0.5)
                .build();
        assertTrue(RunOptions.detectNumericalBlowupWarnings(synth, 1e6, 1e6).isEmpty());
        List<String> lowLossWarn = RunOptions.detectNumericalBlowupWarnings(synth, 1e6, 100.0);
        assertEquals(1, lowLossWarn.size());
        assertTrue(lowLossWarn.get(0).contains("NUMERICAL_BLOWUP: Average loss power"), lowLossWarn.toString());
        assertTrue(lowLossWarn.get(0).contains("exceeds 100 W"), lowLossWarn.toString());

        // Invalid blowup thresholds rejected
        assertThrows(IllegalArgumentException.class, () -> RunOptions.parseBlowupThreshold(
                Map.of("blowup_max_magnitude", 0.0), "blowup_max_magnitude", 1e6));
        assertThrows(IllegalArgumentException.class, () -> RunOptions.parseBlowupThreshold(
                Map.of("blowup_max_loss_w", -5.0), "blowup_max_loss_w", 1e6));
    }

    @Test
    void refactoredMetricsRendererAndFloatPanelsDirectCoverage() throws Exception {
        double[] t = {0.0, 0.001, 0.002, 0.003, 0.004};
        float[] sigA = {0.0f, 1.0f, 2.0f, 3.0f, 4.0f};
        float[] sigB = {0.0f, 0.5f, 1.0f, 1.5f, 2.0f};
        Map<String, float[]> dataMap = Map.of("a", sigA, "b", sigB);

        assertEquals(0.0, SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "first"), t, dataMap, Map.of()), 1e-9);
        assertEquals(4.0, SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "last"), t, dataMap, Map.of()), 1e-9);
        assertEquals(0.002, SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "time_above", "threshold", 1.5), t, dataMap, Map.of()), 1e-9);
        assertEquals(0.002, SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "time_below", "threshold", 1.5), t, dataMap, Map.of()), 1e-9);
        assertEquals(2.0, SuiteMetrics.computeMetric(Map.of("signal", "a", "ref_signal", "b", "metric", "diff_abs_max"), t, dataMap, Map.of()), 1e-9);
        assertEquals(1.0, SuiteMetrics.computeMetric(Map.of("signal", "a", "ref_signal", "b", "metric", "diff_mean"), t, dataMap, Map.of()), 1e-9);
        assertEquals(42.0, SuiteMetrics.computeMetric(Map.of("metric", "metadata", "key", "answer"), t, dataMap, Map.of("answer", 42)), 1e-9);
        assertTrue(SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "std"), t, dataMap, Map.of()) > 1.0);
        assertThrows(IllegalArgumentException.class, () ->
                SuiteMetrics.computeMetric(Map.of("signal", "a", "metric", "bogus_metric"), t, dataMap, Map.of()));

        // SuiteReportRenderer helpers
        assertEquals("\"a,b\"", SuiteReportRenderer.csvCell("a,b"));
        assertEquals("\"a\"\"b\"", SuiteReportRenderer.csvCell("a\"b"));
        assertEquals("plain", SuiteReportRenderer.csvCell("plain"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("sc2", 1, "PASS", List.of(Map.of()), "all"));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("sc2", 1, "PASS", List.of(Map.of()), "failed"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("sc2", 1, "PASS", List.of(Map.of()), List.of("sc2")));
        assertEquals("(nominal)", SuiteReportRenderer.formatOverrides(Map.of()));
        assertEquals("—", SuiteReportRenderer.formatMetricsCompact(Map.of()));

        // VisualRenderer float[] panels (raw zero-copy + derived expressions + missing signal)
        List<String> missing = new java.util.ArrayList<>();
        List<VisualRenderer.PanelSpec> panels = VisualRenderer.buildPanelsFromFloatSpecs(
                List.of(Map.of(
                        "title", "Float Direct",
                        "y_label", "V",
                        "series", List.of(
                                Map.of("signal", "a", "label", "raw_a"),
                                Map.of("signal", "a", "scale", 2.0, "offset", 1.0, "label", "scaled_a"),
                                Map.of("signal", "a", "ref_signal", "b", "expr", "diff", "label", "a_minus_b"),
                                Map.of("signal", "a", "expr", "wrap_deg", "label", "wrapped"),
                                Map.of("signal", "a", "ref_signal", "b", "expr", "angle_error_deg", "label", "ang_err"),
                                Map.of("signal", "no_such_signal")))),
                t, dataMap, false, missing);
        assertEquals(1, panels.size());
        assertEquals(5, panels.get(0).series().size());
        assertEquals(List.of("no_such_signal"), missing);
        // Raw series uses floatValues directly without allocating double[] copy
        assertNotNull(panels.get(0).series().get(0).floatValues());
        assertNull(panels.get(0).series().get(0).values());
        byte[] png = VisualRenderer.renderMultiPanelPng("Float Panel", "sub", panels, false, 640, 360);
        assertTrue(png.length > 500);
    }

    @Test
    @SuppressWarnings("unchecked")
    void checkpointRepairWithoutTrailingNewlineAndDuplicateResumeAndRecordStartBlowup(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("ckpt_repair.ipes"));
        Path ckptFile = tempDir.resolve("repair.jsonl");

        // Write a truncated line WITHOUT trailing newline
        Files.writeString(ckptFile, "{\"name\":\"corrupt_no_nl\"");
        Object lock = new Object();
        TestSuiteRunner.ScenarioOutcome o1 = new TestSuiteRunner.ScenarioOutcome(
                "sc_dup", null, null, "FAIL", Map.of(), 5L, 1,
                Map.of("x", 1.0), List.of(), List.of(), Map.of(), "boom",
                List.of(), null, null, null, null);
        TestSuiteRunner.appendCheckpoint(ckptFile, lock, o1);
        List<String> lines = Files.readAllLines(ckptFile);
        assertEquals(2, lines.size(), "New JSONL line must start on its own line after truncated line without newline");
        Map<String, TestSuiteRunner.ScenarioOutcome> loaded = TestSuiteRunner.loadCheckpointOutcomes(ckptFile);
        assertTrue(loaded.containsKey("sc_dup"));
        assertNull(loaded.get("sc_dup").category(), "Blank category stays null so withDefaults can apply fallback");
        assertEquals("CustomCat", loaded.get("sc_dup").withDefaults("CustomCat", fixture.toString()).category());
        assertEquals("FAIL", loaded.get("sc_dup").status());

        // blowup_max_loss_w with record_start_time > 0 uses simulatedTime, not narrow recorded span
        gecko.core.simulation.SimulationResult rawLong = RunOptions.runRaw(fixture, Map.of(
                "duration", 0.004, "dt", 1e-5, "record_start_time", 0.003, "signals", List.of("v_dc")));
        gecko.core.simulation.SimulationResult synthLoss = gecko.core.simulation.SimulationResult.builder()
                .status(gecko.core.simulation.SimulationResult.Status.SUCCESS)
                .dataContainer(rawLong.getDataContainer())
                .simulatedTime(0.004)
                .metadata("totalLossEnergy", 0.2) // 0.2/0.004 = 50 W (OK), whereas 0.2/0.001 = 200 W (false blowup)
                .build();
        assertTrue(RunOptions.detectNumericalBlowupWarnings(synthLoss, 1e6, 100.0).isEmpty(),
                "record_start_time > 0 must not falsely inflate loss power");

        // fail_on_blowup: false keeps scenario MONITORED/PASS despite blowup warning
        Map<String, Object> allowBlowup = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001, "dt", 1e-5,
                "signals", List.of("v_dc"),
                "blowup_max_magnitude", 10.0,
                "fail_on_blowup", false,
                "scenarios", List.of(Map.of("name", "allow_mag"))));
        assertEquals("MONITORED", allowBlowup.get("status"));

        // Non-selected scenario skips PNG generation cleanly
        Path figDir = tempDir.resolve("selective_figs");
        Map<String, Object> selFig = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001, "dt", 1e-5,
                "signals", List.of("v_dc"),
                "figures_dir", figDir.toString(),
                "figure_scenarios", List.of("only_me"),
                "figure_panels", List.of(Map.of(
                        "title", "V", "series", List.of(Map.of("signal", "v_dc")))),
                "scenarios", List.of(
                        Map.of("name", "only_me"),
                        Map.of("name", "skip_me"))));
        assertEquals("MONITORED", selFig.get("status"));
        assertTrue(Files.exists(figDir.resolve("only_me_scope.png")));
        assertFalse(Files.exists(figDir.resolve("skip_me_scope.png")));
    }

    @Test
    void timeoutCancelsLiveEngineAndSetsFlag() throws Exception {
        java.util.concurrent.atomic.AtomicReference<gecko.core.simulation.HeadlessSimulationEngine> ref =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean timedOut =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        gecko.core.simulation.HeadlessSimulationEngine mockEngine =
                new gecko.core.simulation.HeadlessSimulationEngine();
        ref.set(mockEngine);

        TestSuiteRunner.ScenarioOutcome out = TestSuiteRunner.runWithTimeout(
                "cancel_test", "Timeout", Path.of("x.ipes"), Map.of(), List.of(),
                0.05, null, null, ref, timedOut,
                () -> {
                    while (!timedOut.get() && !Thread.currentThread().isInterrupted()) {
                        Thread.onSpinWait();
                    }
                    throw new RuntimeException("cancelled");
                });
        assertTrue(timedOut.get(), "timedOutFlag must be set on TimeoutException");
        assertEquals("FAIL", out.status());
        assertEquals(Boolean.TRUE, out.metadata().get("timedOut"));
    }

    @Test
    void screeningKeepsScreenOnlyFigureAndLoadsCorruptUtf8Checkpoint(@TempDir Path tempDir) throws Exception {
        Path fixture = createTestFixture(tempDir.resolve("screen_fig.ipes"));
        Path figDir = tempDir.resolve("screen_figs");
        Map<String, Object> res = TestSuiteRunner.runSuite(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001, "dt", 1e-5,
                "signals", List.of("v_dc"),
                "figures_dir", figDir.toString(),
                "figure_scenarios", "all",
                "figure_panels", List.of(Map.of(
                        "title", "V", "series", List.of(Map.of("signal", "v_dc")))),
                "screening", Map.of("dt", 2e-5, "promote_on_fail", false, "promote_top_k", 0),
                "scenarios", List.of(Map.of("name", "screen_only_sc"))));
        assertEquals("MONITORED", res.get("status"));
        assertTrue(Files.exists(figDir.resolve("screen_only_sc_scope.png")),
                "Non-promoted SCREEN_ONLY scenario must retain requested scope PNG");

        // Truncated invalid UTF-8 bytes at EOF of checkpoint file must not abort resume
        Path cp = tempDir.resolve("bad_utf8.jsonl");
        Files.write(cp, new byte[]{(byte) 0xFF, (byte) 0xFE, '{', 'b', 'a', 'd'});
        Map<String, TestSuiteRunner.ScenarioOutcome> loaded =
                TestSuiteRunner.loadCheckpointOutcomes(cp, new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
        assertTrue(loaded.isEmpty());
    }
}
