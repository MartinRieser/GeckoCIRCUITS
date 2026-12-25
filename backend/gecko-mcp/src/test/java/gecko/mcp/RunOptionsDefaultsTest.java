package gecko.mcp;

import gecko.core.simulation.SimulationConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RunOptionsDefaultsTest {

    @Test
    void inheritsCircuitDurationAndDtWhenOmitted(@TempDir Path tmp) throws Exception {
        Path circuit = tmp.resolve("sample.ipes");
        Files.writeString(circuit, """
                tDURATION 0.35
                dt 5.0E-6
                solverType 0
                FileVersion 1
                """);

        SimulationConfig inherited = RunOptions.buildConfig(circuit, Map.of());
        assertEquals(0.35, inherited.getSolverSettings().getSimulationDuration(), 1e-12);
        assertEquals(5e-6, inherited.getSolverSettings().getStepWidth(), 1e-12);

        SimulationConfig overridden = RunOptions.buildConfig(circuit, Map.of(
                "duration", 0.08,
                "dt", 2e-6
        ));
        assertEquals(0.08, overridden.getSolverSettings().getSimulationDuration(), 1e-12);
        assertEquals(2e-6, overridden.getSolverSettings().getStepWidth(), 1e-12);
    }
}
