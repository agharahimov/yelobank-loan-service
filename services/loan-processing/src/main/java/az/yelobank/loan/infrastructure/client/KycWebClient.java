package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.KycServicePort;
import az.yelobank.loan.domain.exception.KycServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/**
 * WebClient adapter for calling the KYC service.
 * Wrapped with Resilience4j Circuit Breaker and Reactor Retry.
 * Retry happens BEFORE circuit breaker to handle transient failures.
 * CAUTION: File uploads are retried - KYC service must handle duplicate uploads gracefully.
 */
@Slf4j
@Component
public class KycWebClient implements KycServicePort {

    private final WebClient webClient;
    private final CircuitBreaker circuitBreaker;

    public KycWebClient(
            @Qualifier("kycServiceWebClientInstance") WebClient webClient,
            CircuitBreakerRegistry circuitBreakerRegistry) {
        this.webClient = webClient;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("kyc");
    }

    @Override
    public Mono<KycVerificationResponse> verify(FilePart selfie,
                                                FilePart documentFront,
                                                FilePart documentBack,
                                                String finCode) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("selfie", selfie);
        builder.part("document_front", documentFront);
        builder.part("document_back", documentBack);
        builder.part("fin_code", finCode);

        log.debug("Calling KYC service verification");

        return webClient.post()
                .uri("/verify")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(builder.build()))
                .retrieve()
                .bodyToMono(KycVerificationResponse.class)
                .retryWhen(Retry.backoff(3, Duration.ofMillis(500))
                        .maxBackoff(Duration.ofMillis(2000))
                        .filter(throwable -> throwable instanceof TimeoutException
                                || throwable instanceof IOException
                                || throwable instanceof SocketTimeoutException
                                || throwable instanceof org.springframework.web.reactive.function.client.WebClientRequestException)
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .doOnSuccess(response -> log.info(
                        "KYC verification completed with status={}",
                        response.getVerificationStatus()))
                .doOnError(error -> log.warn("KYC service request failed with {}",
                        error.getClass().getSimpleName()))
                .onErrorMap(error -> error instanceof KycServiceUnavailableException
                        ? error
                        : new KycServiceUnavailableException("KYC service is temporarily unavailable", error));
    }
}

