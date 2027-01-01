/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import gecko.core.allg.SolverType;
import gecko.core.simulation.MatrixSolverKind;
import gecko.core.simulation.SemiconductorModelKind;
import gecko.core.simulation.SimulationConfig;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the {@link RunOptions} JSON-to-config mapping and the signal
 * discovery: the full simulation surface (overrides, matrix solver, adaptive
 * stepping, semiconductor model, thermal and magnetic domains) must be
 * reachable from the MCP argument maps.
 */
class RunOptionsTest {

    private static final double DT = 1e-6;

    /** Divider (24 V source, 2 ohm + load resistor) written as an .ipes file. */
    private static Path writeDividerCircuit(double loadResistance) throws Exception {
        Path file = Files.createTempFile("gecko-runopts", ".ipes");
        String content = """
            tDURATION 0.002
            dt 1e-06
            e (0)
            <ElementLK>
            labelAnfangsKnoten[] /vin
            labelEndKnoten[] /0
            typ 4
            uniqueObjectIdentifier 100
            x 10
            y 16
            parameter[] 401.0 24.0
            orientierung 503
            idStringDialog U.1
            <\\ElementLK>
            e (1)
            <ElementLK>
            labelAnfangsKnoten[] /vin
            labelEndKnoten[] /vmid
            typ 1
            uniqueObjectIdentifier 101
            x 10
            y 28
            parameter[] 2.0
            orientierung 503
            idStringDialog R.1
            <\\ElementLK>
            e (2)
            <ElementLK>
            labelAnfangsKnoten[] /vmid
            labelEndKnoten[] /0
            typ 1
            uniqueObjectIdentifier 102
            x 10
            y 40
            parameter[] %s
            orientierung 503
            idStringDialog R.load
            <\\ElementLK>
            verbindungLK (0)
            <Connection>
            label NIX_NIX_NIX
            x[] 10 6 6 10
            y[] 14 14 26 26
            enabledShorted 1
            parentSheetIdentifier 0
            connectorType 0
            <\\Connection>
            verbindungLK (1)
            <Connection>
            label NIX_NIX_NIX
            x[] 10 10
            y[] 30 38
            enabledShorted 1
            parentSheetIdentifier 0
            connectorType 0
            <\\Connection>
            verbindungLK (2)
            <Connection>
            label NIX_NIX_NIX
            x[] 10 4 4 10
            y[] 18 18 42 42
            enabledShorted 1
            parentSheetIdentifier 0
            connectorType 0
            <\\Connection>
            """.formatted(loadResistance);
        Files.writeString(file, content);
        return file;
    }

    @Test
    void runOptions_mapOntoTheSimulationConfig() throws Exception {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("matrix_solver", "sparse");
        args.put("semiconductor_model", "shockley_nr");
        args.put("data_logging_interval", 2);
        args.put("adaptive", Map.of("enabled", true, "relative_tolerance", 1e-4));

        SimulationConfig.Builder builder = SimulationConfig.builder()
                .circuitFile("dummy.ipes")
                .solverType(SolverType.SOLVER_TRZ);
        RunOptions.applyOptions(builder, args);
        SimulationConfig config = builder
                .stepWidth(DT)
                .simulationDuration(0.001)
                .build();

        assertEquals(SolverType.SOLVER_TRZ, config.getSolverSettings().getSolverType());
        assertEquals(MatrixSolverKind.SPARSE, config.getMatrixSolverKind());
        assertEquals(SemiconductorModelKind.SHOCKLEY_NEWTON_RAPHSON, config.getSemiconductorModel());
        assertEquals(2, config.getDataLoggingInterval());
        assertTrue(config.isAdaptiveStepSize());
        assertEquals(1e-4, config.getRelativeTolerance(), 1e-15);
    }

    @Test
    void runOptions_parameterOverrides_reachTheResult() throws Exception {
        // the load resistor is authored with 10 ohm and overridden to 22 ohm
        Path circuit = writeDividerCircuit(10.0);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("duration", 0.002);
        args.put("dt", DT);
        args.put("signals", List.of("vmid"));
        args.put("parameter_overrides", Map.of("R.load.resistance", 22.0));

        RunOptions.RunResult run = RunOptions.run(circuit, args);
        assertTrue(run.metadata().containsKey("parameterOverrides"),
                "metadata must report the overrides: " + run.metadata());
        // 24 V * 22/(2+22) = 22 V across the overridden load
        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(circuit, args);
        List<Double> vmid = csv.columns().get("vmid");
        assertEquals(22.0, vmid.get(vmid.size() - 1), 0.05);
    }

