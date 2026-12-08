package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.application.port.out.CustomerProfilePort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Service for Stage 2: Credit Scoring.
 * Consumes LoanApplicationReceived event, calls Credit Bureau, updates loan status.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditScoringService {

    private static final Pattern FIN_CODE_PATTERN = Pattern.compile("(?i)[a-z0-9]{1,32}");

    private final CreditBureauPort creditBureauPort;
    private final CustomerProfilePort customerProfilePort;
    private final LoanRepositoryPort loanRepository;
    private final OutboxEventPort outboxEventPort;
    private final AuditLogService auditLogService;
    private final MetricsPort metricsPort;
    private final TransactionalOperator transactionalOperator;

    /**
     * Process credit scoring for a loan.
     * Calls Mock Credit Bureau, updates loan status based on score.
     */
    public Mono<Loan> processCreditScoring(UUID loanId) {
        return loanRepository.findById(loanId)
                .flatMap(loan -> {
                    if (loan.getStatus() != LoanStatus.PENDING) {
                        return Mono.just(loan);
                    }

                    return getCreditScore(loan)
                            .flatMap(scoreResponse -> transactionalOperator.transactional(
                                    loanRepository.findByIdForUpdate(loanId)
                                            .switchIfEmpty(Mono.error(new IllegalStateException("Loan disappeared during scoring")))
                                            .flatMap(current -> {
                                                if (current.getStatus() != LoanStatus.PENDING) {
                                                    return Mono.just(current);
                                                }
                                                return updateLoanWithScore(current, scoreResponse);
                                            }))
                                    .doOnNext(updated -> {
                                        if (updated.getStatus() == LoanStatus.REJECTED) {
                                            metricsPort.incrementLoanRejected();
                                        }
                                    }))
                            .onErrorResume(CreditScoringUnavailableException.class, error ->
                                    transactionalOperator.transactional(
                                            loanRepository.findByIdForUpdate(loanId)
                                                    .switchIfEmpty(Mono.error(new IllegalStateException("Loan disappeared during scoring")))
                                                    .flatMap(current -> current.getStatus() == LoanStatus.PENDING
                                                            ? markScoringFailed(current, error)
                                                            : Mono.just(current))));
                })
                .doOnNext(loan -> log.info("action=credit_scoring_processed status={}", loan.getStatus()));
    }

    private Mono<CreditScoreResponse> getCreditScore(Loan loan) {
        return customerProfilePort.findFinCodeById(loan.getCustomerId())
                .switchIfEmpty(Mono.error(new CreditScoringUnavailableException("Customer identity is unavailable")))
                .flatMap(value -> {
                    String finCode = value.trim().toUpperCase(Locale.ROOT);
                    if (!FIN_CODE_PATTERN.matcher(finCode).matches()) {
                        return Mono.error(new CreditScoringUnavailableException("Customer identity is invalid"));
                    }

                    return creditBureauPort.getCreditScore(finCode)
                            .doOnSubscribe(ignored -> metricsPort.incrementCreditScoreRequests())
                            .switchIfEmpty(Mono.error(new CreditScoringUnavailableException("Credit bureau returned no score")))
                            .flatMap(response -> validateCreditScore(finCode, response))
                            .doOnSuccess(ignored -> metricsPort.incrementCreditScoreSuccess())
                            .doOnError(ignored -> metricsPort.incrementCreditScoreFailed());
                });
    }

    private Mono<CreditScoreResponse> validateCreditScore(String finCode, CreditScoreResponse response) {
        if (response.getScore() == null || response.getScore() < 0 || response.getScore() > 1000) {
            return Mono.error(new CreditScoringUnavailableException("Credit bureau returned an invalid score"));
        }
        if (!finCode.equalsIgnoreCase(response.getFinCode())) {
            return Mono.error(new CreditScoringUnavailableException("Credit bureau response did not match the customer"));
        }
        return Mono.just(response);
    }

    private Mono<Loan> markScoringFailed(Loan loan, CreditScoringUnavailableException error) {
        LoanStatus previousStatus = loan.getStatus();
        previousStatus.requireTransitionTo(LoanStatus.SCORING_FAILED);
        loan.setStatus(LoanStatus.SCORING_FAILED);
        loan.setCreditScore(null);
        loan.setUpdatedAt(LocalDateTime.now());

        log.warn("action=credit_scoring_permanent_failure cause={}", error.getClass().getSimpleName());

        return loanRepository.update(loan)
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                updatedLoan.getId(),
                                previousStatus,
                                LoanStatus.SCORING_FAILED,
                                "SYSTEM",
                                updatedLoan.getCorrelationId(),
                                "Credit scoring could not be completed")
                        .thenReturn(updatedLoan));
    }

    /**
     * Update loan with credit score and determine status.
     */
    private Mono<Loan> updateLoanWithScore(Loan loan, CreditScoreResponse scoreResponse) {
        LoanStatus previousStatus = loan.getStatus();
        loan.setCreditScore(scoreResponse.getScore());
        loan.setUpdatedAt(LocalDateTime.now());

        LoanStatus targetStatus;
        if (scoreResponse.getScore() < 500) {
            targetStatus = LoanStatus.REJECTED;
        } else {
            targetStatus = LoanStatus.SCORED;
        }
        previousStatus.requireTransitionTo(targetStatus);
        loan.setStatus(targetStatus);

        return loanRepository.update(loan)
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                updatedLoan.getId(),
                                previousStatus,
                                updatedLoan.getStatus(),
                                "SYSTEM",
                                updatedLoan.getCorrelationId(),
                                "Credit scoring completed")
                        .then(outboxEventPort.append(
                                "LOAN_SCORING_COMPLETED",
                                updatedLoan.getId(),
                                updatedLoan.getCorrelationId(),
                                Map.of(
                                        "loanId", updatedLoan.getId().toString(),
                                        "customerId", updatedLoan.getCustomerId().toString(),
                                        "creditScore", updatedLoan.getCreditScore())))
                        .thenReturn(updatedLoan));
    }

}

