package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.IdempotencyPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.LoanApplicationService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import az.yelobank.loan.util.CorrelationIdHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for LoanApplicationService.
 * Tests idempotency and validation.
 */
@ExtendWith(MockitoExtension.class)
class LoanApplicationServiceTest {

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private IdempotencyPort idempotencyPort;

    @Mock
    private EventPublisherPort eventPublisher;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private MetricsPort metricsPort;

    @InjectMocks
    private LoanApplicationService loanApplicationService;

    private UUID customerId;
    private UUID idempotencyKey;
    private LoanApplicationRequest request;
    private LoanResponse cachedResponse;

    @BeforeEach
    void setUp() {
        customerId = UUID.randomUUID();
        idempotencyKey = UUID.randomUUID();
        request = new LoanApplicationRequest(BigDecimal.valueOf(5000.00), 12, "Personal loan");
        
        cachedResponse = LoanResponse.builder()
                .id(UUID.randomUUID())
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .purpose("Personal loan")
                .status("PENDING")
                .creditScore(null)
                .interestRate(null)
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    @Test
    void shouldSubmitNewLoanApplication() {
        // Given
        UUID correlationId = UUID.randomUUID();
        String cachedJson = null;

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.empty());
            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString())).thenReturn(Mono.empty());
            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            doNothing().when(metricsPort).incrementLoanApplicationsReceived();

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectNextMatches(response -> {
                        return response.getCustomerId().equals(customerId)
                                && response.getAmount().compareTo(request.getAmount()) == 0
                                && response.getTermMonths().equals(request.getTermMonths())
                                && response.getPurpose().equals(request.getPurpose())
                                && response.getStatus().equals(LoanStatus.PENDING.name())
                                && response.getCorrelationId().equals(correlationId);
                    })
                    .verifyComplete();

            // Then
            verify(idempotencyPort).getCachedResponse(idempotencyKey);
            verify(loanRepository).save(any(Loan.class));
            verify(auditLogService).logStatusChange(any(), eq(null), eq(LoanStatus.PENDING), anyString(), any(), anyString());
            verify(idempotencyPort).cacheResponse(any(UUID.class), anyString());
            verify(eventPublisher).publishLoanApplicationReceived(anyString(), anyString());
            verify(metricsPort).incrementLoanApplicationsReceived();
        }
    }

    @Test
    void shouldReturnCachedResponseForDuplicateRequest() {
        // Given
        String cachedJson = "{\"id\":\"" + cachedResponse.getId() + "\",\"customerId\":\"" + customerId + "\"}";
        
        when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.just(cachedJson));
        try {
            when(objectMapper.readValue(cachedJson, LoanResponse.class)).thenReturn(cachedResponse);
        } catch (Exception e) {
            // Expected exception path
        }

        // When
        StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                .expectNextMatches(response -> response.getId().equals(cachedResponse.getId()))
                .verifyComplete();

        // Then
        verify(idempotencyPort).getCachedResponse(idempotencyKey);
        verify(loanRepository, never()).save(any(Loan.class));
        verify(eventPublisher, never()).publishLoanApplicationReceived(anyString(), anyString());
        verify(metricsPort, never()).incrementLoanApplicationsReceived();
    }

    @Test
    void shouldHandleIdempotencyDeserializationError() {
        // Given
        String invalidJson = "invalid json";
        
        when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.just(invalidJson));
        try {
            when(objectMapper.readValue(invalidJson, LoanResponse.class)).thenThrow(new RuntimeException("Deserialization error"));
        } catch (Exception e) {
            // Expected exception path
        }

        // When
        StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(idempotencyPort).getCachedResponse(idempotencyKey);
        verify(loanRepository, never()).save(any(Loan.class));
    }

    @Test
    void shouldHandleLoanRepositoryError() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenReturn(Mono.error(new RuntimeException("Database error")));

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectError(RuntimeException.class)
                    .verify();

            // Then
            verify(idempotencyPort).getCachedResponse(idempotencyKey);
            verify(loanRepository).save(any(Loan.class));
            verify(auditLogService, never()).logStatusChange(any(), any(), any(), anyString(), any(), anyString());
        }
    }

    @Test
    void shouldHandleAuditLogError() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.error(new RuntimeException("Audit log error")));

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectError(RuntimeException.class)
                    .verify();

            // Then
            verify(idempotencyPort).getCachedResponse(idempotencyKey);
            verify(loanRepository).save(any(Loan.class));
            verify(auditLogService).logStatusChange(any(), any(), any(), anyString(), any(), anyString());
        }
    }

    @Test
    void shouldHandleCacheResponseError() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.error(new RuntimeException("Cache error")));

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectError(RuntimeException.class)
                    .verify();

            // Then
            verify(idempotencyPort).getCachedResponse(idempotencyKey);
            verify(loanRepository).save(any(Loan.class));
            verify(auditLogService).logStatusChange(any(), any(), any(), anyString(), any(), anyString());
            verify(idempotencyPort).cacheResponse(any(UUID.class), anyString());
        }
    }

    @Test
    void shouldHandleEventPublishError() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.empty());
            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString())).thenReturn(Mono.error(new RuntimeException("Kafka error")));

            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString()))
                    .thenReturn(Mono.error(new RuntimeException("Kafka error")));

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectError(RuntimeException.class)
                    .verify();

            // Then
            verify(idempotencyPort).getCachedResponse(idempotencyKey);
            verify(loanRepository).save(any(Loan.class));
            verify(auditLogService).logStatusChange(any(), any(), any(), anyString(), any(), anyString());
            verify(idempotencyPort).cacheResponse(any(UUID.class), anyString());
            verify(eventPublisher).publishLoanApplicationReceived(anyString(), anyString());
        }
    }

    @Test
    void shouldGenerateNewLoanId() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.empty());
            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString())).thenReturn(Mono.empty());
            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            doNothing().when(metricsPort).incrementLoanApplicationsReceived();

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectNextMatches(response -> response.getId() != null)
                    .verifyComplete();

            // Then
            verify(loanRepository).save(argThat(loan -> loan.getId() != null));
        }
    }

    @Test
    void shouldSetCorrectInitialStatus() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.empty());
            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString())).thenReturn(Mono.empty());
            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            doNothing().when(metricsPort).incrementLoanApplicationsReceived();

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectNextMatches(response -> response.getStatus().equals(LoanStatus.PENDING.name()))
                    .verifyComplete();

            // Then
            verify(loanRepository).save(argThat(loan -> loan.getStatus() == LoanStatus.PENDING));
        }
    }

    @Test
    void shouldMapRequestToLoanCorrectly() {
        // Given
        UUID correlationId = UUID.randomUUID();

        try (MockedStatic<CorrelationIdHelper> mockedHelper = mockStatic(CorrelationIdHelper.class)) {
            mockedHelper.when(CorrelationIdHelper::getCorrelationId).thenReturn(Mono.just(correlationId.toString()));
            
            when(idempotencyPort.getCachedResponse(idempotencyKey)).thenReturn(Mono.empty());
            when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
            when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
            when(idempotencyPort.cacheResponse(any(UUID.class), anyString())).thenReturn(Mono.empty());
            when(eventPublisher.publishLoanApplicationReceived(anyString(), anyString())).thenReturn(Mono.empty());
            try {
                when(objectMapper.writeValueAsString(any(LoanResponse.class))).thenReturn("{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            doNothing().when(metricsPort).incrementLoanApplicationsReceived();

            // When
            StepVerifier.create(loanApplicationService.submitApplication(customerId, idempotencyKey, request))
                    .expectNextMatches(response -> 
                            response.getAmount().compareTo(request.getAmount()) == 0
                            && response.getTermMonths().equals(request.getTermMonths())
                            && response.getPurpose().equals(request.getPurpose()))
                    .verifyComplete();

            // Then
            verify(loanRepository).save(argThat(loan -> 
                    loan.getAmount().compareTo(request.getAmount()) == 0
                    && loan.getTermMonths().equals(request.getTermMonths())
                    && loan.getPurpose().equals(request.getPurpose())));
        }
    }
}
