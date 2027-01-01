package gecko.rest.model;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SimulationResponseTest {

    @Test
    void getResultsReadOnly_reusesImmutableSnapshotWithoutCloning() {
        SimulationResponse response = new SimulationResponse("sim-1");
        double[] input = new double[]{0.0, 1.0};
        response.addResult("time", input);

        // Mutating caller input after addResult must not affect stored snapshot
        input[0] = 42.0;

        Map<String, double[]> firstRead = response.getResultsReadOnly();
        Map<String, double[]> secondRead = response.getResultsReadOnly();
        assertEquals(0.0, firstRead.get("time")[0], 1e-12);
        assertSame(firstRead.get("time"), secondRead.get("time"));
        assertSame(firstRead, response.snapshot().getResultsReadOnly());
    }

    @Test
    void getResults_defensivelyClonesArraysSoMutationDoesNotCorruptSnapshot() {
        SimulationResponse response = new SimulationResponse("sim-def");
        response.addResult("V_out", new double[]{12.0, 12.1});

        Map<String, double[]> copy = response.getResults();
        copy.get("V_out")[0] = 999.0;

        assertEquals(12.0, response.getResults().get("V_out")[0], 1e-12);
        assertEquals(12.0, response.getResultsReadOnly().get("V_out")[0], 1e-12);
        assertEquals(12.0, response.getResult("V_out")[0], 1e-12);
    }

    @Test
    void getResults_mapIsUnmodifiable() {
        SimulationResponse response = new SimulationResponse("sim-1");
        response.addResult("v", new double[]{1.0});

        Map<String, double[]> snapshot = response.getResults();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.put("new", new double[]{2.0}));
    }

    @Test
    void setResults_replacesSnapshotAtomicallyAndGetResultDefensivelyCopies() {
        SimulationResponse response = new SimulationResponse("sim-1");
        response.addResult("old", new double[]{1.0, 2.0});

        Map<String, double[]> before = response.getResults();
        double[] inputTime = new double[]{0.0, 1.0};
        double[] inputVOut = new double[]{3.0, 4.0};
        response.setResults(Map.of("time", inputTime, "vOut", inputVOut));
        inputVOut[0] = 123.0;

        // Previous snapshot must remain intact
        assertEquals(1, before.size());
        assertEquals(1.0, before.get("old")[0], 1e-12);

        Map<String, double[]> after = response.getResults();
        assertEquals(2, after.size());
        assertNull(response.getResult("old"));

        double[] vOut = response.getResult("vOut");
        vOut[0] = 999.0;
        assertEquals(3.0, response.getResult("vOut")[0], 1e-12);
    }

    @Test
    void metadataAndDerivedCounts_copyOnSnapshotAndDefaultSafely() {
        SimulationResponse response = new SimulationResponse("sim-meta");
        assertNull(response.getMetadata());
        assertEquals(0, response.getSampleCount());
        assertEquals(0, response.getSignalNames().size());

        SimulationResponse.SimulationMetadata meta = new SimulationResponse.SimulationMetadata(
                "abc123", "52-2026", "25", "SOLVER_BE", 1e-6, 0.02);
        response.setMetadata(meta);
        response.addResult("time", new double[]{0.0, 1e-6, 2e-6});
        response.addResult("vOut", new double[]{0.0, 5.0});

        SimulationResponse snap = response.snapshot();
        assertEquals(meta, snap.getMetadata());
        assertEquals(3, snap.getSampleCount());
        assertEquals(java.util.List.of("time", "vOut"), snap.getSignalNames());
    }
}
