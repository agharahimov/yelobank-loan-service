package az.yelobank.loan.infrastructure.client.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class NotificationRequest {

    private UUID idempotencyKey;
    private UUID customerId;
    private String type;
    private String channel;
    private String message;
}
