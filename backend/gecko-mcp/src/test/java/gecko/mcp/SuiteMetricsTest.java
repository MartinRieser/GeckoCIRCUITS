package gecko.mcp;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SuiteMetrics} covering all metric types, bounds evaluation,
 * {@code must_reach: false}, FFT caching, NaN/empty windows, and numeric string parsing.
 */
class SuiteMetricsTest {

    @Test
    void mustReachFalsePassesWhenUnreachedAndFailsWhenReached() {
        double[] t = {0.0, 0.001, 0.002, 0.003};
        float[] low = {1.0f, 2.0f, 3.0f, 4.0f};
        float[] high = {1.0f, 6.0f, 7.0f, 8.0f};
        Map<String, float[]> data = Map.of("low", low, "high", high);

        Map<String, Object> unreached = SuiteMetrics.evaluateCheck(
                Map.of("name", "no_ov", "signal", "low", "metric", "time_to_ge",
                        "threshold", 5.0, "must_reach", false),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(true, unreached.get("passed"));
        assertNull(unreached.get("measured"));

        Map<String, Object> reached = SuiteMetrics.evaluateCheck(
                Map.of("name", "unexpected_ov", "signal", "high", "metric", "time_to_ge",
                        "threshold", 5.0, "must_reach", false),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(false, reached.get("passed"));
        assertEquals(0.001, ((Number) reached.get("measured")).doubleValue(), 1e-12);
        assertTrue(String.valueOf(reached.get("error")).contains("must_reach=false"));
    }

    @Test
    void tolerancePctAndAngleAndDiffAndRippleAndRangeMetrics() {
        double[] t = {0.0, 0.001, 0.002, 0.003, 0.004};
        float[] sig = {10.0f, 12.0f, 8.0f, 10.0f, 10.0f};
        float[] ref = {10.0f, 10.0f, 10.0f, 10.0f, 10.0f};
        float[] a1 = {(float) (Math.PI - 0.1), (float) (-Math.PI + 0.1), 0.0f, 0.0f, 0.0f};
        float[] a2 = {(float) (-Math.PI + 0.1), (float) (Math.PI - 0.1), 0.0f, 0.0f, 0.0f};
        Map<String, float[]> data = Map.of("sig", sig, "ref", ref, "a1", a1, "a2", a2);

        Map<String, Object> tolCheck = SuiteMetrics.evaluateCheck(
                Map.of("name", "tol_pct_ok", "signal", "sig", "metric", "mean",
                        "target", 10.0, "tolerance_pct", 5.0),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(true, tolCheck.get("passed"));
        assertEquals(0.5, ((Number) tolCheck.get("tolerance")).doubleValue(), 1e-9);

        assertEquals(4.0, SuiteMetrics.computeMetric(
                Map.of("signal", "sig", "metric", "ripple_pp"), t, data, Map.of()), 1e-9);
        assertEquals(Math.sqrt(8.0 / 5.0), SuiteMetrics.computeMetric(
                Map.of("signal", "sig", "ref_signal", "ref", "metric", "diff_rms"), t, data, Map.of()), 1e-6);
        assertEquals(0.002, SuiteMetrics.computeMetric(
                Map.of("signal", "sig", "metric", "time_to_le", "threshold", 8.0), t, data, Map.of()), 1e-12);
        assertEquals(0.003, SuiteMetrics.computeMetric(
                Map.of("signal", "sig", "metric", "settling_time", "target", 10.0, "tolerance", 0.5),
                t, data, Map.of()), 1e-12);
        assertEquals(50.0, SuiteMetrics.computeMetric(
                Map.of("signal", "sig", "metric", "in_range_pct", "min_val", 9.5, "max_val", 10.5),
                t, data, Map.of()), 1e-6);

        double angMax = SuiteMetrics.computeMetric(
                Map.of("signal", "a1", "ref_signal", "a2", "metric", "angle_error_max_deg"),
                t, data, Map.of());
        double angRms = SuiteMetrics.computeMetric(
                Map.of("signal", "a1", "ref_signal", "a2", "metric", "angle_error_rms_deg"),
                t, data, Map.of());
        double angMean = SuiteMetrics.computeMetric(
                Map.of("signal", "a1", "ref_signal", "a2", "metric", "angle_error_mean_deg"),
                t, data, Map.of());
        assertTrue(angMax > 10.0 && angMax < 13.0, "Expected wrapped ~11.46 deg, got " + angMax);
        assertTrue(angRms > 0.0 && angRms < 10.0);
        assertEquals(0.0, angMean, 1e-4);
    }

    @Test
    void nanAndEmptyWindowsReturnNull() {
        double[] t = {0.0, 0.001, 0.002};
        float[] nans = {Float.NaN, Float.NaN, Float.NaN};
        Map<String, float[]> data = Map.of("n", nans);

        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "count_crossings_ge", "threshold", 0.0), t, data, Map.of()));
        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "count_crossings_le", "threshold", 0.0), t, data, Map.of()));
        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "time_above", "threshold", 0.0), t, data, Map.of()));
        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "time_below", "threshold", 0.0), t, data, Map.of()));
        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "mean", "t_start", 1.0, "t_end", 2.0), t, data, Map.of()));
        assertNull(SuiteMetrics.computeMetric(
                Map.of("signal", "n", "metric", "thd_pct"), t, data, Map.of()));
    }

    @Test
    void fftCachingReusesComputedResultAcrossMetricsAndAcceptsStringThresholds() {
        int n = 512;
        double dt = 1.0 / (50.0 * 128.0);
        double[] t = new double[n];
        float[] sine = new float[n];
        for (int i = 0; i < n; i++) {
            t[i] = i * dt;
            sine[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 50.0 * t[i]));
        }
        Map<String, float[]> data = Map.of("s", sine);
        Map<String, Map<String, Object>> cache = new LinkedHashMap<>();

        Double f1 = SuiteMetrics.computeMetric(
                Map.of("signal", "s", "metric", "fundamental_freq_hz", "fft_size", 512),
                t, data, Map.of(), cache);
        assertEquals(1, cache.size());
        Double thd = SuiteMetrics.computeMetric(
                Map.of("signal", "s", "metric", "thd_pct", "fft_size", 512),
                t, data, Map.of(), cache);
        Double rms = SuiteMetrics.computeMetric(
                Map.of("signal", "s", "metric", "fundamental_rms", "fft_size", 512),
                t, data, Map.of(), cache);
        assertEquals(1, cache.size(), "Multiple FFT metrics on same signal/window should reuse cache entry");
        assertEquals(50.0, f1, 1.0);
        assertTrue(thd < 2.0);
        assertEquals(10.0 / Math.sqrt(2.0), rms, 0.2);

        // String numeric values in num() (e.g. t_start, threshold)
        assertEquals(0.001, SuiteMetrics.num(Map.of("t_start", "0.001"), "t_start", 0.0), 1e-12);
        assertEquals(0.0, SuiteMetrics.num(Map.of("t_start", "not-a-num"), "t_start", 0.0), 1e-12);
        assertEquals(1073741824, FrequencyAnalysis.nearestPow2(Integer.MAX_VALUE));
        assertEquals(1073741824, FrequencyAnalysis.nearestPow2(1 << 30));

        // must_reach validation hardening
        Map<String, Object> missingSigRef = new LinkedHashMap<>();
        missingSigRef.put("no_ov", null);
        Map<String, Object> pureRefFail = SuiteMetrics.evaluateCheck(
                Map.of("name", "no_ov", "must_reach", false),
                missingSigRef, Map.of("no_ov", "time_to_ge"), t, data, Map.of());
        assertEquals(Boolean.FALSE, pureRefFail.get("passed"));

        Map<String, Object> emptyWinFail = SuiteMetrics.evaluateCheck(
                Map.of("name", "empty_win", "signal", "s", "metric", "time_to_ge",
                        "threshold", 99.0, "t_start", 10.0, "must_reach", false),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(Boolean.FALSE, emptyWinFail.get("passed"));

        Map<String, Object> nonBoolFail = SuiteMetrics.evaluateCheck(
                Map.of("name", "bad_mr", "signal", "s", "metric", "time_to_ge",
                        "threshold", 99.0, "must_reach", "false"),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(Boolean.FALSE, nonBoolFail.get("passed"));

        Map<String, Object> nonTimeToFail = SuiteMetrics.evaluateCheck(
                Map.of("name", "bad_kind", "signal", "s", "metric", "mean", "must_reach", false),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(Boolean.FALSE, nonTimeToFail.get("passed"));

        Map<String, Object> comboFail = SuiteMetrics.evaluateCheck(
                Map.of("name", "combo", "signal", "s", "metric", "time_to_ge",
                        "threshold", 99.0, "must_reach", false, "max", 1.0),
                Map.of(), Map.of(), t, data, Map.of());
        assertEquals(Boolean.FALSE, comboFail.get("passed"));
    }
}
