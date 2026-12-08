package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.KycServicePort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.port.out.MetricsPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.KycOrchestrationService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.client.KycVerificationResponse;
import az.yelobank.loan.infrastructure.persistence.entity.CustomerEntity;
import java.math.BigDecimal;
import az.yelobank.loan.infrastructure.persistence.repository.CustomerR2dbcRepository;
import az.yelobank.loan.infrastructure.persistence.repository.KycVerificationR2dbcRepository;
import az.yelobank.loan.infrastructure.web.dto.response.LoanResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.security.access.AccessDeniedException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for KycOrchestrationService.
 * Tests KYC processing with pass/fail scenarios including FIN-prefix deterministic outcomes.
 */
@ExtendWith(MockitoExtension.class)
class KycOrchestrationServiceTest {

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private CustomerR2dbcRepository customerRepository;

    @Mock
    private KycVerificationR2dbcRepository kycVerificationRepository;

    @Mock
    private KycServicePort kycServicePort;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private MetricsPort metricsPort;

    @Mock
    private TransactionalOperator transactionalOperator;

    @Mock
    private FilePart selfie;

    @Mock
    private FilePart documentFront;

    @Mock
    private FilePart documentBack;

    private KycOrchestrationService kycOrchestrationService;

    private UUID loanId;
    private UUID customerId;
    private Loan loan;
    private CustomerEntity customer;
    private KycVerificationResponse kycResponse;

    @BeforeEach
    void setUp() {
        kycOrchestrationService = new KycOrchestrationService(
                loanRepository, customerRepository, kycVerificationRepository,
                kycServicePort, auditLogService, metricsPort, transactionalOperator
        );
        when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        loan = new Loan();
        loan.setId(loanId);
        loan.setCustomerId(customerId);
        loan.setAmount(java.math.BigDecimal.valueOf(5000));
        loan.setTermMonths(12);
        loan.setPurpose("Personal loan");
        loan.setStatus(LoanStatus.OFFER_ACCEPTED);
        loan.setCreditScore(750);
        loan.setInterestRate(BigDecimal.valueOf(12.5));
        loan.setCorrelationId(UUID.randomUUID());
        loan.setCreatedAt(LocalDateTime.now());
        loan.setUpdatedAt(LocalDateTime.now());

        customer = new CustomerEntity();
        customer.setId(customerId);
        customer.setFullName("Test User");
        customer.setFinCode("7712345"); // FIN prefix 77 = PASS
        customer.setEmail("test@example.com");
        customer.setPhone("+994500000000");
        customer.setPasswordHash("encodedPassword");
        customer.setRole("CUSTOMER");

        kycResponse = new KycVerificationResponse();
        kycResponse.setMatchScore(0.91);
        kycResponse.setVerificationStatus("VERIFIED");
        kycResponse.setExtractedData(new KycVerificationResponse.ExtractedData(
                "Test User", "7712345", "1990-05-15", "2030-01-01"
        ));
    }

    @Test
    void shouldProcessKycWithPassingScore() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.just(customer));
        when(kycServicePort.verify(any(), any(), any(), anyString())).thenReturn(Mono.just(kycResponse));
        when(kycVerificationRepository.save(any())).thenReturn(Mono.empty());
        doNothing().when(metricsPort).incrementKycPassed();

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectNextMatches(response -> 
                        response.getId().equals(loanId)
                        && response.getCustomerId().equals(customerId)
                        && response.getStatus().equals(LoanStatus.KYC_PASSED.name()))
                .verifyComplete();

        // Then
        verify(kycServicePort).verify(selfie, documentFront, documentBack, "7712345");
        verify(metricsPort).incrementKycPassed();
        verify(metricsPort, never()).incrementKycFailed();
    }

    @Test
    void shouldProcessKycWithFailingScore() {
        // Given
        customer.setFinCode("3312345"); // FIN prefix 33 = FAIL
        kycResponse.setMatchScore(0.60);
        kycResponse.setVerificationStatus("FAILED");

        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.just(customer));
        when(kycServicePort.verify(any(), any(), any(), anyString())).thenReturn(Mono.just(kycResponse));
        when(kycVerificationRepository.save(any())).thenReturn(Mono.empty());
        doNothing().when(metricsPort).incrementKycFailed();

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectNextMatches(response -> 
                        response.getId().equals(loanId)
                        && response.getStatus().equals(LoanStatus.PENDING_MANUAL_REVIEW.name()))
                .verifyComplete();

        // Then
        verify(kycServicePort).verify(selfie, documentFront, documentBack, "3312345");
        verify(metricsPort).incrementKycFailed();
        verify(metricsPort).incrementKycManualReview();
        verify(metricsPort, never()).incrementKycPassed();
    }

    @Test
    void shouldRejectKycForNonOwner() {
        // Given
        UUID differentCustomerId = UUID.randomUUID();
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, differentCustomerId, selfie, documentFront, documentBack))
                .expectError(AccessDeniedException.class)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanRepository, never()).update(any());
    }

    @Test
    void shouldRejectKycForNonExistentLoan() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.empty());

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectErrorMatches(error -> error.getMessage().contains("Loan not found"))
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
    }

    @Test
    void shouldHandleKycServiceError() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.just(customer));
        when(kycServicePort.verify(any(), any(), any(), anyString())).thenReturn(Mono.error(new RuntimeException("KYC service error")));

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(kycServicePort).verify(selfie, documentFront, documentBack, "7712345");
    }

    @Test
    void shouldHandleCustomerNotFoundError() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.empty());

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectError(AccessDeniedException.class)
                .verify();

        // Then
        verify(customerRepository).findById(customerId);
    }

    @Test
    void shouldTransitionToKycPendingBeforeVerification() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.just(customer));
        when(kycServicePort.verify(any(), any(), any(), anyString())).thenReturn(Mono.just(kycResponse));
        when(kycVerificationRepository.save(any())).thenReturn(Mono.empty());
        doNothing().when(metricsPort).incrementKycPassed();

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectNextMatches(response -> response.getStatus().equals(LoanStatus.KYC_PASSED.name()))
                .verifyComplete();

        // Then
        verify(auditLogService, atLeastOnce()).logStatusChange(
                eq(loanId), any(), eq(LoanStatus.KYC_PENDING), anyString(), any(), anyString()
        );
    }

    @Test
    void shouldSaveKycVerificationRecord() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());
        when(customerRepository.findById(customerId)).thenReturn(Mono.just(customer));
        when(kycServicePort.verify(any(), any(), any(), anyString())).thenReturn(Mono.just(kycResponse));
        when(kycVerificationRepository.save(any())).thenReturn(Mono.empty());
        doNothing().when(metricsPort).incrementKycPassed();

        // When
        StepVerifier.create(kycOrchestrationService.processKyc(loanId, customerId, selfie, documentFront, documentBack))
                .expectNextCount(1)
                .verifyComplete();

        // Then
        verify(kycVerificationRepository).save(any());
    }
}
