package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/**
 * WebClient adapter for calling the Mock Credit Bureau service.
 * Wrapped with Resilience4j Circuit Breaker and Reactor Retry.
 * Retry happens BEFORE circuit breaker to handle transient failures.
 */
@Slf4j
@Component
public class CreditBureauWebClient implements CreditBureauPort {

    private final WebClient webClient;
    private final CircuitBreaker circuitBreaker;

    public CreditBureauWebClient(
            @Qualifier("creditBureauWebClientInstance") WebClient webClient,
            CircuitBreakerRegistry circuitBreakerRegistry) {
        this.webClient = webClient;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("creditBureau");
    }

    @Override
    public Mono<CreditScoreResponse> getCreditScore(String finCode) {
        log.debug("Calling Mock Credit Bureau for a customer scoring request");

        return webClient.get()
                .uri("/api/v1/credit-score/{finCode}", finCode)
                .retrieve()
                .bodyToMono(CreditScoreResponse.class)
                .switchIfEmpty(Mono.error(new CreditScoringUnavailableException("Credit bureau returned no response")))
                .retryWhen(Retry.backoff(3, Duration.ofMillis(500))
                        .maxBackoff(Duration.ofMillis(2000))
                        .filter(throwable -> throwable instanceof TimeoutException
                                || throwable instanceof IOException
                                || throwable instanceof SocketTimeoutException
                                || throwable instanceof org.springframework.web.reactive.function.client.WebClientRequestException)
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(response -> log.info("Received credit score from bureau"))
                .doOnError(error -> log.warn("Credit bureau request failed with {}",
                        error.getClass().getSimpleName()))
                .onErrorMap(error -> error instanceof CreditScoringUnavailableException
                        ? error
                        : new CreditScoringUnavailableException("Credit bureau is unavailable", error));
    }
}

