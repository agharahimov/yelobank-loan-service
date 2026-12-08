package az.yelobank.notification;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
public class NotificationController {

    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;
    private final double failRate;
    private final long delayMs;
    private final AtomicInteger transientFailuresRemaining;

    public NotificationController(
            JdbcTemplate jdbcTemplate,
            MeterRegistry meterRegistry,
            @Value("${mock.notification.fail-rate:${MOCK_NOTIFICATION_FAIL_RATE:0.0}}") double failRate,
            @Value("${mock.notification.delay-ms:${MOCK_NOTIFICATION_DELAY_MS:100}}") long delayMs,
            @Value("${mock.notification.transient-failures:${MOCK_NOTIFICATION_TRANSIENT_FAILURES:0}}") int transientFailures) {
        if (failRate < 0 || failRate > 1) {
            throw new IllegalArgumentException("MOCK_NOTIFICATION_FAIL_RATE must be between 0 and 1");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
        this.failRate = failRate;
        this.delayMs = delayMs;
        this.transientFailuresRemaining = new AtomicInteger(Math.max(0, transientFailures));
    }

    @PostMapping("/notifications")
    public Mono<ResponseEntity<NotificationDeliveryResponse>> deliver(
            @Valid @RequestBody NotificationDeliveryRequest request) {
        return Mono.delay(Duration.ofMillis(Math.max(0, delayMs)))
                .then(Mono.fromCallable(() -> deliverOnce(request)).subscribeOn(Schedulers.boundedElastic()));
    }

    private ResponseEntity<NotificationDeliveryResponse> deliverOnce(NotificationDeliveryRequest request) {
        int failuresBeforeSuccess = transientFailuresRemaining.getAndUpdate(value -> Math.max(0, value - 1));
        if (failuresBeforeSuccess > 0
                || ThreadLocalRandom.current().nextDouble() < failRate) {
            meterRegistry.counter("mock.notifications", "result", "temporary_failure").increment();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }

        NotificationDeliveryResponse existing = findByIdempotencyKey(request);
        if (existing != null) {
            return responseForCompatibleRequest(existing, request);
        }

        Instant deliveredAt = Instant.now();
        try {
            int inserted = jdbcTemplate.update(
                    "INSERT INTO mock_notifications.notification_deliveries "
                            + "(idempotency_key, customer_id, notification_type, channel, message, delivered_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING",
                    request.idempotencyKey(),
                    request.customerId(),
                    request.type(),
                    request.channel(),
                    request.message(),
                    Timestamp.from(deliveredAt));
            if (inserted == 0) {
                NotificationDeliveryResponse concurrentlyDelivered = findByIdempotencyKey(request);
                if (concurrentlyDelivered == null) {
                    throw new IllegalStateException("Notification idempotency record disappeared");
                }
                return responseForCompatibleRequest(concurrentlyDelivered, request);
            }
        } catch (DuplicateKeyException error) {
            NotificationDeliveryResponse concurrentlyDelivered = findByIdempotencyKey(request);
            if (concurrentlyDelivered != null) {
                return responseForCompatibleRequest(concurrentlyDelivered, request);
            }
            throw error;
        }

        meterRegistry.counter("mock.notifications", "result", "delivered").increment();
        NotificationDeliveryResponse stored = findByIdempotencyKey(request);
        if (stored == null) {
            throw new IllegalStateException("Notification delivery was not persisted");
        }
        return ResponseEntity.ok(stored);
    }

    private NotificationDeliveryResponse findByIdempotencyKey(NotificationDeliveryRequest request) {
        List<NotificationDeliveryResponse> results = jdbcTemplate.query(
                "SELECT idempotency_key, delivered_at FROM mock_notifications.notification_deliveries "
                        + "WHERE idempotency_key = ?",
                (resultSet, rowNumber) -> new NotificationDeliveryResponse(
                        resultSet.getObject("idempotency_key", java.util.UUID.class),
                        "DELIVERED",
                        resultSet.getTimestamp("delivered_at").toInstant()),
                request.idempotencyKey());
        return results.isEmpty() ? null : results.get(0);
    }

    private ResponseEntity<NotificationDeliveryResponse> responseForCompatibleRequest(
            NotificationDeliveryResponse existing,
            NotificationDeliveryRequest request) {
        List<Boolean> matches = jdbcTemplate.query(
                "SELECT customer_id = ? AND notification_type = ? AND channel = ? AND message = ? "
                        + "AS matches FROM mock_notifications.notification_deliveries WHERE idempotency_key = ?",
                (resultSet, rowNumber) -> resultSet.getBoolean("matches"),
                request.customerId(),
                request.type(),
                request.channel(),
                request.message(),
                request.idempotencyKey());
        if (matches.isEmpty() || !matches.get(0)) {
            meterRegistry.counter("mock.notifications", "result", "idempotency_conflict").increment();
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        meterRegistry.counter("mock.notifications", "result", "idempotent_replay").increment();
        return ResponseEntity.ok(existing);
    }
}
