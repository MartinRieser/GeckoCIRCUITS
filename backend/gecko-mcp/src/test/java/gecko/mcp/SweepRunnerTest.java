package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link SweepRunner} parallelism defaults and template model reuse.
 */
class SweepRunnerTest {

    @Test
    void defaultMaxParallelScalesWithHostCpuCountAndClamps() {
        assertEquals(2, SweepRunner.defaultMaxParallel(1));
        assertEquals(2, SweepRunner.defaultMaxParallel(2));
        assertEquals(2, SweepRunner.defaultMaxParallel(4));
        assertEquals(4, SweepRunner.defaultMaxParallel(8));
        assertEquals(6, SweepRunner.defaultMaxParallel(12));
        assertEquals(8, SweepRunner.defaultMaxParallel(16));
        assertEquals(8, SweepRunner.defaultMaxParallel(32));
        assertEquals(8, SweepRunner.defaultMaxParallel(64));
    }

    @Test
    void sweepReusingTemplateModelIsBitIdenticalToFileBasedRuns(@TempDir Path dir) throws Exception {
        Path circuit = dir.resolve("divider_sweep.ipes");
        CircuitBuilder.create(Map.of(
                "output_path", circuit.toString(),
                "simulation", Map.of("duration", 0.0002, "dt", 1e-6, "solver", 0),
                "components", List.of(
                        Map.of("name", "V1", "type", "VOLTAGE_SOURCE_DC", "nodes", List.of("vin", "0"),
                                "parameters", Map.of("voltage", 24.0)),
                        Map.of("name", "R1", "type", "RESISTOR", "nodes", List.of("vin", "vmid"),
                                "parameters", Map.of("resistance", 2.0)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR", "nodes", List.of("vmid", "0"),
                                "parameters", Map.of("resistance", 10.0))
                )
        ));

        CircuitModel template = new CircuitFileParser().parse(circuit.toString());
        double originalLoad = template.getCircuitComponents().stream()
                .filter(c -> "R_LOAD".equals(c.getName()))
                .findFirst().orElseThrow()
                .getRawParameters()[0];

        List<Double> rValues = List.of(4.0, 10.0, 22.0, 46.0);
        Map<String, Object> sweepResult = SweepRunner.runSweep(Map.of(
                "circuit_path", circuit.toString(),
                "duration", 0.0002,
                "dt", 1e-6,
                "signals", List.of("vmid"),
                "max_parallel", 4,
                "parameters", Map.of("R_LOAD.resistance", rValues)));
        assertEquals("COMPLETED", sweepResult.get("status"));
        assertEquals(rValues.size(), sweepResult.get("succeeded"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) sweepResult.get("rows");
        for (int i = 0; i < rValues.size(); i++) {
            double r = rValues.get(i);
            Map<String, Object> args = Map.of(
                    "duration", 0.0002,
                    "dt", 1e-6,
                    "signals", List.of("vmid"),
                    "parameter_overrides", Map.of("R_LOAD.resistance", r));
            SimulationResult fromFile = RunOptions.runRaw(circuit, args);
            SimulationResult fromTemplate = RunOptions.runRaw(template, circuit, args);
            assertTrue(fromFile.isSuccess());
            assertTrue(fromTemplate.isSuccess());
            assertArrayEquals(fromFile.getSignalData(0), fromTemplate.getSignalData(0), 0.0f,
                    "Template-reused run must be bit-identical for R_LOAD=" + r);

            double expectedV = 24.0 * r / (2.0 + r);
            @SuppressWarnings("unchecked")
            Map<String, Object> metrics = (Map<String, Object>) rows.get(i).get("metrics");
            @SuppressWarnings("unchecked")
            Map<String, Object> vmid = (Map<String, Object>) metrics.get("vmid");
            assertEquals(expectedV, ((Number) vmid.get("dc_avg")).doubleValue(), 1e-3);
        }

        double afterLoad = template.getCircuitComponents().stream()
                .filter(c -> "R_LOAD".equals(c.getName()))
                .findFirst().orElseThrow()
                .getRawParameters()[0];
        assertEquals(originalLoad, afterLoad, 0.0, "Template CircuitModel must remain immutable");
    }
}
