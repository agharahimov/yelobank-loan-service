package az.yelobank.loan.application.port.out;

/**
 * Port for metrics collection.
 * Infrastructure layer implementations (e.g., Prometheus) will implement this interface.
 * This keeps application services decoupled from concrete metrics libraries.
 */
public interface MetricsPort {

    void incrementLoanApplicationsReceived();

    void incrementLoanApproved();

    void incrementLoanRejected();

    void incrementLoanActivated();

    void incrementKycPassed();

    void incrementKycFailed();

    void incrementKycManualReview();

    void incrementCreditScoreRequests();

    void incrementCreditScoreSuccess();

    void incrementCreditScoreFailed();

    void incrementDisbursementSuccess();

    void incrementDisbursementFailure();

    void incrementDisbursementRetry();
}
