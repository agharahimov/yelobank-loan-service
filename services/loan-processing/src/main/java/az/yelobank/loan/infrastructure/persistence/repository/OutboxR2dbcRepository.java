package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface OutboxR2dbcRepository extends R2dbcRepository<OutboxEventEntity, UUID> {

    Flux<OutboxEventEntity> findByPublishedAtIsNull();

    Flux<OutboxEventEntity> findByAggregateId(UUID aggregateId);

    Mono<Long> countByPublishedAtIsNull();
}
