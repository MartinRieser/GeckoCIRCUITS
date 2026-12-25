/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.ComponentNamedParams;
import gecko.core.machine.FluxSaturationModel;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Cross-layer contract tests catching drift between type IDs, shared FEM LUT
 * parsing rules (via {@code tests/fixtures/fem_flux_map_parity.txt}), and named
 * parameter validation.
 */
class CrossLayerContractTest {

    /**
     * Historic LK/THERM type IDs that share numeric values with legacy CONTROL
     * blocks (separate schematic families in {@code .ipes} files). Modern types
     * ({@code >= 53}) must remain disjoint from legacy CONTROL numbers so
     * family-agnostic switches/renderers cannot collide (as LK_INV_AVG=53 did).
     */
    private static final int MODERN_DISJOINT_THRESHOLD = 53;

    private static Path repoRoot() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("tests/fixtures")) && Files.isRegularFile(dir.resolve("pom.xml"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Could not locate repository root from " + System.getProperty("user.dir"));
    }

    @Test
    void circuitTypCoreIdsAreUniqueAndModernTypesDoNotCollideWithLegacyControlTypes() throws Exception {
        Map<Integer, CircuitTypCore> seen = new HashMap<>();
        for (CircuitTypCore typ : CircuitTypCore.values()) {
            CircuitTypCore prev = seen.put(typ.getTypeNumber(), typ);
            if (prev != null) {
                fail("Duplicate CircuitTypCore typeNumber " + typ.getTypeNumber()
                        + ": " + prev + " and " + typ);
            }
        }

        // Parse legacy CONTROL type constants (< 1000) directly from ControlCalculatorBuilder.java.
        Path builderPath = repoRoot().resolve(
                "backend/gecko-simulation-core/src/main/java/gecko/core/control/ControlCalculatorBuilder.java");
        String src = Files.readString(builderPath, StandardCharsets.UTF_8);
        Pattern pat = Pattern.compile("private static final int (TYP_[A-Z0-9_]+)\\s*=\\s*(\\d+);");
        Matcher m = pat.matcher(src);
        Set<Integer> intentionalShared = Set.of(
                CircuitTypCore.C_JAVA_FUNCTION.getTypeNumber(),
                CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber());
        Set<Integer> legacyCtrlIds = new HashSet<>();
        while (m.find()) {
            int id = Integer.parseInt(m.group(2));
            if (id < 1000 && !intentionalShared.contains(id)) {
                legacyCtrlIds.add(id);
            }
        }
        assertTrue(legacyCtrlIds.contains(53), "Sanity check: legacy TYP_LEGACY_COUNTER=53 should be parsed");

        for (CircuitTypCore typ : CircuitTypCore.values()) {
            int id = typ.getTypeNumber();
            if (id >= MODERN_DISJOINT_THRESHOLD && id < 1000 && !intentionalShared.contains(id)) {
                assertFalse(legacyCtrlIds.contains(id),
                        "Modern CircuitTypCore " + typ + " (" + id + ") collides with a legacy CONTROL type ID");
            }
        }
    }

    @Test
    void femFluxMapParityFixturesMatchBackendParser() throws Exception {
        Path fixture = repoRoot().resolve("tests/fixtures/fem_flux_map_parity.txt");
        List<FixtureCase> cases = loadFixtures(fixture);
        assertTrue(cases.size() >= 8, "Expected full FEM parity fixture suite");

        for (FixtureCase c : cases) {
            FluxSaturationModel.LookupTable2DFluxModel.ValidationReport report =
                    FluxSaturationModel.LookupTable2DFluxModel.validateCsv(c.csv);
            boolean hasDup = report.warnings().stream().anyMatch(w -> w.toLowerCase().contains("duplicate"));
            assertEquals(c.expectValid, report.valid(),
                    "Fixture '" + c.name + "' valid mismatch; warnings=" + report.warnings());
            assertEquals(c.expectDup, hasDup,
                    "Fixture '" + c.name + "' duplicate-warning mismatch; warnings=" + report.warnings());
            if (c.expectValid) {
                assertEquals(c.expectGridD, report.idPoints(),
                        "Fixture '" + c.name + "' idPoints mismatch");
                assertEquals(c.expectGridQ, report.iqPoints(),
                        "Fixture '" + c.name + "' iqPoints mismatch");
            }
        }
    }

    @Test
    void componentNamedParamsRejectInvalidNativeCNumerics() {
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "10kHz")));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "")));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", Double.NaN)));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("pipelineDelaySteps", Double.POSITIVE_INFINITY)));
    }

    private record FixtureCase(String name, boolean expectValid, boolean expectDup,
                               boolean expectInd, int expectGridD, int expectGridQ, String csv) {
    }

    private static List<FixtureCase> loadFixtures(Path path) throws Exception {
        List<FixtureCase> cases = new ArrayList<>();
        String header = null;
        StringBuilder body = new StringBuilder();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("===") && line.endsWith("===")) {
                if (header != null) {
                    cases.add(parseCase(header, body.toString().trim()));
                }
                header = line.substring(3, line.length() - 3).trim();
                body.setLength(0);
            } else if (header != null) {
                body.append(line).append('\n');
            }
        }
        if (header != null) {
            cases.add(parseCase(header, body.toString().trim()));
        }
        return cases;
    }

    private static FixtureCase parseCase(String header, String csv) {
        String[] parts = header.split("\\|");
        String name = parts[0].trim();
        Map<String, String> kv = new HashMap<>();
        for (int i = 1; i < parts.length; i++) {
            String[] pair = parts[i].trim().split("=", 2);
            kv.put(pair[0].trim(), pair[1].trim());
        }
        String[] grid = kv.get("grid").split("x");
        return new FixtureCase(
                name,
                Boolean.parseBoolean(kv.get("valid")),
                Boolean.parseBoolean(kv.get("dup")),
                Boolean.parseBoolean(kv.get("ind")),
                Integer.parseInt(grid[0]),
                Integer.parseInt(grid[1]),
                csv);
    }
}
