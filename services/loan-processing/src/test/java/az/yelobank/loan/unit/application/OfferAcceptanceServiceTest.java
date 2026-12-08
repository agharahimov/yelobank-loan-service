package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.OfferAcceptanceService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for OfferAcceptanceService.
 * Tests offer acceptance with optimistic locking and expiration checks.
 */
@ExtendWith(MockitoExtension.class)
class OfferAcceptanceServiceTest {

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private LoanOfferRepositoryPort loanOfferRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private TransactionalOperator transactionalOperator;

    private OfferAcceptanceService offerAcceptanceService;

    private UUID loanId;
    private UUID customerId;
    private UUID offerId;
    private Loan loan;
    private LoanOffer loanOffer;

    @BeforeEach
    void setUp() {
        when(transactionalOperator.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        offerAcceptanceService = new OfferAcceptanceService(
                loanRepository, loanOfferRepository, auditLogService, transactionalOperator);

        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        offerId = UUID.randomUUID();

        loan = new Loan();
        loan.setId(loanId);
        loan.setCustomerId(customerId);
        loan.setAmount(BigDecimal.valueOf(5000));
        loan.setTermMonths(12);
        loan.setPurpose("Personal loan");
        loan.setStatus(LoanStatus.OFFER_GENERATED);
        loan.setCreditScore(750);
        loan.setInterestRate(BigDecimal.valueOf(12.5));
        loan.setCorrelationId(UUID.randomUUID());
        loan.setCreatedAt(LocalDateTime.now());
        loan.setUpdatedAt(LocalDateTime.now());
        loan.setVersion(0L);

        loanOffer = new LoanOffer();
        loanOffer.setId(offerId);
        loanOffer.setLoanId(loanId);
        loanOffer.setOfferedAmount(BigDecimal.valueOf(5000));
        loanOffer.setInterestRate(BigDecimal.valueOf(12.5));
        loanOffer.setTermMonths(12);
        loanOffer.setMonthlyPayment(BigDecimal.valueOf(445.00));
        loanOffer.setTotalPayable(BigDecimal.valueOf(5340.00));
        loanOffer.setExpiresAt(LocalDateTime.now().plusHours(24));
        loanOffer.setAcceptedAt(null);
        loanOffer.setCreatedAt(LocalDateTime.now());
    }

    @Test
    void shouldAcceptValidOffer() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));

        // Mock update to increment version
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> {
            Loan loanToUpdate = invocation.getArgument(0);
            loanToUpdate.setVersion((loanToUpdate.getVersion() == null ? 0L : loanToUpdate.getVersion()) + 1);
            return Mono.just(loanToUpdate);
        });

        when(loanOfferRepository.update(any(LoanOffer.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectNextMatches(response ->
                        response.getId().equals(loanId)
                                && response.getStatus().equals(LoanStatus.OFFER_ACCEPTED.name()))
                .verifyComplete();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanOfferRepository).findByLoanId(loanId);
        verify(loanRepository).update(argThat(updatedLoan ->
                updatedLoan.getStatus() == LoanStatus.OFFER_ACCEPTED
                        && updatedLoan.getVersion() == 1L
        ));
        verify(loanOfferRepository).update(argThat(updatedOffer ->
                updatedOffer.getAcceptedAt() != null
        ));
    }


    @Test
    void shouldRejectOfferForNonExistentLoan() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectErrorMatches(error -> error instanceof LoanNotFoundException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanOfferRepository, never()).findByLoanId(any());
    }

    @Test
    void shouldRejectOfferForNonOwner() {
        // Given
        UUID differentCustomerId = UUID.randomUUID();
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, differentCustomerId))
                .expectErrorMatches(error -> error instanceof LoanNotFoundException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
    }

    @Test
    void shouldRejectExpiredOffer() {
        // Given
        loanOffer.setExpiresAt(LocalDateTime.now().minusHours(1));

        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));

        // When - Expect InvalidLoanStateException
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectErrorMatches(error -> error instanceof InvalidLoanStateException
                        && error.getMessage().contains("expired"))
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanOfferRepository).findByLoanId(loanId);
        verify(loanRepository, never()).update(any());
        verify(loanOfferRepository, never()).update(any());
    }


    @Test
    void shouldRejectAlreadyAcceptedOffer() {
        // Given
        loanOffer.setAcceptedAt(LocalDateTime.now());

        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectErrorMatches(error -> error instanceof InvalidLoanStateException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanOfferRepository).findByLoanId(loanId);
        verify(loanRepository, never()).update(any());
        verify(loanOfferRepository, never()).update(any());
    }


    @Test
    void shouldRejectOfferForInvalidLoanState() {
        // Given
        loan.setStatus(LoanStatus.PENDING);

        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectErrorMatches(error -> error instanceof InvalidLoanStateException)
                .verify();

        // Then
        verify(loanRepository).findByIdForUpdate(loanId);
        verify(loanOfferRepository, never()).findByLoanId(any());
        verify(loanRepository, never()).update(any());
    }

    @Test
    void shouldUseOptimisticLocking() {
        // Given
        loan.setVersion(5L);

        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));

        // Mock update to increment version
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> {
            Loan loanToUpdate = invocation.getArgument(0);
            loanToUpdate.setVersion(loanToUpdate.getVersion() + 1);
            return Mono.just(loanToUpdate);
        });

        when(loanOfferRepository.update(any(LoanOffer.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectNextMatches(response -> response.getStatus().equals(LoanStatus.OFFER_ACCEPTED.name()))
                .verifyComplete();

        // Then
        verify(loanRepository).update(argThat(updatedLoan -> updatedLoan.getVersion() == 6L));
    }


    @Test
    void shouldLogAuditTrail() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));
        when(loanRepository.update(any(Loan.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(loanOfferRepository.update(any(LoanOffer.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectNextCount(1)
                .verifyComplete();

        // Then
        verify(auditLogService).logStatusChange(
                loanId, LoanStatus.OFFER_GENERATED, LoanStatus.OFFER_ACCEPTED,
                customerId.toString(), loan.getCorrelationId(), "Customer accepted loan offer"
        );
    }

    @Test
    void shouldHandleRepositoryError() {
        // Given
        when(loanRepository.findByIdForUpdate(loanId)).thenReturn(Mono.just(loan));
        when(loanOfferRepository.findByLoanId(loanId)).thenReturn(Mono.just(loanOffer));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.error(new RuntimeException("Database error")));

        // When
        StepVerifier.create(offerAcceptanceService.acceptOffer(loanId, customerId))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(loanRepository).update(any());
    }
}
