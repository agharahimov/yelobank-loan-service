package az.yelobank.loan.infrastructure.client.dto;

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

    private UUID loanId;
    private UUID customerId;
    private BigDecimal amount;
    private String currency;
    private UUID idempotencyKey; // Added for safe retry of POST /disburse
}
