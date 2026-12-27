package gecko.mcp;

import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Self-contained tests for multi-task CTRL_SCRIPT editing/inspection, quoted & semantic PMSM
 * parameter overrides, and SweepRunner auto-decimation/validation.
 */
class WasherDriveMcpTest {

    private static Path createMultiTaskPmsmCircuit(Path out) throws Exception {
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.01, "dt", 1e-6, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_DC", "type", "DC_VOLTAGE", "nodes", List.of("dc_p", "0"),
                                "parameters", Map.of("voltage", 310.0)),
                        Map.of("name", "INV", "type", "AVG_INVERTER",
                                "nodes", List.of("dc_p", "0", "u_inv", "v_inv", "w_inv"),
                                "parameters", Map.of("r_on", 1e-3,
                                        "duty_signals", List.of("d_u", "d_v", "d_w"))),
                        Map.of("name", "R_U", "type", "RESISTOR", "nodes", List.of("u_inv", "u_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_V", "type", "RESISTOR", "nodes", List.of("v_inv", "v_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_W", "type", "RESISTOR", "nodes", List.of("w_inv", "w_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "M_BSH", "type", "PMSM_MOTOR", "nodes", List.of("u_m", "v_m", "w_m"),
                                "parameters", Map.of(
                                        "flux_linkage", 0.01, "friction", 1e-4, "inertia", 5e-4,
                                        "pole_pairs", 4.0, "rs", 0.5, "ld", 2e-3, "lq", 2e-3))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_DC", "type", "VOLTMETER", "node_a", "dc_p", "node_b", "0",
                                        "signal_name", "v_dc"),
                                Map.of("name", "MP_W", "type", "MOTOR_PROBE", "target_component", "M_BSH",
                                        "signal_key", "omega_m", "signal_name", "omega_fb")),
                        "script_blocks", List.of(Map.of(
                                "name", "CTRL_MCU",
                                "in_signals", List.of("v_dc", "omega_fb"),
                                "out_signals", List.of("d_u", "d_v", "d_w"),
                                "static_variables", "double sm_tick_cnt = 0.0;",
                                "code", "yOUT[0] = 0.5; yOUT[1] = 0.5; yOUT[2] = 0.5; return yOUT;"))));

        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));

        CircuitModel model = new CircuitFileParser().parse(out.toString());
        CircuitModel.ComponentData mcu = CircuitPatcher.findComponent(model, "CTRL_MCU");
        assertNotNull(mcu, "CTRL_MCU script block missing in created fixture");

        ControlBlockConfig.TaskConfig stateMachine = new ControlBlockConfig.TaskConfig(
                "state_machine_1ms", ControlBlockConfig.TRIGGER_FIXED_FREQ, 1000.0, 0.0,
                0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                "", ControlBlockConfig.PWM_VALLEY, 0.0, 1,
                "", 0, "sm_tick_cnt = sm_tick_cnt + 1.0;");
        ControlBlockConfig.TaskConfig pwmIsr = new ControlBlockConfig.TaskConfig(
                "pwm_isr", ControlBlockConfig.TRIGGER_EVERY_STEP, 0.0, 0.0,
                0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                "", ControlBlockConfig.PWM_VALLEY, 0.0, 1,
                "", 0, "// uvwToAb\nyOUT[0] = 0.5; yOUT[1] = 0.5; yOUT[2] = 0.5;");
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(), List.of(), List.of(stateMachine, pwmIsr), 0, "", false);
        mcu.setParameter(ControlBlockConfig.NAMED_PARAM_KEY, cfg.toJson());
        CircuitFileWriter.write(model, out, false, CircuitFileWriter.TokenLanguage.ENGLISH);
        return out;
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectorExposesMultiTaskBlockConfig(@TempDir Path tempDir) throws Exception {
        Path fixture = createMultiTaskPmsmCircuit(tempDir.resolve("washer_fixture.ipes"));
        Map<String, Object> info = CircuitInspector.inspect(fixture);
        List<Map<String, Object>> controls = (List<Map<String, Object>>) info.get("control_components");
        Map<String, Object> mcu = controls.stream()
                .filter(c -> "CTRL_MCU".equals(c.get("name")))
                .findFirst().orElseThrow();
        List<Map<String, Object>> tasks = (List<Map<String, Object>>) mcu.get("tasks");
        assertNotNull(tasks, "CTRL_MCU should expose decoded blockConfig tasks");
        assertEquals(2, tasks.size());
        assertEquals("state_machine_1ms", tasks.get(0).get("name"));
        assertEquals("pwm_isr", tasks.get(1).get("name"));
        for (String field : List.of("phaseOffsetSec", "triggerPin", "triggerSignal",
                "edgeMode", "threshold", "pwmPhase", "divider", "parentTask", "pipelineDelay")) {
            assertTrue(tasks.get(0).containsKey(field), "Missing inspected task field: " + field);
        }
    }

    @Test
    void setScriptCodeUpdatesNamedTaskAndRejectsBareSourceCode(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_copy.ipes"));

        // Bare source_code on multi-task block must fail fast with helpful error
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", "// dead code", "", "", null));
        assertTrue(ex.getMessage().contains("task_name"), "Unexpected error: " + ex.getMessage());

        // Named task update succeeds (including sanitized spaces/case) and round-trips through CircuitFileParser
        String updatedCode = "  // updated marker\nsm_tick_cnt = sm_tick_cnt + 1.0;  ";
        Map<String, Object> res = CircuitPatcher.setScriptCode(
                copy.toString(), "CTRL_MCU", updatedCode, "", "", "State Machine 1ms", null, null);
        assertEquals("SUCCESS", res.get("status"));

        CircuitModel parsed = new CircuitFileParser().parse(copy.toString());
        CircuitModel.ComponentData mcu = CircuitPatcher.findComponent(parsed, "CTRL_MCU");
        assertNotNull(mcu);
        ControlBlockConfig cfg = ControlBlockConfig.fromJson(
                String.valueOf(mcu.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY)));
        assertEquals(2, cfg.tasks().size());
        assertEquals("// updated marker\nsm_tick_cnt = sm_tick_cnt + 1.0;", cfg.tasks().get(0).code());
        assertTrue(cfg.tasks().get(1).code().contains("uvwToAb"));
    }

    @Test
    void setScriptCodeRejectsTaskNameWithTasksAndDuplicateNamesAndUnknownKeys(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_validation.ipes"));

        // Mutually exclusive task_name + tasks
        List<Map<String, Object>> oneTask = List.of(Map.of("name", "pwm_isr", "code", "// x"));
        IllegalArgumentException both = assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", "// y", null, null,
                        "pwm_isr", oneTask, null));
        assertTrue(both.getMessage().contains("not both"), "Unexpected error: " + both.getMessage());

        // Duplicate task names after sanitization
        List<Map<String, Object>> dupes = List.of(
                Map.of("name", "PWM ISR", "code", "// 1"),
                Map.of("name", "pwm_isr", "code", "// 2"));
        IllegalArgumentException dupEx = assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", null, null, null, null, dupes, null));
        assertTrue(dupEx.getMessage().toLowerCase().contains("duplicate"), "Unexpected error: " + dupEx.getMessage());

        // Unknown field typo rejected with allowed list
        List<Map<String, Object>> typo = List.of(
                Map.of("name", "pwm_isr", "trigger_mod", "EVERY_STEP", "code", "// x"));
        IllegalArgumentException typoEx = assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", null, null, null, null, typo, null));
        assertTrue(typoEx.getMessage().contains("trigger_mod"), "Unexpected error: " + typoEx.getMessage());
        assertTrue(typoEx.getMessage().contains("Allowed fields"), "Unexpected error: " + typoEx.getMessage());
    }

    @Test
    void setScriptCodePersistsStaticFieldsInMultiTaskMode(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_static.ipes"));

        // Standalone static_variables + static_code update on multi-task block (no source_code)
        Map<String, Object> res1 = CircuitPatcher.setScriptCode(
                copy.toString(), "CTRL_MCU", null,
                "double sm_tick_cnt = 42.0;", "double helper(double x) { return x * 2.0; }",
                null, null, null);
        assertEquals("SUCCESS", res1.get("status"));

        CircuitModel parsed1 = new CircuitFileParser().parse(copy.toString());
        CircuitModel.ComponentData mcu1 = CircuitPatcher.findComponent(parsed1, "CTRL_MCU");
        assertNotNull(mcu1);
        assertEquals("double sm_tick_cnt = 42.0;", mcu1.getParameters().get("staticVariables"));
        assertEquals("double helper(double x) { return x * 2.0; }", mcu1.getParameters().get("staticCode"));
        assertTrue(mcu1.getExtraLines().stream().noneMatch(l -> l.trim().startsWith("<staticVariables>")));

        // Updating static_variables together with task_name also persists and strips stale extraLines
        Map<String, Object> res2 = CircuitPatcher.setScriptCode(
                copy.toString(), "CTRL_MCU", "// updated",
                "double sm_tick_cnt = 99.0;", null,
                "state_machine_1ms", null, null);
        assertEquals("SUCCESS", res2.get("status"));

        CircuitModel parsed2 = new CircuitFileParser().parse(copy.toString());
        CircuitModel.ComponentData mcu2 = CircuitPatcher.findComponent(parsed2, "CTRL_MCU");
        assertNotNull(mcu2);
        assertEquals("double sm_tick_cnt = 99.0;", mcu2.getParameters().get("staticVariables"));
        assertTrue(mcu2.getExtraLines().stream().noneMatch(l -> l.trim().startsWith("<staticVariables>")));
        ControlBlockConfig cfg = ControlBlockConfig.fromJson(
                String.valueOf(mcu2.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY)));
        assertEquals("// updated", cfg.tasks().get(0).code());
    }

    @Test
    void parameterOverridesHandleQuotedAndSemanticPmsmKeys(@TempDir Path tempDir) throws Exception {
        Path fixture = createMultiTaskPmsmCircuit(tempDir.resolve("washer_overrides.ipes"));
        Map<String, Object> args = Map.of(
                "duration", 0.005,
                "dt", 1e-6,
                "data_logging_interval", 10,
                "parameter_overrides", Map.of(
                        "\"M_BSH.param14\"", 0.008,
                        "M_BSH.lock_mode", 0.0,
                        "M_BSH.load_torque", 0.5,
                        "M_BSH.theta0", 0.25));
        SimulationResult res = RunOptions.runRaw(fixture, args);
        assertTrue(res.isSuccess(), () -> "Run failed: " + res.getErrorMessage());
        assertEquals(4, res.getMetadata().get("parameterOverridesApplied"),
                () -> "Metadata: " + res.getMetadata() + ", warnings: " + res.getWarnings());
        assertNull(res.getMetadata().get("parameterOverridesUnmatched"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sweepAutoDecimatesWithWarningStripsQuotesAndRejectsBadInterval(@TempDir Path tempDir) throws Exception {
        Path fixture = createMultiTaskPmsmCircuit(tempDir.resolve("washer_sweep.ipes"));
        Map<String, Object> out = SweepRunner.runSweep(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.01,
                "dt", 1e-6,
                "max_points", 500,
                "max_parallel", 2,
                "signals", List.of("v_dc", "M_BSH.omega_m"),
                "parameters", Map.of("\"M_BSH.theta0\"", List.of(0.0, 0.25))));
        assertEquals("COMPLETED", out.get("status"));
        assertEquals(2, out.get("succeeded"));
        assertEquals(20, out.get("data_logging_interval"));
        assertEquals(List.of("M_BSH.theta0"), out.get("parameters_swept"));
        List<String> warnings = (List<String>) out.get("warnings");
        assertNotNull(warnings, "Expected auto-decimation warning");
        assertFalse(warnings.isEmpty());
        assertTrue(warnings.get(0).contains("Auto-decimated"));

        // Non-numeric explicit data_logging_interval must fail fast instead of being silently overwritten
        assertThrows(IllegalArgumentException.class, () -> SweepRunner.runSweep(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.002,
                "dt", 1e-6,
                "data_logging_interval", "abc",
                "parameters", Map.of("M_BSH.theta0", List.of(0.0)))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void partialTasksReplacementReportsRemovedAndAddedTasks(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_partial_tasks.ipes"));

        List<Map<String, Object>> partial = List.of(
                Map.of("name", "pwm_isr", "code", "  // updated pwm  "),
                Map.of("name", "diag_task", "triggerMode", "EVERY_STEP", "code", "// diag"));
        Map<String, Object> res = CircuitPatcher.setScriptCode(
                copy.toString(), "CTRL_MCU", null, null, null, null, partial, null);
        assertEquals("SUCCESS", res.get("status"));
        assertEquals(2, res.get("tasks_updated"));
        assertEquals(List.of("diag_task"), res.get("tasks_added"));
        assertEquals(List.of("state_machine_1ms"), res.get("tasks_removed"));

        CircuitModel parsed = new CircuitFileParser().parse(copy.toString());
        CircuitModel.ComponentData mcu = CircuitPatcher.findComponent(parsed, "CTRL_MCU");
        ControlBlockConfig cfg = ControlBlockConfig.fromJson(
                String.valueOf(mcu.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY)));
        assertEquals("// updated pwm", cfg.tasks().get(0).code());
    }

    @Test
    void nonNumericTaskFieldThrowsIllegalArgumentException(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_bad_num.ipes"));

        List<Map<String, Object>> bad = List.of(
                Map.of("name", "state_machine_1ms", "freqHz", "abc", "code", "// x"));
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", null, null, null, null, bad, null));
    }

    @Test
    void setScriptCodeRejectsEmptyCallOnLegacySingleTaskBlock() {
        CircuitModel.ComponentData block = new CircuitModel.ComponentData(1016, "CTRL_LEGACY", 0, 0, 503);
        block.setParameter("sourceCode", "yOUT[0] = 1.0; return yOUT;");
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.applyScriptUpdate(block, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.applyScriptUpdate(block, "", "", "", "", List.of()));
        assertEquals("yOUT[0] = 1.0; return yOUT;", block.getParameters().get("sourceCode"));

        // Updating only static_variables must not wipe sourceCode
        CircuitPatcher.applyScriptUpdate(block, null, "double k = 2.0;", null, null, null);
        assertEquals("yOUT[0] = 1.0; return yOUT;", block.getParameters().get("sourceCode"));
        assertEquals("double k = 2.0;", block.getParameters().get("staticVariables"));
    }

    @Test
    void validateTaskListRejectsNonMapElements() {
        assertNull(CircuitPatcher.validateTaskList(null));
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.validateTaskList("not_a_list"));
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.validateTaskList(List.of("not_a_map")));
    }

    @Test
    void stripSurroundingQuotesPreservesNull() {
        assertNull(RunOptions.stripSurroundingQuotes(null));
        assertEquals("M_BSH.param14", RunOptions.stripSurroundingQuotes("\"M_BSH.param14\""));
    }

    @Test
    void luSolveVectorRejectsAliasedArrays() {
        gecko.core.math.Matrix m = gecko.core.math.Matrix.identity(2, 2);
        double[] v = {1.0, 2.0};
        assertThrows(IllegalArgumentException.class, () -> m.solveVector(v, v));
    }

    @Test
    void buildTaskConfigRoundsIntFieldsAndRejectsNonStringEnums(@TempDir Path tempDir) throws Exception {
        Path copy = createMultiTaskPmsmCircuit(tempDir.resolve("washer_round_and_enum.ipes"));

        List<Map<String, Object>> badEnum = List.of(
                Map.of("name", "pwm_isr", "triggerMode", 123, "code", "// x"));
        assertThrows(IllegalArgumentException.class, () ->
                CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", null, null, null, null, badEnum, null));

        List<Map<String, Object>> rounded = List.of(
                Map.of("name", "pwm_isr", "triggerPin", 1.6, "divider", 2.7, "pipelineDelay", 3.6, "code", "// r"));
        CircuitPatcher.setScriptCode(copy.toString(), "CTRL_MCU", null, null, null, null, rounded, null);

        CircuitModel parsed = new CircuitFileParser().parse(copy.toString());
        CircuitModel.ComponentData mcu = CircuitPatcher.findComponent(parsed, "CTRL_MCU");
        ControlBlockConfig cfg = ControlBlockConfig.fromJson(
                String.valueOf(mcu.getParameters().get(ControlBlockConfig.NAMED_PARAM_KEY)));
        ControlBlockConfig.TaskConfig t = cfg.tasks().get(0);
        assertEquals(2, t.triggerPin());
        assertEquals(3, t.divider());
        assertEquals(4, t.pipelineDelay());
    }
}
