/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY
 *  WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 *  PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.spec.McpSchema;

import java.util.List;
import java.util.Map;

/**
 * Built-in MCP Prompts encapsulating repeatable GeckoCIRCUITS power-electronics
 * engineering workflows using the non-deprecated MCP SDK builder APIs.
 */
public final class McpPrompts {

    private McpPrompts() {
    }

    /**
     * Returns all built-in workflow prompt specifications registered on the MCP server.
     *
     * @return immutable list of {@link SyncPromptSpecification} definitions
     */
    public static List<SyncPromptSpecification> all() {
        return List.of(
                designBuckPrompt(),
                designLlcPrompt(),
                thermalAuditPrompt(),
                debugConvergencePrompt(),
                emiFilterDesignPrompt(),
                comparePfcTopologiesPrompt()
        );
    }

    private static McpSchema.PromptArgument arg(String name, String description, boolean required) {
        return McpSchema.PromptArgument.builder(name)
                .description(description)
                .required(required)
                .build();
    }

    private static McpSchema.GetPromptResult promptResult(String description, String text) {
        McpSchema.PromptMessage msg = McpSchema.PromptMessage.builder(
                McpSchema.Role.USER,
                McpSchema.TextContent.builder(text).build())
                .build();
        return McpSchema.GetPromptResult.builder(List.of(msg))
                .description(description)
                .build();
    }

