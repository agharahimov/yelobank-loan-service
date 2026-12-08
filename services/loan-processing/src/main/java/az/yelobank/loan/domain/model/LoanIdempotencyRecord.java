package az.yelobank.loan.domain.model;

import java.time.LocalDateTime;
import java.util.UUID;

public record LoanIdempotencyRecord(
        UUID customerId,
        UUID idempotencyKey,
        String requestFingerprint,
        UUID loanId,
        String responseBody,
        LocalDateTime createdAt
) {
}
