/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrakeChopperMacroTest {

    @Test
    void brakeChopperMacroClampsRegenerativeDcBus(@TempDir Path tempDir) throws Exception {
        Map<String, Object> lookup = ComponentCatalog.toCatalogJson(null, "BRAKE_CHOPPER");
        assertEquals(Boolean.TRUE, lookup.get("found"));

        Path out = tempDir.resolve("brake_chopper.ipes");
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("dt", 1e-5, "duration", 0.05, "solver", 0),
                "components", List.of(
                        Map.of("type", "CURRENT_SOURCE_DC", "name", "I_REGEN",
                                "nodes", List.of("0", "dc_pos"),
                                "parameters", Map.of("current", 2.0)),
                        Map.of("type", "CAPACITOR", "name", "C_DC",
                                "nodes", List.of("dc_pos", "0"),
                                "parameters", Map.of("capacitance", 470e-6, "v_init", 320.0)),
                        Map.of("type", "BRAKE_CHOPPER", "name", "BC1",
                                "nodes", List.of("dc_pos", "0"),
                                "parameters", Map.of("r_brake", 40.0, "v_on", 390.0, "v_off", 370.0))));
        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));

        SimulationResult res = RunOptions.runRaw(out, Map.of(
                "dt", 1e-5, "duration", 0.05, "signals", List.of("BC1_vdc", "BC1_gate")));
        assertTrue(res.isSuccess(), res.getErrorMessage());

        float[] vdc = res.getSignalData(0);
        assertTrue(vdc != null && vdc.length > 100);
        double minV = Double.POSITIVE_INFINITY;
        double maxV = Double.NEGATIVE_INFINITY;
        for (float v : vdc) {
            minV = Math.min(minV, v);
            maxV = Math.max(maxV, v);
        }
        assertTrue(minV >= 315.0, "DC bus should not collapse below initial voltage, min=" + minV);
        assertTrue(maxV <= 400.0, "Brake chopper must clamp DC bus <= 400 V, max=" + maxV);
        assertTrue(maxV >= 385.0, "DC bus should rise to trigger v_on=390 V, max=" + maxV);

        // Domain filter respected on catalog lookup
        assertEquals(Boolean.FALSE, ComponentCatalog.toCatalogJson("control", "BRAKE_CHOPPER").get("found"));

        // Duplicate name rejected
        Map<String, Object> dupSpec = Map.of(
                "output_path", tempDir.resolve("dup_bc.ipes").toString(),
                "components", List.of(
                        Map.of("type", "RESISTOR", "name", "BC1_R", "nodes", List.of("a", "0"),
                                "parameters", Map.of("resistance", 10.0)),
                        Map.of("type", "BRAKE_CHOPPER", "name", "BC1", "nodes", List.of("a", "0"))));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> CircuitBuilder.create(dupSpec));

        // Explicit BC1 followed by unnamed chopper auto-selects BC2 without colliding
        Path multiOut = tempDir.resolve("multi_bc.ipes");
        Map<String, Object> multiSpec = Map.of(
                "output_path", multiOut.toString(),
                "components", List.of(
                        Map.of("type", "CAPACITOR", "name", "C_DC", "nodes", List.of("dc_pos", "0"),
                                "parameters", Map.of("capacitance", 470e-6)),
                        Map.of("type", "BRAKE_CHOPPER", "name", "BC1", "nodes", List.of("dc_pos", "0")),
                        Map.of("type", "BRAKE_CHOPPER", "nodes", List.of("dc_pos", "0"))));
        assertEquals("CREATED", CircuitBuilder.create(multiSpec).get("status"));
    }
}
