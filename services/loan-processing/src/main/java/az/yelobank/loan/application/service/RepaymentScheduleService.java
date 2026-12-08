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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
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
                    List<RepaymentScheduleEntity> installments = buildInstallments(
                            loan.getId(),
                            principal,
                            interestRate,
                            termMonths,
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

    private List<RepaymentScheduleEntity> buildInstallments(UUID loanId,
                                                            BigDecimal principal,
                                                            BigDecimal interestRate,
                                                            Integer termMonths,
                                                            LocalDate disbursementDate) {
        BigDecimal monthlyRate = interestRate
                .divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP)
                .divide(BigDecimal.valueOf(12), 10, RoundingMode.HALF_UP);

        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate);
        BigDecimal onePlusRpowN = onePlusR.pow(termMonths);
        BigDecimal monthlyPayment = principal
                .multiply(monthlyRate)
                .multiply(onePlusRpowN)
                .divide(onePlusRpowN.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);

        BigDecimal remainingPrincipal = principal;
        List<RepaymentScheduleEntity> installments = new ArrayList<>();

        for (int i = 1; i <= termMonths; i++) {
            BigDecimal interestPortion = remainingPrincipal
                    .multiply(monthlyRate)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal principalPortion = monthlyPayment
                    .subtract(interestPortion)
                    .setScale(2, RoundingMode.HALF_UP);
            remainingPrincipal = remainingPrincipal.subtract(principalPortion);

            RepaymentScheduleEntity row = new RepaymentScheduleEntity();
            row.setId(UUID.randomUUID());
            row.setAsNew();
            row.setLoanId(loanId);
            row.setInstallmentNumber(i);
            row.setDueDate(disbursementDate.plusMonths(i));
            row.setPrincipalAmount(principalPortion);
            row.setInterestAmount(interestPortion);
            row.setTotalAmount(monthlyPayment);
            row.setStatus("PENDING");
            installments.add(row);
        }

        return installments;
    }
}
