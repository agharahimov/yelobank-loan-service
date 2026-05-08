package az.yelobank.loan.application.port.out;

import reactor.core.publisher.Mono;

/**
 * Port for publishing domain events to Kafka.
 */
public interface EventPublisherPort {

    /**
     * Publish a loan application received event.
     */
    Mono<Void> publishLoanApplicationReceived(String loanId, String customerId);

    /**
     * Publish a loan scoring completed event.
     */
    Mono<Void> publishLoanScoringCompleted(String loanId, Integer creditScore);

    /**
     * Publish a loan offer generated event.
     */
    Mono<Void> publishLoanOfferGenerated(String loanId, String offerId);

}

