package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.port.out.CoreBankingPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.RepaymentScheduleService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidKafkaEventException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.client.dto.DisbursementRequest;
import az.yelobank.loan.infrastructure.client.dto.DisbursementResponse;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class DisbursementConsumer {

    private static final Duration PROCESSING_TIMEOUT = Duration.ofSeconds(60);

    private final CoreBankingPort coreBankingPort;
    private final LoanRepositoryPort loanRepositoryPort;
    private final NotificationPort notificationPort;
    private final AuditLogService auditLogService;
    private final RepaymentScheduleService repaymentScheduleService;
    private final MetricsPort metricsPort;
    private final KafkaEventReader eventReader;
    private final TransactionalOperator transactionalOperator;

    @KafkaListener(
            topics = "loan-approvals",
            groupId = "disbursement-group",
            containerFactory = "kafkaListenerContainerFactory")
    public void consumeLoanApproval(ConsumerRecord<String, String> record) {
        JsonNode event = eventReader.readObject(record.value());
        eventReader.requireEventType(event, "LOAN_APPROVED");
        DisbursementEvent disbursementEvent = toDisbursementEvent(event, record);

        processDisbursement(disbursementEvent)
                .contextWrite(context -> context.put(
                        CorrelationIdFilter.CORRELATION_ID_KEY,
                        disbursementEvent.correlationId().toString()))
                .block(PROCESSING_TIMEOUT);
    }

    private Mono<Void> processDisbursement(DisbursementEvent event) {
        return loanRepositoryPort.findById(event.loanId())
                .switchIfEmpty(Mono.error(new LoanNotFoundException("Approval event references a missing loan")))
                .flatMap(loan -> {
                    if (loan.getStatus() == LoanStatus.DISBURSED) {
                        return repaymentScheduleService.generateSchedule(loan.getId());
                    }
                    if (loan.getStatus() != LoanStatus.APPROVED) {
                        log.info("action=disbursement_event_skipped loanId={} status={} correlationId={}",
                                loan.getId(), loan.getStatus(), event.correlationId());
                        return Mono.empty();
                    }
                    return disburseApprovedLoan(loan, event);
                });
    }

    private Mono<Void> disburseApprovedLoan(Loan loan, DisbursementEvent event) {
        DisbursementRequest request = new DisbursementRequest(
                event.loanId(),
                event.customerId(),
                event.amount(),
                event.currency(),
                event.correlationId());

        return coreBankingPort.disburse(request)
                .flatMap(response -> handleDisbursementSuccess(loan.getId(), event, response));
    }

    private Mono<Void> handleDisbursementSuccess(
            UUID loanId,
            DisbursementEvent event,
            DisbursementResponse response) {
        return transactionalOperator.transactional(
                        loanRepositoryPort.findByIdForUpdate(loanId)
                                .switchIfEmpty(Mono.error(new LoanNotFoundException("Loan not found after disbursement")))
                                .flatMap(current -> {
                                    if (current.getStatus() != LoanStatus.APPROVED) {
                                        return Mono.just(current);
                                    }

                                    LoanStatus.APPROVED.requireTransitionTo(LoanStatus.DISBURSED);
                                    current.setStatus(LoanStatus.DISBURSED);
                                    return loanRepositoryPort.update(current)
                                            .flatMap(updated -> auditLogService.logStatusChange(
                                                            updated.getId(),
                                                            LoanStatus.APPROVED,
                                                            LoanStatus.DISBURSED,
                                                            "SYSTEM",
                                                            event.correlationId(),
                                                            "Disbursement successful. CBS transactionId: "
                                                                    + response.getTransactionId())
                                                    .thenReturn(updated));
                                }))
                .flatMap(updatedLoan -> {
                    if (updatedLoan.getStatus() == LoanStatus.ACTIVE) {
                        return Mono.empty();
                    }
                    return notificationPort.send(new NotificationRequest(
                                    updatedLoan.getCustomerId(),
                                    "LOAN_DISBURSED",
                                    "EMAIL",
                                    "Your loan has been disbursed."))
                            .doOnError(error -> log.warn(
                                    "action=notification_failed loanId={} correlationId={} errorType={}",
                                    updatedLoan.getId(),
                                    event.correlationId(),
                                    error.getClass().getSimpleName()))
                            .onErrorResume(error -> Mono.empty())
                            .then(repaymentScheduleService.generateSchedule(updatedLoan.getId()))
                            .doOnSuccess(ignored -> metricsPort.incrementDisbursementSuccess());
                });
    }

    private DisbursementEvent toDisbursementEvent(
            JsonNode event,
            ConsumerRecord<String, String> record) {
        BigDecimal amount;
        try {
            amount = new BigDecimal(event.required("amount").asText());
        } catch (Exception error) {
            throw new InvalidKafkaEventException("Approval event contains an invalid amount", error);
        }
        if (amount.signum() <= 0) {
            throw new InvalidKafkaEventException("Approval event amount must be positive");
        }

        return new DisbursementEvent(
                eventReader.requiredUuid(event, "loanId"),
                eventReader.requiredUuid(event, "customerId"),
                amount,
                eventReader.requiredText(event, "currency"),
                eventReader.correlationId(record, event));
    }

    private record DisbursementEvent(
            UUID loanId,
            UUID customerId,
            BigDecimal amount,
            String currency,
            UUID correlationId) {
    }
}
