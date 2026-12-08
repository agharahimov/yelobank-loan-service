package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.application.port.out.LoanIdempotencyPort;
import az.yelobank.loan.domain.model.LoanIdempotencyRecord;
import az.yelobank.loan.infrastructure.persistence.entity.LoanIdempotencyEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanIdempotencyR2dbcRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LoanIdempotencyRepositoryAdapter implements LoanIdempotencyPort {

    private final LoanIdempotencyR2dbcRepository repository;

    @Override
    public Mono<LoanIdempotencyRecord> findByCustomerIdAndKey(UUID customerId, UUID idempotencyKey) {
        return repository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
                .map(entity -> new LoanIdempotencyRecord(
                        entity.getCustomerId(),
                        entity.getIdempotencyKey(),
                        entity.getRequestFingerprint(),
                        entity.getLoanId(),
                        entity.getResponseBody(),
                        entity.getCreatedAt()
                ));
    }

    @Override
    public Mono<Void> save(LoanIdempotencyRecord record) {
        LoanIdempotencyEntity entity = LoanIdempotencyEntity.builder()
                .id(UUID.randomUUID())
                .customerId(record.customerId())
                .idempotencyKey(record.idempotencyKey())
                .requestFingerprint(record.requestFingerprint())
                .loanId(record.loanId())
                .responseBody(record.responseBody())
                .createdAt(record.createdAt())
                .build();
        entity.setAsNew();
        return repository.save(entity).then();
    }
}
