package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity;
import java.util.UUID;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface CustomerR2dbcRepository extends ReactiveCrudRepository<CustomerEntity, UUID> {

    Mono<CustomerEntity> findByEmail(String email);

    Mono<Boolean> existsByEmail(String email);

    Mono<Boolean> existsByFinCode(String finCode);
}

