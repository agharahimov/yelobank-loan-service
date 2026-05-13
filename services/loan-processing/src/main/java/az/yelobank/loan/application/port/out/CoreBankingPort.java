package az.yelobank.loan.application.port.out;

import az.yelobank.loan.infrastructure.client.dto.DisbursementRequest;
import az.yelobank.loan.infrastructure.client.dto.DisbursementResponse;
import reactor.core.publisher.Mono;

public interface CoreBankingPort {

    Mono<DisbursementResponse> disburse(DisbursementRequest request);
}
