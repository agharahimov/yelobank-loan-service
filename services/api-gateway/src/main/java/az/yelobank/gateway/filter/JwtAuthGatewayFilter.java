package az.yelobank.gateway.filter;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import reactor.core.publisher.Mono;

@Component
public class JwtAuthGatewayFilter implements GlobalFilter, Ordered {

    private static final List<String> PUBLIC_PATH_PREFIXES = List.of(
            "/auth/",
            "/actuator/",
            "/swagger-ui",
            "/v3/api-docs"
    );

    private final SecretKey signingKey;

    public JwtAuthGatewayFilter(@Value("${security.jwt.secret}") String secret) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (isPublicPath(path) || HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null) {
            return unauthorized(exchange, "Missing Authorization header");
        }

        // Case-insensitive Bearer prefix check
        if (!authHeader.toLowerCase().startsWith("bearer ")) {
            return unauthorized(exchange, "Invalid Authorization header prefix: must start with 'Bearer '");
        }

        // Extract token using substring(7) to skip "Bearer "
        String token = authHeader.substring(7);
        if (token.isEmpty()) {
            return unauthorized(exchange, "Token cannot be empty");
        }

        try {
            Claims claims = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).getPayload();
            ServerWebExchange mutated = exchange.mutate()
                    .request(req -> req.header("X-Auth-Subject", claims.getSubject()))
                    .build();
            return chain.filter(mutated);
        } catch (Exception ex) {
            return unauthorized(exchange, "JWT validation failed: " + ex.getMessage());
        }
    }

    @Override
    public int getOrder() {
        return -100;
    }

    private boolean isPublicPath(String path) {
        return "/auth".equals(path)
                || "/actuator".equals(path)
                || PUBLIC_PATH_PREFIXES.stream().anyMatch(path::startsWith);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().add("X-Auth-Error", message);
        return exchange.getResponse().setComplete();
    }
}

