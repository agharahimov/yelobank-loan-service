package az.yelobank.loan.infrastructure.web.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Request DTO for loan application submission.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class LoanApplicationRequest {

    @NotNull
    @DecimalMin("1.00")
    @DecimalMax("100000.00")
    @Digits(integer = 6, fraction = 2)
    private BigDecimal amount;

    @NotNull
    @Min(1)
    @Max(120)
    private Integer termMonths;

    @NotBlank
    @Size(max = 255)
    private String purpose;

}

