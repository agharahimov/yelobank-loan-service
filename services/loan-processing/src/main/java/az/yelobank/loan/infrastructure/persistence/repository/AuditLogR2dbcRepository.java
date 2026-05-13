package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.AuditLogEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import java.util.UUID;

public interface AuditLogR2dbcRepository extends ReactiveCrudRepository<AuditLogEntity, UUID> {
}

