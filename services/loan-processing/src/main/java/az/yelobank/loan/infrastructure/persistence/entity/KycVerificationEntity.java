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

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table("kyc_verifications")
public class KycVerificationEntity implements Persistable<UUID> {

	@Id
	private UUID id;

	@Transient
	@Builder.Default
	private boolean isNewEntity = false;

	@Column("loan_id")
	private UUID loanId;

	@Column("customer_id")
	private UUID customerId;

	@Column("match_score")
	private Double matchScore;

	@Column("verification_status")
	private String verificationStatus;

	@Column("extracted_fin")
	private String extractedFin;

	@Column("verified_at")
	private LocalDateTime verifiedAt;

	@Column("manual_review_required")
	private Boolean manualReviewRequired;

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
}

