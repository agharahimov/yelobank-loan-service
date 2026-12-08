package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.CreditBureauPort;
import az.yelobank.loan.application.port.out.CustomerProfilePort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.CreditScoringService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.CreditScoringUnavailableException;
import az.yelobank.loan.domain.exception.TransientCreditBureauException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreditScoringServiceTest {

    @Test
    void shouldDeserializeMockCreditBureauCamelCaseResponse() throws Exception {
        CreditScoreResponse response = new ObjectMapper().readValue(
                "{\"finCode\":\"ABC12345\",\"score\":750,\"riskLevel\":\"LOW\"}",
                CreditScoreResponse.class
        );

        assertEquals("ABC12345", response.getFinCode());
        assertEquals(750, response.getScore());
        assertEquals("LOW", response.getRiskLevel());
    }

    @Mock
    private CreditBureauPort creditBureauPort;

    @Mock
    private CustomerProfilePort customerProfilePort;

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private OutboxEventPort outboxEventPort;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private MetricsPort metricsPort;

    @Mock
    private TransactionalOperator transactionalOperator;

    @InjectMocks
    private CreditScoringService creditScoringService;

    private Loan pendingLoan;
    private UUID loanId;
    private UUID customerId;
    private String finCode;

    @BeforeEach
    void setUp() {
        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        finCode = "ABC12345";

        pendingLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .purpose("Personal loan")
                .status(LoanStatus.PENDING)
                .version(0L)
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        lenient().when(customerProfilePort.findFinCodeById(customerId)).thenReturn(Mono.just(finCode));
        lenient().when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(pendingLoan));
        lenient().when(loanRepository.update(any(Loan.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(outboxEventPort.append(anyString(), any(), any(), anyMap())).thenReturn(Mono.empty());
        lenient().when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString()))
                .thenReturn(Mono.empty());
        lenient().when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void shouldResolvePersistedIdentityAndScoreSuccessfully() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(new CreditScoreResponse(finCode, 720, "LOW")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 720)
                .verifyComplete();

        verify(customerProfilePort).findFinCodeById(customerId);
        verify(creditBureauPort).getCreditScore(finCode);
        verify(metricsPort).incrementCreditScoreRequests();
        verify(metricsPort).incrementCreditScoreSuccess();
        verify(metricsPort, never()).incrementCreditScoreFailed();
        verify(outboxEventPort).append(
                eq("LOAN_SCORING_COMPLETED"), eq(loanId), eq(pendingLoan.getCorrelationId()), anyMap());
        verify(metricsPort, never()).incrementLoanRejected();
    }

    @Test
    void shouldRejectLoanWhenScoreIsBelowThreshold() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(new CreditScoreResponse(finCode, 450, "HIGH")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.REJECTED && loan.getCreditScore() == 450)
                .verifyComplete();

        verify(metricsPort).incrementLoanRejected();
        verify(outboxEventPort).append(
                eq("LOAN_SCORING_COMPLETED"), eq(loanId), eq(pendingLoan.getCorrelationId()), anyMap());
    }

    @Test
    void shouldKeepLegitimateBorderlineScoreEligible() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(new CreditScoreResponse(finCode, 500, "MEDIUM")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORED && loan.getCreditScore() == 500)
                .verifyComplete();
    }

    @Test
    void shouldMarkScoringFailedWhenBureauIsUnavailableWithoutPublishingScore() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode))
                .thenReturn(Mono.error(new CreditScoringUnavailableException("unavailable")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORING_FAILED && loan.getCreditScore() == null)
                .verifyComplete();

        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
        verify(metricsPort).incrementCreditScoreFailed();
        verify(auditLogService).logStatusChange(
                loanId, LoanStatus.PENDING, LoanStatus.SCORING_FAILED, "SYSTEM",
                pendingLoan.getCorrelationId(), "Credit scoring could not be completed");
    }

    @Test
    void shouldPropagateTransientBureauFailureForKafkaRetry() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode))
                .thenReturn(Mono.error(new TransientCreditBureauException("temporarily unavailable", null)));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectError(TransientCreditBureauException.class)
                .verify(Duration.ofSeconds(5));

        assertEquals(LoanStatus.PENDING, pendingLoan.getStatus());
        verify(loanRepository, never()).update(any(Loan.class));
        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void shouldIgnoreDuplicateScoringForAlreadyProcessedLoan() {
        pendingLoan.setStatus(LoanStatus.OFFER_GENERATED);
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.OFFER_GENERATED)
                .verifyComplete();

        verify(creditBureauPort, never()).getCreditScore(anyString());
        verify(loanRepository, never()).findByIdForUpdate(any());
        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void shouldMarkScoringFailedWhenBureauReturnsInvalidScoreOrCustomer() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode))
                .thenReturn(Mono.just(new CreditScoreResponse("OTHER123", 1001, "LOW")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORING_FAILED)
                .verifyComplete();

        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void shouldMarkScoringFailedWhenCustomerIdentityIsMissing() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(customerProfilePort.findFinCodeById(customerId)).thenReturn(Mono.empty());

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectNextMatches(loan -> loan.getStatus() == LoanStatus.SCORING_FAILED)
                .verifyComplete();

        verify(creditBureauPort, never()).getCreditScore(anyString());
        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void shouldCompleteEmptyWhenLoanDoesNotExist() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.empty());

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .verifyComplete();

        verify(customerProfilePort, never()).findFinCodeById(any());
    }

    @Test
    void shouldPropagateLoanPersistenceFailure() {
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));
        when(creditBureauPort.getCreditScore(finCode)).thenReturn(Mono.just(new CreditScoreResponse(finCode, 720, "LOW")));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.error(new IllegalStateException("database failure")));

        StepVerifier.create(creditScoringService.processCreditScoring(loanId))
                .expectError(IllegalStateException.class)
                .verify(Duration.ofSeconds(5));

        verify(auditLogService, never()).logStatusChange(any(), eq(LoanStatus.PENDING), any(), anyString(), any(), anyString());
    }
}
