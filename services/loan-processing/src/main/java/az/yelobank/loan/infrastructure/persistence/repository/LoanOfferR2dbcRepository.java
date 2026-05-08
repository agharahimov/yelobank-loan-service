package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.LoanOfferEntity;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * R2DBC repository for LoanOffer entity.
 */
@Repository
public interface LoanOfferR2dbcRepository extends R2dbcRepository<LoanOfferEntity, UUID> {

    /**
     * Find offer by loan ID (most recent).
     */
    Mono<LoanOfferEntity> findByLoanId(UUID loanId);

}

