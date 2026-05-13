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
        return webClient.post()
                .uri("/disburse")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(DisbursementResponse.class)
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(error -> {
                    String reason = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
                    return new CoreBankingException(reason, error);
                });
    }
}
