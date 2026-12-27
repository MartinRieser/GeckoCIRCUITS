package gecko.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VisualAndReportToolsTest {

    private static Path copyFixture(Path dir, String name) throws Exception {
        try (InputStream in = VisualAndReportToolsTest.class.getResourceAsStream("/fixtures/" + name)) {
            assertNotNull(in);
            Path out = dir.resolve(name);
            Files.write(out, in.readAllBytes());
            return out;
        }
    }

    @Test
    void rendersSchematicAndWaveformPngsAndHtmlReport(@TempDir Path dir) throws Exception {
        Path circuit = copyFixture(dir, "rc-lowpass.ipes");

        Path schPng = dir.resolve("schematic.png");
        GeckoTools.RichToolResult schRes = VisualRenderer.renderSchematicPng(circuit, schPng, "light", 800, 500);
        assertEquals("image/png", schRes.mimeType());
        byte[] schBytes = Base64.getDecoder().decode(schRes.base64Data());
        assertEquals((byte) 0x89, schBytes[0]);
        assertEquals((byte) 0x50, schBytes[1]); // 'P'
        assertEquals((byte) 0x4E, schBytes[2]); // 'N'
        assertEquals((byte) 0x47, schBytes[3]); // 'G'
        assertTrue(Files.exists(schPng));

        Path wavePng = dir.resolve("waveforms.png");
        GeckoTools.RichToolResult waveRes = VisualRenderer.renderWaveformsPng(circuit, Map.of(
                "duration", 0.002,
                "dt", 1e-6,
                "output_path", wavePng.toString(),
                "layout", "stacked"));
        assertEquals("image/png", waveRes.mimeType());
        assertTrue(Files.size(wavePng) > 1000);

        Path reportHtml = dir.resolve("report.html");
        Map<String, Object> reportRes = HtmlReportExporter.exportReport(Map.of(
                "circuit_path", circuit.toString(),
                "output_path", reportHtml.toString(),
                "duration", 0.002,
                "dt", 1e-6,
                "include_simulation", true));
        assertEquals("SUCCESS", reportRes.get("status"));
        String html = Files.readString(reportHtml, StandardCharsets.UTF_8);
        assertTrue(html.startsWith("<!doctype html>"));
        assertTrue(html.contains("<svg"));
        assertTrue(html.contains("@media print"));
    }

    @Test
    void rendersMultiPanelScopeWithDerivedAndWrappedChannels(@TempDir Path dir) throws Exception {
        Path circuit = copyFixture(dir, "rc-lowpass.ipes");
        Path outPng = dir.resolve("multipanel.png");
        GeckoTools.RichToolResult res = VisualRenderer.renderWaveformsPng(circuit, Map.of(
                "duration", 0.002,
                "dt", 1e-5,
                "signals", java.util.List.of("n1", "u_out"),
                "theme", "light",
                "title", "Multi-Panel Scope",
                "subtitle", "RC lowpass test",
                "output_path", outPng.toString(),
                "panels", java.util.List.of(
                        Map.of(
                                "title", "Voltages",
                                "y_label", "V",
                                "hlines", java.util.List.of(Map.of("label", "ref", "y", 5.0, "color", "red")),
                                "series", java.util.List.of(
                                        Map.of("signal", "n1", "label", "v_in", "color", "blue", "width", 1.8),
                                        Map.of("signal", "u_out", "label", "v_out", "color", "green", "dashed", true))),
                        Map.of(
                                "title", "Derived Difference & Wrapped Angle",
                                "y_label", "deg / V",
                                "series", java.util.List.of(
                                        Map.of("signal", "n1", "ref_signal", "u_out", "expr", "diff", "label", "n1 - u_out"),
                                        Map.of("signal", "u_out", "expr", "wrap_deg", "scale", 0.5, "label", "wrapped"),
                                        Map.of("signal", "n1", "ref_signal", "u_out", "expr", "angle_error_deg", "scale", 1.0, "label", "ang_err"))))));
        assertEquals("image/png", res.mimeType());
        assertEquals("multi_panel", res.metadata().get("layout"));
        assertEquals(2, res.metadata().get("panels_rendered"));
        byte[] bytes = Base64.getDecoder().decode(res.base64Data());
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals((byte) 0x50, bytes[1]);
        assertTrue(Files.size(outPng) > 2000);

        // Unknown signal throws clearly instead of returning blank SUCCESS
        assertThrows(IllegalArgumentException.class, () -> VisualRenderer.renderWaveformsPng(circuit, Map.of(
                "duration", 0.001, "dt", 1e-5,
                "panels", java.util.List.of(Map.of(
                        "title", "Missing",
                        "series", java.util.List.of(Map.of("signal", "does_not_exist")))))));
    }
}
