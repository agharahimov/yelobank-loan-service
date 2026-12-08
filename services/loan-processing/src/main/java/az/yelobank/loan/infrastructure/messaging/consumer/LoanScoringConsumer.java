package az.yelobank.loan.infrastructure.messaging.consumer;

import az.yelobank.loan.application.service.CreditScoringService;
import az.yelobank.loan.domain.exception.InvalidKafkaEventException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.messaging.KafkaEventReader;
import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class LoanScoringConsumer {

    private static final Duration PROCESSING_TIMEOUT = Duration.ofSeconds(45);

    private final CreditScoringService creditScoringService;
    private final KafkaEventReader eventReader;

    @KafkaListener(
            topics = "loan-applications",
            groupId = "credit-scoring-group",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consumeLoanApplication(ConsumerRecord<String, String> record) {
        JsonNode event = eventReader.readObject(record.value());
        eventReader.requireEventType(event, "LOAN_APPLICATION_RECEIVED");
        UUID loanId = eventReader.requiredUuid(event, "loanId");
        UUID correlationId = eventReader.correlationId(record, event);

        Loan result = creditScoringService.processCreditScoring(loanId)
                .contextWrite(context -> context.put(CorrelationIdFilter.CORRELATION_ID_KEY, correlationId.toString()))
                .block(PROCESSING_TIMEOUT);
        if (result == null) {
            throw new InvalidKafkaEventException("Loan application event references a missing loan");
        }

        log.info("action=loan_scoring_event_processed loanId={} status={} correlationId={}",
                result.getId(), result.getStatus(), correlationId);
    }
}
