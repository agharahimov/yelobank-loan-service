package az.yelobank.loan.infrastructure.messaging;

import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelayScheduler {

    private static final String TOPIC_LOAN_APPLICATIONS = "loan-applications";
    private static final String TOPIC_LOAN_APPROVALS = "loan-approvals";

    private final OutboxR2dbcRepository outboxRepository;
    private final ReactiveKafkaProducerTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelay = 5000)
    public void relayPendingEvents() {
        outboxRepository.findByPublishedAtIsNull()
                .flatMap(this::publishAndMark)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        null,
                        err -> log.error("Outbox relay failed", err)
                );
    }

    private Mono<Void> publishAndMark(OutboxEventEntity event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                topicFor(event.getEventType()),
                event.getAggregateId().toString(),
                event.getPayload().asString()
        );
        record.headers().add(
                CorrelationIdFilter.CORRELATION_HEADER,
                extractCorrelationId(event.getPayload().asString()).getBytes(StandardCharsets.UTF_8)
        );

        return kafkaTemplate.send(record)
                .then(Mono.defer(() -> {
                    event.setPublishedAt(LocalDateTime.now());
                    return outboxRepository.save(event).then();
                }))
                .doOnSuccess(v -> log.info(
                        "action=outbox_published eventType={} loanId={}",
                        event.getEventType(), event.getAggregateId()))
                .doOnError(err -> log.error(
                        "action=outbox_publish_failed loanId={} error={}",
                        event.getAggregateId(), err.getMessage()));
    }

    private String topicFor(String eventType) {
        return switch (eventType) {
            case "LOAN_APPLICATION_RECEIVED" -> TOPIC_LOAN_APPLICATIONS;
            case "LOAN_APPROVED" -> TOPIC_LOAN_APPROVALS;
            default -> throw new IllegalArgumentException("Unsupported outbox event type: " + eventType);
        };
    }

    private String extractCorrelationId(String payload) {
        try {
            JsonNode json = objectMapper.readTree(payload);
            JsonNode correlationId = json.get("correlationId");
            if (correlationId != null && !correlationId.asText().isBlank()) {
                return correlationId.asText();
            }
        } catch (Exception ex) {
            log.warn("action=correlation_id_extract_failed error={}", ex.getMessage());
        }
        return UUID.randomUUID().toString();
    }
}
