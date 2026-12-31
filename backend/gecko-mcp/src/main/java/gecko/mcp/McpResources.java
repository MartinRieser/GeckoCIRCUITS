package gecko.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Self-documenting MCP Resources exposed by GeckoCIRCUITS.
 */
public final class McpResources {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private McpResources() {
    }

    /** Single-text-content resource result via the non-deprecated builder APIs. */
    private static McpSchema.ReadResourceResult textResult(String uri, String mimeType, String text) {
        return McpSchema.ReadResourceResult.builder(List.of(
                McpSchema.TextResourceContents.builder(uri, text).mimeType(mimeType).build()
        )).build();
    }

    public static List<SyncResourceSpecification> all() {
        return List.of(
                componentCatalogResource(),
                scriptBlockReferenceResource(),
                controlBlocksReferenceResource(),
                workflowReferenceResource(),
                multiDomainReferenceResource(),
                topologiesReferenceResource(),
                examplesListResource(),
                activeSessionResource()
        );
    }

    private static SyncResourceSpecification componentCatalogResource() {
        String uri = "gecko://catalog/components";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Component Catalog")
                .description("Complete schema of all GeckoCIRCUITS power and control components with parameter names, units, defaults, and pinouts")
                .mimeType("application/json")
                .build();

        return new SyncResourceSpecification(resource, (exchange, req) -> {
            try {
                String text = JSON.writeValueAsString(ComponentCatalog.toCatalogJson());
                return textResult(uri, "application/json", text);
            } catch (Exception e) {
                return textResult(uri, "text/plain", "Error: " + e.getMessage());
            }
        });
    }

    private static SyncResourceSpecification scriptBlockReferenceResource() {
        String uri = "gecko://reference/script-blocks";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Control Script Block Reference")
                .description("Language specification, built-in variables, math functions, and syntax rules for GeckoCIRCUITS ScriptBlockCalculator (typ 1016 / classic typ 61)")
                .mimeType("text/markdown")
                .build();

        String doc = """
                # GeckoCIRCUITS ScriptBlockCalculator (typ 1016 / classic typ 61) Reference Manual

                The `ScriptBlockCalculator` is a high-speed interpreted DSP microcontroller block running synchronously inside the simulation loop at timestep `dt`.

                ## Simulation Variables
                - `t`: Current simulation time in seconds (double)
                - `dt`: Simulation timestep in seconds (double, e.g. 1.0e-6)
                - `PI`: Math constant 3.141592653589793

                ## Input & Output Arrays
                - `xIN[0 .. anzXIN - 1]`: Array of measured input signals from voltage/current probes
                - `yOUT[0 .. anzYOUT - 1]`: Array of synthesized output signals (gate pulses, telemetry, etc.)
                - The script must conclude with: `return yOUT;`

                ## State Variables (<staticVariables>)
                Variables declared in `<staticVariables>` retain their values across simulation timesteps (integrator states, duty cycles, step counters):
                ```java
                <staticVariables>
                int step_pfc = 0;
                double v_int = 0.0;
                <\\staticVariables>
                ```

                ## Mathematical Operators & Functions
                - Arithmetic: `+`, `-`, `*`, `/`, `%` (modulo), `^` (power)
                - Relational: `<`, `<=`, `>`, `>=`, `==`, `!=`
                - Logical: `&&`, `||`, `!`
                - Ternary Conditional: `(condition) ? (then_val) : (else_val)`
                - Math functions:
                  - `sin(x)`, `cos(x)`, `tan(x)`
                  - `asin(x)`, `acos(x)`, `atan(x)`, `atan2(y, x)`
                  - `abs(x)`, `sqrt(x)`, `exp(x)`, `log(x)`
                  - `pow(x, y)`, `min(x, y)`, `max(x, y)`

                ## Safe Division Best Practices
                Because boolean operators evaluate sub-expressions, always guard denominators using ternary operators:
                ```java
                double v_safe = (v_total > 50.0) ? v_total : 750.0;
                double duty = v_target / v_safe;
                ```

                ## Complete `gecko_create_circuit` JSON Example (2-Phase Interleaved PFC Script Block)
                In `gecko_create_circuit`, pass the block under `control.script_blocks` using snake_case keys
                (`static_variables` maps to `<staticVariables>` in `.ipes`, and `code` maps to `<sourceCode>`):
                ```json
                "control": {
                  "probes": [
                    {"name": "VM_IN", "type": "VOLTMETER", "node_a": "vin_p", "node_b": "vin_n", "signal_name": "v_in"},
                    {"name": "VM_OUT", "type": "VOLTMETER", "target_component": "R_LOAD", "signal_name": "v_out"},
                    {"name": "AM_L1", "type": "AMMETER", "target_component": "L1", "signal_name": "i_L1"},
                    {"name": "AM_L2", "type": "AMMETER", "target_component": "L2", "signal_name": "i_L2"}
                  ],
                  "script_blocks": [
                    {
                      "name": "CTRL_PFC",
                      "in_signals": ["v_in", "v_out", "i_L1", "i_L2"],
                      "out_signals": ["g1", "g2"],
                      "static_variables": "double v_int = 0.0; double phase = 0.0;",
                      "code": "double v_rect = abs(xIN[0]); double v_err = 400.0 - xIN[1]; v_int = max(0.0, min(20.0, v_int + 0.8 * v_err * dt)); double i_ref = max(0.0, (0.02 * v_err + v_int) * (v_rect / 325.27)); double v_bus = (xIN[1] > 50.0) ? xIN[1] : 400.0; double d_ff = max(0.0, min(0.95, 1.0 - v_rect / v_bus)); double d1 = max(0.0, min(0.95, d_ff + 0.05 * (i_ref - xIN[2]))); double d2 = max(0.0, min(0.95, d_ff + 0.05 * (i_ref - xIN[3]))); phase += dt * 48000.0; if (phase >= 1.0) phase -= 1.0; double phase2 = phase + 0.5; if (phase2 >= 1.0) phase2 -= 1.0; yOUT[0] = (phase < d1) ? 1.0 : 0.0; yOUT[1] = (phase2 < d2) ? 1.0 : 0.0; return yOUT;"
                    }
                  ],
                  "gates": [
                    {"name": "G_Q1", "target_switch": "Q1", "in_signal": "g1"},
                    {"name": "G_Q2", "target_switch": "Q2", "in_signal": "g2"}
                  ]
                }
                ```
                """;

        return new SyncResourceSpecification(resource, (exchange, req) ->
                textResult(uri, "text/markdown", doc)
        );
    }

