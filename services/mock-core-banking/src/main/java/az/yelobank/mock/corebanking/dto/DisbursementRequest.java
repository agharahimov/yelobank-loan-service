package az.yelobank.mock.corebanking.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DisbursementRequest {

    @NotNull
    private UUID loanId;

    @NotNull
    private UUID customerId;

    @NotNull
    @DecimalMin("0.01")
    @DecimalMax("100000.00")
    @Digits(integer = 6, fraction = 2)
    private BigDecimal amount;

    @NotBlank
    @Pattern(regexp = "AZN")
    private String currency;

    @NotNull
    private UUID idempotencyKey;
}
