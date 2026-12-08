package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.KycServicePort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.client.KycVerificationResponse;
import az.yelobank.loan.infrastructure.persistence.entity.KycVerificationEntity;
import az.yelobank.loan.infrastructure.persistence.repository.CustomerR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.KycVerificationR2dbcRepository;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KycOrchestrationService {

    private static final double KYC_THRESHOLD = 0.85d;

    private final LoanRepositoryPort loanRepository;
    private final CustomerR2dbcRepository customerRepository;
    private final KycVerificationR2dbcRepository kycVerificationRepository;
    private final KycServicePort kycServicePort;
    private final AuditLogService auditLogService;
    private final MetricsPort metricsPort;
    private final TransactionalOperator transactionalOperator;

    public Mono<LoanResponse> processKyc(UUID loanId,
                                         UUID customerId,
                                         FilePart selfie,
                                         FilePart documentFront,
                                         FilePart documentBack) {
        return transactionalOperator.transactional(loanRepository.findByIdForUpdate(loanId)
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                .flatMap(loan -> {
                    if (!customerId.equals(loan.getCustomerId())) {
                        return Mono.error(new AccessDeniedException("Not loan owner"));
                    }
                    if (loan.getStatus() == LoanStatus.KYC_PENDING) {
                        return Mono.just(loan);
                    }
                    if (loan.getStatus() != LoanStatus.OFFER_ACCEPTED) {
                        return Mono.error(new InvalidLoanStateException("Loan must be in OFFER_ACCEPTED status before KYC"));
                    }

                    LoanStatus previousStatus = loan.getStatus();
                    previousStatus.requireTransitionTo(LoanStatus.KYC_PENDING);
                    loan.setStatus(LoanStatus.KYC_PENDING);
                    loan.setUpdatedAt(LocalDateTime.now());

                    return loanRepository.update(loan)
                            .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                    updatedLoan.getId(),
                                    previousStatus,
                                    LoanStatus.KYC_PENDING,
                                    "CUSTOMER",
                                    updatedLoan.getCorrelationId(),
                                    "KYC submitted by customer"
                            ).thenReturn(updatedLoan));
                }))
                .flatMap(loan -> customerRepository.findById(customerId)
                        .switchIfEmpty(Mono.error(new AccessDeniedException("Customer not found")))
                        .flatMap(customer -> kycServicePort.verify(selfie, documentFront, documentBack, customer.getFinCode())
                                .flatMap(response -> applyKycOutcome(loan.getId(), response))))
                .map(this::toResponse);
    }

    private Mono<Loan> applyKycOutcome(UUID loanId, KycVerificationResponse response) {
        double score = response.getMatchScore() != null ? response.getMatchScore() : 0.0d;
        return transactionalOperator.transactional(
                        loanRepository.findByIdForUpdate(loanId)
                                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found")))
                                .flatMap(loan -> {
                                    if (loan.getStatus() != LoanStatus.KYC_PENDING) {
                                        return Mono.just(loan);
                                    }

                                    LoanStatus previousStatus = loan.getStatus();
                                    LoanStatus targetStatus = score >= KYC_THRESHOLD
                                            ? LoanStatus.KYC_PASSED
                                            : LoanStatus.KYC_FAILED;
                                    previousStatus.requireTransitionTo(targetStatus);
                                    loan.setStatus(targetStatus);
                                    loan.setUpdatedAt(LocalDateTime.now());

                                    return loanRepository.update(loan)
                                            .flatMap(updatedLoan -> auditLogService.logStatusChange(
                                                            updatedLoan.getId(),
                                                            previousStatus,
                                                            targetStatus,
                                                            "SYSTEM",
                                                            updatedLoan.getCorrelationId(),
                                                            score >= KYC_THRESHOLD ? "KYC passed" : "KYC failed")
                                                    .then(saveVerification(updatedLoan, response, score < KYC_THRESHOLD))
                                                    .thenReturn(updatedLoan))
                                            .flatMap(updatedLoan -> {
                                                if (score >= KYC_THRESHOLD) {
                                                    return Mono.just(updatedLoan);
                                                }

                                                LoanStatus failedStatus = updatedLoan.getStatus();
                                                failedStatus.requireTransitionTo(LoanStatus.PENDING_MANUAL_REVIEW);
                                                updatedLoan.setStatus(LoanStatus.PENDING_MANUAL_REVIEW);
                                                updatedLoan.setUpdatedAt(LocalDateTime.now());

                                                return loanRepository.update(updatedLoan)
                                                        .flatMap(manualReviewLoan -> auditLogService.logStatusChange(
                                                                manualReviewLoan.getId(),
                                                                failedStatus,
                                                                LoanStatus.PENDING_MANUAL_REVIEW,
                                                                "SYSTEM",
                                                                manualReviewLoan.getCorrelationId(),
                                                                "Manual review required: score below threshold")
                                                                .thenReturn(manualReviewLoan));
                                            });
                                }))
                .doOnNext(updatedLoan -> {
                    if (updatedLoan.getStatus() == LoanStatus.KYC_PASSED) {
                        metricsPort.incrementKycPassed();
                        log.info("action=kyc_completed loanId={} result=PASSED correlationId={}",
                                updatedLoan.getId(), updatedLoan.getCorrelationId());
                    } else if (updatedLoan.getStatus() == LoanStatus.PENDING_MANUAL_REVIEW) {
                        metricsPort.incrementKycFailed();
                        log.info("action=kyc_completed loanId={} result=REVIEW_REQUIRED correlationId={}",
                                updatedLoan.getId(), updatedLoan.getCorrelationId());
                    }
                });
    }

    private Mono<Void> saveVerification(Loan loan, KycVerificationResponse response, boolean manualReviewRequired) {
        KycVerificationEntity entity = KycVerificationEntity.builder()
                .id(UUID.randomUUID())
                .loanId(loan.getId())
                .customerId(loan.getCustomerId())
                .matchScore(response.getMatchScore())
                .verificationStatus(response.getVerificationStatus())
                .extractedFin(response.getExtractedData() != null ? response.getExtractedData().getFinCode() : null)
                .verifiedAt(LocalDateTime.now())
                .manualReviewRequired(manualReviewRequired)
                .build();
        entity.setAsNew();
        return kycVerificationRepository.save(entity).then();
    }

    private LoanResponse toResponse(Loan loan) {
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
}

