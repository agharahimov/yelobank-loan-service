package az.yelobank.loan.application.port.out;

import az.yelobank.loan.infrastructure.web.dto.response.CreditScoreResponse;
import reactor.core.publisher.Mono;

/**
 * Port for calling the Mock Credit Bureau service.
 */
public interface CreditBureauPort {

    /**
     * Get credit score for a customer by FIN code.
     *
     * @param finCode the customer's FIN code
     * @return Mono containing the credit score response
     */
    Mono<CreditScoreResponse> getCreditScore(String finCode);

}