    private static SyncResourceSpecification controlBlocksReferenceResource() {
        String uri = "gecko://reference/control-blocks";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Native Control Block Reference")
                .description("Executable control blocks (typ 1000-1067) with parameter slots, terminal geometry, "
                        + "wiring rules and the canonical bang-bang regulated buck pattern")
                .mimeType("text/markdown")
                .build();

        String doc = """
                # Native Control Blocks (web catalog, typ 1000-1067)

                The headless engine executes these blocks natively. Chain them with CONTROL wires;
                combine with SCRIPT_BLOCK (1016) for anything more complex than the blocks below.

                ## Block Reference

                | Block | typ | inputs | outputs | parameter slots |
                |-------|-----|--------|---------|-----------------|
                | GATE          | 1000 | 1 (signal)     | 0 | couples to the target switch by name/uid |
                | VOLTMETER     | 1001 | 0              | 1 | couples to a power component or nodeA/nodeB label pair |
                | AMMETER       | 1002 | 0              | 1 | couples to a branch component |
                | SCOPE         | 1003 | 1..N           | 0 | display-only, skipped headlessly |
                | SIGNAL_SOURCE | 1004 | 0              | 1 | 0=waveform (402 sin, 403 triangle, 404 rectangle, 405 random), 1=amplitude, 2=freq Hz, 3=offset, 4=phase rad, 5=duty |
                | CONSTANT      | 1005 | 0              | 1 | 0=value |
                | GAIN          | 1006 | 1              | 1 | 0=k |
                | PI            | 1007 | 1              | 1 | 0=Kp, 1=Ti [s] (Ti<=0 -> P-only), 2=y_min, 3=y_max, 4=antiwindup (0=off, 1=clamp, 2=none/unsupported back-calc), 5=sample_freq_hz [Hz] |
                | PT1           | 1008 | 1              | 1 | 0=tau [s], unity DC gain |
                | INTEGRATOR    | 1009 | 1 (+reset)     | 1 | 0=initial value; input 2 = reset (>=1 resets, unwired = off) |
                | COMPARATOR    | 1010 | 2 (plus,minus) | 1 | out = 1 while plus > minus |
                | AND           | 1011 | 2              | 1 | 1 iff both inputs > 0.5 |
                | OR            | 1012 | 2              | 1 | 1 iff any input > 0.5 |
                | NOT           | 1013 | 1              | 1 | 1 while input <= 0.5 |
                | SELECTOR      | 1014 | 3 (sel,in0,in1)| 1 | sel > 0.5 passes in1, else in0 |
                | DELAY         | 1015 | 1              | 1 | 0=tau [s] transport delay |
                | SCRIPT_BLOCK  | 1016 | anzXIN         | anzYOUT | source code, static variables, see script-blocks reference |
                | JAVA_BLOCK    | 61   | anzXIN         | anzYOUT | same language as 1016 (classic) |
                | SUB           | 1017 | 2 (plus,minus) | 1 | out = plus - minus |
                | ADD           | 1018 | 2 (in1,in2)    | 1 | out = in1 + in2 |
                | MUL           | 1019 | 2 (in1,in2)    | 1 | out = in1 * in2 |
                | DIV           | 1020 | 2 (num,den)    | 1 | out = num / den (guarded against zero) |
                | LIMIT         | 1021 | 1              | 1 | 0=min, 1=max; clamps input to [min, max] |
                | ABS           | 1022 | 1              | 1 | out = |in| |
                | SQRT          | 1023 | 1              | 1 | out = sqrt(max(0, in)) |
                | EXP           | 1024 | 1              | 1 | out = exp(in) |
                | LN            | 1025 | 1              | 1 | out = ln(max(1e-12, in)) |
                | SIN           | 1026 | 1              | 1 | out = sin(in) [rad] |
                | COS           | 1027 | 1              | 1 | out = cos(in) [rad] |
                | MIN           | 1028 | 2 (in1,in2)    | 1 | out = min(in1, in2) |
                | MAX           | 1029 | 2 (in1,in2)    | 1 | out = max(in1, in2) |
                | HYS           | 1030 | 1              | 1 | 0=low threshold, 1=high threshold (hysteresis flip-flop) |
                | PT2           | 1031 | 1              | 1 | 0=omega_0 [rad/s], 1=damping ratio D (2nd order lowpass) |
                | PD            | 1032 | 1              | 1 | 0=Kd, 1=Tv [s] (derivative filter) |
                | SAMPLE_HOLD   | 1033 | 2 (sig,trig)   | 1 | samples sig on trig rising edge |
                | TIME          | 1034 | 0              | 1 | out = current simulation time t in seconds |
                | XOR           | 1035 | 2              | 1 | out = 1 iff exactly one input > 0.5 |
                | GE            | 1036 | 2 (in1,in2)    | 1 | out = 1 iff in1 >= in2 |
                | DEADTIME      | 1037 | 1              | 2 | 0=dead time td [s]; outputs complementary gate signals g_hi, g_lo |
                | ASIN          | 1038 | 1              | 1 | out = asin(in) [rad] |
                | ACOS          | 1039 | 1              | 1 | out = acos(in) [rad] |
                | TAN           | 1040 | 1              | 1 | out = tan(in) [rad] |
                | ATAN          | 1041 | 1              | 1 | out = atan(in) [rad] |
                | SQR           | 1042 | 1              | 1 | out = in^2 |
                | POW           | 1043 | 2 (base,exp)   | 1 | out = base^exp |
                | ROUND         | 1044 | 1              | 1 | out = round(in) |
                | SIGN          | 1045 | 1              | 1 | out = sgn(in) (-1, 0, +1) |
                | EQ            | 1046 | 2              | 1 | out = 1 iff |in1 - in2| < 1e-9 |
                | NE            | 1047 | 2              | 1 | out = 1 iff |in1 - in2| >= 1e-9 |
                | COUNTER       | 1048 | 2 (clk,rst)    | 1 | edge-triggered pulse counter with reset |
                | ABCDQ         | 1049 | 4 (a,b,c,theta)| 2 | Clarke/Park 3-ph to d-q transformation |
                | DQABC         | 1050 | 3 (d,q,theta)  | 3 | Inverse Park/Clarke d-q to 3-ph transformation |
                | THYR_CTRL     | 1051 | 2              | 6 | 6-pulse thyristor firing angle controller |
                | PMSM_CONTROL  | 1052 | 12             | 8 | PMSM field-oriented controller |
                | PMSM_MODULATOR| 1053 | 4              | 3 | PMSM space-vector PWM modulator |
                | DEMUX         | 1054 | 1              | 3 | 1-to-3 demultiplexer |
                | SPACE_VECTOR  | 1055 | 9              | 0 | space vector display sink |
                | SDFT          | 1056 | 1              | 1 | sliding discrete Fourier transform analyzer |
                | SPARSEMATRIX  | 1058 | 8              | 9 | indirect sparse matrix converter modulator |
                | PWM_3PH       | 1059 | 3 (dU,dV,dW)   | 8 | 3-phase carrier PWM (triangle/sawtooth), dead-time, ADC trigger & single-shunt dual triggers |
                | ADC_SENSOR    | 1060 | 2 (sig,trig)   | 1 | quantized ADC sampler with RC anti-aliasing filter, gain/offset error, noise & trigger hold |
                | ENCODER       | 1061 | 2 (theta,trig) | 6 | incremental ABZ / Hall 120 / Absolute / Resolver / Ideal encoder with aliasing-free count |
                | MECH_LOAD     | 1062 | 3 (w,th,aux)   | 3 | composable load suite (Constant, Fan, Water Pump, Heat Pump Compressor, Washer, EV Traction) |
                | FLUX_OBSERVER | 1065 | 7              | 4 | Ortega active-flux / ASM rotor-flux observer + PLL (angle, mechanical speed, flux) |
                | SIGNAL_GOTO   | 1066 | 1              | 0 | wireless net alias source (signalTag) |
                | SIGNAL_FROM   | 1067 | 0              | 1 | wireless net alias sink (signalTag) |
                | SVPWM_DUTY    | 1063 | 4 (a,b,th,Vdc) | 5 | dq/alpha-beta/abc to SVPWM/SPWM duty ratios [0..1], modulation index & overmodulation flag |
                | RAMP_LIMIT    | 1064 | 1 (ref)        | 1 | asymmetric slew-rate / ramp limiter (rise_rate, fall_rate, initial_value) |

                Legacy classic-editor numbers 1..6 map to 1001,1002,1005,1004,1003,1000 respectively.

                ## Terminal Geometry (NORTH_SOUTH orientation 503)

                - Input terminal i sits at grid point (x - 2, y + i).
                - Output terminal j sits at grid point (x + 2, y + j).
                - Route CONTROL wires between exactly those points; keep the polylines of
                  different signal wires disjoint (no shared grid points).
                - A labeled output (labelEndKnoten) names a recordable signal channel.

                ## Canonical Pattern: Bang-Bang Regulated Buck

                Power stage: U_DC 12 V -> IDEAL_SWITCH -> node 'sw' -> L 100uH -> node 'vout',
                freewheel DIODE from 'sw' to ground, C 100uF + R load from 'vout' to ground.

                Control chain (all blocks orientation 503):
                1. CONSTANT 'REF' at (14,40), value = 6.0, output labeled 'vref'.
                2. VOLTMETER 'VOLT' at (14,34) coupled to the load resistor, output labeled 'vout'.
                3. COMPARATOR 'CMP' at (24,36): input 0 (plus) <- REF, input 1 (minus) <- VOLT.
                   Wire A: (16,40) -> (20,40) -> (20,36) -> (22,36).
                   Wire B: (16,34) -> (18,34) -> (18,37) -> (22,37).
                4. GATE 'GATE' at (34,36) coupled to the switch; wire (26,36) -> (32,36).

                The loop switches the transistor while vout < ref: the output regulates to the
                reference (bang-bang / sliding-mode control). For a PWM pattern replace the
                comparator input with a PI output versus a triangle SIGNAL_SOURCE carrier.
                """;

        return new SyncResourceSpecification(resource, (exchange, req) ->
                textResult(uri, "text/markdown", doc)
        );
    }

