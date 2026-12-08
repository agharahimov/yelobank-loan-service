package az.yelobank.gateway.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class JwtAuthGatewayFilterTest {

    private static final String SECRET = "test-secret-with-more-than-32-bytes-long";
    private JwtAuthGatewayFilter filter;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        filter = new JwtAuthGatewayFilter(SECRET);
        signingKey = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnSafeUnauthorizedResponseWhenTokenIsMissing() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/loans").build());
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block(Duration.ofSeconds(2));

        assertEquals(401, exchange.getResponse().getStatusCode().value());
        assertNull(exchange.getResponse().getHeaders().getFirst("X-Auth-Error"));
        assertEquals(
                "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Authentication failed\"}",
                exchange.getResponse().getBodyAsString().block(Duration.ofSeconds(2))
        );
        verifyNoInteractions(chain);
    }

    @Test
    void shouldRejectRefreshTokensOnProtectedRoutes() {
        String refreshToken = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("type", "refresh")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(signingKey)
                .compact();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/loans")
                        .header("Authorization", "Bearer " + refreshToken)
                        .build());
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block(Duration.ofSeconds(2));

        assertEquals(401, exchange.getResponse().getStatusCode().value());
        verifyNoInteractions(chain);
    }

    @Test
    void shouldForwardValidCustomerSubjectToTheService() {
        String subject = UUID.randomUUID().toString();
        String accessToken = Jwts.builder()
                .subject(subject)
                .claim("role", "CUSTOMER")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(signingKey)
                .compact();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/loans")
                        .header("Authorization", "Bearer " + accessToken)
                        .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenAnswer(invocation -> {
            forwarded.set(invocation.getArgument(0));
            return Mono.empty();
        });

        filter.filter(exchange, chain).block(Duration.ofSeconds(2));

        assertEquals(subject, forwarded.get().getRequest().getHeaders().getFirst("X-Auth-Subject"));
        verify(chain).filter(any());
    }

    @Test
    void shouldAllowSwaggerWebjarAssetsWithoutAuthentication() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/webjars/swagger-ui/index.html").build());
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenReturn(Mono.empty());

        filter.filter(exchange, chain).block(Duration.ofSeconds(2));

        verify(chain).filter(exchange);
    }
}
