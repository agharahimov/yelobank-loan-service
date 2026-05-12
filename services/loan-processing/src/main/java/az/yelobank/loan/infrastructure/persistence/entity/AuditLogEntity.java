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
@Table("audit_logs")
public class AuditLogEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    @Builder.Default
    private boolean isNewEntity = false;

    @Column("loan_id")
    private UUID loanId;

    @Column("previous_status")
    private String previousStatus;

    @Column("new_status")
    private String newStatus;

    @Column("changed_by")
    private String changedBy;

    @Column("correlation_id")
    private UUID correlationId;

    @Column("notes")
    private String notes;

    @Column("timestamp")
    private LocalDateTime timestamp;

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

