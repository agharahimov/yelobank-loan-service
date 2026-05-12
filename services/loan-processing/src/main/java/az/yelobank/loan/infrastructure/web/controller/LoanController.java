package az.yelobank.loan.infrastructure.web.controller;

import az.yelobank.loan.application.service.LoanApplicationService;
import az.yelobank.loan.application.service.OfferAcceptanceService;
import az.yelobank.loan.application.service.KycOrchestrationService;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.FinalApprovalService;
import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanOfferResponse;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST Controller for Loan API endpoints.
 * Stages 1 and 4: Application submission and offer acceptance.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/loans")
@RequiredArgsConstructor
public class LoanController {

    private final LoanApplicationService loanApplicationService;
    private final OfferAcceptanceService offerAcceptanceService;
    private final KycOrchestrationService kycOrchestrationService;
    private final AuditLogService auditLogService;
    private final FinalApprovalService finalApprovalService;
    private final LoanRepositoryPort loanRepositoryPort;
    private final LoanOfferRepositoryPort loanOfferRepositoryPort;

    /**
     * Stage 1: Submit a new loan application with idempotency.
     * POST /api/v1/loans
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<LoanResponse> submitApplication(
            Authentication authentication,
            @RequestHeader(value = "Idempotency-Key", required = true) UUID idempotencyKey,
            @RequestBody LoanApplicationRequest request) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("Received loan application from customer: {} with idempotency key: {}",
                customerId, idempotencyKey);

        return loanApplicationService.submitApplication(customerUuid, idempotencyKey, request);
    }

    /**
     * Get loan details by ID.
     * GET /api/v1/loans/{id}
     */
    @GetMapping("/{id}")
    public Mono<LoanResponse> getLoan(Authentication authentication, @PathVariable UUID id) {
        log.info("Fetching loan details for ID: {}", id);
        UUID customerId = UUID.fromString(authentication.getName());

        return loanRepositoryPort.findById(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan not found")))
                .filter(loan -> customerId.equals(loan.getCustomerId()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not loan owner")))
                .map(this::toLoanResponse);
    }

    /**
     * Get current offer for a loan.
     * GET /api/v1/loans/{id}/offer
     */
    @GetMapping("/{id}/offer")
    public Mono<LoanOfferResponse> getOffer(Authentication authentication, @PathVariable UUID id) {
        log.info("Fetching offer for loan ID: {}", id);
        UUID customerId = UUID.fromString(authentication.getName());

        return loanRepositoryPort.findById(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan not found")))
                .filter(loan -> customerId.equals(loan.getCustomerId()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not loan owner")))
                .flatMap(loan -> loanOfferRepositoryPort.findByLoanId(loan.getId())
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan offer not found"))))
                .map(this::toLoanOfferResponse);
    }

    /**
     * Stage 4: Accept a loan offer with optimistic locking.
     * POST /api/v1/loans/{id}/offer/accept
     */
    @PostMapping("/{id}/offer/accept")
    @ResponseStatus(HttpStatus.OK)
    public Mono<LoanResponse> acceptOffer(
            Authentication authentication,
            @PathVariable UUID id) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("Customer {} accepting offer for loan: {}", customerId, id);

        return offerAcceptanceService.acceptOffer(id, customerUuid);
    }

    @PostMapping("/{id}/kyc")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.OK)
    public Mono<LoanResponse> submitKyc(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestPart("selfie") FilePart selfie,
            @RequestPart("document_front") FilePart documentFront,
            @RequestPart("document_back") FilePart documentBack) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("Customer {} submitting KYC for loan: {}", customerId, id);

        return kycOrchestrationService.processKyc(id, customerUuid, selfie, documentFront, documentBack);
    }

    @PostMapping("/{id}/sign")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.OK)
    public Mono<LoanResponse> signDocuments(Authentication authentication, @PathVariable UUID id) {
        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("Customer {} signing loan documents for loan: {}", customerId, id);

        return loanRepositoryPort.findById(id)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> {
                    if (!customerUuid.equals(loan.getCustomerId())) {
                        return Mono.error(new AccessDeniedException("Not loan owner"));
                    }

                    if (loan.getStatus() != LoanStatus.KYC_PASSED) {
                        return Mono.error(new InvalidLoanStateException("Loan must be in KYC_PASSED status to proceed with signing."));
                    }

                    LoanStatus previousStatus = loan.getStatus();
                    loan.setStatus(LoanStatus.DOCUMENTS_SIGNED);

                    return loanRepositoryPort.update(loan)
                            .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                    updatedLoan.getId(),
                                    previousStatus,
                                    LoanStatus.DOCUMENTS_SIGNED,
                                    customerId,
                                    updatedLoan.getCorrelationId(),
                                    "Customer signed loan agreement documents"
                            ).thenReturn(updatedLoan));
                })
                .flatMap(updatedLoan -> finalApprovalService.approve(id)
                        .then(loanRepositoryPort.findById(id))
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found"))))
                .map(this::toLoanResponse);
    }

    private LoanResponse toLoanResponse(Loan loan) {
        return LoanResponse.builder()
                .id(loan.getId())
                .customerId(loan.getCustomerId())
                .amount(loan.getAmount())
                .termMonths(loan.getTermMonths())
                .purpose(loan.getPurpose())
                .status(loan.getStatus() != null ? loan.getStatus().name() : null)
                .creditScore(loan.getCreditScore())
                .interestRate(loan.getInterestRate())
                .correlationId(loan.getCorrelationId())
                .createdAt(loan.getCreatedAt())
                .updatedAt(loan.getUpdatedAt())
                .build();
    }

    private LoanOfferResponse toLoanOfferResponse(LoanOffer offer) {
        return LoanOfferResponse.builder()
                .id(offer.getId())
                .loanId(offer.getLoanId())
                .offeredAmount(offer.getOfferedAmount())
                .interestRate(offer.getInterestRate())
                .termMonths(offer.getTermMonths())
                .monthlyPayment(offer.getMonthlyPayment())
                .totalPayable(offer.getTotalPayable())
                .expiresAt(offer.getExpiresAt())
                .acceptedAt(offer.getAcceptedAt())
                .createdAt(offer.getCreatedAt())
                .build();
    }

}
