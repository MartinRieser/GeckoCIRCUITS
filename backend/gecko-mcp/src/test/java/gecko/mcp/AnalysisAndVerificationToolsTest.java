package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnalysisAndVerificationToolsTest {

    private static Path copyFixture(Path dir, String name) throws Exception {
        try (InputStream in = AnalysisAndVerificationToolsTest.class.getResourceAsStream("/fixtures/" + name)) {
            assertNotNull(in);
            Path out = dir.resolve(name);
            Files.write(out, in.readAllBytes());
            return out;
        }
    }

    @Test
    void runsParallelSweepAndSelfVerificationAndSpecChecks(@TempDir Path dir) throws Exception {
        Path circuit = copyFixture(dir, "rc-lowpass.ipes");

        Map<String, Object> sweepRes = SweepRunner.runSweep(Map.of(
                "circuit_path", circuit.toString(),
                "parameters", Map.of("R.1.param0", List.of(10.0, 20.0)),
                "duration", 0.002,
                "dt", 2e-6,
                "max_parallel", 2));
        assertEquals("COMPLETED", sweepRes.get("status"));
        assertEquals(2, sweepRes.get("succeeded"));

        Map<String, Object> verifyRes = SimulationVerifier.verify(Map.of(
                "circuit_path", circuit.toString(),
                "duration", 0.002,
                "dt", 2e-6,
                "tolerance_pct", 5.0));
        assertNotNull(verifyRes.get("status"));
        assertTrue(verifyRes.containsKey("checks"));

        Map<String, Object> specRes = SpecChecker.checkSpecs(Map.of(
                "circuit_path", circuit.toString(),
                "duration", 0.005,
                "dt", 2e-6,
                "specs", List.of(
                        Map.of("signal", "u_out", "metric", "max", "min", 0.0)
                )));
        assertEquals("PASS", specRes.get("status"));
        assertEquals(1, specRes.get("passed_count"));
    }

    @Test
    void computesAccurateFftHarmonicsAndThd() {
        int n = 4096;
        double fs = 10_000.0;
        double[] t = new double[n];
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            t[i] = i / fs;
            // Pure 50 Hz fundamental (10 A peak) + 150 Hz 3rd harmonic (1 A peak) -> THD = 10%
            y[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 50.0 * t[i])
                    + 1.0 * Math.sin(2.0 * Math.PI * 150.0 * t[i]));
        }
        Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                t, y, "I_in", 0.0, 2048, "hann", "iec61000-3-2");
        assertEquals(50.0, (Double) fft.get("fundamental_hz"), 5.0);
        assertEquals(10.0, (Double) fft.get("thd_pct"), 1.5);
        assertEquals(Boolean.TRUE, fft.get("standard_pass"));
    }

    @Test
    void exposesSixMcpPrompts() {
        assertEquals(6, McpPrompts.all().size());
        assertTrue(McpPrompts.all().stream().anyMatch(p -> "design-buck".equals(p.prompt().name())));
        assertTrue(McpPrompts.all().stream().anyMatch(p -> "emi-filter-design".equals(p.prompt().name())));
        assertTrue(McpPrompts.all().stream().anyMatch(p -> "compare-pfc-topologies".equals(p.prompt().name())));
    }

    @Test
    void runsEndToEndBodeSweepAndFftOnLkAcCircuit(@TempDir Path dir) throws Exception {
        Path circuit = dir.resolve("rc_ac_bode.ipes");
        CircuitBuilder.create(Map.of(
                "output_path", circuit.toString(),
                "simulation", Map.of("duration", 0.01, "dt", 2e-6),
                "components", List.of(
                        Map.of("name", "V_AC", "type", "AC_VOLTAGE", "nodes", List.of("in", "0"),
                                "parameters", Map.of("amplitude", 10.0, "frequency", 500.0)),
                        Map.of("name", "R1", "type", "RESISTOR", "nodes", List.of("in", "out"),
                                "parameters", Map.of("resistance", 100.0)),
                        Map.of("name", "C1", "type", "CAPACITOR", "nodes", List.of("out", "0"),
                                "parameters", Map.of("capacitance", 1e-6))
                ),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_OUT", "type", "VOLTMETER", "target_component", "C1", "signal_name", "v_out")
                        )
                )));

        // Cutoff fc = 1 / (2*pi*100*1e-6) ≈ 1591 Hz
        Map<String, Object> bode = FrequencyAnalysis.bodeSweep(Map.of(
                "circuit_path", circuit.toString(),
                "source_component", "V_AC",
                "output_signal", "v_out",
                "f_start", 200.0,
                "f_stop", 20_000.0,
                "num_points", 5,
                "amplitude", 10.0,
                "cycles_per_point", 5,
                "dt", 2e-6,
                "max_parallel", 2));
        assertEquals("COMPLETED", bode.get("status"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pts = (List<Map<String, Object>>) bode.get("points");
        assertEquals(5, pts.size());
        double lowGain = ((Number) pts.get(0).get("gain_db")).doubleValue();
        double highGain = ((Number) pts.get(4).get("gain_db")).doubleValue();
        assertTrue(lowGain > -1.5 && lowGain < 1.5, "Expected ~0 dB at 200 Hz, got: " + lowGain);
        assertTrue(highGain < -15.0, "Expected strong attenuation at 20 kHz, got: " + highGain);

        Map<String, Object> fft = FrequencyAnalysis.fftAnalysis(Map.of(
                "circuit_path", circuit.toString(),
                "signal", "v_out",
                "duration", 0.01,
                "dt", 2e-6,
                "fft_size", 1024));
        assertEquals("SUCCESS", fft.get("status"));
        assertTrue(((Number) fft.get("fundamental_hz")).doubleValue() > 300.0);
    }

    @Test
    void buildsCliToolsManifestAndVersionString() {
        Map<String, Object> manifest = GeckoMcpServer.buildToolsManifest();
        assertEquals(29, manifest.get("tool_count"));
        assertEquals("gecko-circuits 2.0.0 (tools=29, resources=8, prompts=6)", GeckoMcpServer.formatVersion());
    }

    @Test
    void hannFftDoesNotLeakFundamentalIntoSecondHarmonicOnTwoCycleWindow() {
        int n = 4096;
        double duration = 0.04; // exactly 2 cycles of 50 Hz -> fundBin = 2
        double[] time = new double[n];
        float[] signal = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (i / (double) n) * duration;
            time[i] = t;
            signal[i] = (float) (6.25 * Math.sin(2.0 * Math.PI * 50.0 * t));
        }
        Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                time, signal, "i_ac", 0.0, n, "hann", "iec61000-3-2");
        assertEquals(50.0, ((Number) fft.get("fundamental_hz")).doubleValue(), 1.0);
        assertTrue(((Number) fft.get("thd_pct")).doubleValue() < 1.0,
                "Pure 50 Hz sine on a 2-cycle Hann window must not leak H1 into H2, got THD=" + fft.get("thd_pct"));
        assertEquals(Boolean.TRUE, fft.get("standard_pass"));
    }

    @Test
    void waveformEndTimeWindowAndEmiPeakAbove150kHzWork() {
        int n = 4000;
        double duration = 0.004; // 1 us sample spacing -> 500 kHz Nyquist
        double[] time = new double[n];
        float[] signal = new float[n];
        List<Double> tList = new java.util.ArrayList<>(n);
        List<Double> vDc = new java.util.ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double t = (i / (double) n) * duration;
            time[i] = t;
            tList.add(t);
            vDc.add(400.0 + (i >= 2000 ? 1.0 : 50.0));
            // Strong 200 kHz tone (0.1 A peak) inside the CISPR-11/32 band
            signal[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 1000.0 * t)
                    + 0.1 * Math.sin(2.0 * Math.PI * 200_000.0 * t));
        }

        Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                time, signal, "i_mains", 0.5, 2048, "hann", null);
        assertTrue(fft.containsKey("emi_peak_150khz_plus_dbua"),
                "Expected EMI >=150 kHz peak when Nyquist >= 150 kHz: " + fft);
        double emiPeak = ((Number) fft.get("emi_peak_150khz_plus_dbua")).doubleValue();
        assertTrue(emiPeak > 85.0 && emiPeak < 105.0, "Expected ~97 dBuA for 0.1 A peak tone, got: " + emiPeak);

        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "v_dc"), Map.of("time", tList, "v_dc", vDc));
        Map<String, Object> wf = WaveformAnalysis.analyse(csv, "", List.of("v_dc"), 500, 0.002, 0.003, Map.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) wf.get("metrics");
        assertTrue(metrics.containsKey("output_voltage"), "Expected v_dc alias to populate output_voltage metrics");
        @SuppressWarnings("unchecked")
        List<Double> vSliced = ((Map<String, List<Double>>) wf.get("waveforms")).get("v_dc");
        assertEquals(401.0, vSliced.get(0), 1e-6);
        assertEquals(401.0, vSliced.get(vSliced.size() - 1), 1e-6);
    }

    @Test
    void fftDownsamplingAntiAliasesAndFixesIec61000EvenLimits() {
        int n = 20_000;
        double duration = 0.04; // 500 kHz sample rate (Nyquist 250 kHz), 2 cycles of 50 Hz
        double[] time = new double[n];
        float[] signal = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (i / (double) n) * duration;
            time[i] = t;
            // 50 Hz fundamental + strong 40 kHz tone above downsampled 25.6 kHz Nyquist
            signal[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 50.0 * t)
                    + 2.0 * Math.sin(2.0 * Math.PI * 40_000.0 * t));
        }
        Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                time, signal, "i_in", 0.0, 2048, "hann", "iec61000-3-2");
        assertTrue(fft.containsKey("aliasing_warning"), "Expected aliasing_warning when downsampling: " + fft);
        assertEquals(20_000, fft.get("raw_sample_count"));
        double srcNyq = ((Number) fft.get("source_nyquist_hz")).doubleValue();
        double fftNyq = ((Number) fft.get("nyquist_hz")).doubleValue();
        assertTrue(srcNyq > 240_000.0 && fftNyq < 30_000.0);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> harmonics = (List<Map<String, Object>>) fft.get("harmonics");
        Map<String, Object> h12 = harmonics.stream()
                .filter(h -> Integer.valueOf(12).equals(h.get("order")))
                .findFirst().orElseThrow();
        assertEquals(0.23 * (8.0 / 12.0), ((Number) h12.get("limit_rms")).doubleValue(), 1e-6);
    }

    @Test
    void singleCycleHannWindowFallsBackToRectForAccurateThd() {
        int n = 4000;
        double duration = 0.04; // 2 cycles total; window_start_frac=0.5 -> 1 cycle of 50 Hz
        double[] time = new double[n];
        float[] signal = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (i / (double) n) * duration;
            time[i] = t;
            signal[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 50.0 * t));
        }
        Map<String, Object> fft = FrequencyAnalysis.computeFftMetrics(
                time, signal, "vin", 0.5, 2048, "hann", null);
        double thd = ((Number) fft.get("thd_pct")).doubleValue();
        assertTrue(thd < 0.5, "Expected < 0.5% THD on pure single-cycle sine, got " + thd + "%: " + fft);
        assertEquals("rect", fft.get("window"));
        assertTrue(fft.containsKey("window_warning"), "Expected window_warning: " + fft);
    }

    @Test
    void waveformAnalysisRejectsInvalidTimeWindow() {
        List<Double> t = List.of(0.0, 0.001, 0.002, 0.003);
        List<Double> v = List.of(1.0, 1.0, 1.0, 1.0);
        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "vin"), Map.of("time", t, "vin", v));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WaveformAnalysis.analyse(csv, "", List.of("vin"), 100, 0.003, 0.001, Map.of()));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WaveformAnalysis.analyse(csv, "", List.of("vin"), 100, -0.001, 0.002, Map.of()));
    }

    @Test
    void bodeSweepRejectsInvalidFrequencyRangeAndSpecCheckerRejectsAbsentThermal(
            @org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path rc = dir.resolve("rc_bode.ipes");
        CircuitBuilder.create(Map.of(
                "output_path", rc.toString(),
                "simulation", Map.of("duration", 0.01, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "V1", "type", "AC_VOLTAGE", "nodes", List.of("vin", "0"),
                                "parameters", Map.of("amplitude", 1.0, "frequency", 100.0)),
                        Map.of("name", "R1", "type", "RESISTOR", "nodes", List.of("vin", "vout"),
                                "parameters", Map.of("resistance", 100.0)),
                        Map.of("name", "C1", "type", "CAPACITOR", "nodes", List.of("vout", "0"),
                                "parameters", Map.of("capacitance", 1.59155e-6))
                )
        ));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> FrequencyAnalysis.bodeSweep(Map.of(
                        "circuit_path", rc.toString(),
                        "source_component", "V1",
                        "output_signal", "vout",
                        "f_start", 1000.0,
                        "f_stop", 100.0,
                        "points", 3)));

        Map<String, Object> specRes = SpecChecker.checkSpecs(Map.of(
                "circuit_path", rc.toString(),
                "duration", 0.005,
                "dt", 1e-5,
                "specs", List.of(Map.of("signal", "S1", "metric", "max_tj_c", "max", 125.0))
        ));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>) specRes.get("results");
        assertEquals(1, results.size());
        assertEquals(Boolean.FALSE, results.get(0).get("passed"),
                "Absent thermal coupling must NOT falsely pass max_tj_c: " + results);
    }

    @Test
    void unwrapPhaseAndStabilityMarginsHandleMinus180Wrap() {
        double[] unwrapped = FrequencyAnalysis.unwrapPhaseDeg(new double[]{-150.0, -170.0, 170.0, 150.0});
        assertArrayEquals(new double[]{-150.0, -170.0, -190.0, -210.0}, unwrapped, 1e-9);

        List<Map<String, Object>> points = List.of(
                Map.of("status", "OK", "frequency_hz", 100.0, "gain_db", 2.0, "phase_deg", -170.0),
                Map.of("status", "OK", "frequency_hz", 200.0, "gain_db", -2.0, "phase_deg", 170.0));
        Map<String, Object> margins = FrequencyAnalysis.computeStabilityMargins(points);
        assertEquals(0.0, ((Number) margins.get("phase_margin_deg")).doubleValue(), 0.01,
                "Midpoint crossing from -170 to +170 deg (-190 unwrapped) must yield 0 deg phase margin");
        assertEquals(0.0, ((Number) margins.get("gain_margin_db")).doubleValue(), 0.01,
                "Gain margin must detect the wrapped -180 deg crossing");
    }

    @Test
    void compareTimeAlignedReportsL2AndLinfErrorsForPhaseShiftAndSpike() {
        int n = 1000;
        double[] ta = new double[n];
        double[] tb = new double[n * 2];
        float[] ref = new float[n];
        float[] shifted = new float[n * 2];
        for (int i = 0; i < n; i++) {
            ta[i] = i / 1000.0;
            ref[i] = (float) Math.sin(2.0 * Math.PI * 10.0 * ta[i]);
        }
        for (int i = 0; i < n * 2; i++) {
            tb[i] = i / 2000.0;
            shifted[i] = (float) Math.sin(2.0 * Math.PI * 10.0 * tb[i] + Math.PI / 2.0);
        }
        SimulationVerifier.ErrorMetrics same = SimulationVerifier.compareTimeAligned(ta, ref, ta, ref, n / 2, n);
        assertEquals(0.0, same.l2ErrPct(), 1e-9);
        assertEquals(0.0, same.linfErrPct(), 1e-9);

        SimulationVerifier.ErrorMetrics quad = SimulationVerifier.compareTimeAligned(ta, ref, tb, shifted, n / 2, n);
        assertTrue(quad.l2ErrPct() > 130.0 && quad.l2ErrPct() < 150.0,
                "Expected ~141% L2 error for 90-deg phase shift, got: " + quad.l2ErrPct());
        assertTrue(quad.linfErrPct() > 130.0 && quad.linfErrPct() < 150.0,
                "Expected ~141% Linf error for 90-deg phase shift, got: " + quad.linfErrPct());
    }

    @Test
    void compareTimeAlignedDetectsLowAmplitudeSubMillivoltDifference() {
        int n = 100;
        double[] t = new double[n];
        float[] zero = new float[n];
        float[] halfMv = new float[n];
        for (int i = 0; i < n; i++) {
            t[i] = i * 1e-4;
            zero[i] = 0.0f;
            halfMv[i] = 0.0005f;
        }
        SimulationVerifier.ErrorMetrics err = SimulationVerifier.compareTimeAligned(t, zero, t, halfMv, 0, n);
        assertEquals(100.0, err.l2ErrPct(), 0.5,
                "0 V vs 0.5 mV must report ~100% L2 error, not silently return 0%");
        assertEquals(100.0, err.linfErrPct(), 0.5,
                "0 V vs 0.5 mV must report ~100% Linf error, not silently return 0%");

        SimulationVerifier.ErrorMetrics identicalZero = SimulationVerifier.compareTimeAligned(t, zero, t, zero, 0, n);
        assertEquals(0.0, identicalZero.l2ErrPct(), 1e-9);
        assertEquals(0.0, identicalZero.linfErrPct(), 1e-9);
    }

    @Test
    void fftNormalizesWindowAliasesViaEnum() {
        int n = 4096;
        double duration = 0.08; // 4 cycles of 50 Hz
        double[] time = new double[n];
        float[] signal = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (i / (double) n) * duration;
            time[i] = t;
            signal[i] = (float) (10.0 * Math.sin(2.0 * Math.PI * 50.0 * t));
        }

        Map<String, Object> upperHann = FrequencyAnalysis.computeFftMetrics(
                time, signal, "i_ac", 0.0, 2048, "HANN", null);
        assertEquals("hann", upperHann.get("window"));
        assertTrue(((Number) upperHann.get("thd_pct")).doubleValue() < 1.0,
                "Expected low THD for 'HANN' window, got " + upperHann.get("thd_pct"));

        Map<String, Object> hanning = FrequencyAnalysis.computeFftMetrics(
                time, signal, "i_ac", 0.0, 2048, "hanning", null);
        assertEquals("hann", hanning.get("window"));
        assertEquals(((Number) upperHann.get("fundamental_peak")).doubleValue(),
                ((Number) hanning.get("fundamental_peak")).doubleValue(), 1e-6);
    }
}
