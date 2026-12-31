package gecko.mcp;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stdio MCP server and standalone headless CLI exposing the GeckoCIRCUITS engine
 * (and optional live GUI co-design bridge) to both LLM clients and scripts.
 * <pre>
 * java -jar gecko-mcp.jar [mcp|suite|call|inspect|validate|signals|tools|version|help]
 * </pre>
 * All diagnostics go to stderr; stdout carries only the MCP protocol (or CLI output).
 */
public final class GeckoMcpServer {

    private static final String SERVER_NAME = "gecko-circuits";
    private static final String SERVER_VERSION = "2.0.0";
    private static final int REQUIRED_JDK_FEATURE = 25;

    private GeckoMcpServer() {
    }

    /** Ensures the JVM is strictly JDK 25. */
    static void requireJdk25() {
        requireJdk25(Runtime.version().feature());
    }

    /** Ensures the provided Java feature version is strictly 25. */
    static void requireJdk25(int featureVersion) {
        if (featureVersion != REQUIRED_JDK_FEATURE) {
            throw new IllegalStateException(
                    "GeckoCIRCUITS requires JDK 25 exclusively (running on JDK " + featureVersion + ").");
        }
    }

    /** Dispatches standalone CLI subcommands for unit testing without calling {@code System.exit}. */
    static int runCli(String[] args, java.io.InputStream in, java.io.PrintStream out, java.io.PrintStream err) {
        String cmd = args[0].toLowerCase(java.util.Locale.ROOT);
        if ("tools".equals(cmd)) {
            JsonMapper mapper = JsonMapper.builder().build();
            out.println(mapper.writeValueAsString(buildToolsManifest()));
            return 0;
        }
        if ("version".equals(cmd) || "--version".equals(cmd)) {
            out.println(formatVersion());
            return 0;
        }
        if ("suite".equals(cmd) || "call".equals(cmd) || "inspect".equals(cmd)
                || "validate".equals(cmd) || "signals".equals(cmd)
                || "help".equals(cmd) || "--help".equals(cmd) || "-h".equals(cmd)) {
            return TestSuiteCli.execute(args, in, out, err);
        }
        err.println("Unknown subcommand: " + args[0]
                + " (expected: mcp | suite | call | inspect | validate | signals | tools | version | help)");
        return 2;
    }

    public static void main(String[] args) {
        try {
            requireJdk25();
        } catch (IllegalStateException e) {
            System.err.println("[gecko-mcp] " + e.getMessage());
            System.exit(2);
        }

        if (args.length > 0 && !"mcp".equalsIgnoreCase(args[0])) {
            int code = runCli(args, System.in, System.out, System.err);
            if (code != 0) {
                System.exit(code);
            }
            return;
        }

        java.io.PrintStream mcpOut = System.out;
        System.setOut(System.err);

        JacksonMcpJsonMapper json = new JacksonMcpJsonMapper(JsonMapper.builder().build());
        var transport = new StdioServerTransportProvider(json, System.in, mcpOut);
        var builder = McpServer.sync(transport)
                .serverInfo(SERVER_NAME, SERVER_VERSION)
                .instructions("""
                        GeckoCIRCUITS Headless Power Electronics Simulation Server.
                        No access to the GeckoCIRCUITS source code is required.
                        Start by reading `gecko://reference/workflow` (copy-paste cookbooks) and calling `gecko_catalog`
                        (authoritative pinouts, parameter names, defaults, and `headless_executable` flags).
                        Recommended loop: gecko_create_circuit -> gecko_validate_circuit (level='compile') ->
                        gecko_render_schematic_png (inspect layout) -> gecko_verify_simulation ->
                        gecko_simulate / gecko_sweep (parameter_overrides) -> gecko_fft_analysis / gecko_measure_metrics ->
                        gecko_plot_waveforms_png / gecko_export_report.
                        Key physics & modeling notes:
                        - Check `headless_executable` in `gecko_catalog` (all power-electronics and electric-machine components — including PMSM, SM, IM, DC/Universal motors, LISN, OPAMP, RELUCTANCE_COIL, NONLINEAR_RELUCTANCE, TH_AMBIENT, TH_PvCHIP, and TH_MODUL — run natively headlessly).
                        - `MOSFET` conducts bidirectionally when gated ON; set `u_forward > 0` (slot 1) to enable its reverse body diode during dead time.
                        - `P_loss_*` / `P_cond_*` reflect piecewise-linear conduction losses (`r_on`, `u_forward`). `P_sw_*` uses a generic default switching-energy preset unless custom device loss models are configured — rely on `P_cond_*` and steady-state `P_out / P_in` for conduction-accurate efficiency.
                        - Native `control.blocks` support both explicit `wires` (auto-routed collision-free or manual `x`/`y`) and label-based `in_signals` matched to `output_label`.
                        - For digital PWM in `script_blocks`, use `dt <= 1 / (500 * f_sw)`. See `gecko://reference/script-blocks`.
                        - Every galvanically isolated or floating subcircuit needs a ground `'0'` reference (or `1 MOhm` bleed resistor to `'0'`). Never tie both AC neutral and DC-bus minus to `'0'` in bridgeless PFCs or full-bridge inverters.
                        """)
                .capabilities(McpSchema.ServerCapabilities.builder()
                        .tools(true)
                        .resources(true, false)
                        .prompts(true)
                        .build());

        for (GeckoTools.ToolSpec tool : GeckoTools.all()) {
            builder.tools(toSpecification(json, tool));
            System.err.println("[gecko-mcp] registered tool: " + tool.name());
        }

        for (var res : McpResources.all()) {
            builder.resources(res);
            System.err.println("[gecko-mcp] registered resource: " + res.resource().uri());
        }

        for (var prompt : McpPrompts.all()) {
            builder.prompts(prompt);
            System.err.println("[gecko-mcp] registered prompt: " + prompt.prompt().name());
        }

        builder.build();
        System.err.println("[gecko-mcp] server ready on stdio");
    }

