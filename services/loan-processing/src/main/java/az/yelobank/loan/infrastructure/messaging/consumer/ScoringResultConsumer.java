package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.service.OfferGenerationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScoringResultConsumer {

    private final OfferGenerationService offerGenerationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "scoring-results", groupId = "offer-generation-group")
    public void consumeScoringResult(String message) {
        log.info("[Stage 3] Received LoanScoringCompleted event on topic scoring-results: {}", message);
        try {
            Map<String, Object> event = objectMapper.readValue(message, new TypeReference<HashMap<String, Object>>() {});
            String loanId = (String) event.get("loanId");
            Number creditScoreValue = (Number) event.get("creditScore");
            Integer score = creditScoreValue != null ? creditScoreValue.intValue() : null;
            log.info("[Stage 3] Parsed scoring result -> loanId={}, creditScore={}", loanId, score);

            if (score == null || score < 500) {
                log.info("[Stage 3] Skipping offer generation for loanId={} because score={} is below approval threshold", loanId, score);
                return;
            }

            log.info("ScoringResultConsumer: Triggering offer generation for loan {}", loanId);
            offerGenerationService.generateOffer(UUID.fromString(loanId))
                    .doOnSuccess(offer -> log.info("[Stage 3] Offer generated successfully for loanId={} offerId={}", loanId, offer.getId()))
                    .doOnError(err -> log.error("[Stage 3] Failed to generate offer for loan {}", loanId, err))
                    .subscribe();
        } catch (Exception e) {
            log.error("[Stage 3] Error processing LoanScoringCompleted event", e);
        }
    }
}

