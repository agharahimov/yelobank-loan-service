package az.yelobank.loan.unit.messaging;

import az.yelobank.loan.application.port.out.CoreBankingPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.RepaymentScheduleService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.CoreBankingException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.messaging.consumer.DisbursementConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DisbursementConsumerTest {

    private CoreBankingPort coreBankingPort;
    private LoanRepositoryPort loanRepositoryPort;
    private AuditLogService auditLogService;
    private OutboxEventPort outboxEventPort;
    private MetricsPort metricsPort;
    private DisbursementConsumer consumer;
    private Loan loan;
    private UUID loanId;
    private UUID customerId;
    private UUID correlationId;

    @BeforeEach
    void setUp() {
        coreBankingPort = mock(CoreBankingPort.class);
        loanRepositoryPort = mock(LoanRepositoryPort.class);
        auditLogService = mock(AuditLogService.class);
        outboxEventPort = mock(OutboxEventPort.class);
        metricsPort = mock(MetricsPort.class);
        TransactionalOperator transactionalOperator = mock(TransactionalOperator.class);
        when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString()))
                .thenReturn(Mono.empty());
        when(outboxEventPort.append(anyString(), any(), any(), any()))
                .thenReturn(Mono.empty());

        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        correlationId = UUID.randomUUID();
        loan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(new BigDecimal("1000.00"))
                .termMonths(12)
                .status(LoanStatus.APPROVED)
                .correlationId(correlationId)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        when(loanRepositoryPort.findById(loanId)).thenReturn(Mono.just(loan));
        when(loanRepositoryPort.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepositoryPort.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        consumer = new DisbursementConsumer(
                coreBankingPort,
                loanRepositoryPort,
                outboxEventPort,
                auditLogService,
                mock(RepaymentScheduleService.class),
                metricsPort,
                new KafkaEventReader(new ObjectMapper()),
                transactionalOperator);
    }

    @Test
    void marksTemporaryCoreBankingFailureForStaffRecovery() {
        when(coreBankingPort.disburse(any()))
                .thenReturn(Mono.error(new CoreBankingException("temporary unavailable")));

        consumer.consumeLoanApproval(approvalRecord());

        verify(loanRepositoryPort).update(loan);
        verify(metricsPort).incrementDisbursementFailure();
        verify(auditLogService).logStatusChange(
                eq(loanId),
                eq(LoanStatus.APPROVED),
                eq(LoanStatus.DISBURSED_FAILED),
                eq("SYSTEM"),
                eq(correlationId),
                anyString());
        org.junit.jupiter.api.Assertions.assertEquals(LoanStatus.DISBURSED_FAILED, loan.getStatus());
    }

    @Test
    void queuesIdempotentNotificationWithoutChangingActiveLoanState() {
        loan.setStatus(LoanStatus.ACTIVE);

        consumer.consumeLoanApproval(approvalRecord());

        verify(coreBankingPort, never()).disburse(any());
        verify(loanRepositoryPort, never()).update(any(Loan.class));
        verify(outboxEventPort).append(
                eq("LOAN_NOTIFICATION_REQUESTED"),
                eq(loanId),
                eq(correlationId),
                any());
        org.junit.jupiter.api.Assertions.assertEquals(LoanStatus.ACTIVE, loan.getStatus());
    }

    private ConsumerRecord<String, String> approvalRecord() {
        String payload = """
                {
                  "eventType": "LOAN_APPROVED",
                  "loanId": "%s",
                  "customerId": "%s",
                  "amount": "1000.00",
                  "currency": "AZN",
                  "correlationId": "%s"
                }
                """.formatted(loanId, customerId, correlationId);
        return new ConsumerRecord<>("loan-approvals", 0, 0, loanId.toString(), payload);
    }
}
