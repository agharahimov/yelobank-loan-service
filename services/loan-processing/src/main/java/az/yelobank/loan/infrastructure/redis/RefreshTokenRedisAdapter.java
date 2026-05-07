package az.yelobank.loan.infrastructure.redis;

import az.yelobank.loan.application.port.out.RefreshTokenPort;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class RefreshTokenRedisAdapter implements RefreshTokenPort {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final Duration refreshTokenTtl;

    public RefreshTokenRedisAdapter(
            ReactiveStringRedisTemplate redisTemplate,
            @Value("${security.jwt.refresh-ttl-days:7}") long refreshTokenTtlDays
    ) {
        this.redisTemplate = redisTemplate;
        this.refreshTokenTtl = Duration.ofDays(refreshTokenTtlDays);
    }

    @Override
    public Mono<Void> storeToken(UUID customerId, String refreshToken) {
        String key = key(customerId);
        return redisTemplate.opsForValue()
                .set(key, refreshToken, refreshTokenTtl)
                .then();
    }

    @Override
    public Mono<Boolean> hasToken(UUID customerId, String refreshToken) {
        return redisTemplate.opsForValue()
                .get(key(customerId))
                .map(refreshToken::equals)
                .defaultIfEmpty(false);
    }

    @Override
    public Mono<Void> deleteToken(UUID customerId) {
        return redisTemplate.delete(key(customerId)).then();
    }

    private String key(UUID customerId) {
        return "auth:refresh:" + customerId;
    }
}

