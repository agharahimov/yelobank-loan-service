package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
public class NotificationWebClient implements NotificationPort {

    @Override
    public Mono<Void> send(NotificationRequest request) {
        log.info("Notification stub sent: customerId={} type={} channel={} message={}",
                request.getCustomerId(), request.getType(), request.getChannel(), request.getMessage());
        return Mono.empty();
    }
}
