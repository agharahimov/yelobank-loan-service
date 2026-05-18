package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.service.CreditScoringService;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Kafka consumer for Stage 2: Credit Scoring.
 * Consumes LoanApplicationReceived events and triggers credit scoring.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoanScoringConsumer {

    private final CreditScoringService creditScoringService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "loan-applications",
            groupId = "credit-scoring-group",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consumeLoanApplication(ConsumerRecord<String, String> record) {
        String message = record.value();
        String correlationId = extractCorrelationId(record);
        log.info("[Stage 2] Received LoanApplicationReceived event on topic loan-applications: {}", message);

        try {
            Map<String, Object> event = objectMapper.readValue(message, HashMap.class);
            String loanId = (String) event.get("loanId");
            String customerId = (String) event.get("customerId");

            log.info("[Stage 2] Parsed event -> loanId={}, customerId={}", loanId, customerId);

            // In production, fetch FIN code from customer profile service; allow event to carry it for now
            String finCode = (String) event.getOrDefault("finCode", "1234567");  // Placeholder if not provided in event

            log.info("[Stage 2] Triggering credit scoring for loanId={} using FIN code={}", loanId, finCode);

            creditScoringService.processCreditScoring(UUID.fromString(loanId), finCode)
                    .contextWrite(ctx -> ctx.put(CorrelationIdFilter.CORRELATION_ID_KEY, correlationId))
                    .doOnSuccess(loan -> log.info("[Stage 2] Credit scoring completed for loanId={} status={} score={}",
                            loan.getId(), loan.getStatus(), loan.getCreditScore()))
                    .doOnError(error -> log.error("[Stage 2] Failed to process credit scoring for loan: {}", loanId, error))
                    .subscribe();

        } catch (Exception e) {
            log.error("[Stage 2] Error processing LoanApplicationReceived event", e);
        }
    }

    private String extractCorrelationId(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(CorrelationIdFilter.CORRELATION_HEADER);
        if (header == null || header.value() == null) {
            return UUID.randomUUID().toString();
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}

