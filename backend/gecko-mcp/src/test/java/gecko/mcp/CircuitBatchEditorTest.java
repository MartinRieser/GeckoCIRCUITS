package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBatchEditorTest {

    private static Path copyFixture(Path dir, String name) throws Exception {
        try (InputStream in = CircuitBatchEditorTest.class.getResourceAsStream("/fixtures/" + name)) {
            assertNotNull(in);
            Path out = dir.resolve(name);
            Files.write(out, in.readAllBytes());
            return out;
        }
    }

    @Test
    void appliesMultipleEditsAtomically(@TempDir Path dir) throws Exception {
        Path circuit = copyFixture(dir, "rc-lowpass.ipes");
        Map<String, Object> res = CircuitBatchEditor.applyEdits(Map.of(
                "circuit_path", circuit.toString(),
                "edits", List.of(
                        Map.of("op", "patch_component", "component", "R.1", "parameters", Map.of("resistance", 47.0)),
                        Map.of("op", "add_component", "type", "RESISTOR", "name", "R_EXTRA", "parameters", Map.of("resistance", 100.0)),
                        Map.of("op", "set_sim_settings", "duration", 0.005, "dt", 5e-7)
                )));
        assertEquals("SUCCESS", res.get("status"));
        assertEquals(3, res.get("operations_applied"));

        Map<String, Object> inspected = CircuitInspector.inspect(circuit);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lk = (List<Map<String, Object>>) inspected.get("lk_components");
        assertTrue(lk.stream().anyMatch(c -> "R_EXTRA".equals(c.get("name"))));
    }

    @Test
    void rollsBackCompletelyWhenAnyEditFails(@TempDir Path dir) throws Exception {
        Path circuit = copyFixture(dir, "rc-lowpass.ipes");
        byte[] before = Files.readAllBytes(circuit);

        assertThrows(IllegalArgumentException.class, () -> CircuitBatchEditor.applyEdits(Map.of(
                "circuit_path", circuit.toString(),
                "edits", List.of(
                        Map.of("op", "patch_component", "component", "R.1", "parameters", Map.of("resistance", 999.0)),
                        Map.of("op", "remove_component", "component", "DOES_NOT_EXIST")
                ))));

        byte[] after = Files.readAllBytes(circuit);
        assertArrayEquals(before, after, "File on disk must remain unchanged when a batch fails");
    }
}
