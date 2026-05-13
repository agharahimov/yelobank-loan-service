package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.RepaymentScheduleEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface RepaymentScheduleR2dbcRepository extends ReactiveCrudRepository<RepaymentScheduleEntity, UUID> {
}
