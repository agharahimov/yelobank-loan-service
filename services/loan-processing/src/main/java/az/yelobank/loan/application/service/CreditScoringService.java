package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Service for Stage 2: Credit Scoring.
 * Consumes LoanApplicationReceived event, calls Credit Bureau, updates loan status.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditScoringService {

    private final CreditBureauPort creditBureauPort;
    private final LoanRepositoryPort loanRepository;
    private final EventPublisherPort eventPublisher;
    private final AuditLogService auditLogService;
    private final MetricsPort metricsPort;

    /**
     * Process credit scoring for a loan.
     * Calls Mock Credit Bureau, updates loan status based on score.
     */
    public Mono<Loan> processCreditScoring(UUID loanId, String finCode) {
        log.info("Processing credit scoring for loan: {}", loanId);

        return loanRepository.findById(loanId)
                .flatMap(loan -> creditBureauPort.getCreditScore(finCode)
                        .flatMap(scoreResponse -> updateLoanWithScore(loan, scoreResponse)))
                .doOnSuccess(loan -> log.info("Credit scoring completed for loan: {} with score: {}", loanId, loan.getCreditScore()));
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

