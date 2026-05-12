package az.yelobank.loan.infrastructure.persistence.repository;

import az.yelobank.loan.infrastructure.persistence.entity.KycVerificationEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import java.util.UUID;

public interface KycVerificationR2dbcRepository extends ReactiveCrudRepository<KycVerificationEntity, UUID> {
}

