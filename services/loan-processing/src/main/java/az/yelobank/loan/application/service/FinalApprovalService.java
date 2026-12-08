package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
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
    private final OutboxEventPort outboxEventPort;
    private final AuditLogService auditLogService;
    private final TransactionalOperator transactionalOperator;
    private final MetricsPort metricsPort;

    public Mono<Void> approve(UUID loanId) {
        return transactionalOperator.transactional(
                loanRepository.findByIdForUpdate(loanId)
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                        .flatMap(loan -> {
                            if (!LoanStatus.DOCUMENTS_SIGNED.name().equals(loan.getStatus())) {
                                return Mono.error(new InvalidLoanStateException("Loan must be in DOCUMENTS_SIGNED for approval"));
                            }

                            LoanStatus.DOCUMENTS_SIGNED.requireTransitionTo(LoanStatus.APPROVED);
                            loan.setStatus(LoanStatus.APPROVED.name());
                            loan.setUpdatedAt(LocalDateTime.now());

                            return loanRepository.save(loan)
                                    .then(outboxEventPort.append(
                                            "LOAN_APPROVED",
                                            loan.getId(),
                                            loan.getCorrelationId(),
                                            Map.of(
                                                    "loanId", loan.getId().toString(),
                                                    "customerId", loan.getCustomerId().toString(),
                                                    "amount", loan.getAmount(),
                                                    "currency", "AZN")));
                        })
                        .then(Mono.defer(() -> loanRepository.findById(loanId)
                                .flatMap(loan -> auditLogService.logStatusChange(
                                        loanId,
                                        LoanStatus.DOCUMENTS_SIGNED,
                                        LoanStatus.APPROVED,
                                        "SYSTEM",
                                        loan.getCorrelationId(),
                                        "Final approval completed, outbox entry created"))))
        )
        .doOnSuccess(v -> metricsPort.incrementLoanApproved());
    }
}
