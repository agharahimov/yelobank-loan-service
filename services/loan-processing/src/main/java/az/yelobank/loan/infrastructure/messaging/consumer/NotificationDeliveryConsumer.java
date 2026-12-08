package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationDeliveryConsumer {

    private static final Duration PROCESSING_TIMEOUT = Duration.ofSeconds(30);

    private final NotificationPort notificationPort;
    private final KafkaEventReader eventReader;

    @KafkaListener(
            topics = "loan-notifications",
            groupId = "notification-delivery-group",
            containerFactory = "kafkaListenerContainerFactory")
    public void consumeNotificationRequest(ConsumerRecord<String, String> record) {
        JsonNode event = eventReader.readObject(record.value());
        eventReader.requireEventType(event, "LOAN_NOTIFICATION_REQUESTED");
        UUID correlationId = eventReader.correlationId(record, event);

        notificationPort.send(new NotificationRequest(
                        eventReader.requiredUuid(event, "notificationId"),
                        eventReader.requiredUuid(event, "customerId"),
                        eventReader.requiredText(event, "type"),
                        eventReader.requiredText(event, "channel"),
                        eventReader.requiredText(event, "message")))
                .doOnSuccess(ignored -> log.info(
                        "action=notification_request_processed correlationId={}",
                        correlationId))
                .contextWrite(context -> context.put(
                        CorrelationIdFilter.CORRELATION_ID_KEY,
                        correlationId.toString()))
                .block(PROCESSING_TIMEOUT);
    }
}
