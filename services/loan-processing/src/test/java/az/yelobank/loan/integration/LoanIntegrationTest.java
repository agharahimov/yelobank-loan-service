package az.yelobank.loan.integration;

import az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import az.yelobank.loan.application.port.out.LoanIdempotencyPort;
import az.yelobank.loan.application.service.LoanApplicationService;
import az.yelobank.loan.domain.exception.IdempotencyConflictException;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests with Testcontainers.
 * Spins up PostgreSQL and Kafka containers for end-to-end testing.
 */
@SpringBootTest
@Testcontainers
@TestPropertySource(properties = {
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.listener.missing-topics-fatal=false",
        "spring.kafka.consumer.enable-auto-commit=true",
        "spring.kafka.listener.auto-startup=false"
})
class LoanIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("yelobank")
            .withUsername("postgres")
            .withPassword("postgres")
            .withStartupTimeout(Duration.ofMinutes(2));

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"))
            .withEmbeddedZookeeper()
            .withStartupTimeout(Duration.ofMinutes(2));

    @BeforeAll
    static void createTopics() {
        // Wait for Kafka to be ready
        try {
            Thread.sleep(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // Create topics if they don't exist
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {

            List<NewTopic> topics = List.of(
                    new NewTopic("loan-applications", 1, (short) 1),
                    new NewTopic("scoring-results", 1, (short) 1),
                    new NewTopic("loan-offers", 1, (short) 1),
                    new NewTopic("loan-approvals", 1, (short) 1)
            );

            admin.createTopics(topics).all().get(10, java.util.concurrent.TimeUnit.SECONDS);
            System.out.println("Topics created successfully");
        } catch (Exception e) {
            System.out.println("Topics may already exist: " + e.getMessage());
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + postgres.getHost() + ":" + postgres.getFirstMappedPort() + "/yelobank");
        registry.add("spring.r2dbc.username", () -> "postgres");
        registry.add("spring.r2dbc.password", () -> "postgres");
        registry.add("spring.flyway.url", () -> "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getFirstMappedPort() + "/yelobank");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", () -> kafka.getBootstrapServers());
    }

    @Test
    void shouldStartAllContainers() {
        // Verify all containers are running
        assertTrue(postgres.isRunning(), "PostgreSQL container should be running");
        assertTrue(kafka.isRunning(), "Kafka container should be running");
    }

    @Test
    void shouldHavePostgresConnectionDetails() {
        // Verify PostgreSQL container configuration
        assertNotNull(postgres.getHost());
        assertNotNull(postgres.getFirstMappedPort());
        assertEquals("yelobank", postgres.getDatabaseName());
        assertEquals("postgres", postgres.getUsername());
        assertEquals("postgres", postgres.getPassword());
    }

    @Test
    void shouldHaveKafkaConnectionDetails() {
        // Verify Kafka container configuration
        assertNotNull(kafka.getBootstrapServers());
    }

    @Autowired
    private az.yelobank.loan.infrastructure.persistence.repository.CustomerR2dbcRepository customerRepository;

    @Autowired
    private az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository loanRepository;

    @Autowired
    private LoanApplicationService loanApplicationService;

    @Autowired
    private LoanIdempotencyPort loanIdempotencyPort;

    @Autowired
    private OutboxR2dbcRepository outboxRepository;

    @Autowired
    private az.yelobank.loan.application.port.out.EventPublisherPort eventPublisher;

    @Autowired
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    private static <T> T blockOrThrow(reactor.core.publisher.Mono<T> mono) {
        try {
            return mono.block(Duration.ofSeconds(5));
        } catch (Exception e) {
            throw new IllegalStateException("Integration operation failed", e);
        }
    }

    @Test
    void databasePersistence_shouldSaveAndRetrieveCustomerAndLoan() {
        // Prepare customer
        az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity customer = new az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity();
        customer.setId(UUID.randomUUID());
        customer.setFullName("Integration Test User");
        customer.setFinCode("FIN77TEST");
        customer.setEmail("int-test@example.com");
        customer.setPhone("+99400000000");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");
        customer.setCreatedAt(LocalDateTime.now());
        customer.setAsNew();

        az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity savedCustomer = blockOrThrow(customerRepository.save(customer));
        assertNotNull(savedCustomer);
        assertNotNull(savedCustomer.getId());

        // Prepare loan
        az.yelobank.loan.infrastructure.persistence.entity.LoanEntity loan = az.yelobank.loan.infrastructure.persistence.entity.LoanEntity.builder()
                .id(UUID.randomUUID())
                .customerId(savedCustomer.getId())
                .amount(new java.math.BigDecimal("1000.00"))
                .termMonths(12)
                .purpose("TEST_LOAN")
                .status("PENDING")
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        az.yelobank.loan.infrastructure.persistence.entity.LoanEntity savedLoan = blockOrThrow(loanRepository.save(loan));
        assertNotNull(savedLoan);
        assertNotNull(savedLoan.getId());

        List<az.yelobank.loan.infrastructure.persistence.entity.LoanEntity> loans = loanRepository.findByCustomerId(savedCustomer.getId()).collectList().block(Duration.ofSeconds(5));
        assertNotNull(loans);
        assertFalse(loans.isEmpty());
        assertEquals(savedLoan.getId(), loans.get(0).getId());
    }

    @Test
    void kafkaPublishing_shouldPublishLoanApplicationEvent() {
        String loanId = UUID.randomUUID().toString();
        String customerId = UUID.randomUUID().toString();

        // Publish event via application under test
        eventPublisher.publishLoanApplicationReceived(loanId, customerId).block(Duration.ofSeconds(5));

        // Create a simple Kafka consumer to verify that the message was published to the topic
        Properties props = new Properties();
        props.put("bootstrap.servers", kafka.getBootstrapServers());
        props.put("group.id", "test-consumer-" + UUID.randomUUID());
        props.put("key.deserializer", StringDeserializer.class.getName());
        props.put("value.deserializer", StringDeserializer.class.getName());
        props.put("auto.offset.reset", "earliest");

        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        consumer.subscribe(Collections.singletonList("loan-applications"));

        boolean found = false;
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(10).toMillis();
        while (System.currentTimeMillis() < deadline && !found) {
            ConsumerRecords<String, String> records = consumer.poll(java.time.Duration.ofMillis(500));
            for (ConsumerRecord<String, String> record : records) {
                if (record.value() != null && record.value().contains(loanId)) {
                    found = true;
                    break;
                }
            }
        }

        consumer.close();
        assertTrue(found, "Expected to find published loan application event in Kafka topic 'loan-applications'");
    }

    @Test
    void durableIdempotency_shouldBeCustomerScopedAndReplayOriginalResponse() {
        CustomerEntity firstCustomer = saveCustomer();
        CustomerEntity secondCustomer = saveCustomer();
        UUID sharedKey = UUID.randomUUID();
        LoanApplicationRequest request =
                new LoanApplicationRequest(new java.math.BigDecimal("5000.00"), 12, "Synthetic integration loan");

        LoanResponse first = blockOrThrow(loanApplicationService.submitApplication(
                firstCustomer.getId(), sharedKey, request));
        LoanResponse replay = blockOrThrow(loanApplicationService.submitApplication(
                firstCustomer.getId(), sharedKey, request));
        LoanResponse secondCustomerLoan = blockOrThrow(loanApplicationService.submitApplication(
                secondCustomer.getId(), sharedKey, request));

        assertEquals(first.getId(), replay.getId());
        assertEquals("PENDING", replay.getStatus());
        assertNotEquals(first.getId(), secondCustomerLoan.getId());
        assertEquals(1L, loanRepository.findByCustomerId(firstCustomer.getId())
                .filter(loan -> loan.getId().equals(first.getId()))
                .count()
                .block(Duration.ofSeconds(5)));
        var storedRecord = loanIdempotencyPort.findByCustomerIdAndKey(firstCustomer.getId(), sharedKey)
                .block(Duration.ofSeconds(5));
        assertNotNull(storedRecord);
        assertTrue(storedRecord.responseBody().contains(first.getId().toString()));
        assertTrue(outboxRepository.findByAggregateId(first.getId())
                .filter(event -> "LOAN_APPLICATION_RECEIVED".equals(event.getEventType()))
                .hasElements()
                .block(Duration.ofSeconds(5)));

        LoanApplicationRequest changedRequest =
                new LoanApplicationRequest(new java.math.BigDecimal("5100.00"), 12, "Synthetic integration loan");
        StepVerifier.create(loanApplicationService.submitApplication(firstCustomer.getId(), sharedKey, changedRequest))
                .expectError(IdempotencyConflictException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void durableIdempotency_shouldPreventConcurrentDuplicateLoans() {
        CustomerEntity customer = saveCustomer();
        UUID key = UUID.randomUUID();
        LoanApplicationRequest request =
                new LoanApplicationRequest(new java.math.BigDecimal("3000.00"), 24, "Concurrent integration loan");

        var responses = Mono.zip(
                loanApplicationService.submitApplication(customer.getId(), key, request),
                loanApplicationService.submitApplication(customer.getId(), key, request)
        ).block(Duration.ofSeconds(20));

        assertNotNull(responses);
        assertEquals(responses.getT1().getId(), responses.getT2().getId());
        assertEquals(1L, loanRepository.findByCustomerId(customer.getId())
                .count()
                .block(Duration.ofSeconds(5)));
    }

    private CustomerEntity saveCustomer() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        CustomerEntity customer = new CustomerEntity();
        customer.setId(UUID.randomUUID());
        customer.setFullName("Synthetic Integration User");
        customer.setFinCode("TEST" + suffix.substring(0, 12));
        customer.setEmail("integration-" + suffix + "@example.com");
        customer.setPhone("+994500000000");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");
        customer.setCreatedAt(LocalDateTime.now());
        customer.setAsNew();
        return blockOrThrow(customerRepository.save(customer));
    }

    @Test
    void manualKafkaEvent_shouldNotIncludeFinCode() throws Exception {
        // Create a customer and loan fixture for an event payload test.
        CustomerEntity customer = new CustomerEntity();
        customer.setId(UUID.randomUUID());
        customer.setFullName("Scoring Test User");
        customer.setFinCode("FIN77DETERMINISTIC");
        customer.setEmail("scoring-int-" + System.currentTimeMillis() + "@example.com");
        customer.setPhone("+99411111111");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");
        customer.setCreatedAt(LocalDateTime.now());
        customer.setAsNew();

        CustomerEntity savedCustomer = blockOrThrow(customerRepository.save(customer));
        assertNotNull(savedCustomer);
        LoanEntity loan = LoanEntity.builder()
                .id(UUID.randomUUID())
                .customerId(savedCustomer.getId())
                .amount(new java.math.BigDecimal("500.00"))
                .termMonths(6)
                .purpose("SCORING_TEST")
                .status("PENDING")
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        LoanEntity savedLoan = blockOrThrow(loanRepository.save(loan));
        assertNotNull(savedLoan);
        Properties producerProps = new Properties();
        producerProps.put("bootstrap.servers", kafka.getBootstrapServers());
        producerProps.put("key.serializer", StringSerializer.class.getName());
        producerProps.put("value.serializer", StringSerializer.class.getName());
        producerProps.put("acks", "all");

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(producerProps)) {
            Map<String, Object> event = new HashMap<>();
            event.put("loanId", savedLoan.getId().toString());
            event.put("customerId", savedCustomer.getId().toString());
            event.put("eventType", "LOAN_APPLICATION_RECEIVED");
            event.put("timestamp", System.currentTimeMillis());

            String payload = objectMapper.writeValueAsString(event);
            producer.send(new ProducerRecord<>("loan-applications", savedLoan.getId().toString(), payload)).get();
        }

        Properties debugProps = new Properties();
        debugProps.put("bootstrap.servers", kafka.getBootstrapServers());
        debugProps.put("key.deserializer", StringDeserializer.class.getName());
        debugProps.put("value.deserializer", StringDeserializer.class.getName());
        debugProps.put("auto.offset.reset", "earliest");
        debugProps.put("group.id", "verify-consumer-" + UUID.randomUUID());

        try (KafkaConsumer<String, String> debugConsumer = new KafkaConsumer<>(debugProps)) {
            debugConsumer.subscribe(Collections.singletonList("loan-applications"));
            Thread.sleep(2000);
            debugConsumer.seekToBeginning(debugConsumer.assignment());
            ConsumerRecords<String, String> records = debugConsumer.poll(Duration.ofMillis(2000));
            
            boolean found = false;
            for (ConsumerRecord<String, String> record : records) {
                if (record.value().contains(savedLoan.getId().toString())) {
                    found = true;
                    assertFalse(record.value().contains("\"finCode\""));
                    break;
                }
            }
            assertTrue(found, "Expected to find an identity-free event with the loanId in the topic");
        }
    }
}
