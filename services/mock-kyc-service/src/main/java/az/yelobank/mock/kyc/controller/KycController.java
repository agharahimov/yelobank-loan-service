package az.yelobank.mock.kyc.controller;

import az.yelobank.mock.kyc.model.KycVerificationResponse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Slf4j
@RestController
@Validated
public class KycController {

    private final String scenario;

    public KycController(@Value("${mock.kyc.scenario:${MOCK_KYC_SCENARIO:PASS}}") String scenario) {
        this.scenario = scenario;
    }

    @PostMapping("/verify")
    public Mono<KycVerificationResponse> verify(
            @RequestPart("selfie") FilePart selfie,
            @RequestPart("document_front") FilePart documentFront,
            @RequestPart("document_back") FilePart documentBack,
            @NotBlank @Pattern(regexp = "(?i)[a-z0-9]{1,32}") @RequestPart("fin_code") String finCode) {

        String normalizedScenario = scenario == null ? "PASS" : scenario.toUpperCase();
        log.info("Processing KYC request (scenario: {})", normalizedScenario);

        if ("ERROR".equals(normalizedScenario)) {
            return Mono.error(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Mock KYC error"));
        }

        Mono<KycVerificationResponse> response = Mono.just(buildResponse(finCode, normalizedScenario));
        if ("TIMEOUT".equals(normalizedScenario)) {
            return response.delayElement(Duration.ofSeconds(30));
        }

        return response;
    }

    private KycVerificationResponse buildResponse(String finCode, String normalizedScenario) {
        boolean isFailFin = finCode != null && finCode.startsWith("33");
        boolean isPassFin = finCode != null && finCode.startsWith("77");

        boolean failed;
        if (isFailFin) {
            failed = true;
        } else if (isPassFin) {
            failed = false;
        } else {
            failed = "FAIL".equals(normalizedScenario);
        }

        double score = failed ? 0.60d : 0.91d;
        String status = failed ? "FAILED" : "VERIFIED";

        log.info("KYC decision: status={}, score={}", status, score);

        return KycVerificationResponse.builder()
                .matchScore(score)
                .verificationStatus(status)
                .extractedData(KycVerificationResponse.ExtractedData.builder()
                        .fullName("Test User")
                        .finCode(finCode)
                        .dateOfBirth("1990-05-15")
                        .documentExpiry("2030-01-01")
                        .build())
                .build();
    }
}
