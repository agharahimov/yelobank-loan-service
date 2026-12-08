package az.yelobank.loan.reactive;

import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reactive stream tests using StepVerifier.
 * Tests Mono/Flux streams, backpressure, error handling.
 */
class LoanFlowStepVerifierTest {

    @Test
    void shouldEmitLoanStatusesInSequence() {
        // Given
        Flux<LoanStatus> statusFlow = Flux.just(
                LoanStatus.PENDING,
                LoanStatus.SCORED,
                LoanStatus.OFFER_GENERATED,
                LoanStatus.OFFER_ACCEPTED,
                LoanStatus.KYC_PASSED,
                LoanStatus.DOCUMENTS_SIGNED,
                LoanStatus.APPROVED,
                LoanStatus.DISBURSED,
                LoanStatus.ACTIVE
        );

        // When & Then
        StepVerifier.create(statusFlow)
                .expectNext(LoanStatus.PENDING)
                .expectNext(LoanStatus.SCORED)
                .expectNext(LoanStatus.OFFER_GENERATED)
                .expectNext(LoanStatus.OFFER_ACCEPTED)
                .expectNext(LoanStatus.KYC_PASSED)
                .expectNext(LoanStatus.DOCUMENTS_SIGNED)
                .expectNext(LoanStatus.APPROVED)
                .expectNext(LoanStatus.DISBURSED)
                .expectNext(LoanStatus.ACTIVE)
                .verifyComplete();
    }

    @Test
    void shouldHandleMonoErrorWithOnErrorResume() {
        // Given
        Mono<Loan> errorMono = Mono.<Loan>error(new RuntimeException("Database error"))
                .onErrorResume(error -> Mono.empty());

        // When & Then
        StepVerifier.create(errorMono)
                .verifyComplete();
    }

    @Test
    void shouldHandleMonoErrorWithOnErrorReturn() {
        // Given
        Mono<String> errorMono = Mono.<String>error(new RuntimeException("Service unavailable"))
                .onErrorReturn("fallback value");

        // When & Then
        StepVerifier.create(errorMono)
                .expectNext("fallback value")
                .verifyComplete();
    }

