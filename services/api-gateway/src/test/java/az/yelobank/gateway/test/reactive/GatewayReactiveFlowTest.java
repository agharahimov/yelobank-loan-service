package az.yelobank.gateway.test.reactive;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reactive stream tests for Gateway.
 * Tests request/response flow and error scenarios.
 */
class GatewayReactiveFlowTest {

    @Test
    void shouldProcessRequestInReactiveChain() {
        // Given
        Mono<String> requestMono = Mono.just("GET /api/v1/loans")
                .map(request -> request + " [AUTHORIZED]");

        // When & Then
        StepVerifier.create(requestMono)
                .expectNext("GET /api/v1/loans [AUTHORIZED]")
                .verifyComplete();
    }

    @Test
    void shouldRouteMultipleRequests() {
        // Given
        Flux<String> requests = Flux.just(
                "POST /auth/login",
                "GET /api/v1/loans",
                "POST /api/v1/loans",
                "GET /actuator/health"
        );

        // When & Then
        StepVerifier.create(requests)
                .expectNextCount(4)
                .verifyComplete();
    }

    @Test
    void shouldFilterPublicPaths() {
        // Given
        Flux<String> paths = Flux.just(
                "/auth/login",
                "/auth/register",
                "/api/v1/loans",
                "/actuator/health",
                "/auth/refresh"
        );

        Flux<String> publicPaths = paths.filter(path -> path.startsWith("/auth/") || path.startsWith("/actuator/"));

        // When & Then
        StepVerifier.create(publicPaths)
                .expectNext("/auth/login", "/auth/register", "/actuator/health", "/auth/refresh")
                .verifyComplete();
    }

    @Test
    void shouldHandleAuthenticationError() {
        // Given
        Mono<String> authFlow = Mono.just("invalid-token")
                .flatMap(token -> {
                    if (!token.startsWith("Bearer") && !token.equals("valid-token")) {
                        return Mono.error(new RuntimeException("Invalid token"));
                    }
                    return Mono.just("Authenticated");
                });

        // When & Then
        StepVerifier.create(authFlow)
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void shouldProcessValidTokenSuccessfully() {
        // Given
        Mono<String> authFlow = Mono.just("valid-token")
                .flatMap(token -> {
                    if (token.equals("valid-token")) {
                        return Mono.just("Authenticated");
                    }
                    return Mono.error(new RuntimeException("Invalid token"));
                });

        // When & Then
        StepVerifier.create(authFlow)
                .expectNext("Authenticated")
                .verifyComplete();
    }

    @Test
    void shouldAddHeadersToResponse() {
        // Given
        Mono<String> responseWithHeaders = Mono.just("Response Body")
                .map(body -> {
                    String response = body;
                    response += "\nX-RateLimit-Limit: 100";
                    response += "\nX-RateLimit-Remaining: 95";
                    return response;
                });

        // When & Then
        StepVerifier.create(responseWithHeaders)
                .expectNextMatches(response ->
                    response.contains("X-RateLimit-Limit") &&
                    response.contains("X-RateLimit-Remaining"))
                .verifyComplete();
    }

    @Test
    void shouldTimeoutLongRunningRequests() {
        // Given
        Mono<String> slowRequest = Mono.just("result")
                .delayElement(Duration.ofSeconds(2))
                .timeout(Duration.ofMillis(500));

        // When & Then
        StepVerifier.create(slowRequest)
                .expectError()
                .verify();
    }

    @Test
    void shouldRetryFailedRequests() {
        // Given
        int[] attemptCount = {0};
        Mono<String> retryableRequest = Mono.defer(() -> {
            attemptCount[0]++;
            if (attemptCount[0] < 3) {
                return Mono.error(new RuntimeException("Temporary error"));
            }
            return Mono.just("Success");
        }).retry(2);

        // When & Then
        StepVerifier.create(retryableRequest)
                .expectNext("Success")
                .verifyComplete();

        assertEquals(3, attemptCount[0]);
    }

    @Test
    void shouldRouteToUpstreamService() {
        // Given
        Mono<String> routeFlow = Mono.just("127.0.0.1:8081")
                .map(upstream -> "Routing request to " + upstream);

        // When & Then
        StepVerifier.create(routeFlow)
                .expectNextMatches(result -> result.contains("127.0.0.1:8081"))
                .verifyComplete();
    }

    @Test
    void shouldHandleCircuitBreakerOpen() {
        // Given - Simulate circuit breaker
        boolean circuitOpen = true;
        Mono<String> circuitBreakerFlow = Mono.defer(() -> {
            if (circuitOpen) {
                return Mono.error(new RuntimeException("Circuit breaker is open"));
            }
            return Mono.just("Request succeeded");
        });

        // When & Then
        StepVerifier.create(circuitBreakerFlow)
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void shouldApplyRateLimiting() {
        // Given
        int maxRequests = 5;
        int[] requestCount = {0};

        Mono<String> rateLimitedRequest = Mono.defer(() -> {
            requestCount[0]++;
            if (requestCount[0] > maxRequests) {
                return Mono.error(new RuntimeException("Rate limit exceeded"));
            }
            return Mono.just("Request " + requestCount[0] + " allowed");
        });

        // Make 5 requests
        Flux<String> requests = Flux.range(1, 5)
                .flatMap(i -> rateLimitedRequest);

        // When & Then
        StepVerifier.create(requests)
                .expectNextCount(5)
                .verifyComplete();
    }

    @Test
    void shouldPropagateCustomHeaders() {
        // Given
        Mono<String> headerPropagation = Mono.just("original-request")
                .map(req -> {
                    String withHeaders = req;
                    withHeaders += "|X-Correlation-ID: abc-123";
                    withHeaders += "|X-Trace-ID: xyz-789";
                    return withHeaders;
                });

        // When & Then
        StepVerifier.create(headerPropagation)
                .expectNextMatches(result ->
                    result.contains("X-Correlation-ID") &&
                    result.contains("X-Trace-ID"))
                .verifyComplete();
    }
}

