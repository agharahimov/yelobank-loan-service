package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.CreditBureauPort;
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
        log.debug("Calling Mock Credit Bureau for FIN code: {}", finCode);

        return webClient.get()
                .uri("/api/v1/credit-score/{finCode}", finCode)
                .retrieve()
                .bodyToMono(CreditScoreResponse.class)
                .retryWhen(Retry.backoff(3, Duration.ofMillis(500))
                        .maxBackoff(Duration.ofMillis(2000))
                        .filter(throwable -> throwable instanceof TimeoutException
                                || throwable instanceof IOException
                                || throwable instanceof SocketTimeoutException
                                || throwable instanceof org.springframework.web.reactive.function.client.WebClientRequestException)
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(response -> log.info("Received credit score from bureau: {} for FIN: {}", response.getScore(), finCode))
                .doOnError(error -> log.error("Error calling Credit Bureau for FIN: {}", finCode, error))
                .onErrorResume(error -> {
                    // Fallback when circuit breaker is open or all retries exhausted
                    log.warn("Credit Bureau fallback triggered for FIN: {}. Cause: {}", finCode, error.getMessage());
                    return Mono.just(CreditScoreResponse.builder()
                            .finCode(finCode)
                            .score(500)  // Minimum passable score
                            .riskLevel("MEDIUM")
                            .build());
                });
    }
}