    @Test
    void shouldPropagateErrorInFluxChain() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5)
                .map(i -> {
                    if (i == 3) {
                        throw new RuntimeException("Error at 3");
                    }
                    return i * 2;
                });

        // When & Then
        StepVerifier.create(numbers)
                .expectNext(2)
                .expectNext(4)
                .expectError(RuntimeException.class)
                .verify();
    }

    @Test
    void shouldHandleBackpressureWithLimitRate() {
        // Given
        Flux<Long> fastPublisher = Flux.interval(Duration.ofMillis(10))
                .limitRate(5);

        // When & Then
        StepVerifier.create(fastPublisher.take(10))
                .expectNextCount(10)
                .verifyComplete();
    }

    @Test
    void shouldFilterFluxElements() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
                .filter(i -> i % 2 == 0);

        // When & Then
        StepVerifier.create(numbers)
                .expectNext(2)
                .expectNext(4)
                .expectNext(6)
                .expectNext(8)
                .expectNext(10)
                .verifyComplete();
    }

    @Test
    void shouldTransformMonoWithFlatMap() {
        // Given
        Mono<Loan> loanMono = Mono.just(Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build());

        Mono<String> statusMono = loanMono.flatMap(loan -> Mono.just(loan.getStatus().name()));

        // When & Then
        StepVerifier.create(statusMono)
                .expectNext("PENDING")
                .verifyComplete();
    }

    @Test
    void shouldZipTwoMonos() {
        // Given
        Mono<String> mono1 = Mono.just("Hello");
        Mono<String> mono2 = Mono.just("World");

        Mono<String> zipped = Mono.zip(mono1, mono2, (s1, s2) -> s1 + " " + s2);

        // When & Then
        StepVerifier.create(zipped)
                .expectNext("Hello World")
                .verifyComplete();
    }

    @Test
    void shouldHandleTimeout() {
        // Given
        Mono<String> slowMono = Mono.just("delayed")
                .delayElement(Duration.ofMillis(1000))
                .timeout(Duration.ofMillis(100));

        // When & Then
        StepVerifier.create(slowMono)
                .expectError(java.util.concurrent.TimeoutException.class)
                .verify();
    }

    @Test
    void shouldRetryOnError() {
        // Given
        AtomicInteger counter = new AtomicInteger(0);
        Mono<String> retryMono = Mono.fromCallable(() -> {
            if (counter.incrementAndGet() < 3) {
                throw new RuntimeException("Temporary error");
            }
            return "success";
        })
                .retry(3);

        // When & Then
        StepVerifier.create(retryMono)
                .expectNext("success")
                .verifyComplete();
    }

    @Test
    void shouldCollectFluxToList() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5);

        // When
        Mono<List<Integer>> listMono = numbers.collectList();

        // Then
        StepVerifier.create(listMono)
                .expectNextMatches(list -> list.size() == 5 && list.equals(java.util.Arrays.asList(1, 2, 3, 4, 5)))
                .verifyComplete();
    }

    @Test
    void shouldUseSwitchIfEmpty() {
        // Given
        Mono<String> emptyMono = Mono.empty();
        Mono<String> fallbackMono = Mono.just("fallback");

        // When
        Mono<String> result = emptyMono.switchIfEmpty(fallbackMono);

        // Then
        StepVerifier.create(result)
                .expectNext("fallback")
                .verifyComplete();
    }

    @Test
    void shouldUseDefaultIfEmpty() {
        // Given
        Mono<String> emptyMono = Mono.empty();

        // When
        Mono<String> result = emptyMono.defaultIfEmpty("default");

        // Then
        StepVerifier.create(result)
                .expectNext("default")
                .verifyComplete();
    }

    @Test
    void shouldConcatenateMonos() {
        // Given
        Mono<String> mono1 = Mono.just("A");
        Mono<String> mono2 = Mono.just("B");
        Mono<String> mono3 = Mono.just("C");

        // When
        Flux<String> concatenated = Flux.concat(mono1, mono2, mono3);

        // Then
        StepVerifier.create(concatenated)
                .expectNext("A")
                .expectNext("B")
                .expectNext("C")
                .verifyComplete();
    }

    @Test
    void shouldMergeFluxes() {
        // Given
        Flux<String> flux1 = Flux.just("A", "B").delayElements(Duration.ofMillis(10));
        Flux<String> flux2 = Flux.just("C", "D").delayElements(Duration.ofMillis(5));

        // When
        Flux<String> merged = Flux.merge(flux1, flux2);

        // Then
        StepVerifier.create(merged)
                .expectNextCount(4)
                .verifyComplete();
    }

    @Test
    void shouldDoOnSuccess() {
        // Given
        AtomicInteger successCounter = new AtomicInteger(0);
        Mono<String> mono = Mono.just("success")
                .doOnSuccess(value -> successCounter.incrementAndGet());

        // When & Then
        StepVerifier.create(mono)
                .expectNext("success")
                .verifyComplete();

        assertEquals(1, successCounter.get());
    }

    @Test
    void shouldDoOnError() {
        // Given
        AtomicInteger errorCounter = new AtomicInteger(0);
        Mono<String> mono = Mono.<String>error(new RuntimeException("error"))
                .doOnError(error -> errorCounter.incrementAndGet());

        // When & Then
        StepVerifier.create(mono)
                .expectError(RuntimeException.class)
                .verify();

        assertEquals(1, errorCounter.get());
    }

    @Test
    void shouldUseThenCompose() {
        // Given
        Mono<String> mono1 = Mono.just("first");
        Mono<String> mono2 = Mono.just("second");

        // When
        Mono<String> composed = mono1.then(mono2);

        // Then
        StepVerifier.create(composed)
                .expectNext("second")
                .verifyComplete();
    }

    @Test
    void shouldHandleNullSafety() {
        // Given
        Mono<String> nullMono = Mono.justOrEmpty(null);

        // When & Then
        StepVerifier.create(nullMono)
                .verifyComplete();
    }

    @Test
    void shouldUseMapOnFlux() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5);

        // When
        Flux<Integer> squared = numbers.map(i -> i * i);

        // Then
        StepVerifier.create(squared)
                .expectNext(1)
                .expectNext(4)
                .expectNext(9)
                .expectNext(16)
                .expectNext(25)
                .verifyComplete();
    }

    @Test
    void shouldUseFlatMapMany() {
        // Given
        Mono<List<Integer>> listMono = Mono.just(java.util.Arrays.asList(1, 2, 3));

        // When
        Flux<Integer> flux = listMono.flatMapMany(Flux::fromIterable);

        // Then
        StepVerifier.create(flux)
                .expectNext(1)
                .expectNext(2)
                .expectNext(3)
                .verifyComplete();
    }

    @Test
    void shouldHandleDelayElements() {
        // Given
        Flux<Long> delayed = Flux.interval(Duration.ofMillis(50)).take(3);

        // When & Then
        StepVerifier.create(delayed)
                .expectNext(0L)
                .expectNext(1L)
                .expectNext(2L)
                .verifyComplete();
    }

    @Test
    void shouldUseDistinct() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 2, 3, 3, 3, 4, 5, 5);

        // When
        Flux<Integer> distinct = numbers.distinct();

        // Then
        StepVerifier.create(distinct)
                .expectNext(1)
                .expectNext(2)
                .expectNext(3)
                .expectNext(4)
                .expectNext(5)
                .verifyComplete();
    }

    @Test
    void shouldUseTake() {
        // Given
        Flux<Integer> numbers = Flux.range(1, 100);

        // When
        Flux<Integer> taken = numbers.take(5);

        // Then
        StepVerifier.create(taken)
                .expectNext(1)
                .expectNext(2)
                .expectNext(3)
                .expectNext(4)
                .expectNext(5)
                .verifyComplete();
    }

    @Test
    void shouldUseSkip() {
        // Given
        Flux<Integer> numbers = Flux.range(1, 10);

        // When
        Flux<Integer> skipped = numbers.skip(5);

        // Then
        StepVerifier.create(skipped)
                .expectNext(6)
                .expectNext(7)
                .expectNext(8)
                .expectNext(9)
                .expectNext(10)
                .verifyComplete();
    }

    @Test
    void shouldUseScan() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5);

        // When
        Flux<Integer> scanned = numbers.scan((acc, val) -> acc + val);

        // Then
        StepVerifier.create(scanned)
                .expectNext(1)
                .expectNext(3)
                .expectNext(6)
                .expectNext(10)
                .expectNext(15)
                .verifyComplete();
    }

    @Test
    void shouldUseReduce() {
        // Given
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5);

        // When
        Mono<Integer> sum = numbers.reduce(0, (acc, val) -> acc + val);

        // Then
        StepVerifier.create(sum)
                .expectNext(15)
                .verifyComplete();
    }

    @Test
    void shouldHandleMultipleErrorsWithOnErrorContinue() {
        // Given
        AtomicInteger handledErrors = new AtomicInteger();
        Flux<Integer> numbers = Flux.just(1, 2, 3, 4, 5)
                .map(i -> {
                    if (i == 3 || i == 5) {
                        throw new RuntimeException("Error at " + i);
                    }
                    return i * 2;
                })
                .onErrorContinue((error, value) -> handledErrors.incrementAndGet());

        // When & Then
        StepVerifier.create(numbers)
                .expectNext(2)
                .expectNext(4)
                .expectNext(8)
                .verifyComplete();
        assertEquals(2, handledErrors.get());
    }

    @Test
    void shouldSimulateKycDeterministicScenarios() {
        // Given - Simulate FIN-prefix based KYC outcomes
        Flux<String> finCodes = Flux.just("7712345", "3312345", "9912345", "7799999", "3399999");
        
        // When - 77 prefix = PASS, 33 prefix = FAIL, others = based on scenario
        Flux<Boolean> kycResults = finCodes.map(fin -> fin.startsWith("77") || (!fin.startsWith("33")));
        
        // Then
        StepVerifier.create(kycResults)
                .expectNext(true)  // 7712345 = PASS
                .expectNext(false) // 3312345 = FAIL
                .expectNext(true)  // 9912345 = PASS (scenario default)
                .expectNext(true)  // 7799999 = PASS
                .expectNext(false) // 3399999 = FAIL
                .verifyComplete();
    }

    @Test
    void shouldSimulateCreditScoreRanges() {
        // Given - Simulate credit bureau score ranges
        Flux<Integer> scores = Flux.just(300, 450, 600, 750, 850);
        
        // When - Determine risk levels
        Flux<String> riskLevels = scores.map(score -> {
            if (score >= 750) return "LOW";
            if (score >= 600) return "MEDIUM";
            return "HIGH";
        });
        
        // Then
        StepVerifier.create(riskLevels)
                .expectNext("HIGH")
                .expectNext("HIGH")
                .expectNext("MEDIUM")
                .expectNext("LOW")
                .expectNext("LOW")
                .verifyComplete();
    }
}
