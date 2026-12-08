package az.yelobank.loan.infrastructure.messaging;

import az.yelobank.loan.domain.exception.InvalidKafkaEventException;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class KafkaEventReader {

    private final ObjectMapper objectMapper;

    public JsonNode readObject(String message) {
        try {
            JsonNode event = objectMapper.readTree(message);
            if (event == null || !event.isObject()) {
                throw new InvalidKafkaEventException("Kafka event must be a JSON object");
            }
            return event;
        } catch (InvalidKafkaEventException error) {
            throw error;
        } catch (Exception error) {
            throw new InvalidKafkaEventException("Kafka event contains invalid JSON", error);
        }
    }

    public UUID requiredUuid(JsonNode event, String field) {
        String value = requiredText(event, field);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw new InvalidKafkaEventException("Kafka event field " + field + " is not a UUID", error);
        }
    }

    public String requiredText(JsonNode event, String field) {
        JsonNode value = event.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new InvalidKafkaEventException("Kafka event is missing required field " + field);
        }
        return value.asText();
    }

    public int requiredInteger(JsonNode event, String field) {
        JsonNode value = event.get(field);
        if (value == null || !value.canConvertToInt()) {
            throw new InvalidKafkaEventException("Kafka event field " + field + " must be an integer");
        }
        return value.intValue();
    }

    public UUID correlationId(ConsumerRecord<String, String> record, JsonNode event) {
        Header header = record.headers().lastHeader(CorrelationIdFilter.CORRELATION_HEADER);
        if (header != null && header.value() != null) {
            return parseUuid(new String(header.value(), StandardCharsets.UTF_8), "correlation header");
        }
        return requiredUuid(event, "correlationId");
    }

    public void requireEventType(JsonNode event, String expectedEventType) {
        if (!expectedEventType.equals(requiredText(event, "eventType"))) {
            throw new InvalidKafkaEventException("Kafka event type does not match the topic");
        }
    }

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw new InvalidKafkaEventException("Kafka " + field + " is not a UUID", error);
        }
    }
}