    private static SyncResourceSpecification workflowReferenceResource() {
        String uri = "gecko://reference/workflow";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Project Authoring Workflow")
                .description("Step-by-step workflow for building, validating, simulating and refining "
                        + "GeckoCIRCUITS projects through the MCP tools, with complete JSON cookbook payloads")
                .mimeType("text/markdown")
                .build();

        String doc = """
                # GeckoCIRCUITS Project Authoring Workflow

                Everything needed to build and simulate projects lives in the MCP tools and
                resources - no access to the GeckoCIRCUITS source code is required.

                ## Tool Chain

                1. `gecko_catalog` (or resource `gecko://catalog/components`) - the authoritative
                   component list: type numbers, pins, parameter names/units/defaults/slots,
                   orientation codes, wiring rules, signal naming.
                2. `gecko_create_circuit` - synthesize a .ipes project from a JSON netlist.
                3. `gecko_validate_circuit` - DRC lint + real netlist/control compilation
                   (use `level: "compile"`, the default, to catch wiring/label errors before simulating).
                4. `gecko_list_signals` - enumerate recordable channels (probes, labels, losses, Tj_/Phi_).
                5. `gecko_simulate` - run; returns metadata (losses, max junction temperature, peak flux).
                6. `gecko_get_waveforms` - downsampled time series + per-signal statistics.
                7. `gecko_measure_metrics` - RMS/ripple/power factor/efficiency figures of merit.
                8. `gecko_patch_component` / `gecko_set_script_code` - edit parameters or script code.
                9. Iterate: patch -> validate -> simulate. Use `parameter_overrides` on the
                   simulate family for sweeps without editing the file.

                ## Cookbook 1: RLC Divider (minimal project)

                ```json
                {
                  "output_path": "resources/projects/rlc.ipes",
                  "simulation": {"duration": 0.05, "dt": 1e-6, "solver": 0},
                  "components": [
                    {"name": "V_IN", "type": "DC_VOLTAGE", "nodes": ["n_in", "0"], "parameters": {"voltage": 24.0}},
                    {"name": "R_SERIES", "type": "RESISTOR", "nodes": ["n_in", "n_mid"], "parameters": {"resistance": 2.0}},
                    {"name": "L_FILTER", "type": "INDUCTOR", "nodes": ["n_mid", "n_out"], "parameters": {"inductance": 1e-3}},
                    {"name": "C_FILTER", "type": "CAPACITOR", "nodes": ["n_out", "0"], "parameters": {"capacitance": 100e-6}},
                    {"name": "R_LOAD", "type": "RESISTOR", "nodes": ["n_out", "0"], "parameters": {"resistance": 10.0}}
                  ],
                  "control": {"probes": [
                    {"name": "VM_OUT", "type": "VOLTMETER", "target_component": "R_LOAD", "signal_name": "u_out"}
                  ]}
                }
                ```
                Expected: u_out settles at 24 V * 10/12 = 20 V.

                ## Cookbook 2: Closed-Loop Buck (native control blocks)

                Power stage: DC source 12 V -> IDEAL_SWITCH 'S1' -> 'sw' -> INDUCTOR 100uH -> 'vout';
                DIODE anode '0' cathode 'sw'; CAPACITOR 100uF and RESISTOR 6 Ohm from 'vout' to '0'.

                ```json
                "control": {
                  "probes": [
                    {"name": "VOLT", "type": "VOLTMETER", "target_component": "R_LOAD", "signal_name": "vout"}
                  ],
                  "blocks": [
                    {"type": "CONSTANT",   "name": "REF", "parameters": {"value": 6.0}, "output_label": "vref"},
                    {"type": "COMPARATOR", "name": "CMP", "output_label": "pwm"}
                  ],
                  "wires": [
                    {"from": "REF",  "to": "CMP", "to_input": 0},
                    {"from": "VOLT", "to": "CMP", "to_input": 1}
                  ],
                  "gates": [
                    {"name": "GATE", "target_switch": "S1", "in_signal": "pwm"}
                  ]
                }
                ```
                The comparator drives the switch while vout < 6 V: the output regulates to the
                reference (see gecko://reference/control-blocks for the geometry rules).

                ## Cookbook 3: Diode Rectifier with Thermal Network

                Place TH_RTH (K/W) and TH_CTH (J/K) components between thermal node labels exactly
                like power components, inject losses with TH_FLOW (W) and pin the reference with
                TH_AMBIENT. Couple semiconductor losses to junction temperatures per RUN (not in the
                file) via `gecko_simulate`'s `thermal` block:

                ```json
                "thermal": {
                  "ambient_temperature": 25.0,
                  "couplings": [
                    {"device": "D.1", "kind": "diode",
                     "model": {"kind": "foster", "r_th": [1.5, 0.8], "tau": [0.002, 0.05]},
                     "forward_voltage_slope": -0.002}
                  ]
                }
                ```
                The run logs `Tj_D.1` and evaluates the diode's forward voltage at the junction
                temperature. See gecko://reference/multi-domain for the full schema.

                ## Cookbook 4: Microcontroller `script_blocks` + Node-Pair Probes (`node_a` / `node_b`)

                Attach a voltmeter either to a component (`target_component`) or across any two net labels
                (`node_a`/`node_b`, or `nodes: [a, b]` — camelCase `nodeA`/`nodeB` also accepted):
                ```json
                "control": {
                  "probes": [
                    {"name": "VM_OUT", "type": "VOLTMETER", "target_component": "R_LOAD", "signal_name": "v_out"},
                    {"name": "VM_DIFF", "type": "VOLTMETER", "node_a": "bus_neg", "node_b": "0", "signal_name": "v_cm"},
                    {"name": "AM_IN", "type": "AMMETER", "target_component": "R_SENSE", "signal_name": "i_in"}
                  ],
                  "script_blocks": [
                    {
                      "name": "MCU_PWM",
                      "in_signals": ["v_out", "i_in"],
                      "out_signals": ["g1"],
                      "static_variables": "double phase = 0.0;",
                      "code": "phase += dt * 48000.0; if (phase >= 1.0) phase -= 1.0; yOUT[0] = (phase < 0.5) ? 1.0 : 0.0; return yOUT;"
                    }
                  ],
                  "gates": [
                    {"name": "G_Q1", "target_switch": "Q1", "in_signal": "g1"}
                  ]
                }
                ```
                See `gecko://reference/script-blocks` for full `ScriptBlockCalculator` syntax (`t`, `dt`, `PI`, `xIN[]`, `yOUT[]`, `return yOUT;`).

                ## Cookbook 5: Parameterized Control Blocks (`SPWM_GENERATOR`, `PI_CONTROLLER`, `DEADTIME_GENERATOR`)

                ```json
                "control": {
                  "parameterized_blocks": [
                    {
                      "type": "PI_CONTROLLER",
                      "name": "PI_VBUS",
                      "kp": 0.05,
                      "ki": 2.0,
                      "limit_min": 0.0,
                      "limit_max": 0.95,
                      "anti_windup": true,
                      "in_signals": ["v_ref", "v_out"],
                      "out_signals": ["m_cmd"]
                    },
                    {
                      "type": "SPWM_GENERATOR",
                      "name": "SPWM_INV",
                      "carrier_frequency": 20000.0,
                      "grid_frequency": 50.0,
                      "modulation_index": 0.85,
                      "dead_time": 1.0e-6,
                      "three_phase": true,
                      "switches": ["Q1", "Q4", "Q3", "Q6", "Q5", "Q2"]
                    },
                    {
                      "type": "DEADTIME_GENERATOR",
                      "name": "DT_LEG1",
                      "dead_time": 500.0e-9,
                      "in_signal": "pwm_raw",
                      "out_signals": ["g_hi", "g_lo"],
                      "switches": ["Q_HI", "Q_LO"]
                    }
                  ]
                }
                ```

                ## Cookbook 6: Conducted EMC / LISN & Dual-Stage FFT

                Use the native `LISN` (type 13, `headless_executable: true`) directly between the supply and the DUT:
                ```json
                "components": [
                  {"name": "V_GRID", "type": "VOLTAGE_SOURCE_AC", "nodes": ["g_ac", "0"], "parameters": {"amplitude": 325.27, "frequency": 50.0}},
                  {"name": "LISN1", "type": "LISN", "nodes": ["g_ac", "eut_l"], "parameters": {"preset": 0}}
                ]
                ```
                - Presets: `0 = CISPR 16-1-2` (50 uH / 0.1 uF / 50 Ohm), `1 = CISPR 25` (5 uH / 50 Ohm),
                  `2 = MIL-STD-461` (50 uH / 0.25 uF / 50 Ohm), `3 = Custom` (`l_line`, `c_meas`, `r_meas`, `c_line`, `r_damp`).
                - The measurement port is automatically exposed as signal `<name>_meas` (e.g. `LISN1_meas`).
                - You can still model a discrete `L`/`C`/`R` LISN manually when custom tapping or differential-port access is needed.
                - **Low-frequency harmonics (IEC 61000-3-2)**: run `gecko_fft_analysis` with `duration: 0.12`,
                  `dt: 2e-6`, `window_start_frac: 0.5`, `standard: "iec61000-3-2"` on `i_grid`.
                - **High-frequency switching / conducted EMI**: run a short fine-`dt` simulation near mains peak
                  (e.g. `duration: 0.0005`, `dt: 2e-8`) and call `gecko_fft_analysis` on `i_grid` / `LISN1_meas` / `v_cm`.

                ## Cookbook 7: Bridgeless & Floating-Ground Topologies (Totem-Pole, Dual-Boost, Full-Bridge)

                - **Never tie both AC neutral and DC-bus minus (`bus_neg`) to `"0"`** — doing so shorts the lower rectifier/switch leg.
                - Keep AC neutral on `"0"` and put a `1 MOhm` reference resistor (`R_REF`) from `bus_neg` to `"0"`
                  so the MNA matrix stays well-conditioned and `v_cm` (`node_a: "bus_neg", node_b: "0"`) stays physically readable.
                - For **MOSFET** legs in Totem-Pole PFC or synchronous inverters, set `"u_forward"` (slot 1) to a positive
                  forward drop (e.g. `0.7` V for Si, `2.5` V for SiC) so the internal anti-parallel body diode freewheels during dead time.

                ## Cookbook 8: Batch Edits, Sweeps (`parameter_overrides`), & Spec Verification

                - Edit an existing `.ipes` atomically with `gecko_apply_edits` (`patch_component`, `add_component`,
                  `remove_component`, `add_wire`, `remove_wire`, `set_script_code`, `set_sim_settings`).
                - Run multi-corner / semiconductor trade-offs with `gecko_sweep` using `parameter_overrides`
                  (no file edits needed; supports `r_on`, `r_off`, `u_forward`, passives, sources, control blocks, and `param<N>`):
                  ```json
                  {
                    "circuit_path": "resources/projects/pfc.ipes",
                    "duration": 0.10, "dt": 1e-6, "start_time": 0.06,
                    "signals": ["v_out", "P_loss_total"],
                    "parameters": {
                      "R_LOAD.resistance": [320.0, 88.9, 44.4],
                      "Q1.r_on": [0.025, 0.080]
                    }
                  }
                  ```
                - Always check `warnings` and `metadata.parameterOverridesUnmatched` for typos in override keys.
                - Validate pass/fail margins with `gecko_check_specs` and numerical convergence with `gecko_verify_simulation`.

                ## Cookbook 9: Electric Motor Drives & PMSM Control Loops (Sensored & Sensorless)

                - Pair `AVG_INVERTER` (`54`, pins `[dc_pos, dc_neg, u, v, w]`) with `PMSM_MOTOR` (`15`, pins `[u, v, w]`)
                  and `duty_signals: ["d_u", "d_v", "d_w"]` for fast SIL motor control (`dt = 20..100 us`), or use a
                  6-switch `MOSFET` inverter driven by `PWM_3PH` (`1059`) for switching-ripple & loss studies (`dt = 1..2 us`).
                - **Sensored FOC**: bind `ENCODER` (`1061`, `parameters: {"machine_name": "M1"}`) or `MOTOR_PROBE`
                  (`type: "MOTOR_PROBE", target_component: "M1", signal_key: "omega_m" | "theta_e" | "ia" | "ib" | "ic"`).
                - **Sensorless FOC**: measure only DC-link voltage (`VOLTMETER` on `dc_pos`/`dc_neg`) and 3 phase shunt
                  resistors (`AMMETER` on `R_SH_U/V/W`) into the native `FLUX_OBSERVER` (`1065`, Ortega active flux +
                  PLL for PMSM, or rotor-flux mode for ASM); distribute `theta_est`/`w_est` with `SIGNAL_GOTO` (`1066`)
                  and `SIGNAL_FROM` (`1067`) instead of crossing wires.
                - **Pure Graphical Block-Diagram FOC** (no script block): chain `ABCDQ` -> native `PI` (1 input, with
                  `y_min`/`y_max` anti-windup) -> `SVPWM_DUTY` (`1063`) -> `AVG_INVERTER` duty signals, plus `RAMP_LIMIT` (`1064`).
                - Record machine channels directly as `M1.omega_m`, `M1.n_rpm`, `M1.theta_e`, `M1.Te`, `M1.id`, `M1.iq`,
                  `M1.ia`, `M1.ib`, `M1.ic`, `M1.P_cu`, `M1.T_stator_w`, `M1.fault_overtemp`.

                ## Coupled Inductors & Transformer Polarity

                - Coupling factor `k` in `coupled_inductors` is always positive (`0 < k <= 1.0`).
                  Negative `k` values are clamped to `0.99`.
                - `nodes[0]` of each coupled inductor (`L_PRI`, `L_SEC`) is always its **dotted (`•`) terminal**.
                  - **Forward (in-phase)**: wire both windings with dot at the positive/high node.
                  - **Flyback (inverting)**: swap the secondary node order so its dot is at the return rail
                    (e.g. `L_PRI: ["vin", "sw"]`, `L_SEC: ["sec_gnd", "sec_ac"]`).
                - Name isolated secondary return rails `*_gnd` (e.g. `sec_gnd`, `sec_ret`) and bridge them
                  to `"0"` with a `1 MΩ` isolation resistor (`R_ISO`) so the MNA matrix stays non-singular
                  and the auto-layout renders a clean two-domain bottom return rail.

                ## Practical Rules

                - Always label the node '0' (or 'gnd') on one side of every source; every isolated
                  subcircuit needs a ground reference (or `1 MΩ` bleed resistor to '0').
                - `AMMETER` measures positive current from `nodes[0] -> nodes[1]`. For unambiguously
                  positive input current `i_in` on a DC voltage source, place a `1 mΩ` series sense
                  resistor (`["vin_src", "vin"]`) and attach the ammeter to it.
                - In script-block digital PWM modulators, duty-cycle resolution is `dt * f_sw`.
                  Use `dt <= 1 / (500 * f_sw)` (e.g. `dt = 20 ns` at `100 kHz`) to avoid 1% limit-cycle ripple.
                - Always visually inspect generated schematics and waveforms with
                  `gecko_render_schematic_png` and `gecko_plot_waveforms_png` before reporting results.
                - **Conduction vs. Switching Losses**: `P_loss_*` and `P_cond_*` report piecewise-linear conduction
                  losses (`I^2*r_on + |I|*u_forward`). `P_sw_*` is `0 W` unless datasheet switching-loss lookup curves
                  are embedded in the `.ipes` file. When comparing topologies at different switching frequencies or
                  Si vs. SiC/GaN, report simulated conduction losses and add analytical switching-loss estimates
                  (`E_on`, `E_off`, `Q_rr`) separately.
                - Give every probe output a `signal_name`; record channels via the `signals` list
                  or let the engine auto-resolve.
                - Keep wire polylines of different nets disjoint (no shared grid points).
                - Transformers are 4-terminal: nodes order [p1, p2, s1, s2].
                - All 8 electric machine types (`14, 15, 16, 17, 18, 20, 21, 51`) and `AVG_INVERTER` (`54`) are natively executable headlessly and accept named catalog parameters (with optional `parameters_raw` overrides).

                ## Adaptive Stepping, Recording, Blowup Thresholds, & Test Suites

                - **Adaptive stepping**: opt in via `adaptive: {enabled: true, mode: "lte" | "pwm_event", relative_tolerance: 1e-3, min_step | dt_min, max_step | dt_max}`. Setting `enabled: false` disables both `lte` and `pwm_event`. `mode: "lte"` cannot be combined with `pwm_event: true`.
                - **Recording window**: set `record_start_time` [s] to skip logging startup transients and reduce memory usage.
                - **Blowup detection**: `blowup_max_magnitude` (default `1e6`) and `blowup_max_loss_w` (default `1e6` W, averaged over total simulated time) govern `NUMERICAL_BLOWUP` warnings.
                - **Checkpointing, resume & timeouts** (`gecko_run_test_suite`): pass `checkpoint_path` (`.jsonl`) to append each scenario as it completes; set `resume: true` to skip scenarios already present (malformed/truncated trailing lines without newline are repaired on append). Use `timeout_seconds` (> 0) for cooperative per-scenario cancellation before CSV/PNG export.
                - **Standalone CLI**: run `java -jar gecko-mcp.jar <suite|call|inspect|validate|signals|tools|version|help|mcp>` without an MCP client; pass `--quiet` to suppress progress and `DONE` lines on stderr.
                """;

        return new SyncResourceSpecification(resource, (exchange, req) ->
                textResult(uri, "text/markdown", doc)
        );
    }

