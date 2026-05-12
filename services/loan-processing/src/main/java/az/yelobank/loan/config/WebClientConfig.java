package az.yelobank.loan.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class WebClientConfig {

    @Bean("creditBureauWebClientInstance")
    public WebClient creditBureauWebClientInstance(@Value("${mock.credit-bureau.url:http://localhost:8082}") String creditBureauUrl) {
        return WebClient.builder()
                .baseUrl(creditBureauUrl)
                .build();
    }

    @Bean("kycServiceWebClientInstance")
    public WebClient kycServiceWebClientInstance(@Value("${kyc.service.url:http://localhost:8084}") String kycServiceUrl) {
        return WebClient.builder()
                .baseUrl(kycServiceUrl)
                .build();
    }
}

