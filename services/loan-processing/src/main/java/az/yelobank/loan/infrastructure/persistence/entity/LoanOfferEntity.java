package az.yelobank.loan.infrastructure.persistence.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * R2DBC entity for LoanOffer table.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table("loan_offers")
public class LoanOfferEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    @Builder.Default
    private boolean isNewEntity = false;

    @Column("loan_id")
    private UUID loanId;

    @Column("offered_amount")
    private BigDecimal offeredAmount;

    @Column("interest_rate")
    private BigDecimal interestRate;

    @Column("term_months")
    private Integer termMonths;

    @Column("monthly_payment")
    private BigDecimal monthlyPayment;

    @Column("total_payable")
    private BigDecimal totalPayable;

    @Column("expires_at")
    private LocalDateTime expiresAt;

    @Column("accepted_at")
    private LocalDateTime acceptedAt;

    @Column("created_at")
    private LocalDateTime createdAt;


    public void setAsNew() {
        this.isNewEntity = true;
    }

    @Override
    public UUID getId() {
        return this.id;
    }

    @Override
    public boolean isNew() {
        return this.isNewEntity || this.id == null;
    }
    @Column("updated_at")
    private LocalDateTime updatedAt;

}

