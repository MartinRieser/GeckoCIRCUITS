package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link TestSuiteCli} and strict JDK 25 gating in {@link GeckoMcpServer}.
 */
class TestSuiteCliTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static Path createSimpleFixture(Path out) throws Exception {
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.002, "dt", 1e-5, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_DC", "type", "DC_VOLTAGE", "nodes", List.of("in", "0"),
                                "parameters", Map.of("voltage", 10.0)),
                        Map.of("name", "R_LOAD", "type", "RESISTOR", "nodes", List.of("in", "0"),
                                "parameters", Map.of("resistance", 5.0))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "VM_IN", "type", "VOLTMETER", "node_a", "in", "node_b", "0",
                                        "signal_name", "v_in"),
                                Map.of("name", "AM_IN", "type", "AMMETER", "target_component", "R_LOAD",
                                        "signal_name", "i_load"))));
        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        return out;
    }

    private record CliRun(int exitCode, String stdout, String stderr) {
    }

    private static CliRun runCli(String stdinText, String... args) {
        ByteArrayInputStream in = new ByteArrayInputStream(
                stdinText != null ? stdinText.getBytes(StandardCharsets.UTF_8) : new byte[0]);
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = TestSuiteCli.execute(
                args, in,
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        return new CliRun(code,
                outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8));
    }

    @Test
    void requireJdk25AcceptsOnly25() {
        assertDoesNotThrow(() -> GeckoMcpServer.requireJdk25(25));
        assertThrows(IllegalStateException.class, () -> GeckoMcpServer.requireJdk25(21));
        assertThrows(IllegalStateException.class, () -> GeckoMcpServer.requireJdk25(26));
        assertThrows(IllegalStateException.class, () -> GeckoMcpServer.requireJdk25(17));
    }

    @Test
    void helpAndUnknownSubcommand() {
        CliRun help = runCli(null, "help");
        assertEquals(0, help.exitCode);
        assertTrue(help.stdout.contains("suite <suite.json|->"));

        CliRun empty = runCli(null);
        assertEquals(0, empty.exitCode);

        CliRun bad = runCli(null, "bogus");
        assertEquals(2, bad.exitCode);
        assertTrue(bad.stderr.contains("Unknown subcommand"));

        CliRun tools = runCli(null, "tools");
        assertEquals(0, tools.exitCode, tools.stderr);
        assertTrue(tools.stdout.contains("\"tool_count\""));

        CliRun version = runCli(null, "version");
        assertEquals(0, version.exitCode, version.stderr);
        assertTrue(version.stdout.contains("gecko-circuits"));

        CliRun versionFlag = runCli(null, "--version");
        assertEquals(0, versionFlag.exitCode, versionFlag.stderr);
        assertTrue(versionFlag.stdout.contains("gecko-circuits"));
    }

    @Test
    void suiteCommandSupportsPassFailStdinCsvAndFlags(@TempDir Path tempDir) throws Exception {
        Path fixture = createSimpleFixture(tempDir.resolve("rc_cli.ipes"));
        Path csvDir = tempDir.resolve("csvs");
        Path outJson = tempDir.resolve("out.json");
        Path suiteFile = tempDir.resolve("suite.json");

        Map<String, Object> passSuite = Map.of(
                "title", "CLI Pass Suite",
                "circuit_path", fixture.getFileName().toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "scenarios", List.of(Map.of(
                        "name", "nom",
                        "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0)))));
        Files.writeString(suiteFile, JSON.writeValueAsString(passSuite), StandardCharsets.UTF_8);

        CliRun passRun = runCli(null,
                "suite", suiteFile.toString(),
                "--out", outJson.toString(),
                "--export-csv-dir", csvDir.toString(),
                "--strict-overrides",
                "--max-parallel", "2",
                "--max-points", "500");
        assertEquals(0, passRun.exitCode, passRun.stderr);
        assertTrue(Files.exists(outJson));
        assertTrue(Files.exists(csvDir.resolve("nom.csv")));
        assertTrue(passRun.stderr.contains("[gecko-suite] DONE status=PASS"));

        // Failing suite via stdin returns exit code 1
        Map<String, Object> failSuite = Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "scenarios", List.of(Map.of(
                        "name", "fail_case",
                        "checks", List.of(Map.of("name", "too_high", "signal", "v_in", "metric", "mean", "min", 50.0)))));
        CliRun failRun = runCli(JSON.writeValueAsString(failSuite), "suite", "-", "--quiet");
        assertEquals(1, failRun.exitCode, failRun.stderr);
        assertTrue(failRun.stdout.contains("\"status\" : \"FAIL\""));
        assertFalse(failRun.stderr.contains("[gecko-suite] DONE"), "--quiet must silence DONE line");

        // Explicit JSON progress: false suppresses progress output even without --quiet
        Map<String, Object> noProgressSuite = Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "progress", false,
                "scenarios", List.of(Map.of(
                        "name", "silent_case",
                        "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0)))));
        CliRun silentRun = runCli(JSON.writeValueAsString(noProgressSuite), "suite", "-");
        assertEquals(0, silentRun.exitCode, silentRun.stderr);
        assertFalse(silentRun.stderr.contains("silent_case"), "Explicit progress=false must not log scenario progress");

        // UTF-8 BOM prefix (common from Windows PowerShell 5.1 Set-Content -Encoding UTF8) is accepted
        CliRun bomRun = runCli("\uFEFF" + JSON.writeValueAsString(Map.of(
                "circuit_path", fixture.toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "scenarios", List.of(Map.of(
                        "name", "bom_ok",
                        "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0)))))),
                "suite", "-", "--quiet");
        assertEquals(0, bomRun.exitCode, bomRun.stderr);

        // Error paths return exit code 2
        assertEquals(2, runCli(null, "suite").exitCode);
        assertEquals(2, runCli(null, "suite", tempDir.resolve("missing.json").toString()).exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--bad-flag").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--max-parallel", "0").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--max-points", "abc").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--out").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--checkpoint").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--timeout-seconds", "-5").exitCode);
        assertEquals(2, runCli(null, "suite", suiteFile.toString(), "--timeout-seconds", "abc").exitCode);
    }

    @Test
    void suiteCommandSupportsCheckpointResumeAndTimeoutFlags(@TempDir Path tempDir) throws Exception {
        Path fixture = createSimpleFixture(tempDir.resolve("ckpt_cli.ipes"));
        Path ckptFile = tempDir.resolve("suite.jsonl");
        Path outJson1 = tempDir.resolve("run1.json");
        Path outJson2 = tempDir.resolve("run2.json");
        Path suiteFile = tempDir.resolve("suite_ckpt.json");

        Map<String, Object> suite1 = Map.of(
                "title", "CLI Checkpoint Suite",
                "circuit_path", fixture.getFileName().toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "scenarios", List.of(
                        Map.of("name", "s1",
                                "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0)))));
        Files.writeString(suiteFile, JSON.writeValueAsString(suite1), StandardCharsets.UTF_8);

        CliRun run1 = runCli(null,
                "suite", suiteFile.toString(),
                "--checkpoint", ckptFile.toString(),
                "--timeout-seconds", "30",
                "--out", outJson1.toString(),
                "--quiet");
        assertEquals(0, run1.exitCode, run1.stderr);
        assertTrue(Files.exists(ckptFile));
        assertEquals(1, Files.readAllLines(ckptFile).size());

        // Add a second scenario and resume from checkpoint
        Map<String, Object> suite2 = Map.of(
                "title", "CLI Checkpoint Suite",
                "circuit_path", fixture.getFileName().toString(),
                "duration", 0.001,
                "dt", 1e-5,
                "scenarios", List.of(
                        Map.of("name", "s1",
                                "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0))),
                        Map.of("name", "s2",
                                "checks", List.of(Map.of("name", "v_ok", "signal", "v_in", "metric", "mean", "min", 9.0)))));
        Files.writeString(suiteFile, JSON.writeValueAsString(suite2), StandardCharsets.UTF_8);

        CliRun run2 = runCli(null,
                "suite", suiteFile.toString(),
                "--checkpoint", ckptFile.toString(),
                "--resume",
                "--timeout-seconds", "30",
                "--out", outJson2.toString(),
                "--quiet");
        assertEquals(0, run2.exitCode, run2.stderr);
        String out2Text = Files.readString(outJson2, StandardCharsets.UTF_8);
        assertTrue(out2Text.contains("\"resumed_scenarios\" : 1"), out2Text);
        assertTrue(out2Text.contains("\"total_scenarios\" : 2"), out2Text);
        assertEquals(2, Files.readAllLines(ckptFile).size());
    }

    @Test
    void callAndShortcutCommands(@TempDir Path tempDir) throws Exception {
        Path fixture = createSimpleFixture(tempDir.resolve("shortcut_cli.ipes"));
        Path pngOut = tempDir.resolve("schem.png");
        Path metaOut = tempDir.resolve("meta.json");

        CliRun status = runCli(null, "call", "gecko_server_status");
        assertEquals(0, status.exitCode, status.stderr);
        assertTrue(status.stdout.contains("\"status\" : \"READY\""));
        assertTrue(status.stdout.contains("\"java_feature_version\" : 25"));

        CliRun render = runCli(
                JSON.writeValueAsString(Map.of("circuit_path", fixture.toString(), "width", 480, "height", 320)),
                "call", "gecko_render_schematic_png", "-",
                "--out", metaOut.toString(),
                "--image-out", pngOut.toString());
        assertEquals(0, render.exitCode, render.stderr);
        assertTrue(Files.exists(pngOut));
        assertTrue(Files.size(pngOut) > 100);
        assertTrue(Files.exists(metaOut));

        CliRun unknownTool = runCli(null, "call", "no_such_tool");
        assertEquals(2, unknownTool.exitCode);
        assertTrue(unknownTool.stderr.contains("Unknown tool"));

        assertEquals(2, runCli(null, "call").exitCode);
        assertEquals(2, runCli(null, "call", "gecko_server_status", "--bogus").exitCode);
        assertEquals(2, runCli(null, "call", "gecko_server_status", tempDir.resolve("no_args.json").toString()).exitCode);

        // call with args JSON file resolves relative circuit_path against args file parent
        Path argsFile = tempDir.resolve("inspect_args.json");
        Files.writeString(argsFile, JSON.writeValueAsString(Map.of("circuit_path", fixture.getFileName().toString())));
        CliRun callFile = runCli(null, "call", "gecko_inspect_circuit", argsFile.toString());
        assertEquals(0, callFile.exitCode, callFile.stderr);
        assertTrue(callFile.stdout.contains("R_LOAD"));

        CliRun insp = runCli(null, "inspect", fixture.toString());
        assertEquals(0, insp.exitCode, insp.stderr);
        assertTrue(insp.stdout.contains("R_LOAD"));

        CliRun val = runCli(null, "validate", fixture.toString(), "--level", "compile");
        assertEquals(0, val.exitCode, val.stderr);

        CliRun sigs = runCli(null, "signals", fixture.toString());
        assertEquals(0, sigs.exitCode, sigs.stderr);
        assertTrue(sigs.stdout.contains("v_in"));

        assertEquals(2, runCli(null, "inspect").exitCode);
        assertEquals(2, runCli(null, "validate", fixture.toString(), "--bad").exitCode);

        // GeckoMcpServer.runCli dispatch (tools, version, --version, unknown)
        java.io.ByteArrayOutputStream gOut = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream gErr = new java.io.ByteArrayOutputStream();
        assertEquals(0, GeckoMcpServer.runCli(new String[]{"tools"},
                new java.io.ByteArrayInputStream(new byte[0]),
                new java.io.PrintStream(gOut, true, StandardCharsets.UTF_8),
                new java.io.PrintStream(gErr, true, StandardCharsets.UTF_8)));
        assertTrue(gOut.toString(StandardCharsets.UTF_8).contains("gecko_run_test_suite"));

        gOut.reset();
        assertEquals(0, GeckoMcpServer.runCli(new String[]{"--version"},
                new java.io.ByteArrayInputStream(new byte[0]),
                new java.io.PrintStream(gOut, true, StandardCharsets.UTF_8),
                new java.io.PrintStream(gErr, true, StandardCharsets.UTF_8)));
        assertFalse(gOut.toString(StandardCharsets.UTF_8).isBlank());

        assertEquals(2, GeckoMcpServer.runCli(new String[]{"no_such_cmd"},
                new java.io.ByteArrayInputStream(new byte[0]),
                new java.io.PrintStream(gOut, true, StandardCharsets.UTF_8),
                new java.io.PrintStream(gErr, true, StandardCharsets.UTF_8)));

        // --timeout-seconds 0 is accepted on CLI to disable timeout
        Path suiteJson = tempDir.resolve("s_zero_to.json");
        Files.writeString(suiteJson, JSON.writeValueAsString(Map.of(
                "circuit_path", fixture.getFileName().toString(),
                "duration", 0.0002, "dt", 1e-5,
                "scenarios", List.of(Map.of("name", "z")))));
        CliRun zeroTo = runCli(null, "suite", suiteJson.toString(), "--timeout-seconds", "0", "--quiet");
        assertEquals(0, zeroTo.exitCode, zeroTo.stderr);
    }
}
