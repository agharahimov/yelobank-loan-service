package az.yelobank.loan.infrastructure.web.controller;

import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.request.ManualReviewRequest;
import az.yelobank.loan.infrastructure.web.dto.response.PagedResponse;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@Slf4j
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Administrative loan review APIs")
public class AdminController {

    private final LoanRepositoryPort loanRepositoryPort;
    private final MetricsPort metricsPort;
    private final AuditLogService auditLogService;
    private final OutboxEventPort outboxEventPort;
    private final TransactionalOperator transactionalOperator;

    @GetMapping("/review-queue")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @Operation(summary = "List pending manual reviews", description = "Returns a page of loans awaiting manual review.")
    public Mono<PagedResponse<LoanResponse>> reviewQueue(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (!validPage(page, size)) {
            return Mono.error(new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be between 1 and 100"));
        }
        long offset = (long) page * size;
        return Mono.zip(
                        loanRepositoryPort.findByStatusPage(LoanStatus.PENDING_MANUAL_REVIEW.name(), size, offset)
                                .map(this::toLoanResponse).collectList(),
                        loanRepositoryPort.countByStatus(LoanStatus.PENDING_MANUAL_REVIEW.name()))
                .map(result -> new PagedResponse<>(result.getT1(), page, size, result.getT2()));
    }

    @GetMapping("/loans/{id}")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @Operation(summary = "Get loan for staff review", description = "Returns loan details to an authorized staff member.")
    public Mono<LoanResponse> getLoanForReview(@PathVariable UUID id) {
        return loanRepositoryPort.findById(id)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .map(this::toLoanResponse);
    }

    @PutMapping("/loans/{id}/review")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Review loan manually", description = "Approves or rejects a loan that is waiting for manual review.")
    public Mono<LoanResponse> reviewLoan(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody ManualReviewRequest request) {

        String changedBy = resolveChangedBy(authentication);
        log.info("action=manual_loan_review_requested");

        return transactionalOperator.transactional(loanRepositoryPort.findByIdForUpdate(id)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> applyManualReview(loan, request, changedBy))
                .map(this::toLoanResponse));
    }

