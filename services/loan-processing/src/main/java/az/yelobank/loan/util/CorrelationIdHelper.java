package az.yelobank.loan.util;

import reactor.core.publisher.Mono;

import java.util.UUID;

public final class CorrelationIdHelper {

    public static final String CORRELATION_ID_KEY = "correlationId";

    private CorrelationIdHelper() {
    }

    public static Mono<String> getCorrelationId() {
        return Mono.deferContextual(ctx -> Mono.just(ctx.getOrDefault(
                CORRELATION_ID_KEY,
                UUID.randomUUID().toString()
        )));
    }
}
