package az.yelobank.loan.infrastructure.web.dto.response;

import java.util.UUID;

public record RegisterResponse(
        UUID customerId,
        String email,
        String role,
        String message
) {
}

