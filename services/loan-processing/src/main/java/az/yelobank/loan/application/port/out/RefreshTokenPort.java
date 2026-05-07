package az.yelobank.loan.application.port.out;

import java.util.UUID;
import reactor.core.publisher.Mono;

public interface RefreshTokenPort {

    Mono<Void> storeToken(UUID customerId, String refreshToken);

    Mono<Boolean> hasToken(UUID customerId, String refreshToken);

    Mono<Void> deleteToken(UUID customerId);
}

