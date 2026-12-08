package az.yelobank.loan.infrastructure.web.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(max = 255) String fullName,
        @NotBlank @Pattern(regexp = "(?i)[a-z0-9]{1,32}") String finCode,
        @Email @NotBlank @Size(max = 255) String email,
        @NotBlank @Pattern(regexp = "\\+[1-9][0-9]{7,14}") String phone,
        @NotBlank @Size(min = 8, max = 128) String password
) {
}

