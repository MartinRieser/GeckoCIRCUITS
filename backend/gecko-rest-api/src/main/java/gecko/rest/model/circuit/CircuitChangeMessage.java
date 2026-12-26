package gecko.rest.model.circuit;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Change event broadcast on the WebSocket topic {@code /topic/circuits/{circuitId}}
 * after every successful edit (including undo/redo).
 */
@Schema(description = "Circuit change event")
public record CircuitChangeMessage(
    @Schema(description = "Circuit the change belongs to")
    String circuitId,

    @Schema(description = "Monotonic model version after the change", example = "7")
    long modelVersion,

    @Schema(description = "Operation name, e.g. createComponent, undo", example = "createComponent")
    String operation,

    @Schema(description = "Operation-specific payload")
    Object payload,

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Optional script compile error when patching CTRL_SCRIPT or JAVA_FUNCTION blocks")
    String compileError
) {
    public CircuitChangeMessage(String circuitId, long modelVersion, String operation, Object payload) {
        this(circuitId, modelVersion, operation, payload, null);
    }
}
