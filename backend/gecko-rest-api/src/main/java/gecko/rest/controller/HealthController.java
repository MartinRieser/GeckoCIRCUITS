package gecko.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Health check and API info endpoints.
 * Provides basic status monitoring for the GeckoCIRCUITS REST API.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Health", description = "Health check and API information endpoints")
public class HealthController {

    private static final Pattern CALVER_PATTERN = Pattern.compile("^(\\d{1,2})-(\\d{4})$");

    @Value("${app.version:1.0.0}")
    private String appVersion;

    @Value("${app.description:GeckoCIRCUITS REST API}")
    private String appDescription;

    /**
     * Maps CalVer ({@code <week>-<year>}, e.g. {@code 52-2026}) to WiX/Tauri-safe
     * SemVer ({@code 26.52.0}), matching {@code scripts/desktop/set-version.py}.
     * SemVer strings drop any pre-release suffix.
     */
    static String computeSemver(String rawVersion) {
        String normalized = rawVersion == null ? "0.0.0" : rawVersion.trim();
        if (normalized.startsWith("v")) {
            normalized = normalized.substring(1);
        }
        Matcher calver = CALVER_PATTERN.matcher(normalized);
        if (calver.matches()) {
            int week = Integer.parseInt(calver.group(1));
            int year = Integer.parseInt(calver.group(2));
            if (week < 1 || week > 53) {
                throw new IllegalArgumentException("CalVer week out of range (1..53): " + week);
            }
            if (year < 2000 || year > 2255) {
                throw new IllegalArgumentException("CalVer year out of range for WiX major (2000..2255): " + year);
            }
            return (year - 2000) + "." + week + ".0";
        }
        int dash = normalized.indexOf('-');
        return dash > 0 ? normalized.substring(0, dash) : normalized;
    }

    /**
     * Formats the release/build tag string (e.g. {@code v52-2026}).
     */
    static String computeBuildTag(String rawVersion) {
        String normalized = rawVersion == null ? "unknown" : rawVersion.trim();
        if (normalized.isEmpty()) {
            return "unknown";
        }
        return normalized.startsWith("v") ? normalized : "v" + normalized;
    }

    /**
     * Health check endpoint.
     * @return Health status and version information
     */
    @GetMapping("/health")
    @Operation(summary = "Health check", description = "Check API health status")
    @ApiResponse(responseCode = "200", description = "API is healthy",
            content = @Content(schema = @Schema(example = "{\"status\":\"UP\",\"version\":\"52-2026\",\"semver\":\"26.52.0\",\"buildTag\":\"v52-2026\"}")))
    public Map<String, String> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "UP");
        response.put("version", appVersion);
        response.put("semver", computeSemver(appVersion));
        response.put("buildTag", computeBuildTag(appVersion));
        return response;
    }

    /**
     * API information endpoint.
     * @return Application metadata
     */
    @GetMapping("/info")
    @Operation(summary = "API information", description = "Get API metadata and version info")
    @ApiResponse(responseCode = "200", description = "API information")
    public Map<String, String> info() {
        Map<String, String> response = new HashMap<>();
        response.put("name", "GeckoCIRCUITS REST API");
        response.put("version", appVersion);
        response.put("semver", computeSemver(appVersion));
        response.put("buildTag", computeBuildTag(appVersion));
        response.put("description", appDescription);
        response.put("status", "running");
        return response;
    }

    /**
     * API documentation endpoint.
     * @return OpenAPI/Swagger documentation info
     */
    @GetMapping("/docs")
    @Operation(summary = "Documentation links", description = "Get links to API documentation")
    @ApiResponse(responseCode = "200", description = "Documentation endpoints")
    public Map<String, String> docs() {
        Map<String, String> response = new HashMap<>();
        response.put("swagger-ui", "/swagger-ui.html");
        response.put("api-docs", "/api-docs");
        response.put("version", appVersion);
        return response;
    }
}
