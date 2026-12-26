package gecko.rest.model.circuit;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Request body for live simulation settings updates ({@code PATCH /circuits/{circuitId}/sim-settings}).
 * All fields are optional; omitted fields keep their current value.
 */
@Schema(description = "Patch request for live simulation settings")
public record SimSettingsPatchRequest(
    @Schema(description = "Simulation time step in seconds (must be > 0)", example = "1.0E-6")
    Double timeStep,

    @Schema(description = "Simulation duration in seconds (must be > 0)", example = "0.2")
    Double duration,

    @Schema(description = "Solver type: backward-euler, trapezoidal, or gear-shichman", example = "backward-euler")
    String solverType
) {}
