package az.yelobank.loan.infrastructure.web.controller;

import az.yelobank.loan.application.service.AuthService;
import az.yelobank.loan.infrastructure.web.dto.request.RegisterRequest;
import az.yelobank.loan.infrastructure.web.dto.response.RegisterResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@Profile("local-demo")
public class DemoStaffProvisioningController {

    private final AuthService authService;
    private final String provisioningToken;

    public DemoStaffProvisioningController(
            AuthService authService,
            @Value("${demo.staff.provisioning-token:}") String provisioningToken) {
        this.authService = authService;
        this.provisioningToken = provisioningToken;
    }

    @PostMapping("/auth/demo/officers")
    @Operation(summary = "Provision local demo loan officer", description = "Creates a loan officer only when the local-demo profile and provisioning token are configured.")
    public Mono<RegisterResponse> provisionOfficer(
            @RequestHeader("X-Demo-Provisioning-Token") String suppliedToken,
            @Valid @RequestBody RegisterRequest request) {
        if (!StringUtils.hasText(provisioningToken)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Demo staff provisioning is not configured"));
        }
        boolean matches = MessageDigest.isEqual(
                provisioningToken.getBytes(StandardCharsets.UTF_8),
                suppliedToken.getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid provisioning token"));
        }
        return authService.provisionDemoOfficer(request);
    }
}
