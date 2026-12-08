package az.yelobank.loan.infrastructure.client;

import az.yelobank.loan.application.port.out.NotificationPort;
import az.yelobank.loan.infrastructure.client.dto.NotificationRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
public class NotificationWebClient implements NotificationPort {

    private final WebClient webClient;

    public NotificationWebClient(
            WebClient.Builder webClientBuilder,
            @Value("${notification.service.url:http://localhost:8085}") String notificationServiceUrl) {
        this.webClient = webClientBuilder.baseUrl(notificationServiceUrl).build();
    }

    @Override
    public Mono<Void> send(NotificationRequest request) {
        return webClient.post()
                .uri("/notifications")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(Void.class)
                .timeout(Duration.ofSeconds(2))
                .retryWhen(Retry.backoff(2, Duration.ofMillis(100))
                        .maxBackoff(Duration.ofMillis(500))
                        .filter(error -> error instanceof WebClientRequestException
                                || error instanceof TimeoutException
                                || error instanceof WebClientResponseException response
                                && response.getStatusCode().is5xxServerError()))
                .doOnSuccess(ignored -> log.info(
                        "action=notification_delivered type={} channel={}",
                        request.getType(),
                        request.getChannel()));
    }
}
