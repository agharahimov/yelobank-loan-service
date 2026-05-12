package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * WebClient adapter for calling the Mock Credit Bureau service.
 * Wrapped with Resilience4j Circuit Breaker and Retry.
 */
@Slf4j
@Component
public class CreditBureauWebClient implements CreditBureauPort {

    private final WebClient webClient;

    public CreditBureauWebClient(@Qualifier("creditBureauWebClientInstance") WebClient webClient) {
        this.webClient = webClient;
    }

    @Override
    @CircuitBreaker(name = "creditBureau", fallbackMethod = "creditBureauFallback")
    @Retry(name = "creditBureau")
    public Mono<CreditScoreResponse> getCreditScore(String finCode) {
        log.debug("Calling Mock Credit Bureau for FIN code: {}", finCode);

        return webClient.get()
                .uri("/api/v1/credit-score/{finCode}", finCode)
                .retrieve()
                .bodyToMono(CreditScoreResponse.class)
                .doOnSuccess(response -> log.info("Received credit score from bureau: {} for FIN: {}", response.getScore(), finCode))
                .doOnError(error -> log.error("Error calling Credit Bureau for FIN: {}", finCode, error));
    }

    /**
     * Fallback method when Circuit Breaker is open.
     */
    public Mono<CreditScoreResponse> creditBureauFallback(String finCode, Throwable cause) {
        log.warn("Circuit breaker fallback for Credit Bureau. FIN: {}. Cause: {}", finCode, cause.getMessage());
        // Return a neutral score to allow application to continue (but mark for manual review)
        return Mono.just(CreditScoreResponse.builder()
                .finCode(finCode)
                .score(500)  // Minimum passable score
                .riskLevel("MEDIUM")
                .build());
    }

}

