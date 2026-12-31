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

    @Test
    void floatPanelsHandleNanEmptySingleSampleMissingRefDarkThemeAndWrapDegZeroCopy() throws Exception {
        double[] tEmpty = {};
        double[] tOne = {0.001};
        double[] tMulti = {0.0, 0.001, 0.002, 0.003};
        float[] nanArr = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN};
        float[] oneArr = {42.0f};
        float[] rawArr = {0.5f, 1.5f, 2.5f, 3.5f};

        java.util.List<String> missingRef = new java.util.ArrayList<>();
        java.util.List<VisualRenderer.PanelSpec> pRef = VisualRenderer.buildPanelsFromFloatSpecs(
                java.util.List.of(Map.of(
                        "title", "Missing Ref",
                        "series", java.util.List.of(
                                Map.of("signal", "sig", "ref_signal", "missing_ref", "expr", "diff")))),
                tMulti, Map.of("sig", rawArr), true, missingRef);
        assertEquals(java.util.List.of("missing_ref"), missingRef,
                "missingSignals must record ref_signal when ref_signal is missing");
        assertTrue(pRef.get(0).series().isEmpty());

        java.util.List<VisualRenderer.PanelSpec> pEdge = VisualRenderer.buildPanelsFromFloatSpecs(
                java.util.List.of(
                        Map.of("title", "Empty", "series", java.util.List.of()),
                        Map.of("title", "NaN/Inf", "series", java.util.List.of(
                                Map.of("signal", "n", "label", "nan_trace"))),
                        Map.of("title", "Wrap Zero-Copy", "series", java.util.List.of(
                                Map.of("signal", "sig", "wrap_deg", true, "label", "wrapped_zc")))),
                tMulti, Map.of("n", nanArr, "sig", rawArr), true, null);
        // Zero-copy fast path preserved when wrap_deg=true with expr=raw, scale=1, offset=0
        assertNotNull(pEdge.get(2).series().get(0).floatValues());
        assertNull(pEdge.get(2).series().get(0).values());
        byte[] darkPng = VisualRenderer.renderMultiPanelPng("Dark Edge", "sub", pEdge, true, 640, 480);
        assertEquals((byte) 0x89, darkPng[0]);
        assertTrue(darkPng.length > 500);

        // Single-sample envelope and wrapped angle traces render cleanly without exception
        java.util.List<VisualRenderer.PanelSpec> pSingle = VisualRenderer.buildPanelsFromFloatSpecs(
                java.util.List.of(Map.of(
                        "title", "Single Sample",
                        "series", java.util.List.of(
                                Map.of("signal", "s", "label", "env_1"),
                                Map.of("signal", "s", "wrap_deg", true, "label", "wrap_1")))),
                tOne, Map.of("s", oneArr), false, null);
        byte[] singlePng = VisualRenderer.renderMultiPanelPng("Single", "", pSingle, false, 480, 320);
        assertTrue(singlePng.length > 300);

        // Guard null/empty time in SeriesSpec.sampleCount()
        VisualRenderer.SeriesSpec nullTime = new VisualRenderer.SeriesSpec(
                "nullt", null, null, rawArr, java.awt.Color.RED, 1.0f, false, false);
        assertEquals(0, nullTime.sampleCount());
        assertTrue(VisualRenderer.buildPanelsFromFloatSpecs(
                java.util.List.of(Map.of("title", "T", "series", java.util.List.of(Map.of("signal", "s")))),
                tEmpty, Map.of("s", oneArr), false, null).get(0).series().get(0).sampleCount() == 0);

        // Top-level default start_time / end_time honored when per-panel bounds are omitted
        java.util.List<VisualRenderer.PanelSpec> pBounds = VisualRenderer.buildPanelsFromFloatSpecs(
                java.util.List.of(Map.of("title", "Default Bounds",
                        "series", java.util.List.of(Map.of("signal", "sig")))),
                tMulti, Map.of("sig", rawArr), false, null, 0.001, 0.002);
        assertEquals(0.001, pBounds.get(0).tStart(), 1e-12);
        assertEquals(0.002, pBounds.get(0).tEnd(), 1e-12);

        // > 12 panels rejected cleanly
        java.util.List<Map<String, Object>> tooMany = new java.util.ArrayList<>();
        for (int i = 0; i < 13; i++) {
            tooMany.add(Map.of("title", "P" + i, "series", java.util.List.of(Map.of("signal", "sig"))));
        }
        assertThrows(IllegalArgumentException.class,
                () -> VisualRenderer.renderWaveformsPng(Path.of("unused.ipes"), Map.of("panels", tooMany)));
    }
}
