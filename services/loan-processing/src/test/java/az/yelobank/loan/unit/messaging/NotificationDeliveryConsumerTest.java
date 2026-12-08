package az.yelobank.loan.unit.messaging;

import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.messaging.consumer.NotificationDeliveryConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationDeliveryConsumerTest {

    private NotificationPort notificationPort;
    private NotificationDeliveryConsumer consumer;
    private UUID loanId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        notificationPort = mock(NotificationPort.class);
        consumer = new NotificationDeliveryConsumer(
                notificationPort,
                new KafkaEventReader(new ObjectMapper()));
        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();
    }

    @Test
    void deliversOutboxNotificationUsingStableIdempotencyKey() {
        when(notificationPort.send(any(NotificationRequest.class))).thenReturn(Mono.empty());

        consumer.consumeNotificationRequest(notificationRecord());

        verify(notificationPort).send(argThat(request ->
                request.getIdempotencyKey().equals(UUID.nameUUIDFromBytes(
                        (loanId + ":LOAN_DISBURSED").getBytes(StandardCharsets.UTF_8)))
                        && request.getCustomerId().equals(customerId)
                        && request.getType().equals("LOAN_DISBURSED")));
    }

    @Test
    void propagatesDeliveryFailureForKafkaRetry() {
        when(notificationPort.send(any(NotificationRequest.class)))
                .thenReturn(Mono.error(new IllegalStateException("temporary delivery failure")));

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> consumer.consumeNotificationRequest(notificationRecord()));

        assertEquals("temporary delivery failure", error.getMessage());
    }

    private ConsumerRecord<String, String> notificationRecord() {
        UUID notificationId = UUID.nameUUIDFromBytes(
                (loanId + ":LOAN_DISBURSED").getBytes(StandardCharsets.UTF_8));
        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "LOAN_NOTIFICATION_REQUESTED",
                  "notificationId": "%s",
                  "customerId": "%s",
                  "type": "LOAN_DISBURSED",
                  "channel": "EMAIL",
                  "message": "Your loan has been disbursed.",
                  "correlationId": "%s"
                }
                """.formatted(UUID.randomUUID(), notificationId, customerId, UUID.randomUUID());
        return new ConsumerRecord<>("loan-notifications", 0, 0, loanId.toString(), payload);
    }
}
