/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import gecko.core.control.ControlCalculatorBuilder;
import gecko.core.io.CircuitModel;
import gecko.core.io.ParameterOverrideApplicator;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end tests for NativeC runtime parameter overrides
 * ({@code Component.<param>} -> {@code gecko_param_set} before {@code gecko_init}).
 */
class NativeCParameterOverrideTest {

    private static CLibraryCalculator calculatorWithOverrides(
            Path library, String blockName, Map<String, Double> overrides) {
        CLibraryCalculator calculator = new CLibraryCalculator(1, 2, library.toString());
        calculator.setBlockName(blockName);
        calculator.setParameterOverrides(overrides);
        return calculator;
    }

    private static double stepFirstInput(CLibraryCalculator calculator, double input) {
        calculator._inputSignal[0] = new double[]{input};
        calculator._outputSignal[0] = new double[]{0.0};
        calculator._outputSignal[1] = new double[]{0.0};
        AbstractControlCalculatable.setTime(0.0);
        calculator.calculateYOUT(1e-6);
        return calculator._outputSignal[0][0];
    }

    @Test
    void appliesOverridesBeforeGeckoInitAndDocumentsAvailableNames() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        try (CLibraryCalculator calculator = calculatorWithOverrides(
                library, "CTRL_MCU", Map.of("scale", 3.0, "bias", 1.5))) {
            calculator.initializeAtSimulationStart(1e-6);
            assertNull(calculator.getLoadError(), () -> "load error: " + calculator.getLoadError());
            assertEquals(List.of("bias", "scale"), calculator.getAppliedParameterOverrides());
            assertTrue(calculator.getRejectedParameterOverrides().isEmpty());
            // gecko_init() snapshots scale, proving overrides were applied before init.
            assertEquals(7.5, stepFirstInput(calculator, 2.0), 1e-12);
        }
    }

    @Test
    void rejectsUnknownNegativeCodeAndInvalidNames() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        Map<String, Double> overrides = new java.util.LinkedHashMap<>();
        overrides.put("missing", 1.0);
        overrides.put("bias", -5000.0);
        overrides.put("bad-name", 2.0);
        overrides.put(" scale ", 5.0);
        overrides.put("scale", 4.0);
        try (CLibraryCalculator calculator = calculatorWithOverrides(library, "CTRL_MCU", overrides)) {
            calculator.initializeAtSimulationStart(1e-6);
            assertNull(calculator.getLoadError());
            assertEquals(List.of("scale"), calculator.getAppliedParameterOverrides());
            Map<String, String> rejected = calculator.getRejectedParameterOverrides();
            assertTrue(rejected.get("missing").contains("unknown parameter"), rejected.toString());
            assertTrue(rejected.get("missing").contains("available: scale, bias"), rejected.toString());
            assertTrue(rejected.get("bias").contains("rejected by library (code -1)"), rejected.toString());
            assertEquals("invalid parameter name", rejected.get("bad-name"));
            assertEquals("invalid parameter name", rejected.get(" scale "));
            assertEquals(List.of(" scale ", "bad-name", "bias", "missing"),
                    calculator.getRejectedParameterOverridePaths().stream()
                            .map(path -> path.substring("CTRL_MCU.".length()))
                            .toList());
            assertEquals(4.0, stepFirstInput(calculator, 1.0), 1e-12);
        }
    }

    @Test
    void libraryWithoutParamSetterRejectsOverrides() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(true);
        try (CLibraryCalculator calculator = calculatorWithOverrides(
                library, "CTRL_MCU", Map.of("scale", 5.0))) {
            calculator.initializeAtSimulationStart(1e-6);
            assertNull(calculator.getLoadError());
            assertTrue(calculator.getAppliedParameterOverrides().isEmpty());
            String reason = calculator.getRejectedParameterOverrides().get("scale");
            assertNotNull(reason);
            assertTrue(reason.contains("gecko_param_set"), reason);
            assertEquals(2.25, stepFirstInput(calculator, 1.0), 1e-12);
        }
    }

    @Test
    void missingLibraryRejectsOverridesAndReportsLoadError() {
        try (CLibraryCalculator calculator = new CLibraryCalculator(1, 1, "Z:/definitely/missing.dll")) {
            calculator.setBlockName("CTRL_MCU");
            calculator.setParameterOverrides(Map.of("scale", 5.0));
            calculator.initializeAtSimulationStart(1e-6);
            assertNotNull(calculator.getLoadError());
            assertEquals(List.of("CTRL_MCU.scale"), calculator.getRejectedParameterOverridePaths());
            assertTrue(calculator.getRejectedParameterOverrides().get("scale").contains("failed to load"));
        }
    }

    @Test
    void applicatorBuildsNativeCParamOverridesAndScheduleSlots() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(88, "CTRL_MCU", 0, 0, 503);
        mcu.setRawParameters(new double[]{0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0});
        mcu.setParameter("libraryPath", library.toString());
        mcu.setParameter("anzXIN", 1.0);
        mcu.setParameter("anzYOUT", 2.0);
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "CTRL_MCU.scale", 3.0,
                        "CTRL_MCU.bias", 1.0,
                        "CTRL_MCU.execMode", 1.0,
                        "CTRL_MCU.bad-name", 9.0,
                        "CTRL_MCU.sourceCode", 1.0,
                        "CTRL_MCU.nativeCParam.scale", 4.0));
        assertEquals(3, res.appliedCount(), () -> "Unmatched: " + res.unmatchedPaths());
        assertEquals(3, res.failedCount());
        assertEquals(java.util.Set.of("CTRL_MCU.bad-name", "CTRL_MCU.sourceCode",
                        "CTRL_MCU.nativeCParam.scale"),
                new java.util.LinkedHashSet<>(res.unmatchedPaths()));
        assertEquals(3.0, mcu.getParameters().get("nativeCParam.scale"));
        assertEquals(1.0, mcu.getParameters().get("nativeCParam.bias"));
        assertEquals(1.0, mcu.getRawParameters()[3], 1e-12, "schedule override updates raw slot");
        assertFalse(mcu.getParameters().containsKey("nativeCParam.execMode"));

        try (var coupling = ControlCalculatorBuilder.build(model, null)) {
            CLibraryCalculator nativeC = coupling.calculators().stream()
                    .filter(CLibraryCalculator.class::isInstance)
                    .map(CLibraryCalculator.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertEquals("CTRL_MCU", nativeC.getBlockName());
            coupling.initialize(1e-6);
            assertTrue(coupling.rejectedOverridePaths().isEmpty());
            assertEquals(7.0, stepFirstInput(nativeC, 2.0), 1e-12);
        }
    }

    @Test
    void applicatorForceRoutesNativeCParamsAndRejectsInvalidInternalReserved() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(88, "CTRL_MCU", 0, 0, 503);
        mcu.setRawParameters(new double[]{0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0});
        mcu.setParameter("libraryPath", "orig.dll");
        mcu.setParameter("blockConfig", "{}");
        mcu.setParameter("existingKey", 3.0);
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverridesForce(
                model, Map.of(
                        "CTRL_MCU.scale", 3.0,
                        "CTRL_MCU.bias", 1.5,
                        "CTRL_MCU.execMode", 1.0,
                        "CTRL_MCU.existingKey", 9.0,
                        "CTRL_MCU.has spaces", 2.0,
                        "CTRL_MCU.sourceCode", 1.0,
                        "CTRL_MCU.nativeCParam.scale", 4.0,
                        "CTRL_MCU.scriptVar.other", 5.0));
        assertEquals(4, res.appliedCount(), () -> "Unmatched: " + res.unmatchedPaths());
        assertEquals(java.util.Set.of("CTRL_MCU.has spaces", "CTRL_MCU.sourceCode",
                        "CTRL_MCU.nativeCParam.scale", "CTRL_MCU.scriptVar.other"),
                new java.util.LinkedHashSet<>(res.unmatchedPaths()));
        assertEquals(3.0, mcu.getParameters().get("nativeCParam.scale"));
        assertEquals(1.5, mcu.getParameters().get("nativeCParam.bias"));
        assertEquals(9.0, mcu.getParameters().get("existingKey"));
        assertEquals(1.0, mcu.getRawParameters()[3], 1e-12, "force alias updates raw slot");
        assertEquals("orig.dll", mcu.getParameters().get("libraryPath"));
        assertEquals("{}", mcu.getParameters().get("blockConfig"));
        assertFalse(mcu.getParameters().containsKey("nativeCParam.has spaces"));
        assertFalse(mcu.getParameters().containsKey("nativeCParam.sourceCode"));
        assertFalse(mcu.getParameters().containsKey("scriptVar.other"));
    }

    private static String nativeCCircuit(String relativeLibraryName) {
        return """
                verbindungLeistungskreisANZAHL 0
                verbindungControlANZAHL 2
                verbindungCONTROL (0)
                <Verbindung>
                label in_sig
                x[] 12 14
                y[] 10 10
                enabled true
                connectorType 1
                <\\Verbindung>
                verbindungCONTROL (1)
                <Verbindung>
                label out_val
                x[] 18 22
                y[] 10 10
                enabled true
                connectorType 1
                <\\Verbindung>
                elementANZAHL 0
                controlANZAHL 2
                c (0)
                <ElementCONTROL>
                labelAnfangsKnoten[]
                labelEndKnoten[] /in_sig
                enabledShorted 1
                typ 1005
                uniqueObjectIdentifier 101
                x 10
                y 10
                parameter[] 2.0
                parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
                orientierung 503
                idStringDialog CONST.1
                <\\ElementCONTROL>
                c (1)
                <ElementCONTROL>
                labelAnfangsKnoten[] /in_sig
                labelEndKnoten[] /out_val
                enabledShorted 1
                typ 88
                uniqueObjectIdentifier 102
                x 16
                y 10
                parameter[] 0.0
                parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
                orientierung 503
                idStringDialog CNATC.1
                anzXIN 1
                anzYOUT 1
                libraryPath %s
                <\\ElementCONTROL>
                tDURATION 1.0E-4
                dt 1.0E-5
                solverType 0
                dataContainerSignals[] /out_val
                """.formatted(relativeLibraryName);
    }

    private static SimulationResult runNativeCCircuit(
            Path library, String ipes, Map<String, Double> overrides) throws Exception {
        Path circuitFile = Files.createTempFile(library.getParent(), "nativec_overrides_", ".ipes");
        try {
            Files.writeString(circuitFile, ipes, StandardCharsets.UTF_8);
            return new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                    .circuitFile(circuitFile.toString())
                    .simulationDuration(1.0e-4)
                    .stepWidth(1.0e-5)
                    .withParameters(overrides)
                    .build());
        } finally {
            Files.deleteIfExists(circuitFile);
        }
    }

    @Test
    void headlessEngineAppliesOverrideAndReportsAcceptedMetadata() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        SimulationResult result = runNativeCCircuit(
                library,
                nativeCCircuit(library.getFileName().toString()),
                Map.of("CNATC.1.scale", 3.0, "CNATC.1.bias", 1.0));
        assertTrue(result.isSuccess(), "Simulation must succeed: " + result.getErrorMessage());
        assertTrue(result.getWarnings().isEmpty(), "Expected no warnings, got: " + result.getWarnings());
        assertEquals(2, result.getMetadata().get("parameterOverridesApplied"), result.getMetadata().toString());
        assertNull(result.getMetadata().get("parameterOverridesUnmatched"));
        int idx = List.of(result.getSignalNames()).indexOf("out_val");
        assertTrue(idx >= 0, "out_val must be recorded");
        float[] data = result.getSignalData(idx);
        assertEquals(7.0, data[data.length - 1], 1e-5);
    }

    @Test
    void headlessEngineReclassifiesRuntimeRejectedOverrideAsUnmatched() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        SimulationResult result = runNativeCCircuit(
                library,
                nativeCCircuit(library.getFileName().toString()),
                Map.of("CNATC.1.typo", 9.0));
        assertTrue(result.isSuccess(), "Simulation must succeed: " + result.getErrorMessage());
        assertEquals(0, result.getMetadata().get("parameterOverridesApplied"), result.getMetadata().toString());
        assertEquals(List.of("CNATC.1.typo"), result.getMetadata().get("parameterOverridesUnmatched"));
        assertEquals(1L, result.getWarnings().stream()
                .filter(w -> w.startsWith("NATIVEC_OVERRIDE_ERROR: 'CNATC.1.typo'"))
                .peek(w -> assertTrue(w.contains("unknown parameter"), w))
                .count(), result.getWarnings().toString());
        assertTrue(result.getWarnings().stream()
                .anyMatch(w -> w.contains("Unmatched parameter override ignored: 'CNATC.1.typo'")),
                result.getWarnings().toString());
        int idx = List.of(result.getSignalNames()).indexOf("out_val");
        float[] data = result.getSignalData(idx);
        assertEquals(4.0, data[data.length - 1], 1e-5, "rejected override leaves defaults in effect");
    }

    @Test
    void scheduleAliasAndIndexedOverridesSyncCanonicalKeyAndDefaultDividers() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(88, "CTRL_MCU", 0, 0, 503);
        mcu.setRawParameters(new double[]{0.0});
        mcu.setParameter("execMode", 0.0);
        mcu.setParameter("slowDividerM", 1.0);
        model.addControlComponent(mcu);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("CTRL_MCU.exec_mode", 1.0, "CTRL_MCU.param9", 5.0));
        assertEquals(2, res.appliedCount(), () -> "Unmatched: " + res.unmatchedPaths());
        assertEquals(1.0, mcu.getParameters().get("execMode"));
        assertEquals(1.0, mcu.getRawParameters()[3], 1e-12);
        assertEquals(1.0, mcu.getRawParameters()[5], 1e-12, "skipped triggerDivider slot defaults to 1.0");
        assertEquals(5.0, mcu.getParameters().get("slowDividerM"));
        assertEquals(5.0, mcu.getRawParameters()[9], 1e-12);

        CircuitModel emptyRawModel = new CircuitModel();
        CircuitModel.ComponentData emptyRawMcu = new CircuitModel.ComponentData(88, "CTRL_EMPTY", 0, 0, 503);
        emptyRawModel.addControlComponent(emptyRawMcu);
        ParameterOverrideApplicator.OverrideResult emptyRes = ParameterOverrideApplicator.applyOverrides(
                emptyRawModel, Map.of("CTRL_EMPTY.exec_mode", 2.0));
        assertEquals(1, emptyRes.appliedCount());
        assertEquals(2.0, emptyRawMcu.getParameters().get("execMode"));
    }

    @Test
    void rejectsStringConfigOverwritesAndCrossBlockPrefixesAndBlankNames() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData mcu = new CircuitModel.ComponentData(88, "CTRL_MCU", 0, 0, 503);
        mcu.setParameter("libraryPath", "orig.dll");
        mcu.setParameter("blockConfig", "{}");
        model.addControlComponent(mcu);

        CircuitModel.ComponentData script = new CircuitModel.ComponentData(1016, "CTRL_SCR", 0, 0, 503);
        model.addControlComponent(script);

        CircuitModel.ComponentData blank = new CircuitModel.ComponentData(88, "", 0, 0, 503);
        model.addControlComponent(blank);

        ParameterOverrideApplicator.OverrideResult normal = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "CTRL_MCU.libraryPath", 1.0,
                        "CTRL_MCU.blockConfig", 2.0,
                        "CTRL_SCR.nativeCParam.x", 3.0,
                        ".scale", 4.0));
        assertEquals(0, normal.appliedCount(), () -> "Applied unexpectedly: " + normal.appliedPaths());
        assertEquals("orig.dll", mcu.getParameters().get("libraryPath"));
        assertEquals("{}", mcu.getParameters().get("blockConfig"));

        ParameterOverrideApplicator.OverrideResult forced = ParameterOverrideApplicator.applyOverridesForce(
                model, Map.of(
                        "CTRL_MCU.libraryPath", 1.0,
                        "CTRL_MCU.blockConfig", 2.0,
                        "CTRL_SCR.nativeCParam.x", 3.0,
                        ".scale", 4.0));
        assertEquals(0, forced.appliedCount(), () -> "Applied unexpectedly: " + forced.appliedPaths());
        assertEquals("orig.dll", mcu.getParameters().get("libraryPath"));
        assertEquals("{}", mcu.getParameters().get("blockConfig"));
    }

    @Test
    void directNonFiniteOverrideAndReinitAreHandledCleanly() throws Exception {
        Path library = CLibraryCalculatorTest.buildFixtureLibrary(false);
        Map<String, Double> overrides = new java.util.LinkedHashMap<>();
        overrides.put("scale", 3.0);
        overrides.put("bias", Double.NaN);
        try (CLibraryCalculator calculator = calculatorWithOverrides(library, "CTRL_MCU", overrides)) {
            calculator.initializeAtSimulationStart(1e-6);
            assertNull(calculator.getLoadError());
            assertEquals(List.of("scale"), calculator.getAppliedParameterOverrides());
            assertEquals("value must be finite", calculator.getRejectedParameterOverrides().get("bias"));
            assertEquals(6.0, stepFirstInput(calculator, 2.0), 1e-12);

            // Re-initialization resets and re-applies overrides cleanly
            calculator.setParameterOverrides(Map.of("scale", 5.0));
            calculator.initializeAtSimulationStart(1e-6);
            assertNull(calculator.getLoadError());
            assertEquals(List.of("scale"), calculator.getAppliedParameterOverrides());
            assertTrue(calculator.getRejectedParameterOverrides().isEmpty());
            assertEquals(10.0, stepFirstInput(calculator, 2.0), 1e-12);
        }
    }

    @Test
    void reinitCallsGeckoDeinitBeforeReloading() throws Exception {
        Path compiler = CLibraryCalculatorTest.compiler(false);
        org.junit.jupiter.api.Assumptions.assumeTrue(compiler != null, "no C compiler on PATH");
        Path dir = Files.createTempDirectory("gecko-deinit-test-");
        try {
            Path src = dir.resolve("deinit_probe.c");
            Path logFile = dir.resolve("deinit.log");
            Path lib = dir.resolve(System.getProperty("os.name").toLowerCase().contains("win")
                    ? "deinit_probe.dll" : System.getProperty("os.name").toLowerCase().contains("mac")
                    ? "deinit_probe.dylib" : "deinit_probe.so");
            String escapedLog = logFile.toAbsolutePath().toString().replace("\\", "\\\\");
            Files.writeString(src, """
                    #include <stdio.h>
                    void gecko_deinit(void) {
                        FILE* f = fopen("%s", "a");
                        if (f) { fputs("deinit\\n", f); fclose(f); }
                    }
                    void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {
                        (void) xIN; (void) n_in; (void) t; (void) dt;
                        if (n_out > 0) yOUT[0] = 1.0;
                    }
                    """.formatted(escapedLog), StandardCharsets.UTF_8);
            Process p = new ProcessBuilder(compiler.toString(), "-shared", "-fPIC",
                    "-o", lib.toAbsolutePath().toString(), src.toAbsolutePath().toString())
                    .redirectErrorStream(true).start();
            assertTrue(p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0, p.exitValue());

            try (CLibraryCalculator calculator = new CLibraryCalculator(1, 1, lib.toString())) {
                calculator.initializeAtSimulationStart(1e-6);
                assertNull(calculator.getLoadError());
                assertFalse(Files.exists(logFile), "gecko_deinit must not run on first init");
                calculator.initializeAtSimulationStart(1e-6);
                assertNull(calculator.getLoadError());
                assertEquals(List.of("deinit"), Files.readAllLines(logFile, StandardCharsets.UTF_8));
            }
            assertEquals(List.of("deinit", "deinit"), Files.readAllLines(logFile, StandardCharsets.UTF_8));
        } finally {
            try (var stream = Files.walk(dir)) {
                stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                        // ALLOWED: Windows may still hold the loaded temp copy; original lib is unlocked
                    }
                });
            }
        }
    }
}
