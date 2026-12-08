package az.yelobank.loan.api;

import az.yelobank.loan.infrastructure.web.controller.LoanController;
import az.yelobank.loan.infrastructure.persistence.repository.AuditLogR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.RepaymentScheduleR2dbcRepository;
import az.yelobank.loan.application.service.LoanApplicationService;
import az.yelobank.loan.application.service.OfferAcceptanceService;
import az.yelobank.loan.application.service.KycOrchestrationService;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.FinalApprovalService;
import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.infrastructure.security.JwtService;
import az.yelobank.loan.infrastructure.security.JwtAuthenticationFilter;
import az.yelobank.loan.infrastructure.security.SecurityConfig;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.persistence.entity.AuditLogEntity;
import az.yelobank.loan.infrastructure.web.dto.request.LoanApplicationRequest;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@WebFluxTest(controllers = LoanController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@ActiveProfiles("test")
class LoanControllerWebTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private LoanApplicationService loanApplicationService;

    @MockBean
    private OfferAcceptanceService offerAcceptanceService;

    @MockBean
    private KycOrchestrationService kycOrchestrationService;

    @MockBean
    private AuditLogService auditLogService;

    @MockBean
    private FinalApprovalService finalApprovalService;

    @MockBean
    private LoanRepositoryPort loanRepositoryPort;

    @MockBean
    private LoanOfferRepositoryPort loanOfferRepositoryPort;

    @MockBean
    private RepaymentScheduleR2dbcRepository repaymentScheduleRepository;

    @MockBean
    private AuditLogR2dbcRepository auditLogRepository;

    @MockBean
    private JwtService jwtService;

    @MockBean
    private TransactionalOperator transactionalOperator;

    private UUID customerId = UUID.randomUUID();
    private UUID loanId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private LoanResponse createLoanResponse() {
        return LoanResponse.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000))
                .termMonths(12)
                .purpose("Personal loan")
                .status("PENDING")
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    // ========== UNAUTHORIZED TESTS (No JWT Token) ==========

    @Test
    void shouldReturn401ForMissingAuthorizationOnSubmit() {
        LoanApplicationRequest request = new LoanApplicationRequest(BigDecimal.valueOf(5000), 12, "Personal loan");

        webTestClient.post()
                .uri("/api/v1/loans")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn401ForMissingAuthorizationOnGetLoan() {
        webTestClient.get()
                .uri("/api/v1/loans/{id}", loanId)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn401ForMissingAuthorizationOnGetOffer() {
        webTestClient.get()
                .uri("/api/v1/loans/{id}/offer", loanId)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn401ForMissingAuthorizationOnAcceptOffer() {
        webTestClient.post()
                .uri("/api/v1/loans/{id}/offer/accept", loanId)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void shouldReturn401ForMissingAuthorizationOnSignDocuments() {
        webTestClient.post()
                .uri("/api/v1/loans/{id}/sign", loanId)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    // ========== AUTHENTICATED TESTS (With JWT Token) ==========

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldSubmitLoanApplication() {
        LoanApplicationRequest request = new LoanApplicationRequest(BigDecimal.valueOf(5000), 12, "Personal loan");
        LoanResponse response = createLoanResponse();

        when(loanApplicationService.submitApplication(any(UUID.class), any(UUID.class), any(LoanApplicationRequest.class)))
                .thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/loans")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.id").isEqualTo(loanId.toString())
                .jsonPath("$.amount").isEqualTo(5000)
                .jsonPath("$.status").isEqualTo("PENDING");
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldReturn400ForSubmitWithoutIdempotencyKey() {
        LoanApplicationRequest request = new LoanApplicationRequest(BigDecimal.valueOf(5000), 12, "Personal loan");

        webTestClient.post()
                .uri("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldAcceptOffer() {
        LoanResponse response = createLoanResponse();
        response.setStatus("OFFER_ACCEPTED");

        when(offerAcceptanceService.acceptOffer(eq(loanId), any(UUID.class)))
                .thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/loans/{id}/offer/accept", loanId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("OFFER_ACCEPTED");
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldRejectOutOfRangeAmountBeforeCallingService() {
        LoanApplicationRequest request = new LoanApplicationRequest(BigDecimal.valueOf(-1), 12, "Personal loan");

        webTestClient.post()
                .uri("/api/v1/loans")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.message").isEqualTo("Request validation failed")
                .jsonPath("$.fieldErrors.amount").exists();

        org.mockito.Mockito.verify(loanApplicationService, org.mockito.Mockito.never())
                .submitApplication(any(UUID.class), any(UUID.class), any(LoanApplicationRequest.class));
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "ADMIN")
    void shouldRejectNonCustomerRoleFromCustomerLoanRoutes() {
        webTestClient.get()
                .uri("/api/v1/loans/{id}", loanId)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldReturnPaginatedStatusHistoryWithoutInternalAuditFields() {
        UUID authenticatedCustomerId = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        Loan loan = Loan.builder().id(loanId).customerId(authenticatedCustomerId).build();
        AuditLogEntity auditEntry = AuditLogEntity.builder()
                .id(UUID.randomUUID())
                .loanId(loanId)
                .previousStatus("PENDING")
                .newStatus("SCORED")
                .changedBy("internal-officer")
                .notes("private review note")
                .timestamp(LocalDateTime.now())
                .build();
        when(loanRepositoryPort.findById(loanId)).thenReturn(Mono.just(loan));
        when(auditLogRepository.findLoanHistory(any(UUID.class), anyInt(), anyLong())).thenReturn(Flux.just(auditEntry));
        when(auditLogRepository.countByLoanId(loanId)).thenReturn(Mono.just(1L));

        webTestClient.get()
                .uri("/api/v1/loans/{id}/history", loanId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalElements").isEqualTo(1)
                .jsonPath("$.items[0].previousStatus").isEqualTo("PENDING")
                .jsonPath("$.items[0].newStatus").isEqualTo("SCORED")
                .jsonPath("$.items[0].changedBy").doesNotExist()
                .jsonPath("$.items[0].notes").doesNotExist();
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldNotReturnRepaymentScheduleForAnotherCustomer() {
        Loan loan = Loan.builder().id(loanId).customerId(UUID.randomUUID()).build();
        when(loanRepositoryPort.findById(loanId)).thenReturn(Mono.just(loan));

        webTestClient.get()
                .uri("/api/v1/loans/{id}/schedule", loanId)
                .exchange()
                .expectStatus().isForbidden();

        org.mockito.Mockito.verify(repaymentScheduleRepository, org.mockito.Mockito.never())
                .findByLoanIdOrderByInstallmentNumberAsc(loanId);
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldRejectInvalidLoanListPagination() {
        webTestClient.get()
                .uri("/api/v1/loans?page=-1&size=101")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    @WithMockUser(username = "123e4567-e89b-12d3-a456-426614174000", roles = "CUSTOMER")
    void shouldReturnSafeMessageForUnexpectedFailure() {
        LoanApplicationRequest request = new LoanApplicationRequest(BigDecimal.valueOf(5000), 12, "Personal loan");
        when(loanApplicationService.submitApplication(any(UUID.class), any(UUID.class), any(LoanApplicationRequest.class)))
                .thenReturn(Mono.error(new IllegalStateException("private database detail")));

        webTestClient.post()
                .uri("/api/v1/loans")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().is5xxServerError()
                .expectBody()
                .jsonPath("$.message").isEqualTo("An unexpected error occurred")
                .jsonPath("$.message").value(message -> org.junit.jupiter.api.Assertions
                        .assertFalse(message.toString().contains("private database detail")));
    }
}