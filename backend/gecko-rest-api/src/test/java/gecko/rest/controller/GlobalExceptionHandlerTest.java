package gecko.rest.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests verifying RFC-7807 {@link ProblemDetail} output from {@link GlobalExceptionHandler}.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static ServletWebRequest request(String uri) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
        return new ServletWebRequest(req);
    }

    @Test
    void responseStatusExceptionReturnsProblemDetail() {
        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Circuit not found: c-42"),
                request("/api/v1/circuits/c-42"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(404, body.getStatus());
        assertEquals("https://geckocircuits.org/problems/not-found", String.valueOf(body.getType()));
        assertEquals("Not Found", body.getTitle());
        assertEquals("Circuit not found: c-42", body.getDetail());
        assertEquals("/api/v1/circuits/c-42", String.valueOf(body.getInstance()));
        assertEquals("NOT_FOUND", body.getProperties().get("errorCode"));
        assertEquals("Circuit not found: c-42", body.getProperties().get("message"));
        assertNotNull(body.getProperties().get("timestamp"));
    }

    @Test
    void validationExceptionIncludesFieldErrorsExtension() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "timeStep", "must be positive"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<ProblemDetail> response = handler.handleValidationExceptions(
                ex, request("/api/v1/simulations"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("VALIDATION_FAILED", body.getProperties().get("errorCode"));
        assertEquals("Validation Failed", body.getTitle());
        assertEquals("Invalid request parameters", body.getDetail());
        assertEquals("Invalid request parameters", body.getProperties().get("message"));
        @SuppressWarnings("unchecked")
        Map<String, String> fieldErrors = (Map<String, String>) body.getProperties().get("fieldErrors");
        assertNotNull(fieldErrors);
        assertEquals("must be positive", fieldErrors.get("timeStep"));
    }

    @Test
    void globalExceptionHidesInternalMessage() {
        ResponseEntity<ProblemDetail> response = handler.handleGlobalException(
                new RuntimeException("secret password leaked"),
                request("/api/v1/simulations/s1"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("INTERNAL_ERROR", body.getProperties().get("errorCode"));
        assertEquals("An unexpected error occurred", body.getDetail());
        assertEquals("An unexpected error occurred", body.getProperties().get("message"));
        assertTrue(!String.valueOf(body).contains("secret password"));
    }

    @Test
    void noHandlerFoundExceptionReturnsProblemDetail() {
        NoHandlerFoundException ex = new NoHandlerFoundException(
                "GET", "/api/v1/missing", new HttpHeaders());
        ResponseEntity<ProblemDetail> response = handler.handleNotFound(ex, request("/api/v1/missing"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, response.getHeaders().getContentType());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("RESOURCE_NOT_FOUND", body.getProperties().get("errorCode"));
        assertEquals("Resource not found: /api/v1/missing", body.getDetail());
        assertEquals("/api/v1/missing", String.valueOf(body.getInstance()));
    }
}
