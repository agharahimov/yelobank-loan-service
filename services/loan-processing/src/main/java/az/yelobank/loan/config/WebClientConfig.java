package az.yelobank.loan.config;

import az.yelobank.loan.infrastructure.web.CorrelationIdFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Configuration
public class WebClientConfig {

    @Bean("creditBureauWebClientInstance")
    public WebClient creditBureauWebClientInstance(@Value("${mock.credit-bureau.url:http://localhost:8082}") String creditBureauUrl) {
        return WebClient.builder()
                .baseUrl(creditBureauUrl)
                .filter(correlationIdFilter())
                .build();
    }

    @Bean("kycServiceWebClientInstance")
    public WebClient kycServiceWebClientInstance(@Value("${kyc.service.url:http://localhost:8084}") String kycServiceUrl) {
        return WebClient.builder()
                .baseUrl(kycServiceUrl)
                .filter(correlationIdFilter())
                .build();
    }

    @Bean
    public WebClient.Builder webClientBuilder() {
        return WebClient.builder()
                .filter(correlationIdFilter());
    }

    private ExchangeFilterFunction correlationIdFilter() {
        return ExchangeFilterFunction.ofRequestProcessor(request ->
                Mono.deferContextual(ctx -> {
                    String correlationId = ctx.getOrDefault(
                            CorrelationIdFilter.CORRELATION_ID_KEY,
                            UUID.randomUUID().toString()
                    );
                    return Mono.just(ClientRequest.from(request)
                            .header(CorrelationIdFilter.CORRELATION_HEADER, correlationId)
                            .build());
                })
        );
    }
}

