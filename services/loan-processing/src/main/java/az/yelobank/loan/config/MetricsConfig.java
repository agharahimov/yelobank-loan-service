package az.yelobank.loan.config;

import az.yelobank.loan.infrastructure.persistence.repository.OutboxR2dbcRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Configuration
public class MetricsConfig {

    private Disposable outboxGaugeSubscription;

    // Business Counters
    @Bean
    public Counter loanApplicationsReceived(MeterRegistry registry) {
        return Counter.builder("yelobank.loans.applications.received")
                .description("Total loan applications received")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter loanActivationsCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.loans.activated")
                .description("Total loans that reached ACTIVE status")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter loanRejectedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.loans.rejected")
                .description("Total loans rejected at any stage")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter creditScoreRequests(MeterRegistry registry) {
        return Counter.builder("yelobank.credit.score.requests")
                .description("Total credit score requests made")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter creditScoreSuccess(MeterRegistry registry) {
        return Counter.builder("yelobank.credit.score.success")
                .description("Successful credit score retrievals")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter creditScoreFailed(MeterRegistry registry) {
        return Counter.builder("yelobank.credit.score.failed")
                .description("Failed credit score retrievals")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter offerGeneratedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.offers.generated")
                .description("Total loan offers generated")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter offerAcceptedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.offers.accepted")
                .description("Total loan offers accepted by customers")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter kycPassedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.kyc.passed")
                .description("KYC verifications that passed")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter kycFailedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.kyc.failed")
                .description("KYC verifications that failed")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter kycManualReviewCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.kyc.manual_review")
                .description("KYC verifications requiring manual review")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter documentsSignedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.documents.signed")
                .description("Total loan documents signed")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter loanApprovedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.loans.approved")
                .description("Total loans approved for disbursement")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter disbursementSuccessCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.disbursement.success")
                .description("Successful CBS disbursements")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter disbursementFailureCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.disbursement.failure")
                .description("Failed CBS disbursements")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter disbursementRetryCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.disbursement.retried")
                .description("Disbursement retry attempts")
                .tag("type", "business")
                .register(registry);
    }

    @Bean
    public Counter repaymentScheduleGeneratedCounter(MeterRegistry registry) {
        return Counter.builder("yelobank.repayment.schedule.generated")
                .description("Total repayment schedules generated")
                .tag("type", "business")
                .register(registry);
    }

    // Gauges for Current State
    @Bean
    public Gauge outboxPendingGauge(MeterRegistry registry,
                                     OutboxR2dbcRepository outboxRepository) {
        AtomicLong pendingCount = new AtomicLong(0);
        Gauge gauge = Gauge.builder("yelobank.outbox.pending",
                pendingCount, AtomicLong::get)
                .description("Outbox events pending Kafka publish")
                .tag("type", "business")
                .register(registry);
        // Update every 30 seconds and store subscription for lifecycle management
        outboxGaugeSubscription = Flux.interval(Duration.ofSeconds(30))
                .flatMap(tick -> outboxRepository.countByPublishedAtIsNull())
                .subscribe(count -> pendingCount.set(count),
                        err -> log.error("Gauge update failed", err));
        return gauge;
    }

    // Timers for Performance Tracking
    @Bean
    public Timer creditScoreTimer(MeterRegistry registry) {
        return Timer.builder("yelobank.credit.score.duration")
                .description("Time taken to retrieve credit score")
                .tag("type", "performance")
                .register(registry);
    }

    @Bean
    public Timer kycVerificationTimer(MeterRegistry registry) {
        return Timer.builder("yelobank.kyc.verification.duration")
                .description("Time taken for KYC verification")
                .tag("type", "performance")
                .register(registry);
    }

    @Bean
    public Timer disbursementTimer(MeterRegistry registry) {
        return Timer.builder("yelobank.disbursement.duration")
                .description("Time taken for CBS disbursement")
                .tag("type", "performance")
                .register(registry);
    }

    @Bean
    public Timer loanProcessingTimer(MeterRegistry registry) {
        return Timer.builder("yelobank.loan.processing.duration")
                .description("Total time from application to activation")
                .tag("type", "performance")
                .register(registry);
    }

    @PreDestroy
    public void cleanup() {
        if (outboxGaugeSubscription != null && !outboxGaugeSubscription.isDisposed()) {
            outboxGaugeSubscription.dispose();
            log.info("Outbox gauge subscription disposed");
        }
    }
}