    /** Builds the structured CLI manifest describing all registered tools, resources, and prompts. */
    static Map<String, Object> buildToolsManifest() {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("server", SERVER_NAME);
        manifest.put("version", SERVER_VERSION);
        List<Map<String, Object>> tools = GeckoTools.all().stream()
                .map(t -> Map.<String, Object>of(
                        "name", t.name(),
                        "description", t.description(),
                        "inputSchema", t.inputSchema()))
                .toList();
        manifest.put("tool_count", tools.size());
        manifest.put("tools", tools);
        manifest.put("resources", McpResources.all().stream().map(r -> r.resource().uri()).toList());
        manifest.put("prompts", McpPrompts.all().stream().map(p -> p.prompt().name()).toList());
        return manifest;
    }

    /** Formats the compact CLI version banner including registered counts. */
    static String formatVersion() {
        return SERVER_NAME + " " + SERVER_VERSION
                + " (tools=" + GeckoTools.all().size()
                + ", resources=" + McpResources.all().size()
                + ", prompts=" + McpPrompts.all().size() + ")";
    }

    private static McpServerFeatures.SyncToolSpecification toSpecification(
            JacksonMcpJsonMapper json, GeckoTools.ToolSpec tool) {
        McpSchema.Tool schema = McpSchema.Tool.builder(tool.name(), tool.inputSchema())
                .description(tool.description())
                .build();
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(schema)
                .callHandler((exchange, request) -> {
                    try {
                        Object result = tool.handler().apply(request.arguments() == null
                                ? Map.of() : request.arguments());
                        if (result instanceof GeckoTools.RichToolResult rich) {
                            return McpSchema.CallToolResult.builder()
                                    .addTextContent(json.writeValueAsString(rich.metadata()))
                                    .addContent(McpSchema.ImageContent.builder(rich.base64Data(), rich.mimeType()).build())
                                    .build();
                        }
                        return McpSchema.CallToolResult.builder()
                                .addTextContent(json.writeValueAsString(result))
                                .build();
                    } catch (Throwable t) {
                        System.err.println("[gecko-mcp] tool error in " + tool.name() + ":");
                        t.printStackTrace(System.err);
                        String msg = t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage());
                        return McpSchema.CallToolResult.builder()
                                .addTextContent(msg)
                                .isError(true)
                                .build();
                    }
                })
                .build();
    }
}