    @Test
    void runOptions_invalidValues_areRejected() throws Exception {
        Path circuit = writeDividerCircuit(10.0);

        Map<String, Object> badSolver = Map.of("solver", "sor");
        assertThrows(IllegalArgumentException.class, () -> RunOptions.buildConfig(circuit, badSolver));

        Map<String, Object> badMatrix = Map.of("matrix_solver", "quantum");
        SimulationConfig.Builder builder = SimulationConfig.builder().circuitFile("x.ipes");
        assertThrows(IllegalArgumentException.class, () -> RunOptions.applyOptions(builder, badMatrix));

        Map<String, Object> badOverrides = Map.of("parameter_overrides", Map.of("R.1.resistance", "high"));
        SimulationConfig.Builder builder2 = SimulationConfig.builder().circuitFile("x.ipes");
        assertThrows(IllegalArgumentException.class, () -> RunOptions.applyOptions(builder2, badOverrides));

        Map<String, Object> twoNetworks = Map.of("magnetic", Map.of("networks",
                List.of(Map.of(), Map.of())));
        SimulationConfig.Builder builder3 = SimulationConfig.builder().circuitFile("x.ipes");
        assertThrows(IllegalArgumentException.class, () -> RunOptions.applyOptions(builder3, twoNetworks));
    }

    @Test
    void runOptions_thermalAndMagneticConfig_buildTheDomains() throws Exception {
        Map<String, Object> thermal = Map.of("thermal", Map.of(
                "ambient_temperature", 40.0,
                "couplings", List.of(Map.of(
                        "device", "R.1", "kind", "resistor",
                        "model", Map.of("kind", "foster", "r_th", List.of(1.5, 0.8),
                                "tau", List.of(0.002, 0.05)),
                        "temperature_coefficient", 0.0039))));
        SimulationConfig.Builder builder = SimulationConfig.builder().circuitFile("x.ipes");
        RunOptions.applyOptions(builder, thermal);
        SimulationConfig config = builder.build();
        assertTrue(config.isThermalDomainEnabled());
        assertEquals(40.0, config.getAmbientTemperature(), 1e-12);
        assertEquals(1, config.getThermalCouplings().size());

        Map<String, Object> magnetic = Map.of("magnetic", Map.of("networks", List.of(Map.of(
                "windings", List.of(Map.of("name", "L1", "turns", 50, "node_a", 1, "node_b", 0)),
                "branches", List.of(Map.of(
                        "name", "core", "node_a", 1, "node_b", 0,
                        "nonlinear", Map.of("curve", "tanh", "permeance", 1e-3,
                                "saturation_flux", 1.5e-2)))))));
        SimulationConfig.Builder builder2 = SimulationConfig.builder().circuitFile("x.ipes");
        RunOptions.applyOptions(builder2, magnetic);
        SimulationConfig config2 = builder2.build();
        assertTrue(config2.isMagneticDomainEnabled());
    }

    @Test
    void listSignals_enumeratesProbesLabelsAndLosses() throws Exception {
        Path circuit = writeDividerCircuit(10.0);
        List<Map<String, Object>> signals = RunOptions.listSignals(circuit, Map.of());

        List<String> names = signals.stream().map(s -> String.valueOf(s.get("name"))).toList();
        assertTrue(names.contains("vmid"), "net label channel missing: " + names);
        assertTrue(names.contains("P_loss_total"), "total loss channel missing: " + names);
        assertTrue(names.stream().noneMatch(n -> n.startsWith("P_loss_R.")),
                "a purely resistive circuit has no semiconductor loss devices");
        assertTrue(names.stream().noneMatch(n -> n.startsWith("Tj_")),
                "no thermal channels without configuration");

        Map<String, Object> withThermal = Map.of("thermal", Map.of(
                "couplings", List.of(Map.of("device", "R.1", "kind", "resistor",
                        "model", Map.of("kind", "cauer", "r_th", List.of(2.0), "c_th", List.of(0.005))))));
        List<String> withThermalNames = RunOptions.listSignals(circuit, withThermal)
                .stream().map(s -> String.valueOf(s.get("name"))).toList();
        assertTrue(withThermalNames.contains("Tj_R.1"), "thermal channel missing: " + withThermalNames);
    }

