package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OutboxEventRepositoryAdapter implements OutboxEventPort {

    private final OutboxR2dbcRepository repository;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> append(String eventType, UUID aggregateId, UUID correlationId, Map<String, Object> details) {
        return Mono.defer(() -> {
            UUID eventId = UUID.randomUUID();
            Map<String, Object> payload = new LinkedHashMap<>(details);
            payload.put("eventId", eventId.toString());
            payload.put("eventType", eventType);
            payload.put("timestamp", Instant.now().toEpochMilli());
            if (correlationId != null) {
                payload.put("correlationId", correlationId.toString());
            }

            final String serialized;
            try {
                serialized = objectMapper.writeValueAsString(payload);
            } catch (JsonProcessingException error) {
                return Mono.error(new IllegalStateException("Unable to serialize outbox event " + eventType, error));
            }

            OutboxEventEntity event = new OutboxEventEntity();
            event.setId(eventId);
            event.setAggregateId(aggregateId);
            event.setEventType(eventType);
            event.setPayload(Json.of(serialized));
            event.setCreatedAt(LocalDateTime.now());
            event.setAsNew();
            return repository.save(event).then();
        });
    }
}