    private static SyncResourceSpecification multiDomainReferenceResource() {
        String uri = "gecko://reference/multi-domain";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Multi-Domain Simulation Reference")
                .description("Thermal, magnetic and loss-domain configuration for the simulate tool family: "
                        + "electro-thermal feedback, reluctance networks, and the resulting signal channels")
                .mimeType("text/markdown")
                .build();

        String doc = """
                # Multi-Domain Simulation (thermal / magnetic / losses)

                The simulate tool family (`gecko_simulate`, `gecko_get_waveforms`,
                `gecko_measure_metrics`) accepts optional per-run domain configuration mapped
                directly onto the engine's SimulationConfig.

                ## Electro-Thermal Feedback

                ```json
                "thermal": {
                  "ambient_temperature": 25.0,
                  "couplings": [
                    {"device": "R.1", "kind": "resistor",
                     "model": {"kind": "cauer", "r_th": [2.0], "c_th": [0.005]},
                     "temperature_coefficient": 0.0039},
                    {"device": "D.1", "kind": "diode",
                     "model": {"kind": "foster", "r_th": [1.5, 0.8], "tau": [0.002, 0.05]},
                     "forward_voltage_slope": -0.002}
                  ]
                }
                ```

                - `device` names the LK component (R.1, D.1, ...) exactly as placed.
                - `kind` selects the feedback law: `resistor` evaluates R(T) = R0*(1+alpha*(T-T0))
                  with `temperature_coefficient` alpha; `diode` evaluates the forward voltage
                  Vf(T) = Vf0 + slope*(T-T0) and the thermal voltage k_B*(T+273.15)/q.
                - `model` is a Foster ladder (`r_th` + `tau` time constants) or Cauer ladder
                  (`r_th` + `c_th`); Foster models are converted to Cauer automatically.
                - The coupled device dissipates its electrical loss into the thermal network and
                  evaluates its temperature-dependent parameters at the junction temperature.
                - Channels: `Tj_<device>` logs the junction temperature; run metadata reports
                  `maxJunctionTemperature`.

                ## Thermal Networks in the Circuit File

                Heat networks can also be authored as .ipes components (domain THERM):
                - `TH_RTH` (thermal resistance, K/W) and `TH_CTH` (heat capacity, J/K, slot 1 = initial temperature).
                - `TH_MODUL` (type 42): Cauer RC module stage (`r_th`, `c_th`, `t_init`) between chip and heatsink.
                - `TH_FLOW` (constant heat source, W) and `TH_PvCHIP` (type 41): heat-flow injector supporting
                  `source_type: 401` (constant `power` in W) or `source_type: 403` (live coupled loss from a
                  switch/diode/resistor specified via `target_switch` / `coupledReferenceID`), with optional
                  closed-loop feedback via `temp_coeff` (α [1/K] for `R(T)=R0*(1+α·ΔT)` on R/S/MOSFET; positive
                  kT [V/K] for `Vf(T)=Vf0−kT·ΔT` on D/IGBT/THYR — note opposite sign vs. runtime
                  `ThermalCoupling.forward_voltage_slope`) and `ref_temp` (`T0`, default 25 °C).
                - `TH_TEMP` (temperature boundary, degC) and `TH_AMBIENT` (type 48): 1-pin ambient temperature
                  reference pinned relative to thermal ground 0 °C (backward-compatible with classic 0 °C TREF blocks).

                ## Magnetic Domain (reluctance networks)

                Reluctance networks can be authored directly in the schematic (`RELUCTANCE` type 24, `REL_MMF` type 26,
                `NONLINEAR_RELUCTANCE` type 52 supporting Froelich/Tanh/Arctangent/Piecewise-Linear Newton-Raphson
                saturation, and `RELUCTANCE_COIL` type 25 auto-coupling into a referenced core and exposing `Phi_<name>`;
                multiple `RELUCTANCE_COIL` windings referencing the same core share a single magnetic loop with
                dynamic mutual-EMF coupling `M_ij = N_i * N_j * P_diff`)
                or configured per-run via JSON:

                ```json
                "magnetic": {
                  "networks": [{
                    "windings": [
                      {"name": "L1", "turns": 50, "node_a": 1, "node_b": 0}
                    ],
                    "branches": [
                      {"name": "core",  "node_a": 1, "node_b": 0,
                       "nonlinear": {"curve": "tanh", "permeance": 1e-3, "saturation_flux": 1.5e-2}}
                    ]
                  }]
                }
                ```

                - A winding binds BY NAME to a power-domain INDUCTOR (LK_L); each step the engine
                  feeds the winding current into the magnetic network and writes the differential
                  inductance back into the inductor, so saturation appears in the electrical waveforms.
                - Branch types: linear `reluctance` (A-turns/Wb, e.g. air gap l/(mu0*A)),
                  or `nonlinear` with curves `froelich`, `arctangent`, `tanh`, `piecewise_linear`
                  (parameters: unsaturated `permeance` P0 [H], `saturation_flux` [Wb], optional
                  saturation permeability `ratio`).
                - `node_a`/`node_b` are magnetic node indices (0 = reference); windings are MMF
                  sources F = N*i between their nodes.
                - Channels: `Phi_<winding>` logs the winding flux; metadata reports `peakFlux`.

                ## Loss Channels

                Every semiconductor gets conduction/switching loss models automatically:
                per-device `P_loss_<name>`, `P_cond_<name>`, `P_sw_<name>`; totals
                `P_loss_total`, `P_cond_total`, `P_sw_total`, `E_loss_total`.
                The loss engine accepts the ambient temperature from `thermal.ambient_temperature`.
                """;

        return new SyncResourceSpecification(resource, (exchange, req) ->
                textResult(uri, "text/markdown", doc)
        );
    }

