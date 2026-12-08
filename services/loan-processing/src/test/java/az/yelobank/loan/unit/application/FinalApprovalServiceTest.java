package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.FinalApprovalService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import az.yelobank.loan.infrastructure.persistence.repository.LoanR2dbcRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FinalApprovalServiceTest {

    @Mock
    private LoanR2dbcRepository loanRepository;

    @Mock
    private OutboxEventPort outboxEventPort;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private TransactionalOperator transactionalOperator;

    @Mock
    private MetricsPort metricsPort;

    private FinalApprovalService finalApprovalService;
    private UUID loanId;
    private UUID customerId;
    private UUID correlationId;
    private LoanEntity loan;

    @BeforeEach
    void setUp() {
        when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(loanRepository.save(any(LoanEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(outboxEventPort.append(anyString(), any(), any(), anyMap()))
                .thenReturn(Mono.empty());
        lenient().when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString()))
                .thenReturn(Mono.empty());
        lenient().doNothing().when(metricsPort).incrementLoanApproved();

        finalApprovalService = new FinalApprovalService(
                loanRepository,
                outboxEventPort,
                auditLogService,
                transactionalOperator,
                metricsPort);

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
    void shouldApproveLoanAndRecordApprovalEventInOneTransaction() {
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(loan));

        StepVerifier.create(finalApprovalService.approve(loanId)).verifyComplete();

        assertEquals(LoanStatus.APPROVED.name(), loan.getStatus());
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanRepository).save(loan);
        verify(outboxEventPort).append(
                eq("LOAN_APPROVED"),
                eq(loanId),
                eq(correlationId),
                argThat(details -> details.get("loanId").equals(loanId.toString())
                        && details.get("customerId").equals(customerId.toString())
                        && details.get("amount").equals(loan.getAmount())
                        && details.get("currency").equals("AZN")));
        verify(auditLogService).logStatusChange(
                loanId,
                LoanStatus.DOCUMENTS_SIGNED,
                LoanStatus.APPROVED,
                "SYSTEM",
                correlationId,
                "Final approval completed, outbox entry created");
        verify(transactionalOperator).transactional(any(Mono.class));
        verify(metricsPort).incrementLoanApproved();
    }

    @Test
    void shouldRejectApprovalForNonExistentLoan() {
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.empty());

        StepVerifier.create(finalApprovalService.approve(loanId))
                .expectError(LoanNotFoundException.class)
                .verify();

        verify(loanRepository, never()).save(any());
        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
        verify(metricsPort, never()).incrementLoanApproved();
    }

    @Test
    void shouldRejectApprovalForInvalidState() {
        loan.setStatus(LoanStatus.KYC_PASSED.name());
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));

        StepVerifier.create(finalApprovalService.approve(loanId))
                .expectError(InvalidLoanStateException.class)
                .verify();

        verify(loanRepository, never()).save(any());
        verify(outboxEventPort, never()).append(anyString(), any(), any(), anyMap());
        verify(metricsPort, never()).incrementLoanApproved();
    }
}
