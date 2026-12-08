package az.yelobank.loan.application.service;

import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.infrastructure.persistence.entity.AuditLogEntity;
import az.yelobank.loan.infrastructure.persistence.repository.AuditLogR2dbcRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogR2dbcRepository auditLogRepository;

    public Mono<Void> logStatusChange(UUID loanId,
                                      LoanStatus from,
                                      LoanStatus to,
                                      String changedBy,
                                      UUID correlationId,
                                      String notes) {
        AuditLogEntity entity = AuditLogEntity.builder()
                .id(UUID.randomUUID())
                .loanId(loanId)
                .previousStatus(from != null ? from.name() : "N/A")
                .newStatus(to != null ? to.name() : "N/A")
                .changedBy(changedBy)
                .correlationId(correlationId != null ? correlationId : UUID.randomUUID())
                .notes(notes)
                .timestamp(LocalDateTime.now())
                .build();
        entity.setAsNew();

        return auditLogRepository.save(entity)
                .doOnSuccess(saved -> log.debug(
                        "Audit log saved for transition {} -> {}",
                        entity.getPreviousStatus(),
                        entity.getNewStatus()))
                .then();
    }
}

