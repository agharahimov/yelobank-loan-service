package az.yelobank.loan.application.port.out;

import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

public interface OutboxEventPort {

    Mono<Void> append(String eventType, UUID aggregateId, UUID correlationId, Map<String, Object> details);
}