    private static SyncResourceSpecification topologiesReferenceResource() {
        String uri = "gecko://reference/topologies";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Power Topologies Guide")
                .description("Design guidelines and equations for standard power converter topologies (Vienna Rectifier, Interleaved PFC, LLC Resonant, Buck)")
                .mimeType("text/markdown")
                .build();

        String doc = """
                # Power Converter Topologies Reference Guide

                ## 1. 3-Phase 3-Level Vienna Rectifier (Active PFC)
                - **Input**: 3-phase AC ($230\\text{ V}_{\\text{RMS}}$ phase, $400\\text{ V}_{\\text{RMS}}$ line-to-line)
                - **DC Link**: Split DC bus $V_{dc} = 750\\text{ V}$ ($2 \\times 375\\text{ V}$)
                - **Modulation Index**: $M = \\frac{2 \\hat{U}_{ph}}{V_{dc}} = \\frac{2 \\times 325.27}{750} = 0.8674$
                - **Feedforward Duty Cycle**: $d_k(t) = 1.0 - M |\\sin_k(\\omega t)|$
                - **Current Feedback**: $d_k(t) = 1.0 - M |\\sin_k| + \\text{sgn}(\\sin_k) \\cdot K_p (i_{ref,k} - i_{meas,k})$
                - **Nominal Peak Current**: $I_{pk} = \\frac{P_{out}}{3 V_{ph,rms}} \\sqrt{2}$ (e.g. $22.55\\text{ A}$ for $11\\text{ kW}$)

                ## 2. DC-DC Buck Step-Down Converter
                - **Transfer Ratio**: $V_{out} = D \\cdot V_{in}$
                - **Nominal Duty**: $D = \\frac{V_{out}}{V_{in}}$ (e.g. $49.5 / 750 = 0.0660$)
                - **Inductor Ripple**: $\\Delta I_L = \\frac{(V_{in} - V_{out}) D}{f_{sw} L}$
                - **Hard Voltage Limit**: Clamp $D \\le \\frac{V_{max}}{V_{in}}$ to strictly enforce overvoltage safety.

                ## 3. Half-Bridge LLC Resonant Converter
                - **Resonant Frequency**: $f_0 = \\frac{1}{2 \\pi \\sqrt{L_r C_r}}$
                - **Characteristic Impedance**: $Z_0 = \\sqrt{L_r / C_r}$
                - **ZVS Operation**: Frequency modulated around $f_0$; zero voltage switching achieved via magnetizing current $I_m$ discharging $C_{oss}$ during dead time.

                ## 4. Single-Phase & Multi-Phase Interleaved Boost PFC
                - **Single-phase CCM boost**: $L = \\frac{V_{dc} \\cdot 0.25}{\\Delta I_L \\cdot f_{sw}}$ (worst-case ripple at $D = 0.5$); keeps $f_{sw}$ below 150 kHz (e.g. 36–48 kHz) when space is abundant to ease CISPR-11/22/32 conducted EMI.
                - **N-phase interleaving** (phase shift $360^\\circ / N$): effective input ripple frequency is $N \\cdot f_{sw}$ and ripple cancellation factor peaks at $D = k/N$, sharply cutting DM EMI choke size and per-switch RMS current.
                - **Loss note**: classic diode bridge contributes $2 V_F I_{avg}$ conduction loss; set `u_forward` and `r_on` realistically on `D_B1..4`, `Q*`, and boost diodes `D*`.

                ## 5. Dual-Boost (Semi-Bridgeless) PFC
                - Replaces two bridge diodes with two boost legs sharing a common DC return via two slow 50 Hz return diodes clamped to AC line/neutral.
                - Saves one diode drop per half-cycle while keeping the DC bus clamped to mains at 50 Hz — **significantly cleaner CM EMI** than classic floating bridgeless PFC.
                - **Modeling rule**: keep AC neutral on `'0'`, tie `bus_neg` through the two slow return diodes (plus optional `1 MOhm` bleed resistor), and verify `v_cm` with a `node_a: "bus_neg", node_b: "0"` probe.

                ## 6. Totem-Pole Bridgeless PFC (CCM)
                - Fast half-bridge leg (SiC MOSFETs) switches at $f_{sw}$ (e.g. 65 kHz); slow 50 Hz leg (Si MOSFETs or diodes) commutes at line zero-crossings. Only two semiconductors conduct at once.
                - **Modeling rule**: set `u_forward > 0` (e.g. `2.5` V for SiC, `0.7` V for Si) on `MOSFET` devices so anti-parallel body diodes conduct during dead time. Keep AC neutral on `'0'`, float `bus_neg` with a `1 MOhm` reference resistor to `'0'`, and measure `v_cm` across `bus_neg` to `'0'`.
                - **Controller note**: requires zero-crossing polarity reversal and fast dead-time management (higher MCU cost tier than single/interleaved CCM boost).

                ## 7. Isolated Flyback Converter with RCD Clamp
                - Author coupled primary/secondary windings with `COUPLED_INDUCTOR` + `coupled_inductors` (`k = 0.98`–`0.99`, always positive).
                - `nodes[0]` is the **dotted** pin: invert the secondary node order (`L_PRI: ["vin", "sw"]`, `L_SEC: ["sec_gnd", "sec_ac"]`) for flyback energy transfer.
                - Name the isolated return `sec_gnd` and bridge it to `'0'` with a `1 MOhm` resistor (`R_ISO`).

                ## 8. Single-Phase & 3-Phase Voltage-Source Inverters (VSI)
                - Use `parameterized_blocks` with `SPWM_GENERATOR` (`three_phase: true`, `dead_time: 1e-6`, `switches: ["Q1", "Q4", "Q3", "Q6", "Q5", "Q2"]`).
                - Set `MOSFET.u_forward > 0` (or use `IGBT` which includes an anti-parallel diode) for inductive load freewheeling during dead time.

                ## 9. Conducted EMI / LISN & LC Filter
                - Use native `LISN` (type 13, `headless_executable: true`) with presets `0 = CISPR 16-1-2` (50 uH / 50 Ohm),
                  `1 = CISPR 25` (5 uH / 50 Ohm), `2 = MIL-STD-461` (50 uH / 0.25 uF / 50 Ohm), or `3 = Custom`
                  (see `gecko://reference/workflow` Cookbook 6). Its measurement port is exposed as `<name>_meas`.
                - Measure both DM conducted noise (`<name>_meas` / `i_grid` FFT at $f_{sw}$, $2f_{sw}$, $\\ge 150$ kHz) and CM voltage swing (`v_cm` probe between floating DC rail and `'0'`).
                """;

        return new SyncResourceSpecification(resource, (exchange, req) ->
                textResult(uri, "text/markdown", doc)
        );
    }

