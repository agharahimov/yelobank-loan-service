package az.yelobank.mock.corebanking;

import az.yelobank.mock.corebanking.controller.CoreBankingController;
import az.yelobank.mock.corebanking.dto.BalanceResponse;
import az.yelobank.mock.corebanking.dto.DisbursementRequest;
import az.yelobank.mock.corebanking.dto.DisbursementResponse;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class CoreBankingControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.default-schema", () -> "mock_core_banking");
        registry.add("spring.flyway.schemas", () -> "mock_core_banking");
        registry.add("mock.cbs.delay-ms", () -> "0");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    private WebClient client;

    @BeforeEach
    void cleanLedger() {
        jdbcTemplate.update("DELETE FROM mock_core_banking.disbursements");
        jdbcTemplate.update("DELETE FROM mock_core_banking.accounts");
        client = WebClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void concurrentDuplicateRequestsCreditAccountOnce() {
        DisbursementRequest request = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("1250.00"));
        Mono<DisbursementResponse> submission = submit(request);

        var responses = Mono.zip(submission, submission)
                .block(Duration.ofSeconds(20));

        assertNotNull(responses);
        assertEquals(responses.getT1().getTransactionId(), responses.getT2().getTransactionId());
        assertEquals(new BigDecimal("13750.00"), accountBalance(request.getCustomerId()));
        assertEquals(1, countDisbursements(request.getLoanId()));
    }

    @Test
    void replayAfterControllerRecreationReturnsPersistedResultWithoutCreditingAgain() {
        DisbursementRequest request = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("800.00"));
        DisbursementResponse first = submit(request).block(Duration.ofSeconds(10));
        CoreBankingController restartedController = new CoreBankingController(
                jdbcTemplate,
                transactionTemplate,
                meterRegistry,
                false,
                "NONE",
                0,
                0);

        var replay = restartedController.disburse(request).block(Duration.ofSeconds(10));

        assertNotNull(first);
        assertNotNull(replay);
        assertEquals(HttpStatus.OK, replay.getStatusCode());
        DisbursementResponse replayBody = (DisbursementResponse) replay.getBody();
        assertNotNull(replayBody);
        assertEquals(first.getTransactionId(), replayBody.getTransactionId());
        assertEquals(new BigDecimal("13300.00"), accountBalance(request.getCustomerId()));
        assertEquals(1, countDisbursements(request.getLoanId()));
    }

    @Test
    void rejectsIdempotencyKeyReusedWithDifferentAmount() {
        UUID key = UUID.randomUUID();
        UUID loanId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        DisbursementRequest original = request(key, loanId, customerId, new BigDecimal("500.00"));
        submit(original).block(Duration.ofSeconds(10));

        webClientPost(request(key, loanId, customerId, new BigDecimal("501.00")))
                .expectStatus().isEqualTo(HttpStatus.CONFLICT);

        assertEquals(new BigDecimal("13000.00"), accountBalance(customerId));
        assertEquals(1, countDisbursements(loanId));
    }

    @Test
    void rejectsDifferentIdempotencyKeyForAlreadyDisbursedLoan() {
        UUID loanId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        submit(request(UUID.randomUUID(), loanId, customerId, new BigDecimal("500.00")))
                .block(Duration.ofSeconds(10));

        webClientPost(request(UUID.randomUUID(), loanId, customerId, new BigDecimal("500.00")))
                .expectStatus().isEqualTo(HttpStatus.CONFLICT);

        assertEquals(new BigDecimal("13000.00"), accountBalance(customerId));
        assertEquals(1, countDisbursements(loanId));
    }

    @Test
    void transientFailureCanBeRetriedWithTheSameKey() {
        DisbursementRequest request = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("250.00"));
        CoreBankingController controller = new CoreBankingController(
                jdbcTemplate,
                transactionTemplate,
                meterRegistry,
                false,
                "NONE",
                1,
                0);

        var failed = controller.disburse(request).block(Duration.ofSeconds(10));
        var recovered = controller.disburse(request).block(Duration.ofSeconds(10));

        assertNotNull(failed);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failed.getStatusCode());
        assertNotNull(recovered);
        assertEquals(HttpStatus.OK, recovered.getStatusCode());
        assertEquals(new BigDecimal("12750.00"), accountBalance(request.getCustomerId()));
        assertEquals(1, countDisbursements(request.getLoanId()));
    }

    @Test
    void permanentRejectionIsNotRecordedAsADisbursement() {
        DisbursementRequest request = request(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("250.00"));
        CoreBankingController controller = new CoreBankingController(
                jdbcTemplate,
                transactionTemplate,
                meterRegistry,
                false,
                "PERMANENT",
                0,
                0);
        controller.getBalance(request.getCustomerId()).block(Duration.ofSeconds(10));

        var response = controller.disburse(request).block(Duration.ofSeconds(10));

        assertNotNull(response);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
        assertEquals(new BigDecimal("12500.00"), accountBalance(request.getCustomerId()));
        assertEquals(0, countDisbursements(request.getLoanId()));
    }

    private Mono<DisbursementResponse> submit(DisbursementRequest request) {
        return client.post()
                .uri("/disburse")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(DisbursementResponse.class);
    }

    private org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec webClientPost(
            DisbursementRequest request) {
        return org.springframework.test.web.reactive.server.WebTestClient
                .bindToServer()
                .baseUrl("http://localhost:" + port)
                .build()
                .post()
                .uri("/disburse")
                .bodyValue(request)
                .exchange();
    }

    private DisbursementRequest request(UUID key, UUID loanId, BigDecimal amount) {
        return request(key, loanId, UUID.randomUUID(), amount);
    }

    private DisbursementRequest request(UUID key, UUID loanId, UUID customerId, BigDecimal amount) {
        return new DisbursementRequest(loanId, customerId, amount, "AZN", key);
    }

    private BigDecimal accountBalance(UUID customerId) {
        return jdbcTemplate.queryForObject(
                "SELECT balance FROM mock_core_banking.accounts WHERE customer_id = ?",
                BigDecimal.class,
                customerId);
    }

    private int countDisbursements(UUID loanId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM mock_core_banking.disbursements WHERE loan_id = ?",
                Integer.class,
                loanId);
    }
}
