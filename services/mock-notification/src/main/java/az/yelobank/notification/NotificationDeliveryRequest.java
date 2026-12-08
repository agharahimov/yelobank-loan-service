package az.yelobank.notification;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record NotificationDeliveryRequest(
        @NotNull UUID idempotencyKey,
        @NotNull UUID customerId,
        @NotBlank String type,
        @NotBlank String channel,
        @NotBlank String message) {
}
