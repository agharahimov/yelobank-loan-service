package az.yelobank.loan.infrastructure.messaging;

import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Kafka adapter for publishing domain events.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaEventPublisher implements EventPublisherPort {

    private final ReactiveKafkaProducerTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    private static final String TOPIC_LOAN_APPLICATIONS = "loan-applications";
    private static final String TOPIC_SCORING_RESULTS = "scoring-results";
    private static final String TOPIC_LOAN_OFFERS = "loan-offers";

    @Override
    public Mono<Void> publishLoanApplicationReceived(String loanId, String customerId) {
        Map<String, Object> event = new HashMap<>();
        event.put("loanId", loanId);
        event.put("customerId", customerId);
        event.put("eventType", "LOAN_APPLICATION_RECEIVED");
        event.put("timestamp", System.currentTimeMillis());

        String payload = toJson(event);
        return sendWithCorrelationId(TOPIC_LOAN_APPLICATIONS, loanId, payload)
                .doOnSuccess(result -> log.info("Published LOAN_APPLICATION_RECEIVED event for loan: {}", loanId))
                .doOnError(error -> log.error("Failed to publish LOAN_APPLICATION_RECEIVED event for loan: {}", loanId, error));
    }

    @Override
    public Mono<Void> publishLoanScoringCompleted(String loanId, Integer creditScore) {
        Map<String, Object> event = new HashMap<>();
        event.put("loanId", loanId);
        event.put("creditScore", creditScore);
        event.put("eventType", "LOAN_SCORING_COMPLETED");
        event.put("timestamp", System.currentTimeMillis());

        String payload = toJson(event);
        return sendWithCorrelationId(TOPIC_SCORING_RESULTS, loanId, payload)
                .doOnSuccess(result -> log.info("Published LOAN_SCORING_COMPLETED event for loan: {}", loanId))
                .doOnError(error -> log.error("Failed to publish LOAN_SCORING_COMPLETED event for loan: {}", loanId, error));
    }

    @Override
    public Mono<Void> publishLoanOfferGenerated(String loanId, String offerId) {
        Map<String, Object> event = new HashMap<>();
        event.put("loanId", loanId);
        event.put("offerId", offerId);
        event.put("eventType", "LOAN_OFFER_GENERATED");
        event.put("timestamp", System.currentTimeMillis());

        String payload = toJson(event);
        return sendWithCorrelationId(TOPIC_LOAN_OFFERS, loanId, payload)
                .doOnSuccess(result -> log.info("Published LOAN_OFFER_GENERATED event for loan: {}", loanId))
                .doOnError(error -> log.error("Failed to publish LOAN_OFFER_GENERATED event for loan: {}", loanId, error));
    }

    private Mono<Void> sendWithCorrelationId(String topic, String key, String payload) {
        return CorrelationIdHelper.getCorrelationId()
                .flatMap(correlationId -> {
                    ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
                    record.headers().add(
                            CorrelationIdFilter.CORRELATION_HEADER,
                            correlationId.getBytes(StandardCharsets.UTF_8)
                    );
                    return kafkaTemplate.send(record);
                })
                .then();
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            log.error("Failed to serialize event", e);
            return "{}";
        }
    }

}

