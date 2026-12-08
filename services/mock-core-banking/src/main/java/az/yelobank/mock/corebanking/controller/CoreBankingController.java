package az.yelobank.mock.corebanking.controller;

import az.yelobank.mock.corebanking.dto.BalanceResponse;
import az.yelobank.mock.corebanking.dto.DisbursementRequest;
import az.yelobank.mock.corebanking.dto.DisbursementResponse;
import az.yelobank.mock.corebanking.dto.FailureResponse;
import jakarta.validation.Valid;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
public class CoreBankingController {

    private static final BigDecimal OPENING_BALANCE = new BigDecimal("12500.00");
    private static final String SCHEMA = "mock_core_banking";

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MeterRegistry meterRegistry;
    private final boolean legacyFailure;
    private final String failureMode;
    private final long delayMs;
    private final AtomicInteger transientFailuresRemaining;

    public CoreBankingController(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            MeterRegistry meterRegistry,
            @Value("${mock.cbs.fail:${MOCK_CBS_FAIL:false}}") boolean legacyFailure,
            @Value("${mock.cbs.failure-mode:${MOCK_CBS_FAILURE_MODE:NONE}}") String failureMode,
            @Value("${mock.cbs.transient-failures:${MOCK_CBS_TRANSIENT_FAILURES:0}}") int transientFailures,
            @Value("${mock.cbs.delay-ms:${MOCK_DELAY_MS:300}}") long delayMs) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.meterRegistry = meterRegistry;
        this.legacyFailure = legacyFailure;
        this.failureMode = failureMode.trim().toUpperCase(Locale.ROOT);
        if (!List.of("NONE", "TRANSIENT", "PERMANENT").contains(this.failureMode)) {
            throw new IllegalArgumentException("MOCK_CBS_FAILURE_MODE must be NONE, TRANSIENT, or PERMANENT");
        }
        this.transientFailuresRemaining = new AtomicInteger(Math.max(0, transientFailures));
        this.delayMs = delayMs;
    }

    @PostMapping("/disburse")
    public Mono<ResponseEntity<Object>> disburse(@Valid @RequestBody DisbursementRequest request) {
        return Mono.delay(Duration.ofMillis(Math.max(0, delayMs)))
                .then(Mono.fromCallable(() -> disburseOnce(request))
                        .subscribeOn(Schedulers.boundedElastic()))
                .onErrorResume(DisbursementConflictException.class, error ->
                        Mono.just(conflictResponse(error.getMessage())))
                .onErrorResume(DuplicateKeyException.class, error ->
                        Mono.just(conflictResponse("Loan already has a disbursement")));
    }

    @GetMapping("/account/{customerId}/balance")
    public Mono<BalanceResponse> getBalance(@PathVariable UUID customerId) {
        return Mono.fromCallable(() -> {
                    jdbcTemplate.update(
                            "INSERT INTO " + SCHEMA + ".accounts (customer_id, balance, currency) "
                                    + "VALUES (?, ?, 'AZN') ON CONFLICT (customer_id) DO NOTHING",
                            customerId,
                            OPENING_BALANCE);
                    return jdbcTemplate.queryForObject(
                            "SELECT balance FROM " + SCHEMA + ".accounts WHERE customer_id = ?",
                            (resultSet, rowNumber) -> new BalanceResponse(
                                    customerId,
                                    resultSet.getBigDecimal("balance"),
                                    "AZN"),
                            customerId);
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private ResponseEntity<Object> disburseOnce(DisbursementRequest request) {
        DisbursementRecord cached = findByIdempotencyKey(request.getIdempotencyKey());
        if (cached != null) {
            return replayOrConflict(cached, request);
        }

        ResponseEntity<Object> configuredFailure = configuredFailure();
        if (configuredFailure != null) {
            return configuredFailure;
        }

        try {
            DisbursementResponse response = transactionTemplate.execute(status -> persistDisbursement(request));
            if (response == null) {
                throw new IllegalStateException("Disbursement transaction returned no result");
            }
            return ResponseEntity.ok((Object) response);
        } catch (DuplicateKeyException error) {
            DisbursementRecord concurrentlyCreated = findByIdempotencyKey(request.getIdempotencyKey());
            if (concurrentlyCreated != null) {
                return ResponseEntity.ok((Object) responseForCompatibleRequest(concurrentlyCreated, request));
            }
            throw new DisbursementConflictException("Loan already has a disbursement");
        }
    }

    private ResponseEntity<Object> configuredFailure() {
        int failuresBeforeSuccess = transientFailuresRemaining.getAndUpdate(value -> Math.max(0, value - 1));
        if (failureMode.equals("TRANSIENT") || legacyFailure || failuresBeforeSuccess > 0) {
            meterRegistry.counter("mock.cbs.disbursements", "result", "temporary_failure").increment();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body((Object) new FailureResponse("TEMPORARY_FAILURE", "Simulated temporary core banking failure"));
        }
        if (failureMode.equals("PERMANENT")) {
            meterRegistry.counter("mock.cbs.disbursements", "result", "rejected").increment();
            return ResponseEntity.unprocessableEntity()
                    .body((Object) new FailureResponse("REJECTED", "Simulated permanent disbursement rejection"));
        }
        return null;
    }

    private ResponseEntity<Object> conflictResponse(String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body((Object) new FailureResponse("CONFLICT", message));
    }

    private DisbursementResponse persistDisbursement(DisbursementRequest request) {
        DisbursementRecord existingByKey = findByIdempotencyKey(request.getIdempotencyKey());
        if (existingByKey != null) {
            return responseForCompatibleRequest(existingByKey, request);
        }
        if (findByLoanId(request.getLoanId()) != null) {
            throw new DisbursementConflictException("Loan already has a disbursement");
        }

        jdbcTemplate.update(
                "INSERT INTO " + SCHEMA + ".accounts (customer_id, balance, currency) "
                        + "VALUES (?, ?, ?) ON CONFLICT (customer_id) DO NOTHING",
                request.getCustomerId(),
                OPENING_BALANCE,
                request.getCurrency());

        UUID transactionId = UUID.randomUUID();
        Timestamp disbursedAt = Timestamp.from(Instant.now());
        int inserted = jdbcTemplate.update(
                "INSERT INTO " + SCHEMA + ".disbursements "
                        + "(idempotency_key, loan_id, customer_id, amount, currency, transaction_id, disbursed_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING",
                request.getIdempotencyKey(),
                request.getLoanId(),
                request.getCustomerId(),
                request.getAmount(),
                request.getCurrency(),
                transactionId,
                disbursedAt);

        if (inserted == 0) {
            DisbursementRecord concurrentlyCreated = findByIdempotencyKey(request.getIdempotencyKey());
            if (concurrentlyCreated == null) {
                throw new IllegalStateException("Disbursement idempotency record disappeared");
            }
            return responseForCompatibleRequest(concurrentlyCreated, request);
        }

        int updatedAccounts = jdbcTemplate.update(
                "UPDATE " + SCHEMA + ".accounts SET balance = balance + ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE customer_id = ? AND currency = ?",
                request.getAmount(),
                request.getCustomerId(),
                request.getCurrency());
        if (updatedAccounts != 1) {
            throw new IllegalStateException("Could not update the simulated account balance");
        }

        meterRegistry.counter("mock.cbs.disbursements", "result", "success").increment();
        return new DisbursementResponse(transactionId, "SUCCESS", disbursedAt.toInstant().toString());
    }

    private ResponseEntity<Object> replayOrConflict(DisbursementRecord record, DisbursementRequest request) {
        return ResponseEntity.ok((Object) responseForCompatibleRequest(record, request));
    }

    private DisbursementResponse responseForCompatibleRequest(
            DisbursementRecord record,
            DisbursementRequest request) {
        if (!record.loanId().equals(request.getLoanId())
                || !record.customerId().equals(request.getCustomerId())
                || record.amount().compareTo(request.getAmount()) != 0
                || !record.currency().equals(request.getCurrency())) {
            meterRegistry.counter("mock.cbs.disbursements", "result", "idempotency_conflict").increment();
            throw new DisbursementConflictException("Idempotency key was reused with different disbursement data");
        }
        meterRegistry.counter("mock.cbs.disbursements", "result", "idempotent_replay").increment();
        return new DisbursementResponse(
                record.transactionId(),
                "SUCCESS",
                record.disbursedAt().toInstant().toString());
    }

    private DisbursementRecord findByIdempotencyKey(UUID idempotencyKey) {
        return findRecord(
                "SELECT idempotency_key, loan_id, customer_id, amount, currency, transaction_id, disbursed_at "
                        + "FROM " + SCHEMA + ".disbursements WHERE idempotency_key = ?",
                idempotencyKey);
    }

    private DisbursementRecord findByLoanId(UUID loanId) {
        return findRecord(
                "SELECT idempotency_key, loan_id, customer_id, amount, currency, transaction_id, disbursed_at "
                        + "FROM " + SCHEMA + ".disbursements WHERE loan_id = ?",
                loanId);
    }

    private DisbursementRecord findRecord(String sql, UUID value) {
        List<DisbursementRecord> records = jdbcTemplate.query(sql, (resultSet, rowNumber) ->
                new DisbursementRecord(
                        resultSet.getObject("idempotency_key", UUID.class),
                        resultSet.getObject("loan_id", UUID.class),
                        resultSet.getObject("customer_id", UUID.class),
                        resultSet.getBigDecimal("amount"),
                        resultSet.getString("currency"),
                        resultSet.getObject("transaction_id", UUID.class),
                        resultSet.getTimestamp("disbursed_at")), value);
        return records.isEmpty() ? null : records.get(0);
    }

    private record DisbursementRecord(
            UUID idempotencyKey,
            UUID loanId,
            UUID customerId,
            BigDecimal amount,
            String currency,
            UUID transactionId,
            Timestamp disbursedAt) {
    }

    private static final class DisbursementConflictException extends RuntimeException {
        private DisbursementConflictException(String message) {
            super(message);
        }
    }
}
