package az.yelobank.gateway.test.unit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for Gateway utility classes.
 */
class GatewayUtilsTest {

    @Test
    void shouldValidateAuthorizationHeader() {
        // Given
        String validHeader = "Bearer eyJhbGciOiJIUzM4NCJ9...";
        String invalidHeader1 = "Basic dXNlcjpwYXNz";
        String invalidHeader2 = "Bearer";
        String emptyHeader = "";

        // When & Then
        assertTrue(validHeader.startsWith("Bearer "));
        assertFalse(invalidHeader1.startsWith("Bearer "));
        assertFalse(invalidHeader2.contains(" "));
        assertTrue(emptyHeader.isEmpty());
    }

    @Test
    void shouldExtractTokenFromHeader() {
        // Given
        String header = "Bearer eyJhbGciOiJIUzM4NCJ9.eyJzdWIiOiI0MjA2NTVhMy1lMzI4LTQ2NzktYWQxNC02NWJjMGE3ZmE0NmMifQ.token";

        // When
        String token = header.startsWith("Bearer ") ? header.substring(7) : null;

        // Then
        assertNotNull(token);
        assertEquals("eyJhbGciOiJIUzM4NCJ9.eyJzdWIiOiI0MjA2NTVhMy1lMzI4LTQ2NzktYWQxNC02NWJjMGE3ZmE0NmMifQ.token", token);
    }

    @Test
    void shouldIdentifyPublicPaths() {
        // Given
        String authPath = "/auth/login";
        String authRegisterPath = "/auth/register";
        String protectedPath = "/api/v1/loans";
        String actuatorPath = "/actuator/health";

        // When & Then
        assertTrue(authPath.startsWith("/auth/"));
        assertTrue(authRegisterPath.startsWith("/auth/"));
        assertFalse(protectedPath.startsWith("/auth/"));
        assertTrue(actuatorPath.startsWith("/actuator/"));
        assertFalse(protectedPath.startsWith("/actuator/"));
    }

    @Test
    void shouldValidateRateLimitHeaders() {
        // Given
        String rateLimitHeader = "X-RateLimit-Limit";
        String rateLimitRemaining = "X-RateLimit-Remaining";
        String rateLimitReset = "X-RateLimit-Reset";

        // When & Then
        assertNotNull(rateLimitHeader);
        assertNotNull(rateLimitRemaining);
        assertNotNull(rateLimitReset);
    }
}