    @Test
    void waveformAnalysis_genericStatistics_areAdditive() throws Exception {
        Path circuit = writeDividerCircuit(22.0);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("duration", 0.002);
        args.put("dt", DT);
        args.put("signals", List.of("vmid"));
        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(circuit, args);

        Map<String, Object> analysis = WaveformAnalysis.analyse(
                csv, "", List.of("vmid"), 2000);
        assertTrue(analysis.containsKey("metrics"), "legacy metrics block must remain");
        @SuppressWarnings("unchecked")
        Map<String, Object> stats = (Map<String, Object>) analysis.get("signal_statistics");
        @SuppressWarnings("unchecked")
        Map<String, Object> vmidStats = (Map<String, Object>) stats.get("vmid");
        assertEquals(22.0, ((Number) vmidStats.get("mean")).doubleValue(), 0.05,
                "steady-state mean of the 22 V divider");
        assertTrue(((Number) vmidStats.get("peak_to_peak")).doubleValue() < 1.0,
                "settled DC signal has a small window ripple");
        assertFalse(vmidStats.containsKey("time"));
    }

    @Test
    void waveformAnalysis_usesMeasuredCurrentAndStartTimeSlice() {
        List<Double> t = new java.util.ArrayList<>();
        List<Double> vout = new java.util.ArrayList<>();
        List<Double> iout = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) {
            double ti = i * 1e-4;
            t.add(ti);
            vout.add(ti < 0.005 ? 0.0 : 12.0);
            iout.add(ti < 0.005 ? 0.0 : 4.1666667);
        }
        Map<String, List<Double>> cols = new LinkedHashMap<>();
        cols.put("time", t);
        cols.put("u_out", vout);
        cols.put("i_out", iout);
        SimulationService.ParsedCsv csv = new SimulationService.ParsedCsv(
                List.of("time", "u_out", "i_out"), cols);

