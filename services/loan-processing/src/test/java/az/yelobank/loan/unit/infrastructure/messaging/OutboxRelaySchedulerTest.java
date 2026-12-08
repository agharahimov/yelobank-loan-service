package az.yelobank.loan.unit.infrastructure.messaging;

import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.infrastructure.messaging.OutboxRelayScheduler;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxRelaySchedulerTest {

    @Mock
    private OutboxR2dbcRepository outboxRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private SimpleMeterRegistry meterRegistry;
    private OutboxRelayScheduler scheduler;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        scheduler = new OutboxRelayScheduler(
                outboxRepository,
                kafkaTemplate,
                new ObjectMapper(),
                meterRegistry);
    }

    @Test
    void shouldMarkOutboxEventPublishedOnlyAfterKafkaAcknowledges() {
        OutboxEventEntity event = event();
        CompletableFuture<SendResult<String, String>> sendResult = new CompletableFuture<>();
        when(outboxRepository.findByPublishedAtIsNull()).thenReturn(Flux.just(event));
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(sendResult);
        when(outboxRepository.save(event)).thenReturn(reactor.core.publisher.Mono.just(event));

        StepVerifier.create(scheduler.relayPendingEventsOnce())
                .then(() -> {
                    assertNull(event.getPublishedAt());
                    verify(outboxRepository, never()).save(any(OutboxEventEntity.class));
                })
                .then(() -> sendResult.complete(null))
                .verifyComplete();

        assertNotNull(event.getPublishedAt());
        verify(outboxRepository).save(event);
    }

    @Test
    void shouldLeaveOutboxEventUnpublishedWhenKafkaSendFails() {
        OutboxEventEntity event = event();
        when(outboxRepository.findByPublishedAtIsNull()).thenReturn(Flux.just(event));
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka unavailable")));

        StepVerifier.create(scheduler.relayPendingEventsOnce()).verifyComplete();

        assertNull(event.getPublishedAt());
        verify(outboxRepository, never()).save(any(OutboxEventEntity.class));
        org.junit.jupiter.api.Assertions.assertEquals(
                1.0,
                meterRegistry.get("loan.outbox.publish.failures")
                        .tag("event_type", "LOAN_OFFER_GENERATED")
                        .counter()
                        .count());
    }

    @Test
    void shouldContinuePublishingAfterAnUnsupportedEvent() {
        OutboxEventEntity unsupported = event();
        unsupported.setEventType("UNSUPPORTED");
        OutboxEventEntity valid = event();
        when(outboxRepository.findByPublishedAtIsNull()).thenReturn(Flux.just(unsupported, valid));
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(outboxRepository.save(valid)).thenReturn(reactor.core.publisher.Mono.just(valid));

        StepVerifier.create(scheduler.relayPendingEventsOnce()).verifyComplete();

        assertNull(unsupported.getPublishedAt());
        assertNotNull(valid.getPublishedAt());
        verify(outboxRepository).save(valid);
    }

    private OutboxEventEntity event() {
        UUID aggregateId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        OutboxEventEntity event = new OutboxEventEntity();
        event.setId(UUID.randomUUID());
        event.setAggregateId(aggregateId);
        event.setEventType("LOAN_OFFER_GENERATED");
        event.setPayload(Json.of("{\"eventType\":\"LOAN_OFFER_GENERATED\",\"correlationId\":\""
                + correlationId + "\",\"loanId\":\"" + aggregateId + "\"}"));
        event.setCreatedAt(LocalDateTime.now());
        event.setPublishedAt(null);
        return event;
    }
}