    private static SyncResourceSpecification examplesListResource() {
        String uri = "gecko://examples/list";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Workspace Example Circuits")
                .description("Index of available example .ipes circuit models in the repository")
                .mimeType("application/json")
                .build();

        return new SyncResourceSpecification(resource, (exchange, req) -> {
            try {
                Path root = IpesSupport.workspaceRoot();
                List<Map<String, Object>> examples = new ArrayList<>();
                for (String sub : List.of("examples", "resources/examples", "resources/application_examples", "resources/projects", "resources/tutorials")) {
                    Path dir = root.resolve(sub);
                    if (Files.exists(dir)) {
                        try (Stream<Path> stream = Files.walk(dir)) {
                            stream.filter(p -> p.toString().endsWith(".ipes")).forEach(p -> {
                                Map<String, Object> entry = new LinkedHashMap<>();
                                entry.put("path", root.relativize(p).toString().replace('\\', '/'));
                                entry.put("name", p.getFileName().toString().replace(".ipes", ""));
                                try {
                                    entry.put("size_bytes", Files.size(p));
                                } catch (IOException ignored) {} // ALLOWED: missing file-size metadata is omitted
                                examples.add(entry);
                            });
                        }
                    }
                }

                String text = JSON.writeValueAsString(examples);
                return textResult(uri, "application/json", text);
            } catch (Exception e) {
                return textResult(uri, "text/plain", "Error listing examples: " + e.getMessage());
            }
        });
    }

    private static SyncResourceSpecification activeSessionResource() {
        String uri = "gecko://session/active";
        McpSchema.Resource resource = McpSchema.Resource.builder(uri, "Active GUI Session")
                .description("Live discovery snapshot of circuits loaded in a running GeckoCIRCUITS GUI/REST instance, including AI lock state")
                .mimeType("application/json")
                .build();

        return new SyncResourceSpecification(resource, (exchange, req) -> {
            try {
                Map<String, Object> session = LiveBridgeClient.defaultClient().getActiveSession(null);
                return textResult(uri, "application/json", JSON.writeValueAsString(session));
            } catch (Exception e) {
                return textResult(uri, "text/plain", "Error querying active session: " + e.getMessage());
            }
        });
    }
}
