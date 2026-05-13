package az.yelobank.loan.infrastructure.web.controller;

import az.yelobank.loan.application.service.AuthService;
import az.yelobank.loan.infrastructure.web.dto.request.LoginRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RefreshRequest;
import az.yelobank.loan.infrastructure.web.dto.request.RegisterRequest;
import az.yelobank.loan.infrastructure.web.dto.response.AuthResponse;
import az.yelobank.loan.infrastructure.web.dto.response.RegisterResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/auth")
@Tag(name = "Authentication", description = "Customer registration, login, and token refresh APIs")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @Operation(summary = "Register customer", description = "Creates a new customer account and returns registration details.")
    public Mono<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    @Operation(summary = "Login customer", description = "Authenticates a customer and returns access and refresh tokens.")
    public Mono<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh tokens", description = "Rotates a valid refresh token and returns a new access and refresh token pair.")
    public Mono<AuthResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request);
    }
}

