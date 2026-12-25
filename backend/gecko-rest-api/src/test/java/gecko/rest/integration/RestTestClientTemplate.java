package gecko.rest.integration;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Minimal blocking-style adapter over {@link RestTestClient} for the E2E tests
 * that previously used the deprecated {@code TestRestTemplate} API.
 */
final class RestTestClientTemplate {

    private final RestTestClient client;

    RestTestClientTemplate(RestTestClient client) {
        this.client = client;
    }

    <T> ResponseEntity<T> getForEntity(String url, Class<T> responseType, Object... uriVariables) {
        EntityExchangeResult<T> result = client.get()
                .uri(url, uriVariables)
                .exchange()
                .returnResult(responseType);
        return toResponseEntity(result);
    }

    <T> ResponseEntity<T> postForEntity(String url, Object request, Class<T> responseType, Object... uriVariables) {
        RestTestClient.RequestBodySpec spec = client.post().uri(url, uriVariables);
        RestTestClient.RequestHeadersSpec<?> ready = withEntity(spec, request);
        return toResponseEntity(ready.exchange().returnResult(responseType));
    }

    <T> ResponseEntity<T> exchange(
            String url,
            HttpMethod method,
            HttpEntity<?> requestEntity,
            Class<T> responseType,
            Object... uriVariables) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(url, uriVariables);
        RestTestClient.RequestHeadersSpec<?> ready = withEntity(spec, requestEntity);
        return toResponseEntity(ready.exchange().returnResult(responseType));
    }

    void delete(String url, Object... uriVariables) {
        client.delete().uri(url, uriVariables).exchange().returnResult();
    }

    private static RestTestClient.RequestHeadersSpec<?> withEntity(
            RestTestClient.RequestBodySpec spec, Object request) {
        if (request == null) {
            return spec;
        }
        if (request instanceof HttpEntity<?> entity) {
            HttpHeaders headers = entity.getHeaders();
            if (!headers.isEmpty()) {
                spec = spec.headers(h -> h.putAll(headers));
            }
            Object body = entity.getBody();
            return body == null ? spec : spec.body(body);
        }
        return spec.body(request);
    }

    private static <T> ResponseEntity<T> toResponseEntity(EntityExchangeResult<T> result) {
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(result.getResponseHeaders());
        return new ResponseEntity<>(result.getResponseBody(), headers, result.getStatus());
    }
}
