package az.yelobank.loan.application.port.out;

import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import reactor.core.publisher.Mono;

public interface NotificationPort {

    Mono<Void> send(NotificationRequest request);
}
