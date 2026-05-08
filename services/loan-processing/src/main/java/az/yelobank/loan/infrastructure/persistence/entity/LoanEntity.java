package az.yelobank.loan.infrastructure.persistence.entity;

import az.yelobank.loan.domain.enums.LoanStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * R2DBC entity for Loan table.
 * Uses @Version annotation for optimistic locking.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table("loans")
public class LoanEntity {

    @Id
    private UUID id;

    @Column("customer_id")
    private UUID customerId;

    @Column("amount")
    private BigDecimal amount;

    @Column("term_months")
    private Integer termMonths;

    @Column("purpose")
    private String purpose;

    @Column("status")
    private String status;  // Stored as VARCHAR, converted to enum in service layer

    @Column("credit_score")
    private Integer creditScore;

    @Column("interest_rate")
    private BigDecimal interestRate;

    @Version
    @Column("version")
    private Long version;  // Optimistic locking field

    @Column("correlation_id")
    private UUID correlationId;

    @Column("created_at")
    private LocalDateTime createdAt;

    @Column("updated_at")
    private LocalDateTime updatedAt;

}