        Map<String, Object> analysis = WaveformAnalysis.analyse(
                csv, "", List.of("u_out", "i_out"), 200, 0.005, Map.of());
        assertEquals(0.005, ((Number) analysis.get("analysis_window_start_s")).doubleValue(), 1e-9);
        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) analysis.get("metrics");
        @SuppressWarnings("unchecked")
        Map<String, Object> vo = (Map<String, Object>) metrics.get("output_voltage");
        assertEquals(12.0, ((Number) vo.get("steady_state_dc_volts")).doubleValue(), 1e-3);
        assertEquals(2.88, ((Number) vo.get("load_resistance_ohms")).doubleValue(), 1e-2,
                "Should derive true load resistance from measured i_out, not hardcoded 4.0");
        assertEquals(50.0, ((Number) vo.get("output_power_watts")).doubleValue(), 0.2,
                "Should compute true output power V*I instead of V^2/4.0");
    }

    /** Creates a DC source -> DIODE (D1) -> gated MOSFET (Q1) -> R_LOAD (10 Ohm) circuit. */
    private static Path writeSemiconductorCircuit() throws Exception {
        Path file = Files.createTempFile("gecko-semi-override", ".ipes");
        Map<String, Object> spec = Map.of(
                "output_path", file.toString(),
                "simulation", Map.of("duration", 0.0005, "dt", 1e-6, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_IN", "type", "VOLTAGE_SOURCE_DC", "nodes", List.of("vin", "0"),
                                "parameters", Map.of("voltage", 24.0)),
                        Map.of("name", "D1", "type", "DIODE", "nodes", List.of("vin", "mid"),
                                "parameters", Map.of("u_forward", 0.7, "r_on", 0.01, "r_off", 1e7)),
                        Map.of("name", "Q1", "type", "MOSFET", "nodes", List.of("mid", "out"),
                                "parameters", Map.of("r_on", 0.01, "r_off", 1e7)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR", "nodes", List.of("out", "0"),
                                "parameters", Map.of("resistance", 10.0))
                ),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_OUT", "type", "VOLTMETER", "target_component", "R_LOAD", "signal_name", "u_out")
                        ),
                        "script_blocks", List.of(
                                Map.of("name", "DRV_ON", "in_signals", List.of("u_out"), "out_signals", List.of("s_on"),
                                        "code", "yOUT[0] = 1.0; return yOUT;")
                        ),
                        "gates", List.of(
                                Map.of("name", "G_Q1", "target_switch", "Q1", "in_signal", "s_on")
                        )
                )
        );
        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        return file;
    }

    @Test
    void runOptions_semiconductorParameterOverrides_alterConductionVoltageAndLosses() throws Exception {
        Path circuit = writeSemiconductorCircuit();
        try {
            Map<String, Object> baseArgs = Map.of(
                    "duration", 0.0005,
                    "dt", DT,
                    "signals", List.of("u_out", "P_loss_total"));
            SimulationService.ParsedCsv baseCsv = SimulationService.simulateToCsv(circuit, baseArgs);
            List<Double> baseV = baseCsv.columns().get("u_out");
            List<Double> baseLoss = baseCsv.columns().get("P_loss_total");
            double vBase = baseV.get(baseV.size() - 1);
            double pLossBase = baseLoss.get(baseLoss.size() - 1);
            // Analytical: I = (24 - 0.7) / 10.02 = 2.32535 A -> V = 23.2535 V, P_loss = 1.7359 W
            assertEquals(23.2535, vBase, 0.05);
            assertEquals(1.7359, pLossBase, 0.08);

            Map<String, Object> overrideArgs = Map.of(
                    "duration", 0.0005,
                    "dt", DT,
                    "signals", List.of("u_out", "P_loss_total"),
                    "parameter_overrides", Map.of(
                            "D1.u_forward", 1.8,
                            "D1.r_on", 0.25,
                            "Q1.r_on", 0.5));
            RunOptions.RunResult run = RunOptions.run(circuit, overrideArgs);
            assertEquals(3, run.metadata().get("parameterOverridesApplied"),
                    "All 3 semiconductor overrides must be applied: " + run.metadata());
            assertTrue(run.warnings().isEmpty(), "Unexpected warnings: " + run.warnings());

            SimulationService.ParsedCsv ovCsv = SimulationService.simulateToCsv(circuit, overrideArgs);
            List<Double> ovV = ovCsv.columns().get("u_out");
            List<Double> ovLoss = ovCsv.columns().get("P_loss_total");
            double vOv = ovV.get(ovV.size() - 1);
            double pLossOv = ovLoss.get(ovLoss.size() - 1);
            // Analytical: I = (24 - 1.8) / 10.75 = 2.06512 A -> V = 20.6512 V, P_loss = 6.9157 W
            assertEquals(20.6512, vOv, 0.05);
            assertEquals(6.9157, pLossOv, 0.15);
            assertTrue(pLossOv > pLossBase + 4.0,
                    "Conduction loss must rise substantially with higher u_forward and r_on");
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void runOptions_unmatchedOverride_producesWarningAndMetadata() throws Exception {
        Path circuit = writeDividerCircuit(10.0);
        try {
            Map<String, Object> args = Map.of(
                    "duration", 0.0005,
                    "dt", DT,
                    "signals", List.of("vmid"),
                    "parameter_overrides", Map.of("R.load.nonexistent", 5.0));
            RunOptions.RunResult run = RunOptions.run(circuit, args);
            assertEquals(0, run.metadata().get("parameterOverridesApplied"));
            assertEquals(List.of("R.load.nonexistent"), run.metadata().get("parameterOverridesUnmatched"));
            assertTrue(run.warnings().stream().anyMatch(w -> w.contains("Unmatched parameter override ignored")),
                    "Expected unmatched override warning, got: " + run.warnings());
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void sweepRunner_sweepsSemiconductorParameter() throws Exception {
        Path circuit = writeSemiconductorCircuit();
        try {
            Map<String, Object> sweepArgs = Map.of(
                    "circuit_path", circuit.toString(),
                    "duration", 0.0005,
                    "dt", DT,
                    "signals", List.of("u_out"),
                    "max_parallel", 2,
                    "parameters", Map.of("D1.u_forward", List.of(0.5, 1.5, 2.5)));
            Map<String, Object> result = SweepRunner.runSweep(sweepArgs);
            assertEquals("COMPLETED", result.get("status"));
            assertEquals(3, result.get("succeeded"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
            assertEquals(3, rows.size());
            double v0 = extractAvg(rows.get(0), "u_out");
            double v1 = extractAvg(rows.get(1), "u_out");
            double v2 = extractAvg(rows.get(2), "u_out");
            assertTrue(v0 > v1 + 0.8 && v1 > v2 + 0.8,
                    "Expected monotonically decreasing output voltages as D1.u_forward rises: "
                            + v0 + ", " + v1 + ", " + v2);
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void runRawWithTemplateModel_doesNotMutateTemplate() throws Exception {
        Path circuit = writeDividerCircuit(10.0);
        try {
            gecko.core.io.CircuitModel template = new gecko.core.io.CircuitFileParser().parse(circuit.toString());
            double origR = template.getCircuitComponents().stream()
                    .filter(c -> "R.load".equals(c.getName()))
                    .findFirst().orElseThrow()
                    .getRawParameters()[0];
            gecko.core.simulation.SimulationResult res = RunOptions.runRaw(
                    template, circuit, Map.of(
                            "duration", 0.0002,
                            "dt", DT,
                            "signals", List.of("vmid"),
                            "parameter_overrides", Map.of("R.load.resistance", 22.0)));
            assertTrue(res.isSuccess(), res.getErrorMessage());
            float[] v = res.getSignalData(0);
            assertEquals(22.0, v[v.length - 1], 0.05);
            double afterR = template.getCircuitComponents().stream()
                    .filter(c -> "R.load".equals(c.getName()))
                    .findFirst().orElseThrow()
                    .getRawParameters()[0];
            assertEquals(origR, afterR, 0.0, "runRaw(template, ...) must not mutate template model");
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void sweepRunner_failsFastOnUnknownComponent() throws Exception {
        Path circuit = writeDividerCircuit(10.0);
        try {
            Map<String, Object> sweepArgs = Map.of(
                    "circuit_path", circuit.toString(),
                    "duration", 0.0002,
                    "dt", DT,
                    "parameters", Map.of("NONEXISTENT_R.resistance", List.of(10.0, 20.0)));
            assertThrows(IllegalArgumentException.class, () -> SweepRunner.runSweep(sweepArgs));
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void runOptions_surfacesScriptCompileAndDivideByZeroWarnings(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path pCompile = dir.resolve("bad_script.ipes");
        CircuitBuilder.create(Map.of(
                "output_path", pCompile.toString(),
                "simulation", Map.of("duration", 0.0002, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "V1", "type", "DC_VOLTAGE", "nodes", List.of("n1", "0"),
                                "parameters", Map.of("voltage", 10.0)),
                        Map.of("name", "R1", "type", "RESISTOR", "nodes", List.of("n1", "0"),
                                "parameters", Map.of("resistance", 10.0))
                ),
                "control", Map.of(
                        "blocks", List.of(
                                Map.of("name", "BAD", "type", "SCRIPT", "out_signals", List.of("y0"),
                                        "source_code", "yOUT[0] = (;")
                        )
                )
        ));
        RunOptions.RunResult rCompile = RunOptions.run(pCompile, Map.of("duration", 0.0002, "dt", 1e-5));
        assertTrue(rCompile.warnings().stream().anyMatch(w -> w.contains("SCRIPT_COMPILE_ERROR")),
                "Expected SCRIPT_COMPILE_ERROR warning, got: " + rCompile.warnings());

        Path pDiv0 = dir.resolve("div0_script.ipes");
        CircuitBuilder.create(Map.of(
                "output_path", pDiv0.toString(),
                "simulation", Map.of("duration", 0.0002, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "V1", "type", "DC_VOLTAGE", "nodes", List.of("n1", "0"),
                                "parameters", Map.of("voltage", 10.0)),
                        Map.of("name", "R1", "type", "RESISTOR", "nodes", List.of("n1", "0"),
                                "parameters", Map.of("resistance", 10.0))
                ),
                "control", Map.of(
                        "blocks", List.of(
                                Map.of("name", "DIV0", "type", "SCRIPT", "out_signals", List.of("y0"),
                                        "source_code", "yOUT[0] = 1.0 / 0.0;\nreturn yOUT;")
                        )
                )
        ));
        RunOptions.RunResult rDiv0 = RunOptions.run(pDiv0, Map.of("duration", 0.0002, "dt", 1e-5));
        assertTrue(rDiv0.warnings().stream().anyMatch(w -> w.contains("SCRIPT_DIVIDE_BY_ZERO")),
                "Expected SCRIPT_DIVIDE_BY_ZERO warning, got: " + rDiv0.warnings());
    }

    @Test
    void runOptions_switchingLossesConfigDisableCustomAndValidation() throws Exception {
        Path circuit = writeSemiconductorCircuit();
        try {
            // Default run reports unconfigured metadata
            RunOptions.RunResult defRun = RunOptions.run(circuit, Map.of(
                    "duration", 0.0005, "dt", DT,
                    "signals", List.of("P_cond_total", "P_sw_total")));
            assertEquals("unconfigured", defRun.metadata().get("switchingLossMode"));

            // Disable switching losses globally
            Map<String, Object> offArgs = Map.of(
                    "duration", 0.0005, "dt", DT,
                    "signals", List.of("P_cond_total", "P_sw_total"),
                    "switching_losses", Map.of("enabled", false));
            RunOptions.RunResult offRun = RunOptions.run(circuit, offArgs);
            assertEquals("configured", offRun.metadata().get("switchingLossMode"));
            SimulationService.ParsedCsv offCsv = SimulationService.simulateToCsv(circuit, offArgs);
            double pSwOff = offCsv.columns().get("P_sw_total").stream().mapToDouble(Double::doubleValue).max().orElse(-1.0);
            double pCondOff = offCsv.columns().get("P_cond_total").stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
            assertEquals(0.0, pSwOff, 1e-12);
            assertTrue(pCondOff > 0.5, "Conduction loss must remain positive when P_sw is disabled");

            // Unknown device name produces warning
            RunOptions.RunResult unkRun = RunOptions.run(circuit, Map.of(
                    "duration", 0.0005, "dt", DT,
                    "signals", List.of("P_cond_total"),
                    "switching_losses", Map.of("NO_SUCH_SW", Map.of("e_on_j", 1e-4, "e_off_j", 5e-5))));
            assertTrue(unkRun.warnings().stream().anyMatch(w -> w.contains("SWITCHING_LOSS_UNKNOWN_DEVICE")),
                    "Expected SWITCHING_LOSS_UNKNOWN_DEVICE warning, got: " + unkRun.warnings());

            // Negative energy is rejected fast
            assertThrows(IllegalArgumentException.class, () -> RunOptions.run(circuit, Map.of(
                    "duration", 0.0005, "dt", DT,
                    "switching_losses", Map.of("Q1", Map.of("e_on_j", -1e-4)))));
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @Test
    void pwmEventAdaptiveMode_mapsOntoSimulationConfig() throws Exception {
        Path circuit = writeDividerCircuit(10.0);
        try {
            SimulationConfig cfg = RunOptions.buildConfig(circuit, Map.of(
                    "duration", 0.002,
                    "dt", 2e-6,
                    "adaptive", Map.of(
                            "mode", "pwm_event",
                            "min_step", 2e-6,
                            "max_step", 12e-6)));
            assertTrue(cfg.isPwmEventStepping());
            assertFalse(cfg.isAdaptiveStepSize());
            assertEquals(2e-6, cfg.getMinStepWidth(), 1e-12);
            assertEquals(12e-6, cfg.getMaxStepWidth(), 1e-12);

            SimulationConfig aliasCfg = RunOptions.buildConfig(circuit, Map.of(
                    "duration", 0.002,
                    "dt", 2e-6,
                    "adaptive", Map.of(
                            "pwm_event", true,
                            "dt_min", 1e-6,
                            "dt_max", 10e-6)));
            assertTrue(aliasCfg.isPwmEventStepping());
            assertEquals(1e-6, aliasCfg.getMinStepWidth(), 1e-12);
            assertEquals(10e-6, aliasCfg.getMaxStepWidth(), 1e-12);

            assertThrows(IllegalArgumentException.class,
                    () -> RunOptions.buildConfig(circuit, Map.of(
                            "adaptive", Map.of("mode", "bogus"))));

            // enabled=false disables both LTE and pwm_event even when mode='pwm_event'
            SimulationConfig disabledCfg = RunOptions.buildConfig(circuit, Map.of(
                    "adaptive", Map.of("enabled", false, "mode", "pwm_event")));
            assertFalse(disabledCfg.isPwmEventStepping());
            assertFalse(disabledCfg.isAdaptiveStepSize());

            // mode='lte' enables LTE even when enabled is omitted
            SimulationConfig lteCfg = RunOptions.buildConfig(circuit, Map.of(
                    "adaptive", Map.of("mode", "lte", "relative_tolerance", "2e-4",
                            "min_step", "1e-7", "max_step", "5e-6")));
            assertTrue(lteCfg.isAdaptiveStepSize());
            assertFalse(lteCfg.isPwmEventStepping());
            assertEquals(2e-4, lteCfg.getRelativeTolerance(), 1e-12);
            assertEquals(1e-7, lteCfg.getMinStepWidth(), 1e-12);
            assertEquals(5e-6, lteCfg.getMaxStepWidth(), 1e-12);

            // Conflicting mode='lte' + pwm_event=true rejected
            assertThrows(IllegalArgumentException.class,
                    () -> RunOptions.buildConfig(circuit, Map.of(
                            "adaptive", Map.of("mode", "lte", "pwm_event", true))));

            // Non-string mode rejected
            assertThrows(IllegalArgumentException.class,
                    () -> RunOptions.buildConfig(circuit, Map.of(
                            "adaptive", Map.of("mode", 123))));

            // End-to-end pwm_event simulation succeeds
            RunOptions.RunResult pwmRun = RunOptions.run(circuit, Map.of(
                    "duration", 0.0005,
                    "dt", 2e-6,
                    "adaptive", Map.of("mode", "pwm_event", "min_step", 1e-6, "max_step", 5e-6)));
            assertTrue(pwmRun.totalSteps() > 0);

            // String "false" disables both modes; contradictory mode='pwm_event' + pwm_event=false rejected; non-Map rejected
            SimulationConfig strDisabled = RunOptions.buildConfig(circuit, Map.of(
                    "adaptive", Map.of("enabled", "false", "mode", "pwm_event")));
            assertFalse(strDisabled.isPwmEventStepping());
            assertFalse(strDisabled.isAdaptiveStepSize());
            assertThrows(IllegalArgumentException.class,
                    () -> RunOptions.buildConfig(circuit, Map.of(
                            "adaptive", Map.of("mode", "pwm_event", "pwm_event", false))));
            assertThrows(IllegalArgumentException.class,
                    () -> RunOptions.buildConfig(circuit, Map.of("adaptive", "pwm_event")));

            // Pre-cancelled flag prevents engine start
            java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(true);
            gecko.core.simulation.SimulationResult cancelledRes =
                    RunOptions.runRaw(circuit, Map.of("duration", 0.01, "dt", 1e-6), null, cancelled, null);
            assertEquals(gecko.core.simulation.SimulationResult.Status.CANCELLED, cancelledRes.getStatus());

            // Non-finite loss energy and < 2 time samples still emit NUMERICAL_BLOWUP
            gecko.core.datacontainer.DataContainerGlobal dcSingle =
                    new gecko.core.datacontainer.DataContainerGlobal();
            dcSingle.init(1, 1, new String[]{"v"}, "time [s]");
            dcSingle.insertValuesAtEnd(new float[]{1.0f}, 0.01);
            gecko.core.simulation.SimulationResult nanLossRes = gecko.core.simulation.SimulationResult.builder()
                    .status(gecko.core.simulation.SimulationResult.Status.SUCCESS)
                    .dataContainer(dcSingle)
                    .simulatedTime(0.01)
                    .metadata("totalLossEnergy", Double.NaN)
                    .build();
            List<String> nanLossWarns = RunOptions.detectNumericalBlowupWarnings(nanLossRes, 1e6, 1e6);
            assertTrue(nanLossWarns.stream().anyMatch(w -> w.contains("Non-finite totalLossEnergy")));

            gecko.core.simulation.SimulationResult singleSampleBlowup = gecko.core.simulation.SimulationResult.builder()
                    .status(gecko.core.simulation.SimulationResult.Status.SUCCESS)
                    .dataContainer(dcSingle)
                    .simulatedTime(0.01)
                    .metadata("totalLossEnergy", 1e6)
                    .build();
            List<String> lossWarns = RunOptions.detectNumericalBlowupWarnings(singleSampleBlowup, 1e6, 1e5);
            assertTrue(lossWarns.stream().anyMatch(w -> w.contains("Average loss power")));
        } finally {
            Files.deleteIfExists(circuit);
        }
    }

    @SuppressWarnings("unchecked")
    private static double extractAvg(Map<String, Object> row, String signal) {
        Map<String, Object> metrics = (Map<String, Object>) row.get("metrics");
        Map<String, Object> sig = (Map<String, Object>) metrics.get(signal);
        return ((Number) sig.get("dc_avg")).doubleValue();
    }
}
