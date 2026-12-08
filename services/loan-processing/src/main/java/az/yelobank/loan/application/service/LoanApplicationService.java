package az.yelobank.loan.application.service;

import az.yelobank.loan.application.port.out.LoanIdempotencyPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.IdempotencyConflictException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanIdempotencyRecord;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoanApplicationService {

    private static final String APPLICATION_EVENT = "LOAN_APPLICATION_RECEIVED";

    private final LoanRepositoryPort loanRepository;
    private final LoanIdempotencyPort idempotencyPort;
    private final OutboxR2dbcRepository outboxRepository;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final MetricsPort metricsPort;
    private final TransactionalOperator transactionalOperator;

    public Mono<LoanResponse> submitApplication(UUID customerId, UUID idempotencyKey, LoanApplicationRequest request) {
        String fingerprint = fingerprint(request);

        return idempotencyPort.findByCustomerIdAndKey(customerId, idempotencyKey)
                .flatMap(record -> replayOrReject(record, fingerprint))
                .switchIfEmpty(Mono.defer(() -> transactionalOperator.transactional(
                                createNewLoan(customerId, idempotencyKey, fingerprint, request))
                        .doOnNext(response -> {
                            metricsPort.incrementLoanApplicationsReceived();
                            log.info("action=loan_submitted loanId={} customerId={} correlationId={}",
                                    response.getId(), response.getCustomerId(), response.getCorrelationId());
                        })
                        .onErrorResume(DataIntegrityViolationException.class, error ->
                                idempotencyPort.findByCustomerIdAndKey(customerId, idempotencyKey)
                                        .flatMap(record -> replayOrReject(record, fingerprint))
                                        .switchIfEmpty(Mono.error(error)))));
    }

    private Mono<LoanResponse> createNewLoan(
            UUID customerId,
            UUID idempotencyKey,
            String fingerprint,
            LoanApplicationRequest request) {
        return CorrelationIdHelper.getCorrelationId()
                .map(UUID::fromString)
                .flatMap(correlationId -> {
                    LocalDateTime now = LocalDateTime.now();
                    Loan loan = Loan.builder()
                            .id(UUID.randomUUID())
                            .customerId(customerId)
                            .amount(request.getAmount())
                            .termMonths(request.getTermMonths())
                            .purpose(request.getPurpose())
                            .status(LoanStatus.PENDING)
                            .correlationId(correlationId)
                            .createdAt(now)
                            .updatedAt(now)
                            .build();

                    return loanRepository.save(loan)
                            .flatMap(savedLoan -> {
                                LoanResponse response = mapToResponse(savedLoan);
                                LoanIdempotencyRecord record = new LoanIdempotencyRecord(
                                        customerId,
                                        idempotencyKey,
                                        fingerprint,
                                        savedLoan.getId(),
                                        serialize(response),
                                        now
                                );

                                return auditLogService.logStatusChange(
                                                savedLoan.getId(),
                                                null,
                                                LoanStatus.PENDING,
                                                "CUSTOMER",
                                                savedLoan.getCorrelationId(),
                                                "Loan application submitted")
                                        .then(saveApplicationEvent(savedLoan))
                                        .then(idempotencyPort.save(record))
                                        .thenReturn(response);
                            });
                });
    }

    private Mono<Void> saveApplicationEvent(Loan loan) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("loanId", loan.getId().toString());
        payload.put("customerId", loan.getCustomerId().toString());
        payload.put("eventType", APPLICATION_EVENT);
        payload.put("timestamp", System.currentTimeMillis());
        payload.put("correlationId", loan.getCorrelationId().toString());

        OutboxEventEntity event = new OutboxEventEntity();
        event.setId(UUID.randomUUID());
        event.setAggregateId(loan.getId());
        event.setEventType(APPLICATION_EVENT);
        event.setPayload(Json.of(serialize(payload)));
        event.setCreatedAt(LocalDateTime.now());
        event.setAsNew();
        return outboxRepository.save(event).then();
    }

    private Mono<LoanResponse> replayOrReject(LoanIdempotencyRecord record, String fingerprint) {
        if (!record.requestFingerprint().equals(fingerprint)) {
            return Mono.error(new IdempotencyConflictException());
        }

        try {
            return Mono.just(objectMapper.readValue(record.responseBody(), LoanResponse.class));
        } catch (JsonProcessingException error) {
            return Mono.error(new IllegalStateException("Stored idempotency response is invalid", error));
        }
    }

    private String fingerprint(LoanApplicationRequest request) {
        String amount = request.getAmount().stripTrailingZeros().toPlainString();
        String purpose = request.getPurpose();
        String canonical = amount.length() + ":" + amount + ":"
                + request.getTermMonths() + ":" + purpose.length() + ":" + purpose;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Unable to serialize loan application data", error);
        }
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
