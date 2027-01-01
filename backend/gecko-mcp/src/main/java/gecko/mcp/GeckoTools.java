package gecko.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The GeckoCIRCUITS tool surface. The original ten tools were ported 1:1 from
 * the Python server; the registry has since grown to sixteen with full
 * simulation-config exposure (RunOptions), SVG export, and signal discovery.
 * Handlers return plain Maps/Lists; the MCP layer serializes them to JSON.
 */
final class GeckoTools {

    /** Multi-content MCP tool result pairing JSON metadata with an inline image (e.g. PNG). */
    record RichToolResult(Map<String, Object> metadata, String base64Data, String mimeType) {
    }

    /** One MCP tool: name, description, JSON schema, and the handler. */
    record ToolSpec(String name, String description, Map<String, Object> inputSchema,
                    ToolHandler handler) {

        /** Handlers may throw; the MCP layer converts that to an error result. */
        interface ToolHandler {
            Object apply(Map<String, Object> args) throws Exception;
        }
    }

    private GeckoTools() {
    }

    static List<ToolSpec> all() {
        return List.of(
                serverStatus(), catalog(), createCircuit(), validateCircuit(), measureMetrics(),
                setupPfc(), setupLlc(), inspectCircuit(),
                patchComponent(), setScriptCode(), simulate(), getWaveforms(), tunePfc(),
                listSignals(), exportSchematicSvg(), serverReload(),
                liveListCircuits(), liveEdit(),
                applyEdits(), importSpice(),
                renderSchematicPng(), plotWaveformsPng(), exportReport(),
                sweep(), runTestSuite(), verifySimulation(), fftAnalysis(), bodeSweep(), checkSpecs());
    }

    // ---------- schemas ----------

    private static Map<String, Object> objectSchema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (required != null && !required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    private static Map<String, Object> str(String description) {
        return Map.of("type", "string", "description", description);
    }

    private static Map<String, Object> num(String description) {
        return Map.of("type", "number", "description", description);
    }

    private static Map<String, Object> anyOfSchema(String description, Map<String, Object> variant1, Map<String, Object> variant2) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("description", description);
        s.put("anyOf", List.of(variant1, variant2));
        return s;
    }

