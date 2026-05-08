package az.yelobank.loan.application.port.out;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Port for idempotency check and storage using Redis.
 */
public interface IdempotencyPort {

    /**
     * Check if an idempotency key exists and return the cached response.
     *
     * @param idempotencyKey the unique idempotency key
     * @return Mono containing the cached response if exists, empty if not
     */
    Mono<String> getCachedResponse(UUID idempotencyKey);

    /**
     * Store a response with an idempotency key for 24 hours.
     *
     * @param idempotencyKey the unique idempotency key
     * @param response the response to cache
     * @return Mono<Void> when storage is complete
     */
    Mono<Void> cacheResponse(UUID idempotencyKey, String response);

}

