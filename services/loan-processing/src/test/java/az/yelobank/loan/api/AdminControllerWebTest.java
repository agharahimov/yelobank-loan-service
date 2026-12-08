package az.yelobank.loan.api;

import az.yelobank.loan.infrastructure.web.controller.AdminController;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.OutboxEventPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.security.JwtService;
import az.yelobank.loan.infrastructure.security.JwtAuthenticationFilter;
import az.yelobank.loan.infrastructure.security.SecurityConfig;
import az.yelobank.loan.infrastructure.web.dto.request.ManualReviewRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@WebFluxTest(controllers = AdminController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@ActiveProfiles("test")
class AdminControllerWebTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private LoanRepositoryPort loanRepositoryPort;

    @MockBean
    private AuditLogService auditLogService;

    @MockBean
    private OutboxEventPort outboxEventPort;

    @MockBean
    private TransactionalOperator transactionalOperator;

    @MockBean
    private JwtService jwtService;

    private UUID loanId = UUID.randomUUID();
    private UUID customerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(outboxEventPort.append(anyString(), any(), any(), anyMap())).thenReturn(Mono.empty());
    }

    private Loan createLoan(LoanStatus status) {
        Loan loan = new Loan();
        loan.setId(loanId);
        loan.setCustomerId(customerId);
        loan.setAmount(BigDecimal.valueOf(5000));
        loan.setTermMonths(12);
        loan.setPurpose("Personal loan");
        loan.setStatus(status);
        loan.setCorrelationId(UUID.randomUUID());
        loan.setCreatedAt(LocalDateTime.now());
        loan.setUpdatedAt(LocalDateTime.now());
        return loan;
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void shouldApproveLoanManually() {
        Loan loan = createLoan(LoanStatus.PENDING_MANUAL_REVIEW);
        ManualReviewRequest request = new ManualReviewRequest("APPROVE", "Valid documents");

        when(loanRepositoryPort.findByIdForUpdate(eq(loanId))).thenReturn(Mono.just(loan));
        when(loanRepositoryPort.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("KYC_PASSED");
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void shouldRejectLoanManually() {
        Loan loan = createLoan(LoanStatus.PENDING_MANUAL_REVIEW);
        ManualReviewRequest request = new ManualReviewRequest("REJECT", "Insufficient documents");

        when(loanRepositoryPort.findByIdForUpdate(eq(loanId))).thenReturn(Mono.just(loan));
        when(loanRepositoryPort.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("REJECTED");
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void shouldReturn404ForNonExistentLoan() {
        ManualReviewRequest request = new ManualReviewRequest("APPROVE", "Valid documents");

        when(loanRepositoryPort.findByIdForUpdate(eq(loanId))).thenReturn(Mono.empty());

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void shouldReturn401ForUnauthorizedAccess() {
        ManualReviewRequest request = new ManualReviewRequest("APPROVE", "Valid documents");

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    @WithMockUser(username = "customer", roles = {"CUSTOMER"})
    void shouldReturn403ForCustomerRole() {
        ManualReviewRequest request = new ManualReviewRequest("APPROVE", "Valid documents");

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void shouldRejectInvalidManualReviewDecisionAndReason() {
        ManualReviewRequest request = new ManualReviewRequest("MAYBE", " ");

        webTestClient.put()
                .uri("/api/v1/admin/loans/{id}/review", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.fieldErrors.decision").exists()
                .jsonPath("$.fieldErrors.notes").exists();

        verify(loanRepositoryPort, never()).findByIdForUpdate(any());
    }
}