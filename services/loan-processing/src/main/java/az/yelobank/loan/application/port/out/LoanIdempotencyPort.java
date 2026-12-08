package az.yelobank.loan.application.port.out;

import az.yelobank.loan.domain.model.LoanIdempotencyRecord;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface LoanIdempotencyPort {

    Mono<LoanIdempotencyRecord> findByCustomerIdAndKey(UUID customerId, UUID idempotencyKey);

    Mono<Void> save(LoanIdempotencyRecord record);
}
