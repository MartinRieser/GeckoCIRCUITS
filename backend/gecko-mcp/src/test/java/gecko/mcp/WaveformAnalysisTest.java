package gecko.mcp;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WaveformAnalysisTest {

    @Test
    void variableStepUsesTrapezoidalTimeWeightedIntegrals() {
        List<Double> t = new ArrayList<>();
        List<Double> vOut = new ArrayList<>();
        List<Double> iOut = new ArrayList<>();
        List<Double> vIn = new ArrayList<>();
        List<Double> iIn = new ArrayList<>();

        // [0.0, 0.25]: densely sampled at 10 V / 2 A; [0.25, 1.0]: sparsely sampled at 2 V / 1 A
        // True time-weighted mean vOut = 4.0 V, pOut = 6.5 W
        for (int i = 0; i <= 25; i++) {
            t.add(i * 0.01);
            vOut.add(10.0);
            iOut.add(2.0);
            vIn.add(10.0);
            iIn.add(2.0);
        }
        for (double ts : new double[]{0.250001, 0.5, 0.75, 1.0}) {
            t.add(ts);
            vOut.add(2.0);
            iOut.add(1.0);
            vIn.add(2.0);
            iIn.add(1.0);
        }

        Map<String, List<Double>> cols = new LinkedHashMap<>();
        cols.put("time", t);
        cols.put("uOUT", vOut);
        cols.put("iOUT", iOut);
        cols.put("v_in", vIn);
        cols.put("i_in", iIn);
        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "uOUT", "iOUT", "v_in", "i_in"), cols);

        Map<String, Object> result = WaveformAnalysis.analyse(
                csv, "", List.of("uOUT", "iOUT"), 100, 0.0, Map.of());

        Map<?, ?> metrics = asMap(result.get("metrics"));
        Map<?, ?> vo = asMap(metrics.get("output_voltage"));
        assertEquals(4.0, ((Number) vo.get("steady_state_dc_volts")).doubleValue(), 0.01);
        assertEquals(6.5, ((Number) vo.get("output_power_watts")).doubleValue(), 0.02);

        // ac_grid analyzes the steady-state second half of the slice (indices 15..29, t in [0.15, 1.0]):
        // 0.10 s at 10 V / 2 A + 0.75 s at 2 V / 1 A -> RMS = sqrt((10+3)/0.85) = 3.9107 V, P = (2+1.5)/0.85 = 4.12 W
        Map<?, ?> ac = asMap(metrics.get("ac_grid"));
        assertEquals(Math.sqrt((0.10 * 100.0 + 0.75 * 4.0) / 0.85), ((Number) ac.get("v_rms")).doubleValue(), 0.02);
        assertEquals((0.10 * 20.0 + 0.75 * 2.0) / 0.85, ((Number) ac.get("active_power_watts")).doubleValue(), 0.02);

        Map<?, ?> stats = asMap(result.get("signal_statistics"));
        Map<?, ?> uOutStats = asMap(stats.get("uOUT"));
        assertEquals(4.0, ((Number) uOutStats.get("mean")).doubleValue(), 0.01);
        assertEquals(Math.sqrt(28.0), ((Number) uOutStats.get("rms")).doubleValue(), 0.02);
    }

    @Test
    void pfcAndLlcHeuristicsAreOptInOnly() {
        int n = 101;
        List<Double> t = new ArrayList<>(n);
        List<Double> uOut = new ArrayList<>(n);
        List<Double> sw = new ArrayList<>(n);
        List<Double> iLr = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            t.add(i * 0.001); // 0 .. 100 ms (covers both PFC 30-48ms and 70-98ms windows)
            uOut.add(50.0);
            sw.add(i % 2 == 0 ? 0.0 : 400.0);
            iLr.add(i % 2 == 0 ? -5.0 : 5.0);
        }
        Map<String, List<Double>> cols = new LinkedHashMap<>();
        cols.put("time", t);
        cols.put("uOUT", uOut);
        cols.put("sw", sw);
        cols.put("i_lr", iLr);
        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "uOUT", "sw", "i_lr"), cols);

        // Default run must NOT emit hardcoded PFC dynamic_load or LLC ZVS heuristics
        Map<String, Object> defaultRes = WaveformAnalysis.analyse(csv, "", null, 200, Double.NaN, Map.of());
        Map<?, ?> defaultMetrics = asMap(defaultRes.get("metrics"));
        assertFalse(defaultMetrics.containsKey("dynamic_load"),
                "PFC load-step heuristic must not run unconditionally");
        assertFalse(defaultMetrics.containsKey("llc_resonant"),
                "LLC ZVS heuristic must not run unconditionally");

        // Explicit opt-in enables the respective heuristic
        Map<String, Object> pfcRes = WaveformAnalysis.analyse(
                csv, "", null, 200, Double.NaN, Map.of("topology", "pfc"));
        Map<?, ?> pfcMetrics = asMap(pfcRes.get("metrics"));
        assertTrue(pfcMetrics.containsKey("dynamic_load"));
        assertFalse(pfcMetrics.containsKey("llc_resonant"));

        Map<String, Object> llcRes = WaveformAnalysis.analyse(
                csv, "", null, 200, Double.NaN, Map.of("topology", "llc"));
        Map<?, ?> llcMetrics = asMap(llcRes.get("metrics"));
        assertTrue(llcMetrics.containsKey("llc_resonant"));
        assertFalse(llcMetrics.containsKey("dynamic_load"));
    }

    @Test
    void acGridMeasuresActualFundamentalFrequency60Hz() {
        int n = 2000;
        double duration = 0.2; // 12 cycles of 60 Hz
        List<Double> t = new ArrayList<>(n);
        List<Double> vIn = new ArrayList<>(n);
        List<Double> iIn = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double ti = (i / (double) n) * duration;
            t.add(ti);
            vIn.add(120.0 * Math.sqrt(2.0) * Math.sin(2.0 * Math.PI * 60.0 * ti));
            iIn.add(5.0 * Math.sqrt(2.0) * Math.sin(2.0 * Math.PI * 60.0 * ti));
        }

        Map<String, List<Double>> cols = new LinkedHashMap<>();
        cols.put("time", t);
        cols.put("v_grid", vIn);
        cols.put("i_in", iIn);
        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "v_grid", "i_in"), cols);

        Map<String, Object> result = WaveformAnalysis.analyse(csv, "", null, 500, Double.NaN, Map.of());
        Map<?, ?> metrics = asMap(result.get("metrics"));
        Map<?, ?> acGrid = asMap(metrics.get("ac_grid"));
        assertTrue(acGrid.containsKey("frequency_hz"), "ac_grid must include measured frequency_hz");
        assertEquals(60.0, ((Number) acGrid.get("frequency_hz")).doubleValue(), 0.5);

        // Also verify node-pair ("1"/"2") ac_grid branch
        List<Double> zero = new ArrayList<>(n);
        for (int i = 0; i < n; i++) zero.add(0.0);
        Map<String, List<Double>> diffCols = new LinkedHashMap<>();
        diffCols.put("time", t);
        diffCols.put("1", vIn);
        diffCols.put("2", zero);
        SimulationService.ParsedCsv diffCsv = new SimulationService.ParsedCsv(
                List.of("time", "1", "2"), diffCols);
        Map<String, Object> diffRes = WaveformAnalysis.analyse(diffCsv, "", null, 500, Double.NaN, Map.of());
        Map<?, ?> diffAcGrid = asMap(asMap(diffRes.get("metrics")).get("ac_grid"));
        assertEquals(60.0, ((Number) diffAcGrid.get("frequency_hz")).doubleValue(), 0.5);
    }

    private static Map<?, ?> asMap(Object value) {
        return assertInstanceOf(Map.class, value);
    }
}