    private static SyncPromptSpecification designBuckPrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("design-buck")
                .title("Design Buck Converter")
                .description("End-to-end synchronous/asynchronous buck converter synthesis, verification, and report workflow.")
                .arguments(List.of(
                        arg("vin", "Input DC voltage (V)", true),
                        arg("vout", "Target output DC voltage (V)", true),
                        arg("iout", "Load current (A)", true),
                        arg("fsw", "Switching frequency (Hz)", false)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Design a GeckoCIRCUITS buck converter for Vin=%s V, Vout=%s V, Iout=%s A, fsw=%s Hz. "
                            + "1) Check gecko_catalog and gecko://reference/workflow. "
                            + "2) Synthesize the .ipes file with gecko_create_circuit and validate at level='compile'. "
                            + "3) Verify transient convergence with gecko_verify_simulation. "
                            + "4) Check Vout regulation and ripple via gecko_check_specs. "
                            + "5) Render visual feedback with gecko_render_schematic_png and gecko_plot_waveforms_png.",
                    a.getOrDefault("vin", "48"),
                    a.getOrDefault("vout", "12"),
                    a.getOrDefault("iout", "5"),
                    a.getOrDefault("fsw", "100000"));
            return promptResult(prompt.description(), text);
        });
    }

    private static SyncPromptSpecification designLlcPrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("design-llc")
                .title("Design Half-Bridge LLC")
                .description("Generate, sweep, and verify a resonant half-bridge LLC DC/DC converter.")
                .arguments(List.of(
                        arg("vin", "Nominal DC bus voltage (V)", true),
                        arg("vout", "Output DC voltage (V)", true),
                        arg("power_w", "Rated output power (W)", true)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Design a half-bridge LLC resonant converter for Vin=%s V, Vout=%s V, P=%s W. "
                            + "1) Call gecko_setup_llc_project to generate the baseline circuit and tank values. "
                            + "2) Run gecko_sweep across switching frequency and load corners. "
                            + "3) Verify switching losses and waveform quality with gecko_plot_waveforms_png. "
                            + "4) Export a printable design report with gecko_export_report.",
                    a.getOrDefault("vin", "400"),
                    a.getOrDefault("vout", "48"),
                    a.getOrDefault("power_w", "1000"));
            return promptResult(prompt.description(), text);
        });
    }

    private static SyncPromptSpecification thermalAuditPrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("thermal-audit")
                .title("Electro-Thermal Audit")
                .description("Audit semiconductor conduction/switching losses and junction temperatures against safe margins.")
                .arguments(List.of(
                        arg("circuit_path", "Path to the .ipes file", true),
                        arg("max_tj_c", "Maximum allowed junction temperature (°C)", false)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Perform an electro-thermal audit on '%s' with Tj limit %s °C. "
                            + "1) Inspect components with gecko_inspect_circuit and gecko_list_signals. "
                            + "2) Run gecko_simulate and gecko_check_specs for max_tj_c and total_loss_w. "
                            + "3) Use gecko_apply_edits to tune R_th/C_th or gate resistance if Tj exceeds margin. "
                            + "4) Finish with gecko_export_report.",
                    a.getOrDefault("circuit_path", "circuit.ipes"),
                    a.getOrDefault("max_tj_c", "125"));
            return promptResult(prompt.description(), text);
        });
    }

    private static SyncPromptSpecification debugConvergencePrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("debug-convergence")
                .title("Debug Convergence & Ringing")
                .description("Diagnose timestep aliasing, trapezoidal ringing, floating nodes, or solver blowups.")
                .arguments(List.of(
                        arg("circuit_path", "Path to the .ipes file", true)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Diagnose convergence or numerical issues in '%s'. "
                            + "1) Run gecko_validate_circuit with level='compile'. "
                            + "2) Run gecko_verify_simulation comparing dt vs dt/2 and BE vs TRZ. "
                            + "3) Render schematic and waveforms with gecko_render_schematic_png and gecko_plot_waveforms_png. "
                            + "4) Recommend minimal atomic fixes via gecko_apply_edits.",
                    a.getOrDefault("circuit_path", "circuit.ipes"));
            return promptResult(prompt.description(), text);
        });
    }

    private static SyncPromptSpecification emiFilterDesignPrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("emi-filter-design")
                .title("Harmonics & EMI Filter Design")
                .description("Analyze input current harmonics against IEC 61000-3-2 and verify LC filter attenuation.")
                .arguments(List.of(
                        arg("circuit_path", "Path to the .ipes file", true),
                        arg("signal", "Input current signal name", true)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Analyze harmonics and EMI filtering for signal '%s' in '%s'. "
                            + "1) Run gecko_fft_analysis with standard='iec61000-3-2' over steady-state mains cycles. "
                            + "2) For conducted EMI above 150 kHz, add a native LISN (type 13, preset 0=CISPR 16-1-2, 1=CISPR 25, 2=MIL-STD-461 — exposing '<name>_meas') and a node_a/node_b common-mode voltage probe (see gecko://reference/workflow Cookbook 6). "
                            + "3) Identify failing harmonic orders, THD %%, and switching-frequency peaks. "
                            + "4) Insert or tune an LC/EMI filter stage with gecko_apply_edits. "
                            + "5) Re-run gecko_fft_analysis and gecko_bode_sweep to confirm attenuation.",
                    a.getOrDefault("signal", "I_in"),
                    a.getOrDefault("circuit_path", "circuit.ipes"));
            return promptResult(prompt.description(), text);
        });
    }

    private static SyncPromptSpecification comparePfcTopologiesPrompt() {
        McpSchema.Prompt prompt = McpSchema.Prompt.builder("compare-pfc-topologies")
                .title("Compare PFC Topologies")
                .description("Benchmark multiple PFC topologies across load corners, cost, MCU tier, conduction/switching losses, and EMC/harmonics.")
                .arguments(List.of(
                        arg("min_power_w", "Minimum load power (W)", true),
                        arg("max_power_w", "Maximum load power (W)", true),
                        arg("v_grid_rms", "Mains RMS voltage (V)", false),
                        arg("v_dc", "DC bus voltage (V)", false),
                        arg("priority", "Primary optimization priority (e.g. cost, emc, efficiency)", false)
                ))
                .build();
        return new SyncPromptSpecification(prompt, (exchange, req) -> {
            Map<String, Object> a = req.arguments() != null ? req.arguments() : Map.of();
            String text = String.format(
                    "Run a comparative PFC topology study from %s W to %s W (mains %s Vrms, bus %s Vdc, priority: %s). "
                            + "1) Read gecko://reference/workflow, gecko://reference/topologies, and gecko_catalog. "
                            + "2) Author 5 distinct topologies (e.g., 1-ph CCM boost, 2-ph interleaved, 3-ph interleaved, dual-boost semi-bridgeless, totem-pole bridgeless) "
                            + "with a native CISPR-16 LISN (type 13, preset=0), node_a/node_b CM voltage probes, and MOSFET u_forward > 0 where body-diode freewheeling applies. "
                            + "3) Validate each with gecko_validate_circuit (level='compile') and export schematics with gecko_render_schematic_png. "
                            + "4) Verify numerical convergence with gecko_verify_simulation, then run gecko_sweep across min, mid, and max load resistances (using parameter_overrides). "
                            + "5) Run dual-stage gecko_fft_analysis (50 Hz IEC 61000-3-2 + short fine-dt switching-ripple burst near mains peak) and gecko_measure_metrics. "
                            + "6) Capture scope PNGs with gecko_plot_waveforms_png, combine simulated conduction losses (P_cond_*) with analytical switching-loss estimates (P_sw_* is 0 without loss curves), and compile a comparative report covering BOM cost, MCU tier, EMC filter effort, pros, and cons.",
                    a.getOrDefault("min_power_w", "500"),
                    a.getOrDefault("max_power_w", "3600"),
                    a.getOrDefault("v_grid_rms", "230"),
                    a.getOrDefault("v_dc", "400"),
                    a.getOrDefault("priority", "low cost and EMC"));
            return promptResult(prompt.description(), text);
        });
    }
}
