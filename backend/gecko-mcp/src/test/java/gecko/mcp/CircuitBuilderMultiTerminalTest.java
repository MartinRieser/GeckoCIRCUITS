package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * N-terminal component support: the builder accepts components whose catalog
 * definition carries more than two pins (e.g. the 3-phase PMSM) and writes
 * the multi-label .ipes terminal arrays the classic editor uses.
 */
class CircuitBuilderMultiTerminalTest {

    private static Path build(String suffix, Map<String, Object> circuitDef) throws IOException {
        Path output = Files.createTempDirectory("gecko-builder-nterm").resolve(suffix);
        Map<String, Object> def = new java.util.LinkedHashMap<>(circuitDef);
        def.put("output_path", output.toString());
        Map<String, Object> result = CircuitBuilder.create(def);
        assertEquals("CREATED", result.get("status"));
        return output;
    }

    /** 3-phase grid (three phase-shifted AC sources) feeding a PMSM. */
    private static Map<String, Object> pmsmCircuit() {
        return Map.of(
                "simulation", Map.of("duration", 0.01, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "U_A", "type", "VOLTAGE_SOURCE_AC",
                                "nodes", List.of("gA", "0"),
                                "parameters", Map.of("phase_deg", 0.0)),
                        Map.of("name", "U_B", "type", "VOLTAGE_SOURCE_AC",
                                "nodes", List.of("gB", "0"),
                                "parameters", Map.of("phase_deg", 120.0)),
                        Map.of("name", "U_C", "type", "VOLTAGE_SOURCE_AC",
                                "nodes", List.of("gC", "0"),
                                "parameters", Map.of("phase_deg", -120.0)),
                        Map.of("name", "M1", "type", "PMSM_MOTOR",
                                "nodes", List.of("gA", "gB", "gC"))));
    }

    @Test
    void threePhasePmsmWritesMultiLabelTerminalArrays() throws Exception {
        Path output = build("pmsm.ipes", pmsmCircuit());

        CircuitModel model = new CircuitFileParser().parse(
                new ByteArrayInputStream(Files.readAllBytes(output)), "pmsm.ipes");
        CircuitModel.ComponentData pmsm = model.getAllComponents().stream()
                .filter(c -> "M1".equals(c.getName()))
                .findFirst().orElseThrow();

        assertEquals(15, pmsm.getType());
        assertArrayEquals(new String[]{"gA", "gB", "gC"}, pmsm.getTerminalXLabels(),
                "all three phases must land on the input-side label array");
        assertEquals(0, pmsm.getTerminalYLabels().length,
                "PMSM has no output-side terminals");

        // each phase net is shared between its source and the motor
        for (String phase : List.of("gA", "gB", "gC")) {
            long uses = model.getAllComponents().stream()
                    .filter(c -> List.of(c.getTerminalXLabels()).contains(phase)
                            || List.of(c.getTerminalYLabels()).contains(phase))
                    .count();
            assertEquals(2, uses, "net " + phase + " should connect source and motor");
        }
    }

    /**
     * A generated circuit with a multi-terminal component must pass the
     * compile-level validation including the two-step test solve. The PMSM
     * alone is not headlessly solvable (floating machine phases without a
     * controller), so the solvable multi-terminal transformer is used here.
     */
    @Test
    void generatedTransformerCircuitPassesCompileValidation() throws IOException {
        Path output = build("transformer.ipes", Map.of(
                "simulation", Map.of("duration", 0.01, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "U_IN", "type", "VOLTAGE_SOURCE_AC",
                                "nodes", List.of("p1", "0"), "parameters", Map.of("amplitude", 230.0)),
                        Map.of("name", "TR1", "type", "TRANSFORMER",
                                "nodes", List.of("p1", "0", "s1", "0"),
                                "parameters", Map.of("n1", 10.0, "n2", 2.0)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR",
                                "nodes", List.of("s1", "0"), "parameters", Map.of("resistance", 10.0)))));
        Map<String, Object> report = CircuitValidator.validate(output);
        assertEquals(Boolean.TRUE, report.get("valid"),
                () -> "compile validation should pass: " + report.get("compile_checks"));
    }

    @Test
    void nodeCountMustMatchCatalogPins() {
        Map<String, Object> bad = new java.util.LinkedHashMap<>(pmsmCircuit());
        bad.put("components", List.of(
                Map.of("name", "M1", "type", "PMSM_MOTOR", "nodes", List.of("gA", "gB"))));
        bad.put("output_path", "unused.ipes");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> CircuitBuilder.create(bad));
        assertTrue(error.getMessage().contains("3 nodes"), "message should state the pin count: "
                + error.getMessage());
    }

    @Test
    void buildsAndValidatesMultiDomainComponents() throws IOException {
        Path output = build("non_motor.ipes", Map.of(
                "simulation", Map.of("duration", 1e-3, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "V_IN", "type", "DC_VOLTAGE",
                                "nodes", List.of("line", "0"), "parameters", Map.of("voltage", 12.0)),
                        Map.of("name", "LISN1", "type", "LISN",
                                "nodes", List.of("line", "eut"), "parameters", Map.of("preset", 0.0)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR",
                                "nodes", List.of("eut", "0"), "parameters", Map.of("resistance", 12.0)),
                        Map.of("name", "OP1", "type", "OPAMP",
                                "nodes", List.of("eut", "op_out", "op_out")),
                        Map.of("name", "R_OP", "type", "RESISTOR",
                                "nodes", List.of("op_out", "0"), "parameters", Map.of("resistance", 10000.0)),
                        Map.of("name", "LREL1", "type", "RELUCTANCE_COIL",
                                "nodes", List.of("eut", "rrel"), "parameters", Map.of("inductance", 1e-3, "turns", 20.0)),
                        Map.of("name", "R_REL", "type", "RESISTOR",
                                "nodes", List.of("rrel", "0"), "parameters", Map.of("resistance", 10.0)),
                        Map.of("name", "MMF1", "type", "MMF_SOURCE",
                                "nodes", List.of("m1", "0"), "parameters", Map.of("value", 20.0)),
                        Map.of("name", "RM_NL", "type", "NONLINEAR_RELUCTANCE",
                                "nodes", List.of("m1", "0"),
                                "parameters", Map.of("reluctance", 1000.0, "phi_sat", 0.015, "curve_kind", 1.0))),
                "thermal_components", List.of(
                        Map.of("name", "TH_GND", "type", "TH_GLOBAL_TERMINAL", "nodes", List.of("0")),
                        Map.of("name", "PV1", "type", "TH_PvCHIP",
                                "nodes", List.of("0", "Tj"),
                                "parameters", Map.of("source_type", 401.0, "power", 10.0)),
                        Map.of("name", "MOD1", "type", "TH_MODUL",
                                "nodes", List.of("Tj", "Tamb"),
                                "parameters", Map.of("r_th", 2.0, "c_th", 0.01, "t_init", 25.0)),
                        Map.of("name", "TAMB1", "type", "TH_AMBIENT",
                                "nodes", List.of("Tamb"),
                                "parameters", Map.of("source_type", 401.0, "ambient_temp", 25.0)))));

        Map<String, Object> report = CircuitValidator.validate(output);
        assertEquals(Boolean.TRUE, report.get("valid"),
                () -> "newly enabled components should pass compile validation: " + report.get("diagnostics"));
    }

    @Test
    void parametersRawOverridesPresetSlots() throws IOException {
        Map<String, Object> def = new java.util.LinkedHashMap<>(pmsmCircuit());
        def.put("components", List.of(
                Map.of("name", "M1", "type", "PMSM_MOTOR",
                        "nodes", List.of("gA", "gB", "gC"),
                        "parameters_raw", List.of(1.5, 2.5, 3.5))));
        Path output = build("pmsm_raw.ipes", def);

        String content = IpesSupport.readIpesText(output);
        int pmsmBlock = content.indexOf("name M1");
        String parameters = content.substring(0, pmsmBlock)
                .substring(content.substring(0, pmsmBlock).lastIndexOf("parameter[]"));
        assertTrue(parameters.contains("1.5") && parameters.contains("2.5") && parameters.contains("3.5"),
                "raw values must override the preset: " + parameters.trim());
    }

    @Test
    void namedMotorParametersArePreservedInGeneratedIpes() throws Exception {
        Path output = build("motors_named.ipes", Map.of(
                "simulation", Map.of("duration", 0.01, "dt", 1e-5),
                "components", List.of(
                        Map.of("name", "M_PMSM", "type", "PMSM_MOTOR",
                                "nodes", List.of("a", "b", "c"),
                                "parameters", Map.of(
                                        "flux_linkage", 0.085,
                                        "pole_pairs", 4.0,
                                        "rs", 0.25,
                                        "ld", 1.2e-3,
                                        "lq", 2.4e-3,
                                        "winding_connection", 2.0,
                                        "sat_mode", 1.0)),
                        Map.of("name", "M_IM", "type", "INDUCTION_MOTOR_CAGE",
                                "nodes", List.of("a", "b", "c"),
                                "parameters", Map.of("rs", 0.42, "pole_pairs", 2.0)),
                        Map.of("name", "M_DC", "type", "DC_MOTOR",
                                "nodes", List.of("a1", "a2", "f1", "f2"),
                                "parameters", Map.of("r_armature", 0.85, "l_armature", 3.5e-3)))));

        CircuitModel model = new CircuitFileParser().parse(
                new ByteArrayInputStream(Files.readAllBytes(output)), "motors_named.ipes");

        double[] pmsmParams = model.getAllComponents().stream()
                .filter(c -> "M_PMSM".equals(c.getName())).findFirst().orElseThrow().getRawParameters();
        assertEquals(0.085, pmsmParams[7], 1e-12);
        assertEquals(4.0, pmsmParams[11], 1e-12);
        assertEquals(0.25, pmsmParams[12], 1e-12);
        assertEquals(1.2e-3, pmsmParams[13], 1e-12);
        assertEquals(2.4e-3, pmsmParams[14], 1e-12);
        assertEquals(2.0, pmsmParams[19], 1e-12, "winding_connection must not be clobbered to -1");
        assertEquals(1.0, pmsmParams[20], 1e-12, "sat_mode must not be clobbered to -1");

        double[] imParams = model.getAllComponents().stream()
                .filter(c -> "M_IM".equals(c.getName())).findFirst().orElseThrow().getRawParameters();
        assertEquals(0.42, imParams[12], 1e-12);
        assertEquals(2.0, imParams[11], 1e-12);

        double[] dcParams = model.getAllComponents().stream()
                .filter(c -> "M_DC".equals(c.getName())).findFirst().orElseThrow().getRawParameters();
        assertEquals(0.85, dcParams[0], 1e-12);
        assertEquals(3.5e-3, dcParams[1], 1e-12);
    }

    @Test
    void twoTerminalComponentsStillWriteSingleLabels() throws IOException {
        Path output = build("rlc.ipes", Map.of(
                "components", List.of(
                        Map.of("name", "R1", "type", "RESISTOR",
                                "nodes", List.of("a", "b"),
                                "parameters", Map.of("resistance", 10.0)))));
        String content = IpesSupport.readIpesText(output);
        assertTrue(content.contains("labelStartNode[] /a\n"));
        assertTrue(content.contains("labelEndNode[] /b\n"));
    }
}
