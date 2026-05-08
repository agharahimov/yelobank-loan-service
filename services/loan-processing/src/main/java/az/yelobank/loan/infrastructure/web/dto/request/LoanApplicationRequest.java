package az.yelobank.loan.infrastructure.web.dto.request;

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

    private BigDecimal amount;
    private Integer termMonths;
    private String purpose;

}

