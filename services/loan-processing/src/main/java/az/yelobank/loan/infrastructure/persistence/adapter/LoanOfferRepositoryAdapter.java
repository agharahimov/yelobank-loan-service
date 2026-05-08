package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.domain.model.LoanOffer;
import az.yelobank.loan.infrastructure.persistence.repository.LoanOfferR2dbcRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Adapter implementing LoanOfferRepositoryPort using R2DBC.
 */
@Component
@RequiredArgsConstructor
public class LoanOfferRepositoryAdapter implements LoanOfferRepositoryPort {

    private final LoanOfferR2dbcRepository repository;
    private final LoanOfferMapper mapper;

    @Override
    public Mono<LoanOffer> save(LoanOffer offer) {
        LocalDateTime now = LocalDateTime.now();
        offer.setCreatedAt(now);
        offer.setUpdatedAt(now);
        // Map to entity first so we can mark it as new to force INSERT (Persistable pattern)
        var entity = mapper.toEntity(offer);
        // mark as new so R2DBC inserts instead of trying to update a non-existing row
        try {
            entity.setAsNew();
        } catch (NoSuchMethodError | RuntimeException ignore) {
            // If mapper returned a different implementation without setAsNew, ignore
        }
        return repository.save(entity)
                .flatMap(e -> Mono.justOrEmpty(mapper.toDomain(e)));
    }

    @Override
    public Mono<LoanOffer> findById(UUID id) {
        return repository.findById(id)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<LoanOffer> findByLoanId(UUID loanId) {
        return repository.findByLoanId(loanId)
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

    @Override
    public Mono<LoanOffer> update(LoanOffer offer) {
        offer.setUpdatedAt(LocalDateTime.now());
        return repository.save(mapper.toEntity(offer))
                .flatMap(entity -> Mono.justOrEmpty(mapper.toDomain(entity)));
    }

}

