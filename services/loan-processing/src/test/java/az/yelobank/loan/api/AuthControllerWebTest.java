package az.yelobank.loan.api;

import az.yelobank.loan.infrastructure.web.controller.AuthController;
import az.yelobank.loan.application.service.AuthService;
import az.yelobank.loan.infrastructure.security.JwtService;
import az.yelobank.loan.infrastructure.security.JwtAuthenticationFilter;
import az.yelobank.loan.infrastructure.security.SecurityConfig;
import az.yelobank.loan.infrastructure.web.dto.request.LoginRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RefreshRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RegisterRequest;
import az.yelobank.loan.infrastructure.web.dto.response.AuthResponse;
import az.yelobank.loan.infrastructure.web.dto.response.RegisterResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@WebFluxTest(controllers = AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@ActiveProfiles("test")
class AuthControllerWebTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private AuthService authService;

    @MockBean
    private JwtService jwtService;

    @Test
    void shouldRegisterNewCustomer() {
        RegisterRequest request = new RegisterRequest(
                "Test User", "1234567", "test@example.com", "+994500000000", "TestPassword123!"
        );
        RegisterResponse response = new RegisterResponse(
                UUID.randomUUID(), "test@example.com", "CUSTOMER", "Registration successful"
        );

        when(authService.register(any(RegisterRequest.class))).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .consumeWith(result -> {
                    System.out.println("=== Debug AuthControllerWebTest.shouldRegisterNewCustomer ===");
                    System.out.println("Response Status: " + result.getStatus());
                    String body = new String(result.getResponseBody());
                    System.out.println("Response Body: " + body);
                    System.out.println("==========================================================");
                })
                .jsonPath("$.email").isEqualTo("test@example.com")
                .jsonPath("$.role").isEqualTo("CUSTOMER")
                .jsonPath("$.message").isEqualTo("Registration successful");
    }

    @Test
    void shouldReturn400ForInvalidRegisterRequest() {
        RegisterRequest invalidRequest = new RegisterRequest(
                "", "", "invalid-email", "", "short"
        );

        webTestClient.post()
                .uri("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(invalidRequest)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldRejectInvalidFinCodeAndPhoneFormats() {
        RegisterRequest invalidRequest = new RegisterRequest(
                "Test User", "FIN-123", "test@example.com", "1234567890", "TestPassword123!"
        );

        webTestClient.post()
                .uri("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(invalidRequest)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.fieldErrors.finCode").exists()
                .jsonPath("$.fieldErrors.phone").exists();
    }

    @Test
    void shouldLoginUser() {
        LoginRequest request = new LoginRequest("test@example.com", "TestPassword123!");
        AuthResponse response = new AuthResponse(
                "access-token", "refresh-token", "Bearer", 900
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.accessToken").isEqualTo("access-token")
                .jsonPath("$.refreshToken").isEqualTo("refresh-token")
                .jsonPath("$.tokenType").isEqualTo("Bearer")
                .jsonPath("$.expiresInSeconds").isEqualTo(900);
    }

    @Test
    void shouldRefreshToken() {
        RefreshRequest request = new RefreshRequest("valid-refresh-token");
        AuthResponse response = new AuthResponse(
                "new-access-token", "new-refresh-token", "Bearer", 900
        );

        when(authService.refresh(any(RefreshRequest.class))).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.accessToken").isEqualTo("new-access-token")
                .jsonPath("$.refreshToken").isEqualTo("new-refresh-token");
    }

    @Test
    void shouldReturn401ForInvalidLoginCredentials() {
        LoginRequest request = new LoginRequest("test@example.com", "WrongPassword");

        when(authService.login(any(LoginRequest.class)))
                .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials")));

        webTestClient.post()
                .uri("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn401ForInvalidRefreshToken() {
        RefreshRequest request = new RefreshRequest("invalid-token");

        when(authService.refresh(any(RefreshRequest.class)))
                .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid token")));

        webTestClient.post()
                .uri("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn400ForDuplicateRegistration() {
        RegisterRequest request = new RegisterRequest(
                "Test User", "1234567", "test@example.com", "+994500000000", "TestPassword123!"
        );

        when(authService.register(any(RegisterRequest.class)))
                .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email already exists")));

        webTestClient.post()
                .uri("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest();
    }
}