    private static Map<String, Object> bool(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    private static Map<String, Object> arrayOf(String description, String itemType) {
        return Map.of("type", "array", "description", description,
                "items", Map.of("type", itemType));
    }

    private static Map<String, Object> objectOf(String description, Map<String, Object> properties) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "object");
        map.put("description", description);
        if (properties != null) {
            map.put("properties", properties);
        }
        return map;
    }

    @SafeVarargs
    private static Map<String, Object> properties(Map<String, Object>... entries) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Map<String, Object> entry : entries) {
            properties.putAll(entry);
        }
        return properties;
    }

    // ---------- tools ----------

    private static ToolSpec serverStatus() {
        return new ToolSpec("gecko_server_status",
                "Check GeckoCIRCUITS simulation engine and Java environment status. "
                        + "Returns detected Java version, workspace root, and engine capabilities.",
                objectSchema(properties(), null),
                args -> {
                    Map<String, Object> status = new LinkedHashMap<>();
                    status.put("status", "READY");
                    String implVer = GeckoTools.class.getPackage() != null
                            ? GeckoTools.class.getPackage().getImplementationVersion() : null;
                    status.put("server_version", implVer != null && !implVer.isBlank() ? implVer : "2.0.0-mcp");
                    status.put("tool_count", all().size());
                    String sourceJarProp = System.getProperty("gecko.mcp.sourceJar");
                    if (sourceJarProp != null && !sourceJarProp.isBlank()) {
                        status.put("source_jar", sourceJarProp);
                    }
                    try {
                        var cs = GeckoTools.class.getProtectionDomain().getCodeSource();
                        if (cs != null && cs.getLocation() != null) {
                            Path jarPath = Path.of(cs.getLocation().toURI());
                            status.put("jar_path", jarPath.toString());
                            if (Files.isRegularFile(jarPath)) {
                                status.put("jar_last_modified",
                                        Files.getLastModifiedTime(jarPath).toInstant().toString());
                            }
                        }
                    } catch (Exception ignored) {
                        // Metadata is best-effort only
                    }
                    status.put("platform", System.getProperty("os.name"));
                    status.put("java_version", System.getProperty("java.version"));
                    status.put("java_feature_version", Runtime.version().feature());
                    status.put("java_home", System.getProperty("java.home"));
                    status.put("standalone_cli_commands", List.of(
                            "suite", "call", "inspect", "validate", "signals", "tools", "version", "help", "mcp"));
                    status.put("workspace_root", IpesSupport.workspaceRoot().toString());
                    status.put("engine", "in-process headless engine (gecko-simulation-core)");
                    status.put("catalog_component_count", ComponentCatalog.all().size());
                    status.put("capabilities", List.of(
                            "headless_simulation", "microcontroller_script_blocks",
                            "native_control_blocks", "power_metrics",
                            "fast_waveform_analysis", "parameter_overrides",
                            "matrix_solver_selection", "adaptive_step_size", "pwm_event_stepping",
                            "shockley_newton_raphson_diodes",
                            "electro_thermal_feedback", "magnetic_reluctance_networks",
                            "loss_calculation", "closed_loop_tuning",
                            "live_gui_bridge", "atomic_batch_edits", "spice_import",
                            "png_visual_feedback", "parallel_sweeps", "numerical_verification",
                            "fft_harmonics", "bode_sweep", "spec_checking", "html_reports"));
                    return status;
                });
    }

    private static ToolSpec catalog() {
        return new ToolSpec("gecko_catalog",
                "Get the complete, authoritative catalog of all GeckoCIRCUITS components across power, control, "
                        + "thermal, and magnetic domains with terminal pinouts, typed parameter definitions, units, "
                        + "defaults, and .ipes slot mappings. Supports optional 'domain' filter (power, control, thermal, special) "
                        + "and optional 'component' lookup with full pinout, parameters, aliases, and usage example.",
                objectSchema(properties(
                        Map.of("domain", str("Optional domain filter: 'power', 'control', 'thermal', or 'special'")),
                        Map.of("component", str("Optional component name or alias to inspect in detail (e.g. 'MOSFET', 'OPAMP', 'MUL', 'PI', 'GND')"))
                ), null),
                args -> {
                    String domain = (String) args.get("domain");
                    String comp = (String) args.get("component");
                    return ComponentCatalog.toCatalogJson(domain, comp);
                });
    }

    private static ToolSpec createCircuit() {
        return new ToolSpec("gecko_create_circuit",
                "Synthesize a new GeckoCIRCUITS (.ipes) model across power, control, thermal, and magnetic domains. "
                        + "Supports N-terminal components, mutual inductor coupling (coupled_inductors, "
                        + "auto-upgrading to LK_LKOP2), nonlinear saturating inductors (saturation_table), declarative "
                        + "electro-thermal networks (Foster & Cauer RC chains via thermal_networks), and direct "
                        + "thermal_components. Call gecko_catalog for exact pinouts, parameter names, and "
                        + "headless_executable flags. See gecko://reference/workflow and gecko://reference/script-blocks "
                        + "for copy-paste cookbooks. Automatically computes collision-free 2D schematic layouts, "
                        + "routes wires, wires probes/gates, and normalizes MNA companion parameter slots.",
                objectSchema(properties(
                        Map.of("output_path", str("Output .ipes path relative to workspace (e.g. resources/projects/my_circuit.ipes)")),
                        Map.of("simulation", objectOf("Simulation parameters", properties(
                                Map.of("duration", num("Simulation duration in seconds (default 0.05)")),
                                Map.of("dt", num("Simulation timestep in seconds (default 1e-6; use <= 1/(500*f_sw) for digital PWM)")),
                                Map.of("solver", num("Solver algorithm: 0=Backward Euler (BE), 1=Trapezoidal (TRZ), 2=Gear-Shichman (GS)"))
                        ))),
                        Map.of("components", arrayOf("Power components: {name, type, nodes: [pin0, pin1, ...], parameters?: {...}, saturation_table?: [[I0, L0], ...]}. Check gecko_catalog for valid types, pin order, and parameters.", "object")),
                        Map.of("coupled_inductors", arrayOf("Mutual inductances: {inductors: ['L1', 'L2'], k: 0.99}. Coupling k is always positive (0 < k <= 1); nodes[0] of each inductor is its dotted polarity pin.", "object")),
                        Map.of("thermal_components", arrayOf("Direct thermal components: {name, type: 'TH_RTH'|'TH_CTH'|'TH_FLOW'|'TH_TEMP'|'TH_AMBIENT'|'TH_PvCHIP'|'TH_GLOBAL_TERMINAL', nodes, parameters}", "object")),
                        Map.of("thermal_networks", arrayOf("Declarative Foster/Cauer RC chains: {target_switch, model_type?: 'foster'|'cauer', r_th: [...], c_th: [...], ambient_temperature?: 25.0, junction_node?: 'Tj_<sw>'}", "object")),
                        Map.of("control", objectOf("Control domain definitions (probes, native blocks, wires, parameterized blocks, script blocks, gates)", properties(
                                Map.of("probes", arrayOf("Measurement probes: {name, type: 'VOLTMETER'|'AMMETER', target_component? | (node_a, node_b?) | nodes?: [a, b], signal_name}", "object")),
                                Map.of("blocks", arrayOf("Native control blocks: {name, type: 'CONSTANT'|'PI'|'GAIN'|'COMPARATOR'|'SIGNAL_SOURCE'|'LIMIT'|'PT1'|..., parameters?: {...}, in_signals?: [...], output_label?: '...', x?: int, y?: int}. Use either in_signals/output_label (label wiring, zero crossings) or control.wires (collision-free auto-routed).", "object")),
                                Map.of("wires", arrayOf("Control wires chaining native blocks/probes: {from: '<blockOrProbe>', to: '<block>', to_input?: 0}", "object")),
                                Map.of("parameterized_blocks", arrayOf("Pre-verified generators: SPWM_GENERATOR (carrier_frequency, grid_frequency, modulation_index, dead_time, three_phase, switches, in_signals, out_signals), PI_CONTROLLER (kp, ki|ti, limit_min, limit_max, anti_windup, in_signals: [ref, fb], out_signals), DEADTIME_GENERATOR (dead_time, in_signal, out_signals: [g_hi, g_lo], switches: [Q_hi, Q_lo])", "object")),
                                Map.of("script_blocks", arrayOf("DSP/Java script blocks: {name, in_signals: [...], out_signals: [...], static_variables?: 'double state = 0.0;', code: '... yOUT[0] = ...; return yOUT;'}. Variables: t, dt, PI, xIN[], yOUT[]. See gecko://reference/script-blocks.", "object")),
                                Map.of("gates", arrayOf("Gate drivers coupling control signals to switches: {name, target_switch, in_signal, x?: int, y?: int}", "object"))
                        )))),
                        List.of("output_path", "components")),
                args -> CircuitBuilder.create(args));
    }

    private static ToolSpec validateCircuit() {
        return new ToolSpec("gecko_validate_circuit",
                "Design Rule Checker (DRC), static circuit linter, and real compilation check. "
                        + "level 'lint' checks ground reference, floating nodes, short circuits, dangling "
                        + "probes/gates and script syntax; level 'compile' (default) additionally parses the "
                        + "file with the engine parser, builds the MNA netlist and CONTROL graph, and runs a "
                        + "two-step test solve to catch singular matrices before any real simulation.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file to validate")),
                        Map.of("content", str("Optional raw .ipes content string to validate without reading from disk")),
                        Map.of("level", str("lint | compile (default compile)"))),
                        null),
                args -> {
                    String level = str_(args, "level", "compile");
                    String content = strOrNull(args, "content");
                    if (content != null && !content.isBlank()) {
                        Path tempFile = Files.createTempFile("gecko-mcp-validate-", ".ipes");
                        try {
                            IpesSupport.writeIpesText(tempFile, content, false);
                            return CircuitValidator.validate(tempFile, level);
                        } finally {
                            Files.deleteIfExists(tempFile);
                        }
                    }
                    String pathStr = str_(args, "circuit_path", null);
                    if (pathStr == null || pathStr.isBlank()) {
                        throw new IllegalArgumentException("Either circuit_path or content must be provided");
                    }
                    Path path = IpesSupport.resolve(pathStr);
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    return CircuitValidator.validate(path, level);
                });
    }

    private static ToolSpec measureMetrics() {
        return new ToolSpec("gecko_measure_metrics",
                "Compute comprehensive multi-domain figures of merit across electrical, thermal, magnetic, "
                        + "and mechanical domains (RMS, ripple %, active power, power factor, efficiency, "
                        + "junction temperatures, core flux/Steinmetz losses, motor speed/torque/settling) "
                        + "directly on simulation results without streaming massive raw time-series over stdio.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("duration", num("Simulation duration (s); default: circuit tDURATION (fallback 20e-3)")),
                        Map.of("dt", num("Time step (s); default: circuit dt (fallback 1e-6)")),
                        Map.of("start_time", num("Start time for steady-state analysis window (s); default last 50%")),
                        Map.of("end_time", num("Optional end time for steady-state analysis window (s)")),
                        Map.of("signals", arrayOf("Optional list of specific probe signal names to calculate statistics for", "string")),
                        Map.of("v_in_signal", str("Input voltage probe signal name (e.g. uIN, v_grid)")),
                        Map.of("i_in_signal", str("Input current probe signal name (e.g. iIN, i_grid)")),
                        Map.of("v_out_signal", str("Output voltage probe signal name (e.g. uOUT, v_dc)")),
                        Map.of("i_out_signal", str("Output load current probe signal name (e.g. iOUT, i_load)")),
                        Map.of("is_three_phase", bool("Set true if input is 3-phase AC; scales 1-phase reference power by 3")),
                        Map.of("thermal_signals", arrayOf("Optional thermal junction temperature signal names (e.g. Tj_IGBT, T_sink)", "string")),
                        Map.of("ambient_temperature", num("Ambient reference temperature in degC for delta T calculation; default 25.0")),
                        Map.of("flux_signals", arrayOf("Optional magnetic flux signal names (e.g. Phi_Core, B_probe)", "string")),
                        Map.of("i_inductor_signals", arrayOf("Optional inductor current signal names for magnetic stress analysis (e.g. i_L1, i_boost)", "string")),
                        Map.of("core_area_m2", num("Magnetic core cross-sectional area A_e (m^2) for flux density B calculation")),
                        Map.of("core_volume_m3", num("Magnetic core effective volume V_e (m^3) for total core loss calculation")),
                        Map.of("i_sat", num("Inductor core saturation current I_sat (A) for saturation margin calculation")),
                        Map.of("inductance", num("Inductance value L (H) for stored inductive energy calculation")),
                        Map.of("steinmetz_k", num("Steinmetz core loss coefficient k")),
                        Map.of("steinmetz_alpha", num("Steinmetz frequency exponent alpha")),
                        Map.of("steinmetz_beta", num("Steinmetz flux density exponent beta")),
                        Map.of("frequency", num("Operating/switching frequency (Hz) for Steinmetz core loss density calculation")),
                        Map.of("speed_signals", arrayOf("Optional mechanical rotor speed signal names (e.g. omega, w_rotor, rpm)", "string")),
                        Map.of("torque_signals", arrayOf("Optional mechanical torque signal names (e.g. T_mech, T_e, torque)", "string")),
                        Map.of("target_speed", num("Target reference speed in rad/s for settling time (2% band) and speed tracking error %")),
                        runOptionsSchemaProperties()),
                        List.of("circuit_path")),
                args -> {
                    Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    var raw = RunOptions.runRaw(path, args);
                    if (!raw.isSuccess()) {
                        throw new IllegalStateException("Simulation failed: " + raw.getErrorMessage());
                    }
                    SimulationService.ParsedCsv csv = SimulationService.fromSimulationResult(raw);
                    Map<String, Object> metrics = new LinkedHashMap<>(PowerMetricsCalculator.calculate(csv, args));
                    if (!raw.getWarnings().isEmpty()) {
                        metrics.put("warnings", List.copyOf(raw.getWarnings()));
                    }
                    return metrics;
                });
    }

    private static ToolSpec setupPfc() {
        return new ToolSpec("gecko_setup_pfc_project",
                "Setup an authentic Active Interleaved PFC Converter project (.ipes file) for "
                        + "GeckoCIRCUITS with mains rectifier, 2-phase interleaved boost, dynamic load "
                        + "step, and a microcontroller script block (PI loop + interleaved PWM).",
                objectSchema(properties(
                        Map.of("output_path", str("Output .ipes path (relative to workspace)")),
                        Map.of("target_voltage", num("DC target voltage (V)")),
                        Map.of("v_rms", num("Grid RMS voltage (V)")),
                        Map.of("f_grid", num("Grid frequency (Hz)")),
                        Map.of("f_sw", num("Switching frequency (Hz)")),
                        Map.of("inductance", num("Boost inductance per phase (H)")),
                        Map.of("capacitance", num("DC bus capacitance (F)")),
                        Map.of("r_load_base", num("Base load resistance (Ohm)")),
                        Map.of("r_load_step", num("Stepped load resistance (Ohm)")),
                        Map.of("t_step", num("Load step time (s)")),
                        Map.of("duration", num("Simulation duration (s)")),
                        Map.of("dt", num("Simulation time step (s)"))), null),
                args -> PfcProject.setup(
                        str_(args, "output_path", "resources/projects/interleaved_pfc_50v.ipes"),
                        new PfcProject.Params(
                                num_(args, "target_voltage", 50.0),
                                num_(args, "v_rms", 24.0),
                                num_(args, "f_grid", 50.0),
                                num_(args, "f_sw", 20000.0),
                                num_(args, "inductance", 0.0008),
                                num_(args, "capacitance", 0.0068),
                                num_(args, "r_load_base", 25.0),
                                num_(args, "r_load_step", 25.0),
                                num_(args, "t_step", 0.05),
                                num_(args, "duration", 0.10),
                                num_(args, "dt", 1e-6))));
    }

    private static ToolSpec setupLlc() {
        return new ToolSpec("gecko_setup_llc_project",
                "Setup an authentic Half-Bridge LLC Resonant Converter project (.ipes file), "
                        + "scalable from 0 to 10 kW (400 V DC input), with ZVS snubber, resonant tank "
                        + "analytics (f0, Z0, Q, k), and a microcontroller PWM script block with dead time.",
                objectSchema(properties(
                        Map.of("output_path", str("Output .ipes path (relative to workspace)")),
                        Map.of("v_in", num("DC input voltage (V)")),
                        Map.of("v_out", num("Output voltage (V)")),
                        Map.of("p_out", num("Output power (W)")),
                        Map.of("f_sw", num("Switching frequency (Hz)")),
                        Map.of("l_r", num("Resonant inductance (H)")),
                        Map.of("c_r", num("Resonant capacitance (F)")),
                        Map.of("l_m", num("Magnetizing inductance (H)")),
                        Map.of("t_dead", num("Gate dead time (s)")),
                        Map.of("r_load", num("Load resistance (Ohm); default derived from v_out/p_out")),
                        Map.of("c_out", num("Output capacitance (F); default by power class")),
                        Map.of("r_on", num("Switch ON-state resistance (Ohm); default 2e-3")),
                        Map.of("c_oss", num("MOSFET output capacitance for the ZVS snubber (F); default 1.5e-9")),
                        Map.of("duration", num("Simulation duration (s)")),
                        Map.of("dt", num("Simulation time step (s)"))), null),
                args -> LlcProject.setup(
                        str_(args, "output_path", "resources/projects/llc_resonant_400v_24v.ipes"),
                        new LlcProject.Params(
                                num_(args, "v_in", 400.0),
                                num_(args, "v_out", 200.0),
                                num_(args, "p_out", 10000.0),
                                num_(args, "f_sw", 100000.0),
                                num_(args, "l_r", 2.2e-6),
                                num_(args, "c_r", 1.15e-6),
                                num_(args, "l_m", 1.1e-5),
                                num_(args, "t_dead", 1.8e-7),
                                args.get("r_load") instanceof Number n ? (Double) n.doubleValue() : null,
                                args.get("c_out") instanceof Number n2 ? (Double) n2.doubleValue() : null,
                                num_(args, "duration", 0.0003),
                                num_(args, "dt", 2e-8),
                                num_(args, "r_on", 0.002),
                                num_(args, "c_oss", 1.5e-9))));
    }

    private static ToolSpec inspectCircuit() {
        return new ToolSpec("gecko_inspect_circuit",
                "Inspect a GeckoCIRCUITS .ipes circuit file. Returns simulation parameters, power "
                        + "components, control blocks, script code, and signals.",
                objectSchema(properties(Map.of("circuit_path", str("Path to the .ipes file"))),
                        List.of("circuit_path")),
                args -> {
                    Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    return CircuitInspector.inspect(path);
                });
    }

    private static ToolSpec patchComponent() {
        return new ToolSpec("gecko_patch_component",
                "Patch parameters of a specific component in a .ipes circuit file. Example: "
                        + "{\"param0\": 25.0} to set resistance of R.1 to 25 Ohms.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("component_name", str("Component name, e.g. R.1")),
                        Map.of("parameters", Map.of("type", "object",
                                "description", "Parameter updates, e.g. {\"param0\": 25.0}")),
                        Map.of("output_path", str("Optional output path; default overwrites input"))),
                        List.of("circuit_path", "component_name", "parameters")),
                args -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> parameters = (Map<String, Object>) args.get("parameters");
                    return CircuitPatcher.patchComponent(
                            str_(args, "circuit_path", null),
                            str_(args, "component_name", null),
                            parameters != null ? parameters : Map.of(),
                            strOrNull(args, "output_path"));
                });
    }

    private static ToolSpec setScriptCode() {
        return new ToolSpec("gecko_set_script_code",
                "Update microcontroller source code and state variables in a CTRL_SCRIPT or "
                        + "JAVA_FUNCTION block. Supports multi-task blockConfig via 'task_name' or 'tasks'.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("block_name", str("Script block name, e.g. CTRL_MCU")),
                        Map.of("source_code", str("New script source code (or code for 'task_name')")),
                        Map.of("static_variables", str("New static variables code")),
                        Map.of("static_code", str("New static initialization code")),
                        Map.of("task_name", str("Optional task name to update inside a multi-task blockConfig")),
                        Map.of("tasks", arrayOf("Optional full task list replacement for multi-task blockConfig: [{name, triggerMode, freqHz, pwmBlock, pwmEvent, code}]", "object")),
                        Map.of("output_path", str("Optional output path; default overwrites input"))),
                        List.of("circuit_path", "block_name")),
                args -> {
                    List<Map<String, Object>> tasks = CircuitPatcher.validateTaskList(args.get("tasks"));
                    return CircuitPatcher.setScriptCode(
                            str_(args, "circuit_path", null),
                            str_(args, "block_name", null),
                            strOrNull(args, "source_code"),
                            strOrNull(args, "static_variables"),
                            strOrNull(args, "static_code"),
                            strOrNull(args, "task_name"),
                            tasks,
                            strOrNull(args, "output_path"));
                });
    }

    private static ToolSpec simulate() {
        return new ToolSpec("gecko_simulate",
                "Run headless simulation of a GeckoCIRCUITS .ipes circuit file. Returns status, "
                        + "step count, signal names, execution time, engine metadata (solver, matrix "
                        + "solver, loss totals, max junction temperature, peak flux) and warnings. "
                        + "Supports the full simulation surface: explicit signals, parameter "
                        + "overrides (dotted paths '<component>.<param>'), matrix solver selection, "
                        + "adaptive step size, semiconductor modeling, and per-run electro-thermal "
                        + "(thermal) and magnetic (magnetic) domain configuration. Note: P_loss_*/P_cond_* "
                        + "reflect piecewise-linear conduction losses (r_on, u_forward); P_sw_* uses a generic default "
                        + "switching-energy preset unless custom device loss models are configured — use P_cond_* and "
                        + "steady-state P_out / P_in for conduction-accurate efficiency.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("duration", num("Simulation duration (s); default: circuit tDURATION (fallback 20e-3)")),
                        Map.of("dt", num("Time step (s); default: circuit dt (fallback 1e-6)")),
                        Map.of("solver", str("Solver: be | trz | gs (default be)")),
                        Map.of("signals", arrayOf("Signal names to record; default auto-resolved", "string")),
                        Map.of("record_start_time", num("Optional start time (s) for waveform recording; skips logging earlier transients")),
                        Map.of("parameter_overrides", objectOf("Parameter overrides applied before the run, "
                                + "keyed '<component>.<param>': {\"R.load.resistance\": 4.0}", null)),
                        Map.of("matrix_solver", str("Linear solver: auto (default) | dense | sparse")),
                        Map.of("matrix_a_deadband", num("Optional relative parameter deadband in [0, 1) (default 0.0) before invalidating Matrix A / LU cache for slow drift")),
                        Map.of("early_stop", anyOfSchema("Optional early-stop condition or array of conditions: {signal, operator: ge|le|abs_ge|abs_le|within_band, threshold|target, tolerance?, hold_duration?, min_time?, label?}",
                                Map.of("type", "object"), Map.of("type", "array", "items", Map.of("type", "object")))),
                        Map.of("adaptive", objectOf("Adaptive step size control: "
                                + "{enabled, mode?: lte|pwm_event, pwm_event?, relative_tolerance, min_step|dt_min, max_step|dt_max}", null)),
                        Map.of("semiconductor_model", str("classic_pwl (default) | shockley_nr")),
                        Map.of("switching_losses", objectOf("Per-device scaled switching losses: "
                                + "{\"enabled\": false} to disable P_sw_*, or "
                                + "{\"Q1\": {e_on_j, e_off_j, i_ref, v_ref, temp_coeff}, \"*\": {...}} "
                                + "(defaults to 0 W / \"unconfigured\" when omitted)", null)),
                        Map.of("data_logging_interval", num("Log every Nth step (default 1)")),
                        Map.of("blowup_max_magnitude", num("Optional signal magnitude threshold for NUMERICAL_BLOWUP warnings (default 1e6)")),
                        Map.of("blowup_max_loss_w", num("Optional average loss power threshold in W for NUMERICAL_BLOWUP warnings (default 1e6)")),
                        Map.of("thermal", objectOf("Electro-thermal domain: {ambient_temperature, couplings: "
                                + "[{device, kind: resistor|diode, model: {kind: foster|cauer, r_th: [], tau: [] or c_th: []}, "
                                + "temperature_coefficient | forward_voltage_slope}]}; logs Tj_<device> channels", null)),
                        Map.of("magnetic", objectOf("Magnetic reluctance domain: {networks: [{windings: "
                                + "[{name, turns, node_a, node_b}], branches: [{name, node_a, node_b, "
                                + "reluctance | air_gap | core | nonlinear}]}]}; windings bind by name to "
                                + "LK_L inductors; logs Phi_<winding> channels", null))),
                        List.of("circuit_path")),
                args -> {
                    Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    RunOptions.RunResult run = RunOptions.run(path, args);
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("status", "COMPLETED");
                    result.put("total_steps", run.totalSteps());
                    result.put("signal_names", run.signalNames());
                    result.put("execution_time_ms", run.executionTimeMs());
                    result.put("metadata", run.metadata());
                    result.put("warnings", run.warnings());
                    return result;
                });
    }

    /** Schema fragment shared by the waveform/metrics tool family. */
    private static Map<String, Object> runOptionsSchemaProperties() {
        return properties(
                Map.of("signals", arrayOf("Signal names to record; default auto-resolved", "string")),
                Map.of("record_start_time", num("Optional start time (s) for waveform recording; skips logging earlier transients")),
                Map.of("parameter_overrides", objectOf("Parameter overrides applied before the run, "
                        + "keyed '<component>.<param>': {\"R.load.resistance\": 4.0}", null)),
                Map.of("matrix_solver", str("Linear solver: auto (default) | dense | sparse")),
                Map.of("matrix_a_deadband", num("Optional relative parameter deadband in [0, 1) (default 0.0) before invalidating Matrix A / LU cache for slow thermal/magnetic/machine drift")),
                Map.of("early_stop", anyOfSchema("Optional early-stop condition or array of conditions: {signal, operator: ge|le|abs_ge|abs_le|within_band, threshold|target, tolerance?, hold_duration?, min_time?, label?}",
                        Map.of("type", "object"), Map.of("type", "array", "items", Map.of("type", "object")))),
                Map.of("adaptive", objectOf("Adaptive step size control: "
                        + "{enabled, mode?: lte|pwm_event, pwm_event?, relative_tolerance, min_step|dt_min, max_step|dt_max}", null)),
                Map.of("semiconductor_model", str("classic_pwl (default) | shockley_nr")),
                Map.of("blowup_max_magnitude", num("Optional signal magnitude threshold for NUMERICAL_BLOWUP warnings (default 1e6)")),
                Map.of("blowup_max_loss_w", num("Optional average loss power threshold in W for NUMERICAL_BLOWUP warnings (default 1e6)")),
                Map.of("switching_losses", objectOf("Per-device scaled switching losses (see gecko_simulate)", null)),
                Map.of("thermal", objectOf("Electro-thermal domain configuration (see gecko_simulate)", null)),
                Map.of("magnetic", objectOf("Magnetic reluctance domain configuration (see gecko_simulate)", null)));
    }

    private static ToolSpec listSignals() {
        return new ToolSpec("gecko_list_signals",
                "List all recordable signal channels of a circuit without running it: probe outputs, "
                        + "labeled control taps, node labels, semiconductor loss channels, and the "
                        + "Tj_*/Phi_* channels implied by the optional thermal/magnetic configuration.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("thermal", objectOf("Optional electro-thermal configuration (see gecko_simulate)", null)),
                        Map.of("magnetic", objectOf("Optional magnetic configuration (see gecko_simulate)", null))),
                        List.of("circuit_path")),
                args -> {
                    Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    return RunOptions.listSignals(path, args);
                });
    }

    private static ToolSpec getWaveforms() {
        return new ToolSpec("gecko_get_waveforms",
                "Run simulation and retrieve time-series waveforms along with per-signal window "
                        + "statistics (min/max/mean/RMS/peak-to-peak) and key power electronics "
                        + "metrics: steady-state DC voltage, ripple, and power factor. "
                        + "Optional topology heuristics (PFC dynamic load-step windows and LLC ZVS "
                        + "detection) are opt-in via 'topology' ('pfc'|'llc') or "
                        + "'include_topology_heuristics': true in parameter_overrides. Accepts the "
                        + "full run option surface (signals, parameter overrides, matrix solver, "
                        + "adaptive stepping, thermal/magnetic domains).",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("duration", num("Simulation duration (s); default: circuit tDURATION (fallback 20e-3)")),
                        Map.of("dt", num("Time step (s); default: circuit dt (fallback 1e-6)")),
                        Map.of("start_time", num("Optional analysis start time (s); slices returned waveforms, statistics, and steady-state metrics to t >= start_time")),
                        Map.of("end_time", num("Optional analysis end time (s); slices returned waveforms, statistics, and steady-state metrics to t <= end_time")),
                        Map.of("max_points", num("Downsampling target (default 2000)")),
                        runOptionsSchemaProperties()),
                        List.of("circuit_path")),
                args -> {
                    Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(path)) {
                        throw new IllegalArgumentException("Circuit file not found: " + path);
                    }
                    List<String> signals = null;
                    if (args.get("signals") instanceof List<?> list) {
                        signals = list.stream().map(String::valueOf).toList();
                    }
                    int maxPoints = (int) num_(args, "max_points", 2000);
                    double startTime = num_(args, "start_time", Double.NaN);
                    double endTime = num_(args, "end_time", Double.NaN);
                    Map<String, Object> overrides = args.get("parameter_overrides") instanceof Map<?, ?>
                            ? castMap(args.get("parameter_overrides")) : Map.of();
                    var raw = RunOptions.runRaw(path, args);
                    if (!raw.isSuccess()) {
                        throw new IllegalStateException("Simulation failed: " + raw.getErrorMessage());
                    }
                    SimulationService.ParsedCsv csv = SimulationService.fromSimulationResult(raw);
                    Map<String, Object> analysis = new LinkedHashMap<>(
                            WaveformAnalysis.analyse(csv, safeRead(path), signals, maxPoints, startTime, endTime, overrides));
                    if (!raw.getWarnings().isEmpty()) {
                        analysis.put("warnings", List.copyOf(raw.getWarnings()));
                    }
                    return analysis;
                });
    }

    private static ToolSpec tunePfc() {
        return new ToolSpec("gecko_tune_pfc",
                "Evaluate a single PFC operating point: simulates the circuit (optionally with "
                        + "the given Kp/Ki gains patched into the controller for this run only), checks "
                        + "DC regulation against target_voltage, analyzes ripple, and returns a tuning "
                        + "evaluation report. For gain sweeps use parameter_overrides with gecko_simulate.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the .ipes file")),
                        Map.of("target_voltage", num("Target DC voltage (V); default 50")),
                        Map.of("kp", num("Proportional gain (analysis hint)")),
                        Map.of("ki", num("Integral gain (analysis hint)")),
                        Map.of("simulation_time", num("Simulation duration (s); default 0.1")),
                        Map.of("dt", num("Time step (s); default 1e-6"))),
                        List.of("circuit_path")),
                args -> {
                    double target = num_(args, "target_voltage", 50.0);
                    Map<String, Object> waveforms = getWaveformsResult(args);
                    Map<String, Object> metrics = castMap(waveforms.get("metrics"));
                    Map<String, Object> vout = castMap(metrics.get("output_voltage"));
                    Map<String, Object> grid = castMap(metrics.get("ac_grid"));

                    double actualV = asDouble(vout.get("steady_state_dc_volts"));
                    double vErr = actualV - target;
                    double ripple = asDouble(vout.get("ripple_peak_to_peak_volts"));
                    Object pfObj = grid.get("power_factor");
                    Double pf = pfObj instanceof Number n ? n.doubleValue() : null;

                    List<String> recommendation = new java.util.ArrayList<>();
                    if (Math.abs(vErr) > 1.0) {
                        recommendation.add(vErr < 0
                                ? String.format(Locale.ROOT,
                                "Output is %.1fV below target %.1fV: increase Ki or current reference limit.",
                                Math.abs(vErr), target)
                                : String.format(Locale.ROOT,
                                "Output is %.1fV above target %.1fV: decrease duty ceiling or increase load.",
                                vErr, target));
                    } else {
                        recommendation.add(String.format(Locale.ROOT,
                                "Voltage regulation accurate: within %.2fV of target %.1fV.",
                                Math.abs(vErr), target));
                    }
                    if (ripple > 2.0) {
                        recommendation.add(String.format(Locale.ROOT,
                                "Output ripple is %.2fV: consider increasing output capacitance C_out "
                                        + "or increasing switching frequency.", ripple));
                    } else {
                        recommendation.add(String.format(Locale.ROOT,
                                "Output ripple is acceptable (%.2fV).", ripple));
                    }

                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("target_voltage_volts", target);
                    result.put("measured_voltage_volts", actualV);
                    result.put("voltage_error_volts", round(vErr, 3));
                    result.put("ripple_pp_volts", ripple);
                    result.put("power_factor", pf);
                    result.put("evaluation", recommendation);
                    result.put("full_metrics", metrics);
                    return result;
                });
    }

    private static ToolSpec exportSchematicSvg() {
        return new ToolSpec("gecko_export_schematic_svg",
                "Export circuit schematic directly to clean, scalable vector SVG graphics with component symbols, "
                        + "multi-domain wire routing (LK/CONTROL/THERMAL), junction dots, and net labels.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to the circuit file (.ipes or .ipes.gz).")),
                        Map.of("output_path", str("Optional file path where the generated .svg will be saved.")),
                        Map.of("theme", str("Visual theme: 'light' (default) or 'dark'.")),
                        Map.of("scale", num("Zoom/scaling factor for the SVG canvas (default 1.0).")),
                        Map.of("include_svg", bool("Include full SVG XML in JSON response (default: true when output_path omitted, false when saved to output_path)."))
                ), List.of("circuit_path")),
                args -> {
                    Path ipesPath = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(ipesPath)) {
                        throw new IllegalArgumentException("Circuit file not found: " + ipesPath);
                    }
                    String outStr = strOrNull(args, "output_path");
                    Path outputPath = outStr != null ? IpesSupport.resolve(outStr) : null;
                    String theme = str_(args, "theme", "light");
                    double scale = num_(args, "scale", 1.0);
                    boolean includeSvg = args.get("include_svg") instanceof Boolean b ? b : (outputPath == null);
                    return SchematicSvgRenderer.exportSvg(ipesPath, outputPath, theme, scale, includeSvg);
                });
    }

    private static ToolSpec serverReload() {
        return new ToolSpec("gecko_server_reload",
                "Perform a graceful reload/reset of the headless simulation engine: flushes file caches, triggers garbage collection to release mapped file handles, and returns server status.",
                objectSchema(properties(), null),
                args -> {
                    System.gc();
                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("status", "RELOADED");
                    resp.put("timestamp", System.currentTimeMillis());
                    resp.put("catalog_component_count", ComponentCatalog.all().size());
                    resp.put("free_memory_mb", Runtime.getRuntime().freeMemory() / (1024 * 1024));
                    resp.put("total_memory_mb", Runtime.getRuntime().totalMemory() / (1024 * 1024));
                    return resp;
                });
    }

    private static ToolSpec liveListCircuits() {
        return new ToolSpec("gecko_live_list_circuits",
                "Discover circuits currently open in a running GeckoCIRCUITS GUI/REST session, including each circuit's AI lock status.",
                objectSchema(properties(
                        Map.of("base_url", str("Optional REST API base URL override (defaults to GECKO_REST_URL or auto-probe localhost:8080)"))
                ), null),
                args -> LiveBridgeClient.defaultClient().listCircuits(strOrNull(args, "base_url")));
    }

    private static ToolSpec liveEdit() {
        return new ToolSpec("gecko_live_edit",
                "Apply a live edit, simulation, script debug command, signal analysis, or query directly against a running GeckoCIRCUITS GUI circuit "
                        + "(with Undo/WebSocket broadcast). Respects human-priority AI lock (returns status='LOCKED' "
                        + "when the user paused AI via Esc or Pause AI). Pass circuit_id='active' to target the most recently active circuit.",
                objectSchema(properties(
                        Map.of("circuit_id", str("Active circuit ID from gecko_live_list_circuits, or 'active'")),
                        Map.of("operation", str("One of: get_model, get_ai_lock, create_component, patch_component, patch_script, patch_sim_settings, delete_component, create_connection, patch_connection, delete_connection, set_node_label, simulate, continue_simulation, get_waveforms, debug_breakpoints, debug_step, debug_resume, debug_state, analyze_fft, analyze_metrics, undo, redo")),
                        Map.of("component_name", str("Target component name (for patch_component, patch_script, delete_component, set_node_label)")),
                        Map.of("index", num("Target wire index (for patch_connection, delete_connection)")),
                        Map.of("payload", objectOf("Operation-specific JSON body. "
                                + "patch_script: {source_code?, static_variables?, static_code?, tasks?, upsert_task?, remove_task?}. "
                                + "patch_sim_settings: {timeStep|dt?, duration|t_end?, solverType?}. "
                                + "simulate: {simulation_time|duration?, time_step|dt?, max_points?, record_start_time?, timeout_seconds?, breakpoints?}. "
                                + "continue_simulation: {simulation_id, additional_time?, timeout_seconds?, breakpoints?} (omit additional_time when TIMED_OUT to resume remaining target time). "
                                + "get_waveforms: {simulation_id, signals?, t_start?, t_end?, max_points?}. "
                                + "debug_breakpoints: {simulation_id, breakpoints: {block: [line,...]}}. "
                                + "debug_step|debug_resume|debug_state: {simulation_id}. "
                                + "analyze_fft: {simulation_id, signal, harmonics?, t_start?, t_end?}. "
                                + "analyze_metrics: {simulation_id, signal, t_start?, t_end?}.", null)),
                        Map.of("base_url", str("Optional REST API base URL override"))
                ), List.of("circuit_id", "operation")),
                args -> LiveBridgeClient.defaultClient().executeLiveEdit(args));
    }

    private static ToolSpec applyEdits() {
        return new ToolSpec("gecko_apply_edits",
                "Atomically apply multiple structural/parameter edits to an existing .ipes circuit file in a single transaction "
                        + "(add_component, remove_component, patch_component, add_wire, remove_wire, set_script_code, set_sim_settings). "
                        + "If any operation fails validation, the file is left untouched.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to existing .ipes circuit file")),
                        Map.of("output_path", str("Optional output path (defaults to in-place update)")),
                        Map.of("edits", arrayOf("Ordered edit objects with 'op': "
                                + "patch_component({component|component_name, parameters?, x?, y?, orientation?, new_name?}), "
                                + "add_component({type, name, nodes?, parameters?, x?, y?, orientation?}), "
                                + "remove_component({component|component_name}), "
                                + "add_wire({type?: 'LK'|'CONTROL'|'THERM', points: [[x,y],...]}), "
                                + "remove_wire({index}), "
                                + "set_script_code({component|block_name, source_code, static_variables?, static_code?}), "
                                + "set_sim_settings({duration?, dt?, solver?})", "object"))
                ), List.of("circuit_path", "edits")),
                args -> CircuitBatchEditor.applyEdits(args));
    }

    private static ToolSpec importSpice() {
        return new ToolSpec("gecko_import_spice",
                "Import a SPICE netlist (.cir/.sp/.net) or LTspice schematic (.asc) into a runnable GeckoCIRCUITS .ipes circuit file.",
                objectSchema(properties(
                        Map.of("input_path", str("Path to source SPICE netlist or LTspice .asc file")),
                        Map.of("content", str("Inline raw SPICE or LTspice .asc text (alternative to input_path)")),
                        Map.of("output_path", str("Destination .ipes file path")),
                        Map.of("duration", num("Simulation duration in seconds (default 0.01)")),
                        Map.of("dt", num("Simulation timestep in seconds (default 1e-6)"))
                ), List.of("output_path")),
                args -> SpiceImporter.importSpice(args));
    }

    private static ToolSpec renderSchematicPng() {
        return new ToolSpec("gecko_render_schematic_png",
                "Render a circuit schematic to a PNG image returned natively as MCP ImageContent (plus metadata JSON) for visual inspection.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("output_path", str("Optional file path to also save the PNG")),
                        Map.of("theme", str("Color theme: 'light' (default) or 'dark'")),
                        Map.of("width", num("Image width in pixels (default 1024)")),
                        Map.of("height", num("Image height in pixels (default 680)"))
                ), List.of("circuit_path")),
                args -> {
                    Path ipes = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(ipes)) throw new IllegalArgumentException("Circuit file not found: " + ipes);
                    String outStr = strOrNull(args, "output_path");
                    Path out = outStr != null ? IpesSupport.resolve(outStr) : null;
                    return VisualRenderer.renderSchematicPng(
                            ipes, out, str_(args, "theme", "light"),
                            (int) num_(args, "width", 1024), (int) num_(args, "height", 680));
                });
    }

    private static ToolSpec plotWaveformsPng() {
        return new ToolSpec("gecko_plot_waveforms_png",
                "Simulate a circuit and render stacked or overlay waveform traces to a PNG image returned natively as MCP ImageContent.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("output_path", str("Optional file path to also save the PNG")),
                        Map.of("signals", arrayOf("Signals to plot (defaults to top 6 non-ground signals)", "string")),
                        Map.of("panels", arrayOf("Optional multi-panel oscilloscope layout: [{title, y_label?, start_time?, end_time?, y_min?, y_max?, note?, hlines?: [{label, y, color?}], series: [{signal, label?, expr?: raw|wrap_deg|angle_error_deg|diff, ref_signal?, scale?, offset?, wrap_deg?, dashed?, color?, width?}]}]", "object")),
                        Map.of("title", str("Optional chart header title (multi-panel mode)")),
                        Map.of("subtitle", str("Optional chart header subtitle (multi-panel mode)")),
                        Map.of("layout", str("Chart layout: 'stacked' (default) or 'overlay' (ignored when panels is provided)")),
                        Map.of("theme", str("Color theme: 'dark' (default) or 'light'")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Simulation timestep in seconds")),
                        Map.of("data_logging_interval", num("Optional logging decimation interval (positive integer)")),
                        Map.of("start_time", num("Optional plot window start time in seconds")),
                        Map.of("end_time", num("Optional plot window end time in seconds")),
                        Map.of("solver", str("Solver: be, trz, or gs")),
                        Map.of("parameter_overrides", objectOf("Optional 'Comp.param' -> value overrides for this run", null)),
                        Map.of("width", num("Image width in pixels (default 1024)")),
                        Map.of("height", num("Image height in pixels (default 620)"))
                ), List.of("circuit_path")),
                args -> {
                    Path ipes = IpesSupport.resolve(str_(args, "circuit_path", null));
                    if (!Files.exists(ipes)) throw new IllegalArgumentException("Circuit file not found: " + ipes);
                    return VisualRenderer.renderWaveformsPng(ipes, args);
                });
    }

    private static ToolSpec exportReport() {
        return new ToolSpec("gecko_export_report",
                "Generate a self-contained, printable HTML5 Engineering Report with embedded schematic SVG, BOM, optional simulation metrics/sparklines, and diagnostics.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("output_path", str("Destination .html file path")),
                        Map.of("include_simulation", bool("Run simulation and include waveform metrics/sparklines (default true)")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Simulation timestep in seconds")),
                        Map.of("solver", str("Solver: be, trz, or gs")),
                        Map.of("parameter_overrides", objectOf("Optional 'Comp.param' -> value overrides for this run", null))
                ), List.of("circuit_path", "output_path")),
                args -> HtmlReportExporter.exportReport(args));
    }

    private static ToolSpec sweep() {
        return new ToolSpec("gecko_sweep",
                "Run a parallel parametric sweep or corner matrix across Java virtual threads using parameter_overrides.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("parameters", objectOf("Map of 'Comp.param' -> [values] or {min, max, steps, scale}", null)),
                        Map.of("signals", arrayOf("Signals to summarize", "string")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Simulation timestep in seconds")),
                        Map.of("start_time", num("Optional steady-state analysis start time in seconds")),
                        Map.of("solver", str("Solver: be, trz, or gs")),
                        Map.of("data_logging_interval", num("Optional explicit logging decimation interval (positive integer; auto-computed from max_points when omitted, which may smooth switching peaks/ripple in metrics)")),
                        Map.of("max_points", num("Auto-decimation cap on logged rows per run (default 50000; lower values increase decimation and may smooth switching peaks/ripple in metrics)")),
                        Map.of("max_parallel", num("Max concurrent simulation runs (default 4)")),
                        Map.of("max_runs", num("Safety cap on total grid points (default 64)"))
                ), List.of("circuit_path", "parameters")),
                args -> SweepRunner.runSweep(args));
    }

    private static ToolSpec runTestSuite() {
        return new ToolSpec("gecko_run_test_suite",
                "Run a heterogeneous list of named test scenarios in parallel across virtual threads "
                        + "against one or more circuits/topologies (PMSM, CIM, PFC, LLC, inverters, NativeC, Script), "
                        + "computing windowed/event/harmonic/power metrics, evaluating pass/fail checks, "
                        + "exporting CSV waveforms, and optionally writing printable Markdown and HTML5 campaign reports.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Optional default .ipes circuit file path (may be omitted when every scenario specifies its own circuit_path)")),
                        Map.of("title", str("Optional report/suite title")),
                        Map.of("scenarios", arrayOf("List of scenario objects: {name, category, circuit_path?, parameter_overrides, duration, dt, record_start_time, solver, matrix_solver, matrix_a_deadband?, early_stop?, data_logging_interval, signals, export_csv?, fail_on_blowup?, blowup_max_magnitude?, blowup_max_loss_w?, strict_overrides?, timeout_seconds?, adaptive, semiconductor_model, switching_losses, thermal, magnetic, metrics, checks}", "object")),
                        Map.of("metrics", arrayOf("Optional default metrics applied to every scenario: {name, signal, metric (mean|dc_avg|rms|min|max|abs_max|ripple_pp|ripple_pct|crest_factor|std|first|last|integral|in_range_pct|count_crossings_ge|count_crossings_le|time_to_ge|time_to_le|time_above|time_below|settling_time|angle_error_*|diff_*|active_power|apparent_power|power_factor|ratio|thd_pct|fundamental_rms|fundamental_freq_hz|iec_61000_3_2_violations|metadata), t_start, t_end, threshold, ref_signal, scale, target, tolerance, low|min_val, high|max_val, key (for metric='metadata'), fft_size, window, standard}", "object")),
                        Map.of("checks", arrayOf("Optional default checks applied to every scenario: {name, signal, metric, min, max, target, tolerance, tolerance_pct, must_reach}", "object")),
                        Map.of("signals", arrayOf("Signals to record", "string")),
                        Map.of("sparkline_signals", arrayOf("Up to 3 signals to plot as inline SVG sparklines in the HTML report", "string")),
                        Map.of("parameter_overrides", objectOf("Optional base parameter overrides inherited by every scenario", null)),
                        Map.of("duration", num("Default simulation duration in seconds")),
                        Map.of("dt", num("Default simulation timestep in seconds")),
                        Map.of("record_start_time", num("Optional default start time (s) for waveform recording; reduces memory for long runs")),
                        Map.of("solver", str("Default solver: be, trz, or gs")),
                        Map.of("matrix_solver", str("Default matrix solver: auto, dense, or sparse")),
                        Map.of("matrix_a_deadband", num("Optional relative parameter deadband in [0, 1) for slow thermal/magnetic/machine drift")),
                        Map.of("early_stop", anyOfSchema("Optional default early-stop condition (or array of conditions) inherited by every scenario",
                                Map.of("type", "object"), Map.of("type", "array", "items", Map.of("type", "object")))),
                        Map.of("adaptive", objectOf("Optional default adaptive step size control inherited by every scenario: {enabled, mode?: lte|pwm_event, pwm_event?, relative_tolerance, min_step|dt_min, max_step|dt_max}", null)),
                        Map.of("semiconductor_model", str("Default semiconductor model inherited by every scenario: classic_pwl (default) | shockley_nr")),
                        Map.of("switching_losses", objectOf("Optional default per-device scaled switching losses inherited by every scenario", null)),
                        Map.of("thermal", objectOf("Optional default electro-thermal domain configuration inherited by every scenario", null)),
                        Map.of("magnetic", objectOf("Optional default magnetic reluctance domain configuration inherited by every scenario", null)),
                        Map.of("screening", objectOf("Optional dual-fidelity screening config: {circuit_path?, dt?, duration?, record_start_time?, data_logging_interval?, promote_on_fail?, promote_top_k?, rank_metric?, rank_order?: max|min, margin_threshold?}", null)),
                        Map.of("figure_panels", arrayOf("Optional multi-panel oscilloscope spec rendered as PNGs for matching scenarios (see gecko_plot_waveforms_png panels)", "object")),
                        Map.of("figure_scenarios", anyOfSchema("Scenarios to render scope PNGs for: 'first_and_failed' (default), 'failed', 'all', or array of scenario names",
                                Map.of("type", "string"), Map.of("type", "array", "items", Map.of("type", "string")))),
                        Map.of("figures_dir", str("Optional directory to save generated PNG figures")),
                        Map.of("export_csv_dir", str("Optional directory to export per-scenario waveform CSV files (written immediately after each run)")),
                        Map.of("fail_on_blowup", bool("Mark scenarios FAIL on NUMERICAL_BLOWUP warnings (default true)")),
                        Map.of("blowup_max_magnitude", num("Optional signal magnitude threshold for NUMERICAL_BLOWUP detection (default 1e6)")),
                        Map.of("blowup_max_loss_w", num("Optional average loss power threshold in W for NUMERICAL_BLOWUP detection (default 1e6)")),
                        Map.of("strict_overrides", bool("Mark scenarios FAIL on unmatched or rejected parameter overrides (default false)")),
                        Map.of("checkpoint_path", str("Optional JSONL file path to incrementally append each completed scenario outcome")),
                        Map.of("resume", bool("When true and checkpoint_path exists, load prior completed scenario outcomes by name (last valid entry wins, including FAIL) and skip re-running them (default false)")),
                        Map.of("timeout_seconds", num("Optional per-scenario wall-clock timeout in seconds (> 0 enforces timeout and marks timed-out scenarios FAIL)")),
                        Map.of("progress", bool("Stream per-scenario completion lines to stderr (default false)")),
                        Map.of("include_dashboard", bool("Include 4-panel campaign summary dashboard PNG in HTML/Markdown report")),
                        Map.of("theme", str("Figure color theme: 'light' (default for printable reports) or 'dark'")),
                        Map.of("data_logging_interval", num("Optional explicit logging decimation interval (positive integer)")),
                        Map.of("max_points", num("Auto-decimation cap on logged rows per run (default 50000)")),
                        Map.of("max_parallel", num("Max concurrent simulation runs (explicit values clamped 1..16; default half CPU threads, clamped 2..8)")),
                        Map.of("max_scenarios", num("Safety cap on scenario count (default 64, max 256)")),
                        Map.of("report_markdown_path", str("Optional output path for Markdown campaign report")),
                        Map.of("report_html_path", str("Optional output path for self-contained HTML5 campaign report"))
                ), List.of("scenarios")),
                args -> TestSuiteRunner.runSuite(args));
    }

    private static ToolSpec verifySimulation() {
        return new ToolSpec("gecko_verify_simulation",
                "Self-verify simulation trustworthiness: timestep convergence (dt vs dt/2), solver cross-check (BE vs TRZ), steady-state drift, and NaN/Inf blowup checks.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Base timestep in seconds (default 1e-6)")),
                        Map.of("solver", str("Primary solver (default 'be')")),
                        Map.of("tolerance_pct", num("Relative RMS drift tolerance percentage (default 2.0)")),
                        Map.of("check_solver", bool("Cross-check alternate solver BE <-> TRZ (default true)")),
                        Map.of("parameter_overrides", objectOf("Optional 'Comp.param' -> value overrides for this run", null))
                ), List.of("circuit_path")),
                args -> SimulationVerifier.verify(args));
    }

    private static ToolSpec fftAnalysis() {
        return new ToolSpec("gecko_fft_analysis",
                "Compute steady-state radix-2 FFT, THD %, harmonic spectrum (H1..H40), and optional IEC 61000-3-2 Class A limit check. "
                        + "Supports both low-frequency mains harmonics (e.g. 50 Hz over 2-4 grid cycles with standard='iec61000-3-2') "
                        + "and high-frequency switching/conducted-EMI spectra (short fine-dt burst near mains peak).",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("signal", str("Signal name to analyze")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Simulation timestep in seconds")),
                        Map.of("fft_size", num("Power-of-2 FFT size between 256 and 16384 (default 2048)")),
                        Map.of("window", str("Window function: 'hann' (default) or 'rect'")),
                        Map.of("window_start_frac", num("Steady-state window start fraction 0..0.95 (default 0.5)")),
                        Map.of("start_time", num("Optional FFT window start time in seconds (overrides window_start_frac)")),
                        Map.of("end_time", num("Optional FFT window end time in seconds")),
                        Map.of("standard", str("Optional compliance check: 'iec61000-3-2'")),
                        Map.of("parameter_overrides", objectOf("Optional 'Comp.param' -> value overrides for this run", null))
                ), List.of("circuit_path", "signal")),
                args -> FrequencyAnalysis.fftAnalysis(args));
    }

    private static ToolSpec bodeSweep() {
        return new ToolSpec("gecko_bode_sweep",
                "Run a parallel stepped-sine small-signal Bode sweep across switching or linear circuits using single-bin DFT phasor extraction.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("source_component", str("AC perturbation source component name")),
                        Map.of("output_signal", str("Output response signal name")),
                        Map.of("input_signal", str("Optional measured input signal name")),
                        Map.of("f_start", num("Start frequency in Hz (default 100)")),
                        Map.of("f_stop", num("Stop frequency in Hz (default 50000)")),
                        Map.of("num_points", num("Log-spaced frequency points (default 10)")),
                        Map.of("cycles_per_point", num("Cycles simulated per frequency point (default 6)")),
                        Map.of("settling_time", num("Optional pre-measurement settling time in seconds before extracting DFT phasor")),
                        Map.of("amplitude", num("Optional source amplitude override")),
                        Map.of("dt", num("Max timestep in seconds (auto-tightened to <= 1/(40*f))")),
                        Map.of("max_parallel", num("Max concurrent simulation runs (default 4)"))
                ), List.of("circuit_path", "source_component", "output_signal")),
                args -> FrequencyAnalysis.bodeSweep(args));
    }

    private static ToolSpec checkSpecs() {
        return new ToolSpec("gecko_check_specs",
                "Evaluate declarative pass/fail engineering specs (dc_avg, rms, min, max, ripple_pp, thd_pct, max_tj_c, total_loss_w) against a simulation run.",
                objectSchema(properties(
                        Map.of("circuit_path", str("Path to .ipes circuit file")),
                        Map.of("specs", arrayOf("List of spec objects: {signal, metric, min, max, target, tolerance, tolerance_pct}", "object")),
                        Map.of("duration", num("Simulation duration in seconds")),
                        Map.of("dt", num("Simulation timestep in seconds")),
                        Map.of("start_time", num("Optional steady-state analysis start time in seconds")),
                        Map.of("solver", str("Solver: be, trz, or gs")),
                        Map.of("parameter_overrides", objectOf("Optional 'Comp.param' -> value overrides for this run", null))
                ), List.of("circuit_path", "specs")),
                args -> SpecChecker.checkSpecs(args));
    }

    // ---------- helpers ----------

    private static Map<String, Object> getWaveformsResult(Map<String, Object> args) throws IOException {
        Path path = IpesSupport.resolve(str_(args, "circuit_path", null));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        int maxPoints = (int) num_(args, "max_points", 2000);
        Double duration = optionalDouble(args, "duration");
        if (duration == null) {
            duration = optionalDouble(args, "simulation_time");
        }

        Path runPath = path;
        Path tempFile = null;
        try {
            Double kp = optionalDouble(args, "kp");
            Double ki = optionalDouble(args, "ki");
            if (kp != null || ki != null) {
                String content = IpesSupport.readIpesText(path);
                if (kp != null) {
                    content = content.replaceAll("(?m)^(\\s*double\\s+Kp_v\\s*=\\s*)[0-9.eE+-]+;",
                            "$1" + PyFormat.pyStr(kp) + ";");
                }
                if (ki != null) {
                    content = content.replaceAll("(?m)^(\\s*double\\s+Ki_v\\s*=\\s*)[0-9.eE+-]+;",
                            "$1" + PyFormat.pyStr(ki) + ";");
                }
                tempFile = Files.createTempFile("gecko-mcp-tune-", ".ipes");
                IpesSupport.writeIpesText(tempFile, content, true);
                runPath = tempFile;
            }

            SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(runPath,
                    duration, optionalDouble(args, "dt"));
            return WaveformAnalysis.analyse(csv, safeRead(runPath), null, maxPoints);
        } finally {
            if (tempFile != null) {
                Files.deleteIfExists(tempFile);
            }
        }
    }

    private static String safeRead(Path path) {
        try {
            return IpesSupport.readIpesText(path);
        } catch (IOException e) {
            return "";
        }
    }

    private static String str_(Map<String, Object> args, String key, String fallback) {
        Object value = args.get(key);
        return value != null ? String.valueOf(value) : fallback;
    }

    private static String strOrNull(Map<String, Object> args, String key) {
        return args.get(key) != null ? String.valueOf(args.get(key)) : null;
    }

    private static double num_(Map<String, Object> args, String key, double fallback) {
        return optionalDouble(args, key) != null ? optionalDouble(args, key) : fallback;
    }

    private static Double optionalDouble(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Double.parseDouble(text);
        }
        return null;
    }

    private static double asDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return value != null ? (Map<String, Object>) value : Map.of();
    }

    private static double round(double value, int decimals) {
        return PyFormat.round(value, decimals);
    }
}
