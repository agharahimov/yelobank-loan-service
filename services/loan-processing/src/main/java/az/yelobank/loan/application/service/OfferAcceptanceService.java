package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Service for Stage 4: Offer Acceptance. Uses optimistic locking via R2DBC @Version.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfferAcceptanceService {

    private final LoanRepositoryPort loanRepository;
    private final LoanOfferRepositoryPort offerRepository;
    private final AuditLogService auditLogService;
    private final TransactionalOperator transactionalOperator;

    public Mono<LoanResponse> acceptOffer(UUID loanId, UUID customerId) {
        return transactionalOperator.transactional(loanRepository.findByIdForUpdate(loanId)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found: " + loanId)))
                .flatMap(loan -> {
                    // Check loan ownership
                    if (!loan.getCustomerId().equals(customerId)) {
                        return Mono.error(new LoanNotFoundException("Loan not found for this customer"));
                    }

                    // Check loan status
                    if (loan.getStatus() != LoanStatus.OFFER_GENERATED) {
                        return Mono.error(new InvalidLoanStateException("Loan must be in OFFER_GENERATED status to accept offer"));
                    }
                    LoanStatus.OFFER_GENERATED.requireTransitionTo(LoanStatus.OFFER_ACCEPTED);

                    // Get and validate the offer
                    return offerRepository.findByLoanId(loanId)
                            .switchIfEmpty(Mono.error(new InvalidLoanStateException("No offer found for this loan")))
                            .flatMap(offer -> {
                                // Check if offer is already accepted
                                if (offer.getAcceptedAt() != null) {
                                    return Mono.error(new InvalidLoanStateException("Offer already accepted"));
                                }

                                // Check if offer is expired
                                if (offer.getExpiresAt() != null && offer.getExpiresAt().isBefore(LocalDateTime.now())) {
                                    return Mono.error(new InvalidLoanStateException("Offer has expired"));
                                }

                                // Mark offer as accepted
                                offer.setAcceptedAt(LocalDateTime.now());

                                // Update loan status
                                LoanStatus previousStatus = loan.getStatus();
                                loan.setStatus(LoanStatus.OFFER_ACCEPTED);
                                loan.setUpdatedAt(LocalDateTime.now());

                                // Save both updates
                                return offerRepository.update(offer)
                                        .then(loanRepository.update(loan))
                                        .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                                        updatedLoan.getId(),
                                                        previousStatus,
                                                        LoanStatus.OFFER_ACCEPTED,
                                                        customerId.toString(),
                                                        updatedLoan.getCorrelationId(),
                                                        "Customer accepted loan offer")
                                                .thenReturn(updatedLoan))
                                        .map(this::mapToResponse);
                            });
                }))
                .onErrorMap(OptimisticLockingFailureException.class,
                        ex -> new InvalidLoanStateException("Concurrent update detected, please retry"));
    }

    private LoanResponse mapToResponse(Loan loan) {
        return LoanResponse.builder()
                .id(loan.getId())
                .customerId(loan.getCustomerId())
                .amount(loan.getAmount())
                .termMonths(loan.getTermMonths())
                .purpose(loan.getPurpose())
                .status(loan.getStatus().name())
                .creditScore(loan.getCreditScore())
                .interestRate(loan.getInterestRate())
                .correlationId(loan.getCorrelationId())
                .createdAt(loan.getCreatedAt())
                .updatedAt(loan.getUpdatedAt())
                .build();
    }
}