package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.service.AuthService;
import az.yelobank.loan.application.port.out.RefreshTokenPort;
import az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity;
import az.yelobank.loan.infrastructure.persistence.repository.CustomerR2dbcRepository;
import az.yelobank.loan.infrastructure.security.JwtService;
import az.yelobank.loan.infrastructure.web.dto.request.LoginRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RefreshRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RegisterRequest;
import az.yelobank.loan.infrastructure.web.dto.response.AuthResponse;
import az.yelobank.loan.infrastructure.web.dto.response.RegisterResponse;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for AuthService.
 * Tests registration, login, and token refresh logic.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private CustomerR2dbcRepository customerRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenPort refreshTokenPort;

    private AuthService authService;

    private RegisterRequest registerRequest;
    private LoginRequest loginRequest;
    private RefreshRequest refreshRequest;
    private CustomerEntity customer;

    @BeforeEach
    void setUp() {
        authService = new AuthService(customerRepository, passwordEncoder, jwtService, refreshTokenPort);
        
        registerRequest = new RegisterRequest("Test User", "1234567", "test@example.com", "+994500000000", "TestPassword123!");
        loginRequest = new LoginRequest("test@example.com", "TestPassword123!");
        refreshRequest = new RefreshRequest("mock-refresh-token");
        
        customer = new CustomerEntity();
        customer.setId(UUID.randomUUID());
        customer.setFullName("Test User");
        customer.setFinCode("1234567");
        customer.setEmail("test@example.com");
        customer.setPhone("+994500000000");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");
    }

    @Test
    void shouldRegisterNewCustomer() {
        // Given
        when(customerRepository.existsByEmail("test@example.com")).thenReturn(Mono.just(false));
        when(customerRepository.existsByFinCode("1234567")).thenReturn(Mono.just(false));
        when(passwordEncoder.encode("TestPassword123!")).thenReturn("encodedPassword");
        when(customerRepository.save(any(CustomerEntity.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        // When
        StepVerifier.create(authService.register(registerRequest))
                .expectNextMatches(response -> 
                        response.customerId() != null
                        && response.email().equals("test@example.com")
                        && response.role().equals("CUSTOMER")
                        && response.message().equals("Registration successful"))
                .verifyComplete();

        // Then
        verify(customerRepository).existsByEmail("test@example.com");
        verify(customerRepository).existsByFinCode("1234567");
        verify(passwordEncoder).encode("TestPassword123!");
        verify(customerRepository).save(any(CustomerEntity.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsPasswordsBeyondBCryptByteLimitBeforeAccessingCredentials(boolean multibyte) {
        String password = multibyte ? "é".repeat(36) + "x" : "x".repeat(73);
        RegisterRequest request = new RegisterRequest(
                registerRequest.fullName(), registerRequest.finCode(),
                registerRequest.email(), registerRequest.phone(), password);

        StepVerifier.create(authService.register(request))
                .expectErrorMatches(error -> error instanceof ResponseStatusException response
                        && response.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
        StepVerifier.create(authService.provisionDemoOfficer(request))
                .expectErrorMatches(error -> error instanceof ResponseStatusException response
                        && response.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
        StepVerifier.create(authService.login(new LoginRequest(request.email(), password)))
                .expectErrorMatches(error -> error instanceof ResponseStatusException response
                        && response.getStatusCode() == HttpStatus.UNAUTHORIZED)
                .verify();

        verifyNoInteractions(customerRepository, passwordEncoder, jwtService, refreshTokenPort);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void acceptsExactly72BytesWithTheRealBCryptEncoder(boolean multibyte) {
        String password = multibyte ? "é".repeat(36) : "x".repeat(72);
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(4);
        AuthService realEncoderAuth = new AuthService(customerRepository, bcrypt, jwtService, refreshTokenPort);
        customer.setPasswordHash(bcrypt.encode(password));
        when(customerRepository.findByEmail(customer.getEmail())).thenReturn(Mono.just(customer));
        when(jwtService.generateAccessToken(customer.getId(), customer.getEmail(), "CUSTOMER")).thenReturn("access-token");
        when(jwtService.generateRefreshToken(customer.getId())).thenReturn("refresh-token");
        when(refreshTokenPort.storeToken(customer.getId(), "refresh-token")).thenReturn(Mono.empty());

        StepVerifier.create(realEncoderAuth.login(new LoginRequest(customer.getEmail(), password)))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void provisionsDemoOfficerWithOfficerRoleWithoutChangingPublicRegistration() {
        when(customerRepository.existsByEmail("test@example.com")).thenReturn(Mono.just(false));
        when(customerRepository.existsByFinCode("1234567")).thenReturn(Mono.just(false));
        when(passwordEncoder.encode("TestPassword123!")).thenReturn("encodedPassword");
        when(customerRepository.save(any(CustomerEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(authService.provisionDemoOfficer(registerRequest))
                .expectNextMatches(response -> response.role().equals("LOAN_OFFICER"))
                .verifyComplete();

        verify(customerRepository).save(argThat(saved -> saved.getRole().equals("LOAN_OFFICER")));
    }

    @Test
    void shouldRejectRegistrationWithDuplicateEmail() {
        // Given
        when(customerRepository.existsByEmail("test@example.com")).thenReturn(Mono.just(true));

        // When
        StepVerifier.create(authService.register(registerRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.CONFLICT
                        && error.getMessage().contains("Registration conflicts"))
                .verify();

        // Then
        verify(customerRepository).existsByEmail("test@example.com");
        verify(customerRepository, never()).existsByFinCode(anyString());
    }

    @Test
    void shouldRejectRegistrationWithDuplicateFinCode() {
        // Given
        when(customerRepository.existsByEmail("test@example.com")).thenReturn(Mono.just(false));
        when(customerRepository.existsByFinCode("1234567")).thenReturn(Mono.just(true));

        // When
        StepVerifier.create(authService.register(registerRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.CONFLICT
                        && error.getMessage().contains("Registration conflicts"))
                .verify();

        // Then
        verify(customerRepository).existsByEmail("test@example.com");
        verify(customerRepository).existsByFinCode("1234567");
    }

    @Test
    void shouldNormalizeRegistrationEmailAndFinCode() {
        RegisterRequest mixedCaseRequest = new RegisterRequest(
                " Test User ", "abc123xy", "TEST@EXAMPLE.COM", "+994500000000", "TestPassword123!");
        when(customerRepository.existsByEmail("test@example.com")).thenReturn(Mono.just(false));
        when(customerRepository.existsByFinCode("ABC123XY")).thenReturn(Mono.just(false));
        when(passwordEncoder.encode("TestPassword123!")).thenReturn("encodedPassword");
        when(customerRepository.save(any(CustomerEntity.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(authService.register(mixedCaseRequest))
                .expectNextMatches(response -> response.email().equals("test@example.com"))
                .verifyComplete();

        verify(customerRepository).save(argThat(saved -> saved.getFinCode().equals("ABC123XY")
                && saved.getEmail().equals("test@example.com")
                && saved.getFullName().equals("Test User")));
    }

    @Test
    void shouldNormalizeEmailWhenLoggingIn() {
        LoginRequest mixedCaseLogin = new LoginRequest("TEST@EXAMPLE.COM", "TestPassword123!");
        when(customerRepository.findByEmail("test@example.com")).thenReturn(Mono.just(customer));
        when(passwordEncoder.matches("TestPassword123!", "encodedPassword")).thenReturn(true);
        when(jwtService.generateAccessToken(customer.getId(), "test@example.com", "CUSTOMER")).thenReturn("access-token");
        when(jwtService.generateRefreshToken(customer.getId())).thenReturn("refresh-token");
        when(refreshTokenPort.storeToken(customer.getId(), "refresh-token")).thenReturn(Mono.empty());

        StepVerifier.create(authService.login(mixedCaseLogin))
                .expectNextCount(1)
                .verifyComplete();

        verify(customerRepository).findByEmail("test@example.com");
    }

    @Test
    void shouldLoginWithValidCredentials() {
        // Given
        when(customerRepository.findByEmail("test@example.com")).thenReturn(Mono.just(customer));
        when(passwordEncoder.matches("TestPassword123!", "encodedPassword")).thenReturn(true);
        when(jwtService.generateAccessToken(customer.getId(), "test@example.com", "CUSTOMER")).thenReturn("access-token");
        when(jwtService.generateRefreshToken(customer.getId())).thenReturn("refresh-token");
        when(refreshTokenPort.storeToken(customer.getId(), "refresh-token")).thenReturn(Mono.empty());

        // When
        StepVerifier.create(authService.login(loginRequest))
                .expectNextMatches(response -> 
                        response.accessToken().equals("access-token")
                        && response.refreshToken().equals("refresh-token")
                        && response.tokenType().equals("Bearer")
                        && response.expiresInSeconds() == 900)
                .verifyComplete();

        // Then
        verify(customerRepository).findByEmail("test@example.com");
        verify(passwordEncoder).matches("TestPassword123!", "encodedPassword");
        verify(jwtService).generateAccessToken(customer.getId(), "test@example.com", "CUSTOMER");
        verify(jwtService).generateRefreshToken(customer.getId());
        verify(refreshTokenPort).storeToken(customer.getId(), "refresh-token");
    }

    @Test
    void shouldRejectLoginWithInvalidEmail() {
        // Given
        when(customerRepository.findByEmail("test@example.com")).thenReturn(Mono.empty());

        // When
        StepVerifier.create(authService.login(loginRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.UNAUTHORIZED
                        && error.getMessage().contains("Invalid credentials"))
                .verify();

        // Then
        verify(customerRepository).findByEmail("test@example.com");
        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void shouldRejectLoginWithInvalidPassword() {
        // Given
        when(customerRepository.findByEmail("test@example.com")).thenReturn(Mono.just(customer));
        when(passwordEncoder.matches("TestPassword123!", "encodedPassword")).thenReturn(false);

        // When
        StepVerifier.create(authService.login(loginRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.UNAUTHORIZED
                        && error.getMessage().contains("Invalid credentials"))
                .verify();

        // Then
        verify(customerRepository).findByEmail("test@example.com");
        verify(passwordEncoder).matches("TestPassword123!", "encodedPassword");
    }

    @Test
    void shouldRefreshTokenWithValidRefreshToken() {
        // Given
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn(customer.getId().toString());
        when(claims.get("type", String.class)).thenReturn("refresh");
        
        when(jwtService.parse("mock-refresh-token")).thenReturn(claims);
        when(refreshTokenPort.hasToken(customer.getId(), "mock-refresh-token")).thenReturn(Mono.just(true));
        when(customerRepository.findById(customer.getId())).thenReturn(Mono.just(customer));
        when(refreshTokenPort.deleteToken(customer.getId())).thenReturn(Mono.empty());
        when(jwtService.generateAccessToken(customer.getId(), "test@example.com", "CUSTOMER")).thenReturn("new-access-token");
        when(jwtService.generateRefreshToken(customer.getId())).thenReturn("new-refresh-token");
        when(refreshTokenPort.storeToken(customer.getId(), "new-refresh-token")).thenReturn(Mono.empty());

        // When
        StepVerifier.create(authService.refresh(refreshRequest))
                .expectNextMatches(response -> 
                        response.accessToken().equals("new-access-token")
                        && response.refreshToken().equals("new-refresh-token"))
                .verifyComplete();

        // Then
        verify(jwtService).parse("mock-refresh-token");
        verify(refreshTokenPort).hasToken(customer.getId(), "mock-refresh-token");
        verify(refreshTokenPort).deleteToken(customer.getId());
        verify(jwtService).generateAccessToken(customer.getId(), "test@example.com", "CUSTOMER");
        verify(jwtService).generateRefreshToken(customer.getId());
    }

    @Test
    void shouldRejectRefreshWithInvalidToken() {
        // Given
        when(jwtService.parse("mock-refresh-token")).thenThrow(new RuntimeException("Invalid token"));

        // When
        StepVerifier.create(authService.refresh(refreshRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.UNAUTHORIZED
                        && error.getMessage().contains("Refresh token is expired or invalid"))
                .verify();

        // Then
        verify(jwtService).parse("mock-refresh-token");
        verify(refreshTokenPort, never()).hasToken(any(), anyString());
    }

    @Test
    void shouldRejectRefreshWithWrongTokenType() {
        // Given
        Claims claims = mock(Claims.class);
        when(claims.get("type", String.class)).thenReturn("access");
        when(jwtService.parse("mock-refresh-token")).thenReturn(claims);

        // When
        StepVerifier.create(authService.refresh(refreshRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.UNAUTHORIZED
                        && error.getMessage().contains("Invalid refresh token"))
                .verify();

        // Then
        verify(jwtService).parse("mock-refresh-token");
    }

    @Test
    void shouldRejectRefreshWithExpiredToken() {
        // Given
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn(customer.getId().toString());
        when(claims.get("type", String.class)).thenReturn("refresh");
        
        when(jwtService.parse("mock-refresh-token")).thenReturn(claims);
        when(refreshTokenPort.hasToken(customer.getId(), "mock-refresh-token")).thenReturn(Mono.just(false));

        // When
        StepVerifier.create(authService.refresh(refreshRequest))
                .expectErrorMatches(error -> 
                        error instanceof ResponseStatusException
                        && ((ResponseStatusException) error).getStatusCode() == HttpStatus.UNAUTHORIZED
                        && error.getMessage().contains("Refresh token has expired or was revoked"))
                .verify();

        // Then
        verify(refreshTokenPort).hasToken(customer.getId(), "mock-refresh-token");
    }
}
