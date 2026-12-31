package gecko.mcp;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SuiteReportRenderer} covering RFC 4180 escaping,
 * Markdown/HTML escaping, sparkline edge cases, and {@code shouldRenderFigure}.
 */
class SuiteReportRendererTest {

    @Test
    void csvCellEscapesCommaQuoteCrAndLf() {
        assertEquals("", SuiteReportRenderer.csvCell(null));
        assertEquals("simple", SuiteReportRenderer.csvCell("simple"));
        assertEquals("\"a,b\"", SuiteReportRenderer.csvCell("a,b"));
        assertEquals("\"a\"\"b\"", SuiteReportRenderer.csvCell("a\"b"));
        assertEquals("\"a\nb\"", SuiteReportRenderer.csvCell("a\nb"));
        assertEquals("\"a\rb\"", SuiteReportRenderer.csvCell("a\rb"));
    }

    @Test
    void sparklinesSvgHandlesEmptySinglePointAndAllNonFinite() {
        assertEquals("", SuiteReportRenderer.renderSparklinesSvg(List.of()));
        assertEquals("", SuiteReportRenderer.renderSparklinesSvg(
                List.of(new TestSuiteRunner.SparklineTrace("s", new double[]{1.0}))));
        assertEquals("", SuiteReportRenderer.renderSparklinesSvg(
                List.of(new TestSuiteRunner.SparklineTrace("s", new double[]{Double.NaN, Double.POSITIVE_INFINITY}))));
        String svg = SuiteReportRenderer.renderSparklinesSvg(
                List.of(new TestSuiteRunner.SparklineTrace("<v>", new double[]{0.0, 1.0, 2.0})));
        assertTrue(svg.contains("<svg"));
        assertTrue(svg.contains("&lt;v&gt;"));
    }

    @Test
    void markdownAndHtmlReportsEscapeSpecialCharacters() {
        TestSuiteRunner.ScenarioOutcome o = new TestSuiteRunner.ScenarioOutcome(
                "sc|<1>", "Cat & <Tag>", "C:/tmp/a.ipes", "FAIL",
                Map.of("R.1", 10.0), 120L, 10,
                Map.of("m1", 1.234),
                List.of(Map.of("name", "c<1>", "measured", 1.0, "passed", false)),
                List.of(), Map.of(), "<err>", List.of(), null, null, null, null);
        String md = SuiteReportRenderer.renderMarkdownReport(
                "Title | <1>", Path.of("C:/tmp/a.ipes"), 1, true,
                1e-6, 1e-3, "FAIL", 0, 1, 0, 120L, List.of(o), null, Map.of());
        assertTrue(md.contains("sc\\|<1>"));
        assertTrue(md.contains("a.ipes"));

        String html = SuiteReportRenderer.renderHtmlReport(
                "Title <script>", Path.of("C:/tmp/a.ipes"), 1, true,
                1e-6, 1e-3, "FAIL", 0, 1, 0, 120L, List.of(o), null);
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("sc|&lt;1&gt;"));
        assertTrue(html.contains("&lt;err&gt;"));
    }

    @Test
    void shouldRenderFigureModes() {
        List<?> panels = List.of(Map.of("title", "p1"));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("a", 0, "PASS", null, "all"));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("a", 0, "PASS", List.of(), "all"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("a", 0, "PASS", panels, "first_and_failed"));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("b", 1, "PASS", panels, "first_and_failed"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("b", 1, "FAIL", panels, "first_and_failed"));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("a", 0, "PASS", panels, "failed"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("b", 1, "PASS", panels, "all"));
        assertTrue(SuiteReportRenderer.shouldRenderFigure("Target", 2, "PASS", panels, List.of("target")));
        assertFalse(SuiteReportRenderer.shouldRenderFigure("Other", 2, "PASS", panels, List.of("target")));
    }
}
