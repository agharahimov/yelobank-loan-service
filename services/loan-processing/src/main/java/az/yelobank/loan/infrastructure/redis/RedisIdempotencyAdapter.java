package az.yelobank.loan.infrastructure.redis;

import az.yelobank.loan.application.port.out.IdempotencyPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

/**
 * Redis adapter for idempotency checking and response caching.
 * TTL: 24 hours
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisIdempotencyAdapter implements IdempotencyPort {

    private final ReactiveStringRedisTemplate redisTemplate;

    private static final String KEY_PREFIX = "idempotency:";
    private static final Duration TTL = Duration.ofHours(24);

    @Override
    public Mono<String> getCachedResponse(UUID idempotencyKey) {
        String key = KEY_PREFIX + idempotencyKey.toString();
        return redisTemplate.opsForValue().get(key)
                .doOnNext(response -> log.debug("Idempotency cache hit for key: {}", idempotencyKey))
                .switchIfEmpty(Mono.fromRunnable(() -> log.debug("Idempotency cache miss for key: {}", idempotencyKey)).then(Mono.empty()));
    }

    @Override
    public Mono<Void> cacheResponse(UUID idempotencyKey, String response) {
        String key = KEY_PREFIX + idempotencyKey.toString();
        return redisTemplate.opsForValue().set(key, response, TTL)
                .doOnSuccess(result -> log.debug("Cached idempotency response for key: {}", idempotencyKey))
                .then();
    }

}

