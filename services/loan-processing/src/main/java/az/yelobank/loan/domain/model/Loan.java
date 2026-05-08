package az.yelobank.loan.domain.model;

import az.yelobank.loan.domain.enums.LoanStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Loan domain model representing a customer's loan application and lifecycle.
 * Uses optimistic locking via version field to prevent concurrent update conflicts.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Loan {

    private UUID id;
    private UUID customerId;
    private BigDecimal amount;
    private Integer termMonths;
    private String purpose;
    private LoanStatus status;
    private Integer creditScore;
    private BigDecimal interestRate;
    private Long version;           // Optimistic locking field
    private UUID correlationId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}

