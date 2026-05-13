package az.yelobank.mock.corebanking.controller;

import az.yelobank.mock.corebanking.dto.BalanceResponse;
import az.yelobank.mock.corebanking.dto.DisbursementRequest;
import az.yelobank.mock.corebanking.dto.DisbursementResponse;
import az.yelobank.mock.corebanking.dto.FailureResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@RestController
public class CoreBankingController {

    private final boolean fail;
    private final long delayMs;

    public CoreBankingController(
            @Value("${mock.cbs.fail:${MOCK_CBS_FAIL:false}}") boolean fail,
            @Value("${mock.delay-ms:${MOCK_DELAY_MS:300}}") long delayMs) {
        this.fail = fail;
        this.delayMs = delayMs;
    }

    @PostMapping("/disburse")
    public Mono<ResponseEntity<?>> disburse(@RequestBody DisbursementRequest request) {
        return Mono.delay(Duration.ofMillis(delayMs))
                .map(ignored -> {
                    if (fail) {
                        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                                .body(new FailureResponse("FAILED", "Simulated CBS failure"));
                    }

                    DisbursementResponse response = new DisbursementResponse(
                            UUID.randomUUID(),
                            "SUCCESS",
                            Instant.now().toString()
                    );
                    return ResponseEntity.ok(response);
                });
    }

    @GetMapping("/account/{customerId}/balance")
    public Mono<BalanceResponse> getBalance(@PathVariable UUID customerId) {
        return Mono.just(new BalanceResponse(customerId, new BigDecimal("12500.00"), "AZN"));
    }
}
