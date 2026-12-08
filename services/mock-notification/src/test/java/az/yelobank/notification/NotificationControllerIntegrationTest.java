package az.yelobank.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class NotificationControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.default-schema", () -> "mock_notifications");
        registry.add("spring.flyway.schemas", () -> "mock_notifications");
        registry.add("mock.notification.delay-ms", () -> "0");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NotificationController notificationController;

    private WebClient client;

    @BeforeEach
    void cleanDeliveries() {
        jdbcTemplate.update("DELETE FROM mock_notifications.notification_deliveries");
        ReflectionTestUtils.setField(
                notificationController,
                "transientFailuresRemaining",
                new AtomicInteger(0));
        client = WebClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void replaysPersistedNotificationWithoutCreatingDuplicateDelivery() {
        NotificationDeliveryRequest request = request(UUID.randomUUID());

        NotificationDeliveryResponse first = submit(request);
        NotificationDeliveryResponse replay = submit(request);

        assertNotNull(first.deliveredAt());
        assertEquals(first, replay);
        assertEquals(1, countDeliveries(request.idempotencyKey()));
    }

    @Test
    void rejectsIdempotencyKeyReusedWithDifferentMessage() {
        UUID key = UUID.randomUUID();
        submit(request(key));
        NotificationDeliveryRequest conflicting = new NotificationDeliveryRequest(
                key,
                UUID.randomUUID(),
                "LOAN_DISBURSED",
                "EMAIL",
                "Different synthetic message");

        assertThrows(WebClientResponseException.Conflict.class, () -> submit(conflicting));
        assertEquals(1, countDeliveries(key));
    }

    @Test
    void transientFailureCanBeRetriedWithoutPersistingFailedAttempt() {
        ReflectionTestUtils.setField(
                notificationController,
                "transientFailuresRemaining",
                new AtomicInteger(1));
        NotificationDeliveryRequest request = request(UUID.randomUUID());

        assertThrows(WebClientResponseException.ServiceUnavailable.class, () -> submit(request));
        NotificationDeliveryResponse recovered = submit(request);

        assertNotNull(recovered.deliveredAt());
        assertEquals(1, countDeliveries(request.idempotencyKey()));
    }

    private NotificationDeliveryRequest request(UUID key) {
        return new NotificationDeliveryRequest(
                key,
                UUID.randomUUID(),
                "LOAN_DISBURSED",
                "EMAIL",
                "Synthetic notification");
    }

    private NotificationDeliveryResponse submit(NotificationDeliveryRequest request) {
        return client.post()
                .uri("/notifications")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(NotificationDeliveryResponse.class)
                .block(Duration.ofSeconds(10));
    }

    private int countDeliveries(UUID key) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM mock_notifications.notification_deliveries WHERE idempotency_key = ?",
                Integer.class,
                key);
    }
}
