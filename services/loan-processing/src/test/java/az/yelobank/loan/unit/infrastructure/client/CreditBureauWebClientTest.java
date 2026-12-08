package az.yelobank.loan.unit.infrastructure.client;

import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.domain.exception.TransientCreditBureauException;
import az.yelobank.loan.infrastructure.client.CreditBureauWebClient;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicBoolean;

class CreditBureauWebClientTest {

    @Test
    void shouldClassifyServerErrorsAsTransient() {
        CreditBureauWebClient client = clientFor(HttpStatus.SERVICE_UNAVAILABLE, new AtomicBoolean());

        StepVerifier.create(client.getCreditScore("TEST1234"))
                .expectError(TransientCreditBureauException.class)
                .verify();
    }

    @Test
    void shouldClassifyRateLimitsAsTransient() {
        CreditBureauWebClient client = clientFor(HttpStatus.TOO_MANY_REQUESTS, new AtomicBoolean());

        StepVerifier.create(client.getCreditScore("TEST1234"))
                .expectError(TransientCreditBureauException.class)
                .verify();
    }

    @Test
    void shouldClassifyClientErrorsAsPermanent() {
        CreditBureauWebClient client = clientFor(HttpStatus.BAD_REQUEST, new AtomicBoolean());

        StepVerifier.create(client.getCreditScore("TEST1234"))
                .expectError(CreditScoringUnavailableException.class)
                .verify();
    }

    @Test
    void shouldClassifyOpenCircuitBreakerAsTransient() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        registry.circuitBreaker("creditBureau").transitionToOpenState();
        AtomicBoolean requestSent = new AtomicBoolean();
        CreditBureauWebClient client = clientFor(HttpStatus.OK, requestSent, registry);

        StepVerifier.create(client.getCreditScore("TEST1234"))
                .expectError(TransientCreditBureauException.class)
                .verify();

        org.junit.jupiter.api.Assertions.assertFalse(requestSent.get());
    }

    private CreditBureauWebClient clientFor(HttpStatus status, AtomicBoolean requestSent) {
        return clientFor(status, requestSent, CircuitBreakerRegistry.ofDefaults());
    }

    private CreditBureauWebClient clientFor(
            HttpStatus status,
            AtomicBoolean requestSent,
            CircuitBreakerRegistry registry) {
        WebClient webClient = WebClient.builder()
                .exchangeFunction(request -> {
                    requestSent.set(true);
                    return Mono.just(ClientResponse.create(status).body("{}").build());
                })
                .build();
        return new CreditBureauWebClient(webClient, registry);
    }
}
