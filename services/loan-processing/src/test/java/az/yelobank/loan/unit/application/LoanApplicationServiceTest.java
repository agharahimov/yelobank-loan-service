package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.LoanIdempotencyPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.LoanApplicationService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.IdempotencyConflictException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanIdempotencyRecord;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LoanApplicationServiceTest {

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private LoanIdempotencyPort idempotencyPort;

    @Mock
    private OutboxR2dbcRepository outboxRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private MetricsPort metricsPort;

    private ObjectMapper objectMapper;
    private LoanApplicationService service;
    private UUID customerId;
    private UUID idempotencyKey;
    private UUID correlationId;
    private LoanApplicationRequest request;
    private AtomicReference<LoanIdempotencyRecord> storedRecord;
    private ReactiveTransactionManager transactionManager;
    private ReactiveTransaction transaction;

    @BeforeEach
    void setUp() {
        customerId = UUID.randomUUID();
        idempotencyKey = UUID.randomUUID();
        correlationId = UUID.randomUUID();
        request = new LoanApplicationRequest(new BigDecimal("5000.00"), 12, "Personal loan");
        storedRecord = new AtomicReference<>();
        objectMapper = new ObjectMapper().findAndRegisterModules();

        transactionManager = mock(ReactiveTransactionManager.class);
        transaction = mock(ReactiveTransaction.class);
        when(transactionManager.getReactiveTransaction(any())).thenReturn(Mono.just(transaction));
        lenient().when(transactionManager.commit(transaction)).thenReturn(Mono.empty());
        lenient().when(transactionManager.rollback(transaction)).thenReturn(Mono.empty());

        service = new LoanApplicationService(
                loanRepository,
                idempotencyPort,
                outboxRepository,
                auditLogService,
                objectMapper,
                metricsPort,
                TransactionalOperator.create(transactionManager)
        );

        when(idempotencyPort.findByCustomerIdAndKey(customerId, idempotencyKey))
                .thenAnswer(invocation -> Mono.justOrEmpty(storedRecord.get()));
        lenient().when(idempotencyPort.save(any(LoanIdempotencyRecord.class))).thenAnswer(invocation -> {
            storedRecord.set(invocation.getArgument(0));
            return Mono.empty();
        });
        when(loanRepository.save(any(Loan.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());
    }

    @Test
    void shouldPersistSnapshotAndApplicationEventOnFirstSubmission() throws Exception {
        LoanResponse response = submit(request);

        assertNotNull(response.getId());
        assertEquals(request.getAmount(), response.getAmount());
        assertEquals(request.getTermMonths(), response.getTermMonths());
        assertEquals(request.getPurpose(), response.getPurpose());
        assertEquals(LoanStatus.PENDING.name(), response.getStatus());
        assertEquals(customerId, response.getCustomerId());
        assertEquals(correlationId, response.getCorrelationId());

        ArgumentCaptor<OutboxEventEntity> eventCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(eventCaptor.capture());
        assertEquals("LOAN_APPLICATION_RECEIVED", eventCaptor.getValue().getEventType());
        JsonNode payload = objectMapper.readTree(eventCaptor.getValue().getPayload().asString());
        assertEquals(response.getId().toString(), payload.get("loanId").asText());
        assertFalse(payload.has("finCode"));

        ArgumentCaptor<LoanIdempotencyRecord> recordCaptor = ArgumentCaptor.forClass(LoanIdempotencyRecord.class);
        verify(idempotencyPort).save(recordCaptor.capture());
        assertEquals(customerId, recordCaptor.getValue().customerId());
        assertEquals(idempotencyKey, recordCaptor.getValue().idempotencyKey());
        assertEquals(response.getId(), recordCaptor.getValue().loanId());
        assertEquals(response.getId(), objectMapper.readValue(recordCaptor.getValue().responseBody(), LoanResponse.class).getId());
        verify(metricsPort).incrementLoanApplicationsReceived();
    }

    @Test
    void shouldReplayOriginalResponseAndRejectChangedPayload() {
        LoanResponse original = submit(request);
        ArgumentCaptor<Loan> loanCaptor = ArgumentCaptor.forClass(Loan.class);
        verify(loanRepository).save(loanCaptor.capture());
        loanCaptor.getValue().setStatus(LoanStatus.ACTIVE);

        LoanResponse replay = submit(request);
        assertEquals(original.getId(), replay.getId());
        assertEquals(LoanStatus.PENDING.name(), replay.getStatus());
        verify(loanRepository, times(1)).save(any(Loan.class));

        LoanApplicationRequest changedRequest =
                new LoanApplicationRequest(new BigDecimal("5001.00"), 12, "Personal loan");
        try (MockedStatic<CorrelationIdHelper> helper = mockCorrelationId()) {
            StepVerifier.create(service.submitApplication(customerId, idempotencyKey, changedRequest))
                    .expectError(IdempotencyConflictException.class)
                    .verify(Duration.ofSeconds(5));
        }
        verify(loanRepository, times(1)).save(any(Loan.class));
    }

    @Test
    void shouldResolveConcurrentUniqueKeyConflictByReadingStoredResponse() {
        LoanResponse original = submit(request);
        LoanIdempotencyRecord existing = storedRecord.get();
        reset(idempotencyPort, loanRepository, outboxRepository, auditLogService, metricsPort);

        when(idempotencyPort.findByCustomerIdAndKey(customerId, idempotencyKey))
                .thenReturn(Mono.empty(), Mono.just(existing));
        when(idempotencyPort.save(any(LoanIdempotencyRecord.class)))
                .thenReturn(Mono.error(new DataIntegrityViolationException("duplicate key")));
        when(loanRepository.save(any(Loan.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        LoanResponse replay = submit(request);
        assertEquals(original.getId(), replay.getId());
        verify(idempotencyPort, times(2)).findByCustomerIdAndKey(customerId, idempotencyKey);
    }

    @Test
    void shouldRollBackLoanAndOutboxWritesWhenIdempotencyPersistenceFails() {
        when(idempotencyPort.save(any(LoanIdempotencyRecord.class)))
                .thenReturn(Mono.error(new IllegalStateException("idempotency store unavailable")));

        try (MockedStatic<CorrelationIdHelper> helper = mockCorrelationId()) {
            StepVerifier.create(service.submitApplication(customerId, idempotencyKey, request))
                    .expectError(IllegalStateException.class)
                    .verify(Duration.ofSeconds(5));
        }

        verify(loanRepository).save(any(Loan.class));
        verify(outboxRepository).save(any(OutboxEventEntity.class));
        verify(transactionManager).rollback(transaction);
        verify(metricsPort, never()).incrementLoanApplicationsReceived();
    }

    private LoanResponse submit(LoanApplicationRequest applicationRequest) {
        try (MockedStatic<CorrelationIdHelper> helper = mockCorrelationId()) {
            LoanResponse[] result = new LoanResponse[1];
            StepVerifier.create(service.submitApplication(customerId, idempotencyKey, applicationRequest))
                    .assertNext(response -> result[0] = response)
                    .verifyComplete();
            return result[0];
        }
    }

    private MockedStatic<CorrelationIdHelper> mockCorrelationId() {
        MockedStatic<CorrelationIdHelper> helper = mockStatic(CorrelationIdHelper.class);
        helper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
        return helper;
    }
}
