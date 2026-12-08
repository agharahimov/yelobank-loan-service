package az.yelobank.loan.application.service;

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
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Service
public class AuthService {

    private static final String CUSTOMER_ROLE = "CUSTOMER";

    private final CustomerR2dbcRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenPort refreshTokenPort;

    public AuthService(
            CustomerR2dbcRepository customerRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenPort refreshTokenPort
    ) {
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenPort = refreshTokenPort;
    }

    public Mono<RegisterResponse> register(RegisterRequest request) {
        return register(request, CUSTOMER_ROLE);
    }

    public Mono<RegisterResponse> provisionDemoOfficer(RegisterRequest request) {
        return register(request, "LOAN_OFFICER");
    }

    private Mono<RegisterResponse> register(RegisterRequest request, String role) {
        if (exceedsBCryptLimit(request.password())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Password must be at most 72 UTF-8 bytes"));
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String finCode = request.finCode().trim().toUpperCase(Locale.ROOT);

        return customerRepository.existsByEmail(email)
                .flatMap(existsByEmail -> {
                    if (existsByEmail) {
                        return Mono.error(registrationConflict());
                    }
                    return customerRepository.existsByFinCode(finCode);
                })
                .flatMap(existsByFinCode -> {
                    if (existsByFinCode) {
                        return Mono.error(registrationConflict());
                    }

                    CustomerEntity customer = new CustomerEntity();
                    customer.setId(UUID.randomUUID());
                    customer.setFullName(request.fullName().trim());
                    customer.setFinCode(finCode);
                    customer.setEmail(email);
                    customer.setPhone(request.phone());
                    customer.setPasswordHash(passwordEncoder.encode(request.password()));
                    customer.setRole(role);
                    customer.setAsNew();

                    return customerRepository.save(customer);
                })
                .map(saved -> new RegisterResponse(
                        saved.getId(),
                        saved.getEmail(),
                        saved.getRole(),
                        "Registration successful"
                ))
                .onErrorMap(DataIntegrityViolationException.class, error -> registrationConflict());
    }

    public Mono<AuthResponse> login(LoginRequest request) {
        if (exceedsBCryptLimit(request.password())) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
        }
        return customerRepository.findByEmail(request.email().trim().toLowerCase(Locale.ROOT))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials")))
                .flatMap(customer -> {
                    if (!passwordEncoder.matches(request.password(), customer.getPasswordHash())) {
                        return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
                    }

                    return issueTokens(customer);
                });
    }

    private static boolean exceedsBCryptLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > 72;
    }

    private ResponseStatusException registrationConflict() {
                return new ResponseStatusException(HttpStatus.CONFLICT, "Registration conflicts with an existing account");
    }

    public Mono<AuthResponse> refresh(RefreshRequest request) {
        return Mono.defer(() -> {
            Claims claims;
            try {
                claims = jwtService.parse(request.refreshToken());
            } catch (Exception ex) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is expired or invalid"));
            }

            String type = claims.get("type", String.class);
            if (!"refresh".equals(type)) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
            }

            UUID customerId;
            try {
                customerId = UUID.fromString(claims.getSubject());
            } catch (Exception ex) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token subject"));
            }

            return refreshTokenPort.hasToken(customerId, request.refreshToken())
                    .flatMap(exists -> {
                        if (!exists) {
                            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token has expired or was revoked"));
                        }

                        return customerRepository.findById(customerId)
                                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Customer not found")))
                                .flatMap(customer -> refreshTokenPort.deleteToken(customerId)
                                        .then(issueTokens(customer)));
                    });
        });
    }

    private Mono<AuthResponse> issueTokens(CustomerEntity customer) {
        String accessToken = jwtService.generateAccessToken(
                customer.getId(),
                customer.getEmail(),
                customer.getRole()
        );
        String refreshToken = jwtService.generateRefreshToken(customer.getId());

        return refreshTokenPort.storeToken(customer.getId(), refreshToken)
                .thenReturn(new AuthResponse(accessToken, refreshToken, "Bearer", 15 * 60));
    }
}

