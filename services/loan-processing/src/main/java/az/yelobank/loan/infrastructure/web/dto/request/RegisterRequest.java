package az.yelobank.loan.infrastructure.web.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank String fullName,
        @NotBlank String finCode,
        @Email @NotBlank String email,
        @NotBlank String phone,
        @NotBlank @Size(min = 8, max = 128) String password
) {
}

