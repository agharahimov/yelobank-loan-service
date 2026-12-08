package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Adapter implementing LoanRepositoryPort using R2DBC.
 */
@Component
@RequiredArgsConstructor
public class LoanRepositoryAdapter implements LoanRepositoryPort {

    private final LoanR2dbcRepository repository;
    private final LoanMapper mapper;

    @Override
    public Mono<Loan> save(Loan loan) {
        loan.setCreatedAt(LocalDateTime.now());
        loan.setUpdatedAt(LocalDateTime.now());
        return repository.save(mapper.toEntity(loan))
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<Loan> findById(UUID id) {
        return repository.findById(id)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<Loan> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Flux<Loan> findByCustomerId(UUID customerId) {
        return repository.findByCustomerId(customerId)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Flux<Loan> findCustomerLoans(UUID customerId, int limit, long offset) {
        return repository.findCustomerLoans(customerId, limit, offset)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<Long> countByCustomerId(UUID customerId) {
        return repository.countByCustomerId(customerId);
    }

    @Override
    public Flux<Loan> findByStatusPage(String status, int limit, long offset) {
        return repository.findByStatusPage(status, limit, offset)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<Long> countByStatus(String status) {
        return repository.countByStatus(status);
    }

    @Override
    public Mono<Loan> findByCorrelationId(UUID correlationId) {
        return repository.findByCorrelationId(correlationId)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<Loan> update(Loan loan) {
        loan.setUpdatedAt(LocalDateTime.now());
        return repository.save(mapper.toEntity(loan))
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

}

