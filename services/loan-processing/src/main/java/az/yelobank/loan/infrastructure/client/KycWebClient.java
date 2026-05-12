package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.KycServicePort;
import az.yelobank.loan.domain.exception.KycServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

@Slf4j
@Component
public class KycWebClient implements KycServicePort {

    private final WebClient webClient;

    public KycWebClient(@Qualifier("kycServiceWebClientInstance") WebClient webClient) {
        this.webClient = webClient;
    }

    @Override
    @CircuitBreaker(name = "kyc", fallbackMethod = "verifyFallback")
    public Mono<KycVerificationResponse> verify(FilePart selfie,
                                                FilePart documentFront,
                                                FilePart documentBack,
                                                String finCode) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("selfie", selfie);
        builder.part("document_front", documentFront);
        builder.part("document_back", documentBack);
        builder.part("fin_code", finCode);

        return webClient.post()
                .uri("/verify")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(builder.build()))
                .retrieve()
                .bodyToMono(KycVerificationResponse.class)
                .doOnSuccess(response -> log.info("KYC verification completed with score={} status={}", response.getMatchScore(), response.getVerificationStatus()));
    }

    public Mono<KycVerificationResponse> verifyFallback(FilePart selfie,
                                                        FilePart documentFront,
                                                        FilePart documentBack,
                                                        String finCode,
                                                        Throwable cause) {
        if (cause instanceof CallNotPermittedException) {
            return Mono.error(new KycServiceUnavailableException("KYC service is temporarily unavailable"));
        }
        return Mono.error(cause);
    }
}

