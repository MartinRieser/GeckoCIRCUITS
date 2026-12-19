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
}
