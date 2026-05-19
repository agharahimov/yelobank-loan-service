package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.port.out.CoreBankingPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.RepaymentScheduleService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.client.dto.DisbursementRequest;
import az.yelobank.loan.infrastructure.client.dto.DisbursementResponse;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class DisbursementConsumer {

    private final ObjectMapper objectMapper;
    private final LoanRepositoryPort loanRepositoryPort;
    private final CoreBankingPort coreBankingPort;
    private final NotificationPort notificationPort;
    private final AuditLogService auditLogService;
    private final RepaymentScheduleService repaymentScheduleService;
    private final MetricsPort metricsPort;

    @KafkaListener(
            topics = "loan-approvals",
            groupId = "disbursement-group",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consumeLoanApproval(ConsumerRecord<String, String> record) {
        String message = record.value();
        String headerCorrelationId = extractCorrelationId(record);
        log.info("action=kafka_event_received topic=loan-approvals eventType=LOAN_APPROVED correlationId={}", headerCorrelationId);

        try {
            Map<String, Object> event = objectMapper.readValue(message, new TypeReference<HashMap<String, Object>>() {});
            DisbursementEvent disbursementEvent = toDisbursementEvent(event);

            processDisbursement(disbursementEvent)
                    .contextWrite(ctx -> ctx.put(CorrelationIdFilter.CORRELATION_ID_KEY, headerCorrelationId))
                    .doOnError(error -> log.error("action=disbursement_consumer_failed loanId={} correlationId={} errorType={}",
                            disbursementEvent.loanId(), disbursementEvent.correlationId(), error.getClass().getSimpleName(), error))
                    .onErrorResume(error -> Mono.empty())
                    .subscribe();
        } catch (Exception ex) {
            log.error("[Stage 8] Error parsing LOAN_APPROVED event", ex);
        }
    }

    private Mono<Void> processDisbursement(DisbursementEvent event) {
        return loanRepositoryPort.findById(event.loanId())
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("action=loan_not_found loanId={} correlationId={}", event.loanId(), event.correlationId());
                    return Mono.empty();
                }))
                .flatMap(loan -> {
                    if (loan.getStatus() != LoanStatus.APPROVED) {
                        log.warn("action=skip_disbursement loanId={} currentStatus={} correlationId={}",
                                loan.getId(), loan.getStatus(), event.correlationId());
                        return Mono.empty();
                    }
                    return disburseApprovedLoan(loan, event);
                })
                .then();
    }

    private Mono<Void> disburseApprovedLoan(Loan loan, DisbursementEvent event) {
        DisbursementRequest request = new DisbursementRequest(
                event.loanId(),
                event.customerId(),
                event.amount(),
                "AZN",
                loan.getCorrelationId() // Use correlationId as idempotency key for safe retry
        );

        return coreBankingPort.disburse(request)
                .flatMap(response -> handleDisbursementSuccess(loan, event, response))
                .onErrorResume(error -> handleDisbursementFailure(loan, event, error));
    }

    private Mono<Void> handleDisbursementSuccess(Loan loan, DisbursementEvent event, DisbursementResponse response) {
        loan.setStatus(LoanStatus.DISBURSED);
        return loanRepositoryPort.update(loan)
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                        updatedLoan.getId(),
                        LoanStatus.APPROVED,
                        LoanStatus.DISBURSED,
                        "SYSTEM",
                        event.correlationId(),
                        "Disbursement successful. CBS transactionId: " + response.getTransactionId()
                ).thenReturn(updatedLoan))
                .flatMap(updatedLoan -> notificationPort.send(new NotificationRequest(
                                updatedLoan.getCustomerId(),
                                "LOAN_DISBURSED",
                                "EMAIL",
                                "Your loan has been disbursed."
                        ))
                        .onErrorResume(error -> {
                            log.error("action=notification_failed loanId={} correlationId={} error={}",
                                    updatedLoan.getId(), event.correlationId(), error.getMessage());
                            return Mono.empty();
                        })
                        .thenReturn(updatedLoan))
                .doOnNext(updatedLoan -> metricsPort.incrementDisbursementSuccess())
                .flatMap(updatedLoan -> repaymentScheduleService.generateSchedule(updatedLoan.getId()))
                .then();
    }

    private Mono<Void> handleDisbursementFailure(Loan loan, DisbursementEvent event, Throwable error) {
        String reason = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
        log.error("action=disbursement_failed loanId={} correlationId={} reason={}",
                loan.getId(), event.correlationId(), reason, error);

        loan.setStatus(LoanStatus.DISBURSED_FAILED);
        return loanRepositoryPort.update(loan)
                .doOnSuccess(updatedLoan -> metricsPort.incrementDisbursementFailure())
                .flatMap(updatedLoan -> auditLogService.logStatusChange(
                        updatedLoan.getId(),
                        LoanStatus.APPROVED,
                        LoanStatus.DISBURSED_FAILED,
                        "SYSTEM",
                        event.correlationId(),
                        "Disbursement FAILED: " + reason + ". Manual intervention required."
                ))
                .then();
    }

    private DisbursementEvent toDisbursementEvent(Map<String, Object> event) {
        return new DisbursementEvent(
                UUID.fromString((String) event.get("loanId")),
                UUID.fromString((String) event.get("customerId")),
                toBigDecimal(event.get("amount")),
                event.getOrDefault("currency", "AZN").toString(),
                UUID.fromString((String) event.get("correlationId"))
        );
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return new BigDecimal(value.toString());
    }

    private String extractCorrelationId(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(CorrelationIdFilter.CORRELATION_HEADER);
        if (header == null || header.value() == null) {
            return UUID.randomUUID().toString();
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private record DisbursementEvent(UUID loanId, UUID customerId, BigDecimal amount, String currency, UUID correlationId) {
    }
}
