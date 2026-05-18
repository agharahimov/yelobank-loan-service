package az.yelobank.loan.infrastructure.metrics;

import az.yelobank.loan.application.port.out.MetricsPort;
import io.micrometer.core.instrument.Counter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Prometheus implementation of MetricsPort.
 * This adapter lives in the infrastructure layer, keeping application services
 * decoupled from concrete metrics libraries.
 */
@Component
@RequiredArgsConstructor
public class PrometheusMetricsAdapter implements MetricsPort {

    @Qualifier("loanApplicationsReceived")
    private final Counter loanApplicationsReceived;

    @Qualifier("loanApprovedCounter")
    private final Counter loanApprovedCounter;

    @Qualifier("loanRejectedCounter")
    private final Counter loanRejectedCounter;

    @Qualifier("loanActivationsCounter")
    private final Counter loanActivationsCounter;

    @Qualifier("kycPassedCounter")
    private final Counter kycPassedCounter;

    @Qualifier("kycFailedCounter")
    private final Counter kycFailedCounter;

    @Qualifier("disbursementSuccessCounter")
    private final Counter disbursementSuccessCounter;

    @Qualifier("disbursementFailureCounter")
    private final Counter disbursementFailureCounter;

    @Qualifier("disbursementRetryCounter")
    private final Counter disbursementRetryCounter;

    @Override
    public void incrementLoanApplicationsReceived() {
        loanApplicationsReceived.increment();
    }

    @Override
    public void incrementLoanApproved() {
        loanApprovedCounter.increment();
    }

    @Override
    public void incrementLoanRejected() {
        loanRejectedCounter.increment();
    }

    @Override
    public void incrementLoanActivated() {
        loanActivationsCounter.increment();
    }

    @Override
    public void incrementKycPassed() {
        kycPassedCounter.increment();
    }

    @Override
    public void incrementKycFailed() {
        kycFailedCounter.increment();
    }

    @Override
    public void incrementDisbursementSuccess() {
        disbursementSuccessCounter.increment();
    }

    @Override
    public void incrementDisbursementFailure() {
        disbursementFailureCounter.increment();
    }

    @Override
    public void incrementDisbursementRetry() {
        disbursementRetryCounter.increment();
    }
}
