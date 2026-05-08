package az.yelobank.loan.infrastructure.web.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response DTO for loan details.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoanResponse {

    private UUID id;
    private UUID customerId;
    private BigDecimal amount;
    private Integer termMonths;
    private String purpose;
    private String status;
    private Integer creditScore;
    private BigDecimal interestRate;
    private UUID correlationId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}

