package gecko.rest.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit tests for HealthController endpoints.
 * Uses MockMvc to test the controller layer in isolation.
 */
@WebMvcTest(HealthController.class)
@Import(gecko.rest.config.TestSecurityConfig.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void health_returnsUpStatus() throws Exception {
        mockMvc.perform(get("/api/health")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.version").exists())
                .andExpect(jsonPath("$.semver").exists())
                .andExpect(jsonPath("$.buildTag").exists());
    }

    @Test
    void info_returnsApiMetadata() throws Exception {
        mockMvc.perform(get("/api/info")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("GeckoCIRCUITS REST API"))
                .andExpect(jsonPath("$.version").exists())
                .andExpect(jsonPath("$.semver").exists())
                .andExpect(jsonPath("$.buildTag").exists())
                .andExpect(jsonPath("$.status").value("running"));
    }

    @Test
    void versionHelpers_mapCalverAndSemverConsistently() {
        org.junit.jupiter.api.Assertions.assertEquals("26.52.0", HealthController.computeSemver("52-2026"));
        org.junit.jupiter.api.Assertions.assertEquals("v52-2026", HealthController.computeBuildTag("52-2026"));
        org.junit.jupiter.api.Assertions.assertEquals("3.1.0", HealthController.computeSemver("v3.1.0-rc.1"));
        org.junit.jupiter.api.Assertions.assertEquals("v3.1.0-rc.1", HealthController.computeBuildTag("v3.1.0-rc.1"));
    }

    @Test
    void computeSemver_rejectsOutOfRangeCalverWeekOrYear() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> HealthController.computeSemver("0-2026"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> HealthController.computeSemver("54-2026"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> HealthController.computeSemver("10-1999"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> HealthController.computeSemver("10-2256"));
    }

    @Test
    void docs_returnsDocumentationLinks() throws Exception {
        mockMvc.perform(get("/api/docs")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.swagger-ui").value("/swagger-ui.html"))
                .andExpect(jsonPath("$.api-docs").value("/api-docs"));
    }
}
