package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.service.OfferGenerationService;
import az.yelobank.loan.domain.exception.InvalidKafkaEventException;
import az.yelobank.loan.domain.model.LoanOffer;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScoringResultConsumer {

    private static final Duration PROCESSING_TIMEOUT = Duration.ofSeconds(30);

    private final OfferGenerationService offerGenerationService;
    private final KafkaEventReader eventReader;

    @KafkaListener(
            topics = "scoring-results",
            groupId = "offer-generation-group",
            containerFactory = "kafkaListenerContainerFactory")
    public void consumeScoringResult(ConsumerRecord<String, String> record) {
        JsonNode event = eventReader.readObject(record.value());
        eventReader.requireEventType(event, "LOAN_SCORING_COMPLETED");
        UUID loanId = eventReader.requiredUuid(event, "loanId");
        UUID correlationId = eventReader.correlationId(record, event);
        int score = eventReader.requiredInteger(event, "creditScore");

        if (score < 500) {
            log.info("action=offer_generation_skipped loanId={} reason=score_below_threshold correlationId={}",
                    loanId, correlationId);
            return;
        }

        LoanOffer offer = offerGenerationService.generateOffer(loanId)
                .contextWrite(context -> context.put(CorrelationIdFilter.CORRELATION_ID_KEY, correlationId.toString()))
                .block(PROCESSING_TIMEOUT);
        if (offer == null) {
            throw new InvalidKafkaEventException("Scoring event did not produce or identify an offer");
        }

        log.info("action=offer_generation_event_processed loanId={} offerId={} correlationId={}",
                loanId, offer.getId(), correlationId);
    }
}
