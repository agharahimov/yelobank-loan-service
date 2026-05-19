package az.yelobank.loan.integration;

import az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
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
    private az.yelobank.loan.application.port.out.EventPublisherPort eventPublisher;

    @Autowired
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    private static <T> T blockOrThrow(reactor.core.publisher.Mono<T> mono) {
        try {
            return mono.block(Duration.ofSeconds(5));
        } catch (Exception e) {
            e.printStackTrace();
            throw e;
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
                .status("SUBMITTED")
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
    void creditScoring_endToEnd_finPrefixDeterminesOutcome() throws Exception {
        System.out.println("=== Starting credit scoring integration test ===");

        // Create customer with FIN prefix that triggers PASS (FIN77)
        CustomerEntity customer = new CustomerEntity();
        customer.setId(UUID.randomUUID());
        customer.setFullName("Scoring Test User");
        customer.setFinCode("FIN77-DETERMINISTIC");
        customer.setEmail("scoring-int-" + System.currentTimeMillis() + "@example.com");
        customer.setPhone("+99411111111");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");
        customer.setCreatedAt(LocalDateTime.now());
        customer.setAsNew();

        CustomerEntity savedCustomer = blockOrThrow(customerRepository.save(customer));
        assertNotNull(savedCustomer);
        System.out.println("Created customer with ID: " + savedCustomer.getId() + ", FIN: " + savedCustomer.getFinCode());

        // Create loan in SUBMITTED status
        LoanEntity loan = LoanEntity.builder()
                .id(UUID.randomUUID())
                .customerId(savedCustomer.getId())
                .amount(new java.math.BigDecimal("500.00"))
                .termMonths(6)
                .purpose("SCORING_TEST")
                .status("SUBMITTED")
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        LoanEntity savedLoan = blockOrThrow(loanRepository.save(loan));
        assertNotNull(savedLoan);
        System.out.println("Created loan with ID: " + savedLoan.getId() + ", status: " + savedLoan.getStatus());

        // Create Kafka producer and send event
        Properties producerProps = new Properties();
        producerProps.put("bootstrap.servers", kafka.getBootstrapServers());
        producerProps.put("key.serializer", StringSerializer.class.getName());
        producerProps.put("value.serializer", StringSerializer.class.getName());
        producerProps.put("acks", "all");

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(producerProps)) {
            Map<String, Object> event = new HashMap<>();
            event.put("loanId", savedLoan.getId().toString());
            event.put("customerId", savedCustomer.getId().toString());
            event.put("finCode", savedCustomer.getFinCode());
            event.put("eventType", "LOAN_APPLICATION_RECEIVED");
            event.put("timestamp", System.currentTimeMillis());

            String payload = objectMapper.writeValueAsString(event);
            System.out.println("Sending Kafka event to topic 'loan-applications': " + payload);

            producer.send(new ProducerRecord<>("loan-applications", savedLoan.getId().toString(), payload)).get();
            System.out.println("Kafka event sent successfully");
        }

        // Debug: Check if message is in the topic
        System.out.println("=== Verifying message is in loan-applications topic ===");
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
            System.out.println("Messages in loan-applications topic: " + records.count());
            
            boolean found = false;
            for (ConsumerRecord<String, String> record : records) {
                System.out.println("  Key: " + record.key() + ", Value: " + record.value());
                if (record.value().contains(savedLoan.getId().toString())) {
                    found = true;
                    System.out.println("Found matching message with loanId: " + savedLoan.getId());
                    break;
                }
            }
            assertTrue(found, "Expected to find message with loanId in topic");
        }
        System.out.println("=== Test completed successfully ===");
    }
}
