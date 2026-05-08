package az.yelobank.mock.creditbureau.controller;

import az.yelobank.mock.creditbureau.dto.CreditScoreResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/v1/credit-score")
public class CreditBureauController {

    @Value("${mock.credit-bureau.score:}")
    private String configuredScore;

    @Value("${mock.credit-bureau.delay-ms:200}")
    private long delayMs;

    @Value("${mock.credit-bureau.fail-rate:0.0}")
    private double failRate;

    @GetMapping(value = "/{finCode}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<CreditScoreResponse> getCreditScore(@PathVariable String finCode) {
        // Simulate delay
        return Mono.defer(() -> {
            // Simulate failure rate
            if (ThreadLocalRandom.current().nextDouble() < failRate) {
                return Mono.error(new RuntimeException("Simulated credit bureau failure"));
            }

            int score;
            if (configuredScore != null && !configuredScore.isBlank()) {
                score = Integer.parseInt(configuredScore);
            } else {
                score = ThreadLocalRandom.current().nextInt(300, 851);
            }

            CreditScoreResponse response = new CreditScoreResponse(finCode, score, determineRiskLevel(score));

            return Mono.just(response).delayElement(Duration.ofMillis(delayMs));
        });
    }

    private String determineRiskLevel(int score) {
        if (score >= 750) return "LOW";
        if (score >= 600) return "MEDIUM";
        return "HIGH";
    }
}

