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
}
