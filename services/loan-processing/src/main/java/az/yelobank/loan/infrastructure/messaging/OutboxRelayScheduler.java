package az.yelobank.loan.infrastructure.messaging;

import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelayScheduler {

    private static final String TOPIC_LOAN_APPROVALS = "loan-approvals";

    private final OutboxR2dbcRepository outboxRepository;
    private final ReactiveKafkaProducerTemplate<String, String> kafkaTemplate;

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
        return kafkaTemplate.send(
                        TOPIC_LOAN_APPROVALS,
                        event.getAggregateId().toString(),
                        event.getPayload().asString()
                )
                .then(Mono.defer(() -> {
                    event.setPublishedAt(LocalDateTime.now());
                    return outboxRepository.save(event).then();
                }))
                .doOnSuccess(v -> log.info(
                        "Outbox event published: {} loanId: {}",
                        event.getEventType(), event.getAggregateId()))
                .doOnError(err -> log.error(
                        "Failed to publish outbox event: {} error: {}",
                        event.getAggregateId(), err.getMessage()));
    }
}
