package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.CoreBankingPort;
import az.yelobank.loan.domain.exception.CoreBankingException;
import az.yelobank.loan.infrastructure.client.dto.DisbursementRequest;
import az.yelobank.loan.infrastructure.client.dto.DisbursementResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/**
 * WebClient adapter for calling the Core Banking service.
 * Wrapped with Resilience4j Circuit Breaker and Reactor Retry.
 * Retry happens BEFORE circuit breaker to handle transient failures.
 * SAFE for retry because DisbursementRequest includes idempotencyKey.
 */
@Slf4j
@Component
public class CoreBankingWebClient implements CoreBankingPort {

    private final WebClient webClient;
    private final CircuitBreaker circuitBreaker;

    public CoreBankingWebClient(
            WebClient.Builder webClientBuilder,
            CircuitBreakerRegistry circuitBreakerRegistry,
            @Value("${cbs.service.url:${CBS_SERVICE_URL:http://localhost:8083}}") String coreBankingBaseUrl) {
        this.webClient = webClientBuilder.baseUrl(coreBankingBaseUrl).build();
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("core-banking");
    }

    @Override
    public Mono<DisbursementResponse> disburse(DisbursementRequest request) {
        // Validate idempotency key is present for safe retry
        if (request.getIdempotencyKey() == null) {
            log.error("CRITICAL: Disbursement request missing idempotencyKey. This could cause duplicate disbursements on retry.");
            return Mono.error(new IllegalStateException("Idempotency key is required for disbursement"));
        }

        log.debug("Calling Core Banking disburse with idempotencyKey: {}", request.getIdempotencyKey());

        return webClient.post()
                .uri("/disburse")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(DisbursementResponse.class)
                .retryWhen(Retry.backoff(3, Duration.ofMillis(1000))
                        .maxBackoff(Duration.ofMillis(4000))
                        .filter(throwable -> throwable instanceof TimeoutException
                                || throwable instanceof IOException
                                || throwable instanceof SocketTimeoutException
                                || throwable instanceof org.springframework.web.reactive.function.client.WebClientRequestException)
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(error -> {
                    String reason = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
                    return new CoreBankingException(reason, error);
                });
    }
}
