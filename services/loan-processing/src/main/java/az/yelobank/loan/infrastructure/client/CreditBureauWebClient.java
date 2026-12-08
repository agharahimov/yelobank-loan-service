package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.domain.exception.TransientCreditBureauException;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * WebClient adapter for calling the Mock Credit Bureau service.
 * Transient failures are propagated to the Kafka listener's bounded retry policy.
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
                .onStatus(HttpStatusCode::is5xxServerError, response -> response.createException()
                        .map(error -> new TransientCreditBureauException("Credit bureau is temporarily unavailable", error)))
                .onStatus(status -> status.value() == 429, response -> response.createException()
                        .map(error -> new TransientCreditBureauException("Credit bureau rate limit reached", error)))
                .onStatus(HttpStatusCode::is4xxClientError, response -> response.createException()
                        .map(error -> new CreditScoringUnavailableException("Credit bureau rejected the scoring request", error)))
                .bodyToMono(CreditScoreResponse.class)
                .switchIfEmpty(Mono.error(new CreditScoringUnavailableException("Credit bureau returned no response")))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(response -> log.info("Received credit score from bureau"))
                .doOnError(error -> log.warn("Credit bureau request failed with {}",
                        error.getClass().getSimpleName()))
                .onErrorMap(error -> {
                    if (error instanceof CreditScoringUnavailableException
                            || error instanceof TransientCreditBureauException) {
                        return error;
                    }
                    if (error instanceof CallNotPermittedException
                            || error instanceof WebClientRequestException
                            || error instanceof java.util.concurrent.TimeoutException) {
                        return new TransientCreditBureauException("Credit bureau is temporarily unavailable", error);
                    }
                    if (error instanceof WebClientResponseException responseError
                            && responseError.getStatusCode().is5xxServerError()) {
                        return new TransientCreditBureauException("Credit bureau is temporarily unavailable", error);
                    }
                    return new CreditScoringUnavailableException("Credit bureau returned an invalid response", error);
                });
    }
}

