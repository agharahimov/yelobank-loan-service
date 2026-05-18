package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FinalApprovalService {

    private final LoanR2dbcRepository loanRepository;
    private final OutboxR2dbcRepository outboxRepository;
    private final AuditLogService auditLogService;
    private final TransactionalOperator transactionalOperator;
    private final ObjectMapper objectMapper;
    private final MetricsPort metricsPort;

    public Mono<Void> approve(UUID loanId) {
        return transactionalOperator.transactional(
                loanRepository.findByIdForUpdate(loanId)
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                        .flatMap(loan -> {
                            if (!LoanStatus.DOCUMENTS_SIGNED.name().equals(loan.getStatus())) {
                                return Mono.error(new InvalidLoanStateException("Loan must be in DOCUMENTS_SIGNED for approval"));
                            }

                            loan.setStatus(LoanStatus.APPROVED.name());
                            loan.setUpdatedAt(LocalDateTime.now());

                            OutboxEventEntity outbox = new OutboxEventEntity();
                            outbox.setId(UUID.randomUUID());
                            outbox.setAggregateId(loan.getId());
                            outbox.setEventType("LOAN_APPROVED");
                            outbox.setPayload(Json.of(buildPayloadJson(loan)));
                            outbox.setCreatedAt(LocalDateTime.now());
                            outbox.setPublishedAt(null);
                            outbox.setAsNew();

                            return loanRepository.save(loan)
                                    .then(outboxRepository.save(outbox));
                        })
        ).then(CorrelationIdHelper.getCorrelationId()
                .map(UUID::fromString)
                .flatMap(correlationId -> auditLogService.logStatusChange(
                        loanId,
                        LoanStatus.DOCUMENTS_SIGNED,
                        LoanStatus.APPROVED,
                        "SYSTEM",
                        correlationId,
                        "Final approval completed, outbox entry created"
                )))
        .doOnSuccess(v -> metricsPort.incrementLoanApproved());
    }

    private String buildPayloadJson(LoanEntity loan) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "loanId", loan.getId().toString(),
                    "customerId", loan.getCustomerId().toString(),
                    "amount", loan.getAmount(),
                    "currency", "AZN",
                    "correlationId", loan.getCorrelationId().toString()
            ));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize loan approval outbox payload", ex);
        }
    }
}
