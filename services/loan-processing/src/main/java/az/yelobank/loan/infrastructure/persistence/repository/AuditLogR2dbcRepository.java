package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.AuditLogEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.data.r2dbc.repository.Query;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AuditLogR2dbcRepository extends ReactiveCrudRepository<AuditLogEntity, UUID> {

    @Query("SELECT * FROM audit_logs WHERE loan_id = :loanId ORDER BY timestamp ASC LIMIT :limit OFFSET :offset")
    Flux<AuditLogEntity> findLoanHistory(UUID loanId, int limit, long offset);

    @Query("SELECT COUNT(*) FROM audit_logs WHERE loan_id = :loanId")
    Mono<Long> countByLoanId(UUID loanId);
}

