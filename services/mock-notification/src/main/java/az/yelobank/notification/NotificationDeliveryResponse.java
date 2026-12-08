package az.yelobank.notification;

import java.time.Instant;
import java.util.UUID;

public record NotificationDeliveryResponse(UUID idempotencyKey, String status, Instant deliveredAt) {
}
