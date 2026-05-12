package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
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

    public Mono<LoanResponse> acceptOffer(UUID loanId, UUID customerId) {
        return loanRepository.findById(loanId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan not found")))
                .flatMap(loan -> {
                    if (loan.getCustomerId() == null || !loan.getCustomerId().equals(customerId)) {
                        return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not loan owner"));
                    }

                    if (loan.getStatus() != LoanStatus.OFFER_GENERATED) {
                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loan is not in OFFER_GENERATED status"));
                    }

                    LoanStatus previousStatus = loan.getStatus();
                    loan.setStatus(LoanStatus.OFFER_ACCEPTED);
                    loan.setUpdatedAt(LocalDateTime.now());

                    return loanRepository.update(loan)
                            .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                            updatedLoan.getId(),
                                            previousStatus,
                                            LoanStatus.OFFER_ACCEPTED,
                                            "CUSTOMER",
                                            updatedLoan.getCorrelationId(),
                                            "Loan offer accepted by customer")
                                    .thenReturn(updatedLoan))
                            .map(this::mapToResponse)
                            .onErrorMap(OptimisticLockingFailureException.class,
                                    ex -> new ResponseStatusException(HttpStatus.CONFLICT, "Concurrent update detected"));
                });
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
