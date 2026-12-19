package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SpiceImporterTest {

    @Test
    void importsSpiceNetlistAndProducesValidIpes(@TempDir Path dir) throws Exception {
        String netlist = """
                * Simple RC Lowpass
                V1 in 0 1
                R1 in out 1k
                C1 out 0 10u
                .tran 10m
                .end
                """;
        Path out = dir.resolve("from_spice.ipes");
        Map<String, Object> res = SpiceImporter.importSpice(Map.of(
                "content", netlist,
                "output_path", out.toString(),
                "duration", 0.002,
                "dt", 1e-6));

        assertEquals("SUCCESS", res.get("status"));
        assertEquals("spice_netlist", res.get("format_detected"));
        assertEquals(3, res.get("imported_components"));
        assertTrue(Files.exists(out));

        // Ensure short value "1" in "V1 in 0 1" did not collide with "V1" during token slicing
        Map<String, Object> inspected = CircuitInspector.inspect(out);
        @SuppressWarnings("unchecked")
        var lkComps = (java.util.List<Map<String, Object>>) inspected.get("lk_components");
        double v1Val = lkComps.stream()
                .filter(c -> "V1".equals(c.get("name")))
                .findFirst()
                .map(c -> (java.util.List<?>) c.get("parameters"))
                .map(p -> ((Number) p.get(1)).doubleValue())
                .orElseThrow();
        assertEquals(1.0, v1Val, 1e-9);

        // Verify imported circuit compiles and simulates cleanly
        Map<String, Object> val = CircuitValidator.validate(out, "compile");
        assertEquals(Boolean.TRUE, val.get("valid"), "Imported SPICE circuit should compile: " + val);
        assertEquals(0L, ((Number) val.get("error_count")).longValue());
        SimulationService.RunResult sim = SimulationService.simulate(out, 0.002, 1e-6, "be");
        assertTrue(sim.totalSteps() >= 2000);
    }

    @Test
    void importsLtspiceAscSchematicFormat(@TempDir Path dir) throws Exception {
        String asc = """
                Version 4
                SHEET 1 880 680
                SYMBOL voltage 100 100 R0
                SYMATTR InstName V1
                SYMATTR Value 24
                SYMBOL res 200 100 R0
                SYMATTR InstName R1
                SYMATTR Value 4.7k
                """;
        Path out = dir.resolve("from_asc.ipes");
        Map<String, Object> res = SpiceImporter.importSpice(Map.of(
                "content", asc,
                "output_path", out.toString()));

        assertEquals("SUCCESS", res.get("status"));
        assertEquals("ltspice_asc", res.get("format_detected"));
        assertEquals(2, res.get("imported_components"));
        assertTrue(Files.exists(out));
    }

    @Test
    void parsesCouplingSinPhaseAndWarnsOnIgnoredDirectives(@TempDir Path dir) throws Exception {
        String netlist = """
                * Coupled inductors with SIN phase and ignored .model
                V1 p 0 SIN(0 10 50 0 0 90)
                Lp p 0 1m
                Ls s 0 4m
                K1 Lp Ls 0.99
                R1 s 0 100
                .model DMOD D(Vfwd=0.7)
                .tran 10u 20m
                .end
                """;
        Path out = dir.resolve("coupled.ipes");
        Map<String, Object> res = SpiceImporter.importSpice(Map.of(
                "content", netlist,
                "output_path", out.toString()));
        assertEquals("SUCCESS", res.get("status"));
        @SuppressWarnings("unchecked")
        var warnings = (java.util.List<String>) res.get("warnings");
        assertTrue(warnings.stream().anyMatch(w -> w.contains(".model")),
                "Expected ignored .model warning, got: " + warnings);

        Map<String, Object> insp = CircuitInspector.inspect(out);
        @SuppressWarnings("unchecked")
        var lkComps = (java.util.List<Map<String, Object>>) insp.get("lk_components");
        double phase = lkComps.stream()
                .filter(c -> "V1".equals(c.get("name")))
                .findFirst()
                .map(c -> (java.util.List<?>) c.get("parameters"))
                .map(p -> ((Number) p.get(4)).doubleValue())
                .orElseThrow();
        assertEquals(90.0, phase, 1e-9);
        assertTrue(lkComps.stream().anyMatch(c -> "LK_M".equals(c.get("type_name")) || Integer.valueOf(9).equals(c.get("type"))),
                "Expected mutual inductance coupler imported from K1: " + lkComps);
    }
}
