package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.CreditScoringService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for CreditScoringService.
 * Tests credit score logic with mocked dependencies.
 */
@ExtendWith(MockitoExtension.class)
class CreditScoringServiceTest {

    @Mock
    private CreditBureauPort creditBureauPort;

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private EventPublisherPort eventPublisher;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private MetricsPort metricsPort;

    @InjectMocks
    private CreditScoringService creditScoringService;

    private Loan pendingLoan;
    private UUID loanId;
    private String finCode;

    @BeforeEach
    void setUp() {
        loanId = UUID.randomUUID();
        finCode = "1234567";

        pendingLoan = Loan.builder()
                .id(loanId)
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .purpose("Personal loan")
                .status(LoanStatus.PENDING)
                .version(0L)
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    @Test
    void shouldProcessCreditScoringSuccessfully() {
        // Given
        CreditScoreResponse scoreResponse = new CreditScoreResponse(finCode, 720, "LOW");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(scoreResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 720)
                .verifyComplete();

        // Then
        verify(loanRepository).findById(loanId);
        verify(creditBureauPort).getCreditScore(finCode);
        verify(loanRepository).update(any(Loan.class));
        verify(eventPublisher).publishLoanScoringCompleted(loanId.toString(), 720);
        verify(auditLogService).logStatusChange(any(), eq(LoanStatus.PENDING), eq(LoanStatus.SCORED), anyString(), any(), anyString());
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldRejectLoanWithLowCreditScore() {
        // Given
        CreditScoreResponse lowScoreResponse = new CreditScoreResponse(finCode, 450, "HIGH");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(lowScoreResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.REJECTED && loan.getCreditScore() == 450)
                .verifyComplete();

        // Then
        verify(loanRepository).findById(loanId);
        verify(creditBureauPort).getCreditScore(finCode);
        verify(loanRepository).update(any(Loan.class));
        verify(eventPublisher).publishLoanScoringCompleted(loanId.toString(), 450);
        verify(auditLogService).logStatusChange(any(), eq(LoanStatus.PENDING), eq(LoanStatus.REJECTED), anyString(), any(), anyString());
        verify(metricsPort).incrementLoanRejected();
    }

    @Test
    void shouldApproveLoanWithBorderlineScore() {
        // Given
        CreditScoreResponse borderlineResponse = new CreditScoreResponse(finCode, 500, "MEDIUM");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(borderlineResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 500)
                .verifyComplete();

        // Then
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldApproveLoanWithHighScore() {
        // Given
        CreditScoreResponse highScoreResponse = new CreditScoreResponse(finCode, 850, "VERY_LOW");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(highScoreResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 850)
                .verifyComplete();

        // Then
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldHandleCreditBureauError() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.error(new RuntimeException("Credit bureau service unavailable")));

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(creditBureauPort).getCreditScore(finCode);
        verify(loanRepository, never()).update(any(Loan.class));
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldHandleLoanNotFoundError() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectError()
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(creditBureauPort, never()).getCreditScore(anyString());
        verify(loanRepository, never()).update(any(Loan.class));
    }

    @Test
    void shouldHandleLoanRepositoryUpdateError() {
        // Given
        CreditScoreResponse scoreResponse = new CreditScoreResponse(finCode, 720, "LOW");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(scoreResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.error(new RuntimeException("Database update failed")));

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(creditBureauPort).getCreditScore(finCode);
        verify(loanRepository).update(any(Loan.class));
    }

    @Test
    void shouldUpdateLoanWithTimestamp() {
        // Given
        CreditScoreResponse scoreResponse = new CreditScoreResponse(finCode, 720, "LOW");
        LocalDateTime beforeUpdate = LocalDateTime.now();
        
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(scoreResponse));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> {
            Loan loan = invocation.getArgument(0);
            return Mono.just(loan);
        });
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getUpdatedAt().isAfter(beforeUpdate) || loan.getUpdatedAt().isEqual(beforeUpdate))
                .verifyComplete();

        // Then
        verify(loanRepository).update(any(Loan.class));
    }

    @Test
    void shouldCallMetricsPortOnlyOnRejection() {
        // Given - Test with approval (should NOT call metrics)
        CreditScoreResponse approveResponse = new CreditScoreResponse(finCode, 720, "LOW");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(approveResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED)
                .verifyComplete();

        // Then
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldCallMetricsPortOnRejection() {
        // Given - Test with rejection (should call metrics)
        CreditScoreResponse rejectResponse = new CreditScoreResponse(finCode, 450, "HIGH");
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(rejectResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.REJECTED)
                .verifyComplete();

        // Then
        verify(metricsPort).incrementLoanRejected();
    }

    @Test
    void shouldHandleRetryWithFallback() {
        // Given - Credit bureau fails, fallback should return neutral score
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        // Simulate circuit breaker open or all retries exhausted - fallback returns score 500
        CreditScoreResponse fallbackResponse = new CreditScoreResponse(finCode, 500, "MEDIUM");
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(fallbackResponse));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(pendingLoan));
        when(eventPublisher.publishLoanScoringCompleted(anyString(), anyInt())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(creditScoringService.processCreditScoring(loanId, finCode))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 500)
                .verifyComplete();

        // Then - Should still process with fallback score
        verify(creditBureauPort).getCreditScore(finCode);
        verify(metricsPort, never()).incrementLoanRejected();
    }
}
