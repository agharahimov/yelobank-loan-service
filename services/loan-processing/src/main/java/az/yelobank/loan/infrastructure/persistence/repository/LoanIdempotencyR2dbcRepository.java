package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.LoanIdempotencyEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface LoanIdempotencyR2dbcRepository extends ReactiveCrudRepository<LoanIdempotencyEntity, UUID> {

    Mono<LoanIdempotencyEntity> findByCustomerIdAndIdempotencyKey(UUID customerId, UUID idempotencyKey);
}
