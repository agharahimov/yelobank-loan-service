package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * R2DBC repository for Loan entity.
 */
@Repository
public interface LoanR2dbcRepository extends R2dbcRepository<LoanEntity, UUID> {

    /**
     * Find loan by customer ID.
     */
    Flux<LoanEntity> findByCustomerId(UUID customerId);

    @Query("SELECT * FROM loans WHERE customer_id = :customerId ORDER BY created_at DESC LIMIT :limit OFFSET :offset")
    Flux<LoanEntity> findCustomerLoans(UUID customerId, int limit, long offset);

    @Query("SELECT COUNT(*) FROM loans WHERE customer_id = :customerId")
    Mono<Long> countByCustomerId(UUID customerId);

    @Query("SELECT * FROM loans WHERE status = :status ORDER BY created_at ASC LIMIT :limit OFFSET :offset")
    Flux<LoanEntity> findByStatusPage(String status, int limit, long offset);

    @Query("SELECT COUNT(*) FROM loans WHERE status = :status")
    Mono<Long> countByStatus(String status);

    /**
     * Find loan by correlation ID (for idempotency).
     */
    Mono<LoanEntity> findByCorrelationId(UUID correlationId);

    @Query("SELECT * FROM loans WHERE id = :id FOR UPDATE")
    Mono<LoanEntity> findByIdForUpdate(UUID id);

}

