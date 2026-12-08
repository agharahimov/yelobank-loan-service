package az.yelobank.loan.infrastructure.web.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

public record LoanHistoryResponse(
        UUID id,
        String previousStatus,
        String newStatus,
        LocalDateTime occurredAt) {
}
