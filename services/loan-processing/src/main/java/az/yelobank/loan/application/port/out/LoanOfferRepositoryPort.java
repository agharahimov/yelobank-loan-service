package az.yelobank.loan.application.port.out;

import az.yelobank.loan.domain.model.LoanOffer;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Port for LoanOffer repository operations.
 */
public interface LoanOfferRepositoryPort {

    /**
     * Save a new loan offer.
     */
    Mono<LoanOffer> save(LoanOffer offer);

    /**
     * Find offer by ID.
     */
    Mono<LoanOffer> findById(UUID id);

    /**
     * Find offer by loan ID.
     */
    Mono<LoanOffer> findByLoanId(UUID loanId);

    /**
     * Update an existing offer.
     */
    Mono<LoanOffer> update(LoanOffer offer);

}

