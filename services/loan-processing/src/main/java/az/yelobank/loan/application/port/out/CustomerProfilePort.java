package az.yelobank.loan.application.port.out;

import reactor.core.publisher.Mono;

import java.util.UUID;

public interface CustomerProfilePort {

    Mono<String> findFinCodeById(UUID customerId);
}
