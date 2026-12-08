package az.yelobank.loan.infrastructure.messaging;

import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelayScheduler {

    private static final String TOPIC_LOAN_APPLICATIONS = "loan-applications";
    private static final String TOPIC_LOAN_APPROVALS = "loan-approvals";
    private static final String TOPIC_SCORING_RESULTS = "scoring-results";
    private static final String TOPIC_LOAN_OFFERS = "loan-offers";
    private static final String TOPIC_LOAN_NOTIFICATIONS = "loan-notifications";

    private final OutboxR2dbcRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final AtomicBoolean relayRunning = new AtomicBoolean();

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay:5000}")
    public Mono<Void> relayPendingEvents() {
        return relayPendingEventsOnce()
                .doOnError(error -> log.error(
                        "action=outbox_relay_failed errorType={}", error.getClass().getSimpleName()))
                .onErrorResume(error -> Mono.empty());
    }

    public Mono<Void> relayPendingEventsOnce() {
        return Mono.defer(() -> {
            if (!relayRunning.compareAndSet(false, true)) {
                return Mono.empty();
            }

            return outboxRepository.findByPublishedAtIsNull()
                    .concatMap(event -> Mono.defer(() -> publishAndMark(event))
                            .onErrorResume(error -> {
                                meterRegistry.counter(
                                        "loan.outbox.publish.failures",
                                        "event_type",
                                        event.getEventType()).increment();
                                log.error("action=outbox_publish_failed eventType={} errorType={}",
                                        event.getEventType(),
                                        error.getClass().getSimpleName());
                                return Mono.empty();
                            }))
                    .then()
                    .doFinally(signal -> relayRunning.set(false));
        });
    }

    private Mono<Void> publishAndMark(OutboxEventEntity event) {
        String payload = event.getPayload().asString();
        ProducerRecord<String, String> record = new ProducerRecord<>(
                topicFor(event.getEventType()),
                event.getAggregateId().toString(),
                payload
        );
        record.headers().add(
                CorrelationIdFilter.CORRELATION_HEADER,
                extractCorrelationId(payload, event).getBytes(StandardCharsets.UTF_8)
        );

        return Mono.fromFuture(kafkaTemplate.send(record))
                .then(Mono.defer(() -> {
                    event.setPublishedAt(LocalDateTime.now());
                    return outboxRepository.save(event).then();
                }))
                .doOnSuccess(ignored -> {
                    meterRegistry.counter("loan.outbox.publish.success", "event_type", event.getEventType())
                            .increment();
                    log.info("action=outbox_published eventType={}", event.getEventType());
                });
    }

    private String topicFor(String eventType) {
        return switch (eventType) {
            case "LOAN_APPLICATION_RECEIVED" -> TOPIC_LOAN_APPLICATIONS;
            case "LOAN_SCORING_COMPLETED" -> TOPIC_SCORING_RESULTS;
            case "LOAN_OFFER_GENERATED" -> TOPIC_LOAN_OFFERS;
            case "LOAN_APPROVED" -> TOPIC_LOAN_APPROVALS;
            case "LOAN_NOTIFICATION_REQUESTED" -> TOPIC_LOAN_NOTIFICATIONS;
            default -> throw new IllegalArgumentException("Unsupported outbox event type: " + eventType);
        };
    }

    private String extractCorrelationId(String payload, OutboxEventEntity event) {
        try {
            JsonNode json = objectMapper.readTree(payload);
            JsonNode correlationId = json.get("correlationId");
            if (correlationId != null && !correlationId.asText().isBlank()) {
                return correlationId.asText();
            }
            return event.getAggregateId().toString();
        } catch (Exception error) {
            throw new IllegalStateException("Outbox payload is not valid JSON", error);
        }
    }
}
