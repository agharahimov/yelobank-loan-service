package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.application.port.out.CustomerProfilePort;
import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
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
    private final EventPublisherPort eventPublisher;
    private final AuditLogService auditLogService;
    private final MetricsPort metricsPort;

    /**
     * Process credit scoring for a loan.
     * Calls Mock Credit Bureau, updates loan status based on score.
     */
    public Mono<Loan> processCreditScoring(UUID loanId) {
        log.info("Processing credit scoring for loan: {}", loanId);

        return loanRepository.findById(loanId)
                .flatMap(loan -> getCreditScore(loan)
                        .flatMap(scoreResponse -> updateLoanWithScore(loan, scoreResponse))
                        .onErrorResume(CreditScoringUnavailableException.class,
                                error -> markScoringFailed(loan, error)))
                .doOnNext(loan -> log.info("Credit scoring completed for loan: {} with score: {}", loanId, loan.getCreditScore()));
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
                            .switchIfEmpty(Mono.error(new CreditScoringUnavailableException("Credit bureau returned no score")))
                            .flatMap(response -> validateCreditScore(finCode, response));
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
        loan.setStatus(LoanStatus.SCORING_FAILED);
        loan.setCreditScore(null);
        loan.setUpdatedAt(LocalDateTime.now());

        log.warn("Credit scoring unavailable for loanId={} cause={}",
                loan.getId(), error.getClass().getSimpleName());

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

        // Determine status based on score
        if (scoreResponse.getScore() < 500) {
            log.warn("Loan rejected due to low credit score: {} for loan: {}", scoreResponse.getScore(), loan.getId());
            loan.setStatus(LoanStatus.REJECTED);
        } else {
            log.info("Loan approved for scoring with score: {} for loan: {}", scoreResponse.getScore(), loan.getId());
            loan.setStatus(LoanStatus.SCORED);
        }

        return loanRepository.update(loan)
                .doOnSuccess(updatedLoan -> {
                    if (updatedLoan.getStatus() == LoanStatus.REJECTED) {
                        metricsPort.incrementLoanRejected();
                    }
                })
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                updatedLoan.getId(),
                                previousStatus,
                                updatedLoan.getStatus(),
                                "SYSTEM",
                                updatedLoan.getCorrelationId(),
                                "Credit scoring completed")
                        .then(eventPublisher.publishLoanScoringCompleted(
                                updatedLoan.getId().toString(),
                                updatedLoan.getCreditScore()))
                        .thenReturn(updatedLoan));
    }

}

