package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.infrastructure.persistence.entity.RepaymentScheduleEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.RepaymentScheduleR2dbcRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RepaymentScheduleService {

    private final LoanR2dbcRepository loanRepository;
    private final RepaymentScheduleR2dbcRepository scheduleRepository;
    private final AuditLogService auditLogService;
    private final MetricsPort metricsPort;
    private final TransactionalOperator transactionalOperator;
    private final LoanAmortizationCalculator amortizationCalculator = new LoanAmortizationCalculator();

    public Mono<Void> generateSchedule(UUID loanId) {
        return transactionalOperator.transactional(loanRepository.findByIdForUpdate(loanId)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> {
                    if (LoanStatus.ACTIVE.name().equals(loan.getStatus())) {
                        return Mono.empty();
                    }
                    if (!LoanStatus.DISBURSED.name().equals(loan.getStatus())) {
                        return Mono.error(new InvalidLoanStateException("Loan must be DISBURSED to generate repayment schedule"));
                    }
                    LoanStatus.DISBURSED.requireTransitionTo(LoanStatus.ACTIVE);

                    BigDecimal principal = loan.getAmount();
                    BigDecimal interestRate = loan.getInterestRate();
                    Integer termMonths = loan.getTermMonths();
                    LocalDate disbursementDate = loan.getUpdatedAt().toLocalDate();
                    LoanAmortizationCalculator.Calculation calculation = amortizationCalculator.calculate(
                            principal,
                            interestRate,
                            termMonths);
                    List<RepaymentScheduleEntity> installments = buildInstallments(
                            loan.getId(),
                            calculation.installments(),
                            disbursementDate
                    );

                    loan.setStatus(LoanStatus.ACTIVE.name());

                    return scheduleRepository.saveAll(installments)
                            .then(loanRepository.save(loan))
                            .doOnSuccess(savedLoan -> metricsPort.incrementLoanActivated())
                            .flatMap(savedLoan -> auditLogService.logStatusChange(
                                    loanId,
                                    LoanStatus.DISBURSED,
                                    LoanStatus.ACTIVE,
                                    "SYSTEM",
                                    loan.getCorrelationId(),
                                    "Repayment schedule generated: " + termMonths + " installments"
                            ).thenReturn(savedLoan));
                })
                .then());
    }

    private List<RepaymentScheduleEntity> buildInstallments(
            UUID loanId,
            List<LoanAmortizationCalculator.Installment> calculatedInstallments,
            LocalDate disbursementDate) {
        return calculatedInstallments.stream().map(installment -> {
            RepaymentScheduleEntity row = new RepaymentScheduleEntity();
            row.setId(UUID.randomUUID());
            row.setAsNew();
            row.setLoanId(loanId);
            row.setInstallmentNumber(installment.installmentNumber());
            row.setDueDate(disbursementDate.plusMonths(installment.installmentNumber()));
            row.setPrincipalAmount(installment.principal());
            row.setInterestAmount(installment.interest());
            row.setTotalAmount(installment.payment());
            row.setRemainingPrincipal(installment.remainingPrincipal());
            row.setStatus("PENDING");
            return row;
        }).toList();
    }
}
