package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.IdempotencyPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.util.CorrelationIdHelper;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Service for Stage 1: Loan Application Submission.
 * Handles idempotency and initial loan creation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanApplicationService {

    private final LoanRepositoryPort loanRepository;
    private final IdempotencyPort idempotencyPort;
    private final EventPublisherPort eventPublisher;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final MetricsPort metricsPort;

    /**
     * Submit a new loan application with idempotency key.
     * If the idempotency key exists, return the cached response.
     * Otherwise, create a new loan and publish event.
     */
    public Mono<LoanResponse> submitApplication(UUID customerId, UUID idempotencyKey, LoanApplicationRequest request) {
        // Step 1: Check if request was already processed
        return idempotencyPort.getCachedResponse(idempotencyKey)
                .flatMap(cachedJson -> {
                    try {
                        LoanResponse cachedResponse = objectMapper.readValue(cachedJson, LoanResponse.class);
                        log.info("action=loan_application_cached customerId={}", customerId);
                        return Mono.just(cachedResponse);
                    } catch (Exception e) {
                        log.error("Failed to deserialize cached response", e);
                        return Mono.error(e);
                    }
                })
                .switchIfEmpty(createNewLoan(customerId, idempotencyKey, request));
    }

    /**
     * Create a new loan, save it, and publish event.
     */
    private Mono<LoanResponse> createNewLoan(UUID customerId, UUID idempotencyKey, LoanApplicationRequest request) {
        log.info("action=loan_application_started customerId={} amount={} termMonths={}", customerId, request.getAmount(), request.getTermMonths());

        return CorrelationIdHelper.getCorrelationId()
                .map(UUID::fromString)
                .flatMap(correlationId -> {
                    // Create domain object
                    Loan loan = Loan.builder()
                            .id(UUID.randomUUID())
                            .customerId(customerId)
                            .amount(request.getAmount())
                            .termMonths(request.getTermMonths())
                            .purpose(request.getPurpose())
                            .status(LoanStatus.PENDING)
                            .correlationId(correlationId)
                            .createdAt(LocalDateTime.now())
                            .updatedAt(LocalDateTime.now())
                            .build();

                    return loanRepository.save(loan);
                })
                .flatMap(savedLoan -> {
                    LoanResponse response = mapToResponse(savedLoan);

                    return auditLogService.logStatusChange(
                                    savedLoan.getId(),
                                    null,
                                    LoanStatus.PENDING,
                                    "CUSTOMER",
                                    savedLoan.getCorrelationId(),
                                    "Loan application submitted")
                            // Cache the response for idempotency
                            .then(cacheResponse(idempotencyKey, response))
                            // Publish event to Kafka
                            .then(eventPublisher.publishLoanApplicationReceived(
                                    savedLoan.getId().toString(),
                                    customerId.toString()))
                            .then(Mono.just(response));
                })
                .doOnSuccess(response -> metricsPort.incrementLoanApplicationsReceived())
                .doOnSuccess(response -> log.info("action=loan_submitted loanId={} customerId={} amount={} correlationId={}", response.getId(), response.getCustomerId(), response.getAmount(), response.getCorrelationId()));
    }

    /**
     * Cache the response for future idempotent requests.
     */
    private Mono<Void> cacheResponse(UUID idempotencyKey, LoanResponse response) {
        try {
            String json = objectMapper.writeValueAsString(response);
            return idempotencyPort.cacheResponse(idempotencyKey, json);
        } catch (Exception e) {
            log.error("Failed to cache response for idempotency key: {}", idempotencyKey, e);
            return Mono.error(e);
        }
    }

    /**
     * Map domain Loan to response DTO.
     */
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

