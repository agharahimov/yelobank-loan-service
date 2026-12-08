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
import az.yelobank.loan.infrastructure.web.dto.response.LoanHistoryResponse;
import az.yelobank.loan.infrastructure.web.dto.response.PagedResponse;
import az.yelobank.loan.infrastructure.web.dto.response.RepaymentScheduleResponse;
import az.yelobank.loan.infrastructure.persistence.entity.AuditLogEntity;
import az.yelobank.loan.infrastructure.persistence.entity.RepaymentScheduleEntity;
import az.yelobank.loan.infrastructure.persistence.repository.AuditLogR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.RepaymentScheduleR2dbcRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Set;
import java.util.UUID;

/**
 * REST Controller for Loan API endpoints.
 * Stages 1 and 4: Application submission and offer acceptance.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/loans")
@RequiredArgsConstructor
@Tag(name = "Loans", description = "Loan application, offer, KYC, and signing APIs")
public class LoanController {

    private final LoanApplicationService loanApplicationService;
    private final OfferAcceptanceService offerAcceptanceService;
    private final KycOrchestrationService kycOrchestrationService;
    private final AuditLogService auditLogService;
    private final FinalApprovalService finalApprovalService;
    private final LoanRepositoryPort loanRepositoryPort;
    private final LoanOfferRepositoryPort loanOfferRepositoryPort;
    private final RepaymentScheduleR2dbcRepository repaymentScheduleRepository;
    private final AuditLogR2dbcRepository auditLogRepository;
    private final TransactionalOperator transactionalOperator;

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List customer loans", description = "Returns a page of loans belonging to the authenticated customer.")
    public Mono<PagedResponse<LoanResponse>> listLoans(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (!validPage(page, size)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be between 1 and 100"));
        }
        UUID customerId = UUID.fromString(authentication.getName());
        long offset = (long) page * size;
        return Mono.zip(
                        loanRepositoryPort.findCustomerLoans(customerId, size, offset).map(this::toLoanResponse).collectList(),
                        loanRepositoryPort.countByCustomerId(customerId))
                .map(result -> new PagedResponse<>(result.getT1(), page, size, result.getT2()));
    }

    /**
     * Stage 1: Submit a new loan application with idempotency.
     * POST /api/v1/loans
     */
    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Submit loan application", description = "Creates a new loan application for the authenticated customer using an idempotency key.")
    public Mono<LoanResponse> submitApplication(
            Authentication authentication,
            @RequestHeader(value = "Idempotency-Key", required = true) UUID idempotencyKey,
            @Valid @RequestBody LoanApplicationRequest request) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("action=loan_application_received");

        return loanApplicationService.submitApplication(customerUuid, idempotencyKey, request);
    }

    /**
     * Get loan details by ID.
     * GET /api/v1/loans/{id}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get loan details", description = "Returns loan details for the authenticated customer if they own the loan.")
    public Mono<LoanResponse> getLoan(Authentication authentication, @PathVariable UUID id) {
        log.info("action=loan_details_requested");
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
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get current loan offer", description = "Returns the generated offer for a customer-owned loan.")
    public Mono<LoanOfferResponse> getOffer(Authentication authentication, @PathVariable UUID id) {
        log.info("action=loan_offer_requested");
        UUID customerId = UUID.fromString(authentication.getName());

        return loanRepositoryPort.findById(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan not found")))
                .filter(loan -> customerId.equals(loan.getCustomerId()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not loan owner")))
                .flatMap(loan -> loanOfferRepositoryPort.findByLoanId(loan.getId())
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan offer not found"))))
                .map(this::toLoanOfferResponse);
    }

    @GetMapping("/{id}/schedule")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get repayment schedule", description = "Returns the repayment schedule for a customer-owned loan.")
    public Flux<RepaymentScheduleResponse> getRepaymentSchedule(Authentication authentication, @PathVariable UUID id) {
        UUID customerId = UUID.fromString(authentication.getName());
        return findOwnedLoan(customerId, id)
                .flatMapMany(loan -> repaymentScheduleRepository.findByLoanIdOrderByInstallmentNumberAsc(loan.getId()))
                .map(this::toRepaymentScheduleResponse);
    }

    @GetMapping("/{id}/history")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get loan status history", description = "Returns paginated status transitions without internal audit notes or actor details.")
    public Mono<PagedResponse<LoanHistoryResponse>> getLoanHistory(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (!validPage(page, size)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be between 1 and 100"));
        }
        UUID customerId = UUID.fromString(authentication.getName());
        long offset = (long) page * size;
        return findOwnedLoan(customerId, id)
                .flatMap(loan -> Mono.zip(
                                auditLogRepository.findLoanHistory(loan.getId(), size, offset)
                                        .map(this::toLoanHistoryResponse).collectList(),
                                auditLogRepository.countByLoanId(loan.getId()))
                        .map(result -> new PagedResponse<>(result.getT1(), page, size, result.getT2())));
    }

    /**
     * Stage 4: Accept a loan offer with optimistic locking.
     * POST /api/v1/loans/{id}/offer/accept
     */
    @PostMapping("/{id}/offer/accept")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Accept loan offer", description = "Accepts the generated loan offer using optimistic locking.")
    public Mono<LoanResponse> acceptOffer(
            Authentication authentication,
            @PathVariable UUID id) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("action=loan_offer_acceptance_requested");

        return offerAcceptanceService.acceptOffer(id, customerUuid);
    }

    @PostMapping(value = "/{id}/kyc", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(
            summary = "Upload KYC documents",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            schema = @Schema(implementation = KycUploadRequest.class)
                    )
            )
    )
    public Mono<LoanResponse> submitKyc(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestPart("selfie") FilePart selfie,
            @RequestPart("document_front") FilePart documentFront,
            @RequestPart("document_back") FilePart documentBack) {

        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("action=kyc_submission_requested");

        validateKycFile(selfie, "selfie");
        validateKycFile(documentFront, "document_front");
        validateKycFile(documentBack, "document_back");
        return kycOrchestrationService.processKyc(id, customerUuid, selfie, documentFront, documentBack);
    }

    @PostMapping("/{id}/sign")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Sign loan documents", description = "Signs approved KYC loan documents and triggers final approval processing.")
    public Mono<LoanResponse> signDocuments(Authentication authentication, @PathVariable UUID id) {
        String customerId = authentication.getName();
        UUID customerUuid = UUID.fromString(customerId);

        log.info("action=loan_document_signing_requested");

        return transactionalOperator.transactional(loanRepositoryPort.findByIdForUpdate(id)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> {
                    if (!customerUuid.equals(loan.getCustomerId())) {
                        return Mono.error(new AccessDeniedException("Not loan owner"));
                    }

                    if (loan.getStatus() != LoanStatus.KYC_PASSED) {
                        return Mono.error(new InvalidLoanStateException("Loan must be in KYC_PASSED status to proceed with signing."));
                    }

                    LoanStatus previousStatus = loan.getStatus();
                    previousStatus.requireTransitionTo(LoanStatus.DOCUMENTS_SIGNED);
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
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))))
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

    private Mono<Loan> findOwnedLoan(UUID customerId, UUID loanId) {
        return loanRepositoryPort.findById(loanId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan not found")))
                .filter(loan -> customerId.equals(loan.getCustomerId()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Not loan owner")));
    }

    private boolean validPage(int page, int size) {
        return page >= 0 && size >= 1 && size <= 100;
    }

    private RepaymentScheduleResponse toRepaymentScheduleResponse(RepaymentScheduleEntity schedule) {
        return new RepaymentScheduleResponse(
                schedule.getId(),
                schedule.getInstallmentNumber(),
                schedule.getDueDate(),
                schedule.getPrincipalAmount(),
                schedule.getInterestAmount(),
                schedule.getTotalAmount(),
                schedule.getRemainingPrincipal(),
                schedule.getStatus());
    }

    private LoanHistoryResponse toLoanHistoryResponse(AuditLogEntity auditLog) {
        return new LoanHistoryResponse(
                auditLog.getId(),
                auditLog.getPreviousStatus(),
                auditLog.getNewStatus(),
                auditLog.getTimestamp());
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

    private void validateKycFile(FilePart file, String partName) {
        if (file.filename() == null || file.filename().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, partName + " must include a filename");
        }

        MediaType contentType = file.headers().getContentType();
        if (contentType == null || !Set.of(
                MediaType.IMAGE_JPEG,
                MediaType.IMAGE_PNG,
                MediaType.APPLICATION_PDF
        ).contains(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, partName + " must be a JPEG, PNG, or PDF file");
        }

        if (file.headers().getContentLength() == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, partName + " must not be empty");
        }
    }

    public static class KycUploadRequest {

        @Schema(type = "string", format = "binary")
        private Part selfie;

        @Schema(type = "string", format = "binary")
        private Part document_front;

        @Schema(type = "string", format = "binary")
        private Part document_back;

        public Part getSelfie() {
            return selfie;
        }

        public void setSelfie(Part selfie) {
            this.selfie = selfie;
        }

        public Part getDocument_front() {
            return document_front;
        }

        public void setDocument_front(Part document_front) {
            this.document_front = document_front;
        }

        public Part getDocument_back() {
            return document_back;
        }

        public void setDocument_back(Part document_back) {
            this.document_back = document_back;
        }
    }

}
