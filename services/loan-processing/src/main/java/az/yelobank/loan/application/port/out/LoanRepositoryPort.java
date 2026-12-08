package az.yelobank.loan.application.port.out;

import az.yelobank.loan.domain.model.Loan;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Port for Loan repository operations.
 */
public interface LoanRepositoryPort {

    /**
     * Save a new loan.
     */
    Mono<Loan> save(Loan loan);

    /**
     * Find loan by ID.
     */
    Mono<Loan> findById(UUID id);

    /**
     * Find a loan while holding a row lock inside the current reactive transaction.
     */
    Mono<Loan> findByIdForUpdate(UUID id);

    /**
     * Find all loans for a customer.
     */
    Flux<Loan> findByCustomerId(UUID customerId);

    /**
     * Find loan by correlation ID (for idempotency).
     */
    Mono<Loan> findByCorrelationId(UUID correlationId);

    /**
     * Update an existing loan (handles optimistic locking).
     */
    Mono<Loan> update(Loan loan);

}

