package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
    private final EventPublisherPort eventPublisher;
    private final AuditLogService auditLogService;

    /**
     * Generate offer for a scored loan.
     * Interest rate calculation:
     *   - Base rate: 10%
     *   - If credit score > 700: -2%
     *   - If loan amount > 10,000: +1%
     */
    public Mono<LoanOffer> generateOffer(UUID loanId) {
        log.info("Starting offer generation for loan: {}", loanId);

        return loanRepository.findById(loanId)
                .flatMap(loan -> {
                    if (loan.getStatus() != LoanStatus.SCORED) {
                        return Mono.error(new InvalidLoanStateException("Loan must be in SCORED status to generate offer"));
                    }
                    return createAndSaveOffer(loan);
                })
                .flatMap(offer -> updateLoanStatus(loanId, offer.getId())
                        .then(Mono.just(offer)))
                .doOnSuccess(offer -> log.info("Offer generated with ID: {} for loan: {}", offer.getId(), loanId))
                .doOnError(err -> log.error("Failed to generate offer for loan {}", loanId, err));
    }

    /**
     * Create and save the loan offer with calculated interest rate.
     */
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
                .flatMap(savedOffer -> loanRepository.update(loan)
                        .then(Mono.just(savedOffer)));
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

    /**
     * Update loan status to OFFER_GENERATED.
     */
    private Mono<Void> updateLoanStatus(UUID loanId, UUID offerId) {
        return loanRepository.findById(loanId)
                .flatMap(loan -> {
                    loan.setStatus(LoanStatus.OFFER_GENERATED);
                    loan.setUpdatedAt(LocalDateTime.now());
                    return loanRepository.update(loan);
                })
                .flatMap(updatedLoan -> eventPublisher.publishLoanOfferGenerated(
                        updatedLoan.getId().toString(),
                        offerId != null ? offerId.toString() : null)
                        .then(auditLogService.logStatusChange(
                                updatedLoan.getId(),
                                LoanStatus.SCORED,
                                LoanStatus.OFFER_GENERATED,
                                "SYSTEM",
                                updatedLoan.getCorrelationId(),
                                "Offer generated after scoring")))
                .then();
    }

}