    private Mono<Loan> applyManualReview(Loan loan, ManualReviewRequest request, String changedBy) {
        if (loan.getStatus() != LoanStatus.PENDING_MANUAL_REVIEW) {
            return Mono.error(new InvalidLoanStateException("Only loans in PENDING_MANUAL_REVIEW can be manually reviewed."));
        }

        LoanStatus previousStatus = LoanStatus.PENDING_MANUAL_REVIEW;
        LoanStatus newStatus = resolveDecision(request.getDecision());
        previousStatus.requireTransitionTo(newStatus);
        loan.setStatus(newStatus);

        return loanRepositoryPort.update(loan)
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                        updatedLoan.getId(),
                        previousStatus,
                        newStatus,
                        changedBy,
                        updatedLoan.getCorrelationId(),
                        request.getNotes()
                ).thenReturn(updatedLoan));
    }

    @PostMapping("/loans/{id}/retry-scoring")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Retry loan scoring", description = "Queues a new scoring attempt for a pending or recoverably failed application.")
    public Mono<LoanResponse> retryScoring(Authentication authentication, @PathVariable UUID id) {
        String changedBy = resolveChangedBy(authentication);
        return transactionalOperator.transactional(
                loanRepositoryPort.findByIdForUpdate(id)
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                        .flatMap(loan -> {
                            if (loan.getStatus() == LoanStatus.SCORING_FAILED) {
                                loan.getStatus().requireTransitionTo(LoanStatus.PENDING);
                                loan.setStatus(LoanStatus.PENDING);
                                return loanRepositoryPort.update(loan)
                                        .flatMap(updated -> auditLogService.logStatusChange(
                                                        updated.getId(),
                                                        LoanStatus.SCORING_FAILED,
                                                        LoanStatus.PENDING,
                                                        changedBy,
                                                        updated.getCorrelationId(),
                                                        "Scoring retry queued")
                                                .thenReturn(updated));
                            }
                            if (loan.getStatus() == LoanStatus.PENDING) {
                                return Mono.just(loan);
                            }
                            return Mono.error(new InvalidLoanStateException(
                                    "Only pending or scoring-failed loans can be retried"));
                        })
                        .flatMap(loan -> outboxEventPort.append(
                                        "LOAN_APPLICATION_RECEIVED",
                                        loan.getId(),
                                        loan.getCorrelationId(),
                                        Map.of(
                                                "loanId", loan.getId().toString(),
                                                "customerId", loan.getCustomerId().toString()))
                                .thenReturn(loan))
                        .map(this::toLoanResponse));
    }

    @PostMapping("/loans/{id}/retry-disbursement")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Retry failed disbursement", description = "Requeues a recoverable failed core banking disbursement.")
    public Mono<LoanResponse> retryDisbursement(Authentication authentication, @PathVariable UUID id) {
        String changedBy = resolveChangedBy(authentication);
        return transactionalOperator.transactional(
                loanRepositoryPort.findByIdForUpdate(id)
                        .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                        .flatMap(loan -> {
                            if (loan.getStatus() != LoanStatus.DISBURSED_FAILED) {
                                return Mono.error(new InvalidLoanStateException(
                                "Only loans in DISBURSED_FAILED status can be retried"));
                            }
                            LoanStatus.DISBURSED_FAILED.requireTransitionTo(LoanStatus.APPROVED);
                            loan.setStatus(LoanStatus.APPROVED);
                            return loanRepositoryPort.update(loan)
                                    .flatMap(updated -> auditLogService.logStatusChange(
                                            updated.getId(),
                                            LoanStatus.DISBURSED_FAILED,
                                            LoanStatus.APPROVED,
                                            changedBy,
                                            updated.getCorrelationId(),
                                            "Disbursement retry queued")
                                    .thenReturn(updated));
                        })
                        .flatMap(loan -> outboxEventPort.append(
                                "LOAN_APPROVED",
                                loan.getId(),
                                loan.getCorrelationId(),
                                Map.of(
                                        "loanId", loan.getId().toString(),
                                        "customerId", loan.getCustomerId().toString(),
                                        "amount", loan.getAmount(),
                                        "currency", "AZN"))
                                .thenReturn(loan))
                        .map(this::toLoanResponse))
                .doOnSuccess(ignored -> metricsPort.incrementDisbursementRetry());
    }

    @PostMapping("/loans/{id}/retry-notification")
    @PreAuthorize("hasAnyRole('LOAN_OFFICER', 'ADMIN')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Retry failed loan notification", description = "Queues an idempotent retry for the disbursement notification of an active loan.")
    public Mono<LoanResponse> retryNotification(@PathVariable UUID id) {
        return loanRepositoryPort.findByIdForUpdate(id)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> {
                    if (loan.getStatus() != LoanStatus.ACTIVE) {
                        return Mono.error(new InvalidLoanStateException(
                                "Only active loans can retry disbursement notification"));
                    }
                    UUID notificationId = UUID.nameUUIDFromBytes(
                            (loan.getId() + ":LOAN_DISBURSED").getBytes(StandardCharsets.UTF_8));
                    return outboxEventPort.append(
                                    "LOAN_NOTIFICATION_REQUESTED",
                                    loan.getId(),
                                    loan.getCorrelationId(),
                                    Map.of(
                                            "notificationId", notificationId.toString(),
                                            "customerId", loan.getCustomerId().toString(),
                                            "type", "LOAN_DISBURSED",
                                            "channel", "EMAIL",
                                            "message", "Your loan has been disbursed."))
                            .thenReturn(toLoanResponse(loan));
                });
    }

    private LoanStatus resolveDecision(String decision) {
        if ("APPROVE".equalsIgnoreCase(decision)) {
            return LoanStatus.KYC_PASSED;
        }
        if ("REJECT".equalsIgnoreCase(decision)) {
            return LoanStatus.REJECTED;
        }
        throw new InvalidLoanStateException("Manual review decision must be APPROVE or REJECT.");
    }

    private String resolveChangedBy(Authentication authentication) {
        return authentication.getName();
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

    private boolean validPage(int page, int size) {
        return page >= 0 && size >= 1 && size <= 100;
    }
}
