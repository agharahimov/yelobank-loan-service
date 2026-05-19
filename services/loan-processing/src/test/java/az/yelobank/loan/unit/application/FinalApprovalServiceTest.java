package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.FinalApprovalService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import az.yelobank.loan.infrastructure.persistence.entity.OutboxEventEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for FinalApprovalService.
 * Tests final approval with transactional outbox pattern and pessimistic locking.
 */
@ExtendWith(MockitoExtension.class)
class FinalApprovalServiceTest {

    @Mock
    private LoanR2dbcRepository loanRepository;

    @Mock
    private OutboxR2dbcRepository outboxRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private TransactionalOperator transactionalOperator;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private MetricsPort metricsPort;

    private FinalApprovalService finalApprovalService;

    private UUID loanId;
    private UUID customerId;
    private UUID correlationId;
    private LoanEntity loan;

    @BeforeEach
    void setUp() {
        finalApprovalService = new FinalApprovalService(
                loanRepository, outboxRepository, auditLogService,
                transactionalOperator, objectMapper, metricsPort
        );

        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        correlationId = UUID.randomUUID();

        loan = new LoanEntity();
        loan.setId(loanId);
        loan.setCustomerId(customerId);
        loan.setAmount(java.math.BigDecimal.valueOf(5000));
        loan.setTermMonths(12);
        loan.setPurpose("Personal loan");
        loan.setStatus(LoanStatus.DOCUMENTS_SIGNED.name());
        loan.setCreditScore(750);
        loan.setInterestRate(java.math.BigDecimal.valueOf(12.5));
        loan.setCorrelationId(correlationId);
        loan.setCreatedAt(LocalDateTime.now());
        loan.setUpdatedAt(LocalDateTime.now());
        loan.setVersion(0L);
    }

    @Test
    void shouldApproveLoanInDocumentsSignedState() {
        // Given
        String payloadJson = "{\"loanId\":\"" + loanId + "\",\"customerId\":\"" + customerId + "\",\"amount\":5000,\"currency\":\"AZN\",\"correlationId\":\"" + correlationId + "\"}";
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.save(any(LoanEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        try {
            when(objectMapper.writeValueAsString(any())).thenReturn(payloadJson);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            doNothing().when(metricsPort).incrementLoanApproved();

            // When
            StepVerifier.create(finalApprovalService.approve(loanId))
                    .verifyComplete();

            // Then
            verify(loanRepository).findByIdForUpdate(loanId);
            verify(loanRepository).save(argThat(savedLoan -> 
                    savedLoan.getStatus().equals(LoanStatus.APPROVED.name())
                    && savedLoan.getVersion().equals(0L)
            ));
            verify(outboxRepository).save(argThat(outbox -> 
                    outbox.getEventType().equals("LOAN_APPROVED")
                    && outbox.getAggregateId().equals(loanId)
                    && outbox.getPublishedAt() == null
            ));
            verify(auditLogService).logStatusChange(
                    loanId, LoanStatus.DOCUMENTS_SIGNED, LoanStatus.APPROVED,
                    "SYSTEM", correlationId, "Final approval completed, outbox entry created"
            );
            verify(metricsPort).incrementLoanApproved();
        }
    }

    @Test
    void shouldRejectApprovalForNonExistentLoan() {
        // Given
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.empty());

        // When
        StepVerifier.create(finalApprovalService.approve(loanId))
                .expectErrorMatches(error -> error instanceof LoanNotFoundException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanRepository, never()).save(any());
    }

    @Test
    void shouldRejectApprovalForInvalidState() {
        // Given
        loan.setStatus(LoanStatus.KYC_PASSED.name());
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));

        // When
        StepVerifier.create(finalApprovalService.approve(loanId))
                .expectErrorMatches(error -> error instanceof InvalidLoanStateException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanRepository, never()).save(any());
    }

    @Test
    void shouldCreateOutboxEventWithCorrectPayload() {
        // Given
        String payloadJson = "{\"loanId\":\"" + loanId + "\",\"customerId\":\"" + customerId + "\",\"amount\":5000,\"currency\":\"AZN\",\"correlationId\":\"" + correlationId + "\"}";
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.save(any(LoanEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        try {
            when(objectMapper.writeValueAsString(any())).thenReturn(payloadJson);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            doNothing().when(metricsPort).incrementLoanApproved();

            // When
            StepVerifier.create(finalApprovalService.approve(loanId))
                    .verifyComplete();

            // Then
            try {
                verify(objectMapper).writeValueAsString(argThat(map -> {
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> m = (java.util.Map<String, Object>) map;
                    return m.get("loanId").equals(loanId.toString())
                        && m.get("customerId").equals(customerId.toString())
                        && m.get("amount").equals(loan.getAmount())
                        && m.get("currency").equals("AZN")
                        && m.get("correlationId").equals(correlationId.toString());
                }));
            } catch (JsonProcessingException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Test
    void shouldSetOutboxPublishedAtToNull() {
        // Given
        String payloadJson = "{\"loanId\":\"" + loanId + "\",\"customerId\":\"" + customerId + "\"}";
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.save(any(LoanEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        try {
            when(objectMapper.writeValueAsString(any())).thenReturn(payloadJson);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            doNothing().when(metricsPort).incrementLoanApproved();

            // When
            StepVerifier.create(finalApprovalService.approve(loanId))
                    .verifyComplete();

            // Then
            verify(outboxRepository).save(argThat(outbox -> outbox.getPublishedAt() == null));
        }
    }

    @Test
    void shouldUsePessimisticLocking() {
        // Given
        String payloadJson = "{\"loanId\":\"" + loanId + "\"}";
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.save(any(LoanEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        try {
            when(objectMapper.writeValueAsString(any())).thenReturn(payloadJson);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            doNothing().when(metricsPort).incrementLoanApproved();

            // When
            StepVerifier.create(finalApprovalService.approve(loanId))
                    .verifyComplete();

            // Then
            verify(loanRepository).findByIdForUpdate(loanId); // Uses SELECT FOR UPDATE
        }
    }

    @Test
    void shouldExecuteWithinTransactionalOperator() {
        // Given
        String payloadJson = "{\"loanId\":\"" + loanId + "\"}";
        
        when(transactionalOperator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.save(any(LoanEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(outboxRepository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        try {
            when(objectMapper.writeValueAsString(any())).thenReturn(payloadJson);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        
        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            doNothing().when(metricsPort).incrementLoanApproved();

            // When
            StepVerifier.create(finalApprovalService.approve(loanId))
                    .verifyComplete();

            // Then
            verify(transactionalOperator).transactional(any(Mono.class));
        }
    }
}
