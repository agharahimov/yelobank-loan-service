package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Service for Stage 3: Offer Generation.
 * Calculates interest rate based on credit score and loan amount.
 * Generates and saves loan offer.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfferGenerationService {

    private final LoanRepositoryPort loanRepository;
    private final LoanOfferRepositoryPort offerRepository;
    private final OutboxEventPort outboxEventPort;
    private final AuditLogService auditLogService;
    private final TransactionalOperator transactionalOperator;

    /**
     * Generate offer for a scored loan.
     * Interest rate calculation:
     *   - Base rate: 10%
     *   - If credit score > 700: -2%
     *   - If loan amount > 10,000: +1%
     */
    public Mono<LoanOffer> generateOffer(UUID loanId) {
        return transactionalOperator.transactional(
                        loanRepository.findByIdForUpdate(loanId)
                                .switchIfEmpty(Mono.error(new InvalidLoanStateException("Loan not found for offer generation")))
                                .flatMap(loan -> {
                                    if (loan.getStatus() == LoanStatus.SCORED) {
                                        return createAndSaveOffer(loan);
                                    }
                                    if (hasPassedOfferGeneration(loan.getStatus())) {
                                        return offerRepository.findByLoanId(loanId)
                                                .switchIfEmpty(Mono.error(new InvalidLoanStateException(
                                                        "Loan has progressed without its required offer")));
                                    }
                                    return Mono.error(new InvalidLoanStateException(
                                            "Loan must be in SCORED status to generate offer"));
                                }))
                .doOnNext(offer -> log.info("action=loan_offer_ready loanId={} offerId={}", loanId, offer.getId()));
    }

    private Mono<LoanOffer> createAndSaveOffer(Loan loan) {
        BigDecimal interestRate = calculateInterestRate(loan);
        loan.setInterestRate(interestRate);

        // Calculate monthly payment and totals
        BigDecimal monthlyPayment = calculateMonthlyPayment(loan.getAmount(), interestRate, loan.getTermMonths());
        BigDecimal totalPayable = monthlyPayment.multiply(BigDecimal.valueOf(loan.getTermMonths()));

        LoanOffer offer = LoanOffer.builder()
                .id(UUID.randomUUID())
                .loanId(loan.getId())
                .offeredAmount(loan.getAmount())
                .interestRate(interestRate)
                .termMonths(loan.getTermMonths())
                .monthlyPayment(monthlyPayment)
                .totalPayable(totalPayable)
                .expiresAt(LocalDateTime.now().plusDays(7))
                .createdAt(LocalDateTime.now())
                .build();

        return offerRepository.save(offer)
                .flatMap(savedOffer -> {
                    LoanStatus previousStatus = loan.getStatus();
                    previousStatus.requireTransitionTo(LoanStatus.OFFER_GENERATED);
                    loan.setStatus(LoanStatus.OFFER_GENERATED);
                    loan.setUpdatedAt(LocalDateTime.now());

                    return loanRepository.update(loan)
                            .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                            updatedLoan.getId(),
                                            previousStatus,
                                            LoanStatus.OFFER_GENERATED,
                                            "SYSTEM",
                                            updatedLoan.getCorrelationId(),
                                            "Offer generated after scoring")
                                    .then(outboxEventPort.append(
                                            "LOAN_OFFER_GENERATED",
                                            updatedLoan.getId(),
                                            updatedLoan.getCorrelationId(),
                                            Map.of(
                                                    "loanId", updatedLoan.getId().toString(),
                                                    "offerId", savedOffer.getId().toString())))
                                    .thenReturn(savedOffer));
                });
    }

    private boolean hasPassedOfferGeneration(LoanStatus status) {
        return switch (status) {
            case OFFER_GENERATED, OFFER_ACCEPTED, KYC_PENDING, KYC_PASSED, KYC_FAILED,
                    PENDING_MANUAL_REVIEW, DOCUMENTS_SIGNED, APPROVED, DISBURSED,
                    DISBURSED_FAILED, ACTIVE -> true;
            default -> false;
        };
    }

    /**
     * Calculate interest rate based on credit score and loan amount.
     * Base: 10%
     * Score > 700: -2%
     * Amount > 10,000: +1%
     */
    private BigDecimal calculateInterestRate(Loan loan) {
        BigDecimal rate = BigDecimal.TEN;

        // Excellent credit score discount
        if (loan.getCreditScore() > 700) {
            rate = rate.subtract(BigDecimal.valueOf(2));
        }

        // High amount premium
        if (loan.getAmount().compareTo(BigDecimal.valueOf(10000)) > 0) {
            rate = rate.add(BigDecimal.ONE);
        }

        log.debug("Calculated interest rate: {}% for loan with score: {} and amount: {}",
                rate, loan.getCreditScore(), loan.getAmount());
        return rate;
    }

    /**
     * Calculate monthly payment using standard loan formula.
     * Formula: M = P * [r(1+r)^n] / [(1+r)^n - 1]
     * where: P = principal, r = monthly rate, n = number of payments
     */
    private BigDecimal calculateMonthlyPayment(BigDecimal principal, BigDecimal annualRate, Integer months) {
        BigDecimal monthlyRate = annualRate.divide(BigDecimal.valueOf(12 * 100), 6, java.math.RoundingMode.HALF_UP);
        BigDecimal numerator = principal.multiply(monthlyRate).multiply(
                monthlyRate.add(BigDecimal.ONE).pow(months));
        BigDecimal denominator = monthlyRate.add(BigDecimal.ONE).pow(months).subtract(BigDecimal.ONE);

        return numerator.divide(denominator, 2, java.math.RoundingMode.HALF_UP);
    }

}

