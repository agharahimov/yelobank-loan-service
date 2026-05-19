package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.port.out.EventPublisherPort;
import az.yelobank.loan.application.port.out.LoanOfferRepositoryPort;
import az.yelobank.loan.application.port.out.LoanRepositoryPort;
import az.yelobank.loan.application.service.AuditLogService;
import az.yelobank.loan.application.service.OfferGenerationService;
import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.domain.model.LoanOffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for OfferGenerationService.
 * Tests interest rate calculation logic and offer generation.
 */
@ExtendWith(MockitoExtension.class)
class OfferGenerationServiceTest {

    @Mock
    private LoanRepositoryPort loanRepository;

    @Mock
    private LoanOfferRepositoryPort offerRepository;

    @Mock
    private EventPublisherPort eventPublisher;

    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private OfferGenerationService offerGenerationService;

    private Loan scoredLoan;
    private UUID loanId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        loanId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        scoredLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .purpose("Personal loan")
                .status(LoanStatus.SCORED)
                .creditScore(720)
                .version(0L)
                .correlationId(UUID.randomUUID())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    @Test
    void shouldGenerateOfferForScoredLoan() {
        // Given
        LoanOffer expectedOffer = LoanOffer.builder()
                .id(UUID.randomUUID())
                .loanId(loanId)
                .offeredAmount(scoredLoan.getAmount())
                .interestRate(BigDecimal.valueOf(8)) // score > 700 gives 8%
                .termMonths(scoredLoan.getTermMonths())
                .monthlyPayment(new BigDecimal("125.00"))
                .totalPayable(new BigDecimal("1500.00"))
                .expiresAt(LocalDateTime.now().plusDays(7))
                .createdAt(LocalDateTime.now())
                .build();

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(scoredLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenReturn(Mono.just(expectedOffer));
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(scoredLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextCount(1)
                .verifyComplete();

        // Then
        verify(loanRepository, times(2)).findById(loanId);
        verify(offerRepository).save(any(LoanOffer.class));
        verify(loanRepository, times(2)).update(any(Loan.class));
        verify(eventPublisher).publishLoanOfferGenerated(anyString(), anyString());
        verify(auditLogService).logStatusChange(any(), eq(LoanStatus.SCORED), eq(LoanStatus.OFFER_GENERATED), anyString(), any(), anyString());
    }

    @Test
    void shouldRejectOfferGenerationForNonScoredLoan() {
        // Given
        Loan pendingLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.PENDING) // Wrong status
                .version(0L)
                .build();

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(pendingLoan));

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectError(InvalidLoanStateException.class)
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(offerRepository, never()).save(any(LoanOffer.class));
        verify(loanRepository, never()).update(any(Loan.class));
    }

    @Test
    void shouldCalculateInterestRateWithExcellentCreditScore() {
        // Given
        Loan excellentCreditLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(750) // > 700, so -2% from base 10% = 8%
                .version(0L)
                .build();

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(excellentCreditLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(excellentCreditLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> offer.getInterestRate().compareTo(BigDecimal.valueOf(8.00)) == 0)
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldCalculateInterestRateWithHighAmountPremium() {
        // Given
        Loan highAmountLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(15000.00)) // > 10000, so +1% from base 10% = 11%
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(650) // Not > 700, no discount
                .version(0L)
                .build();

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(highAmountLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(highAmountLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> offer.getInterestRate().compareTo(BigDecimal.valueOf(11.00)) == 0)
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldCalculateInterestRateWithBothDiscountAndPremium() {
        // Given
        Loan complexLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(12000.00)) // > 10000, so +1%
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(720) // > 700, so -2%
                .version(0L)
                .build();
        // Base 10% + 1% - 2% = 9%

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(complexLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(complexLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> offer.getInterestRate().compareTo(BigDecimal.valueOf(9.00)) == 0)
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldCalculateInterestRateWithBaseRateOnly() {
        // Given
        Loan baseRateLoan = Loan.builder()
                .id(loanId)
                .customerId(customerId)
                .amount(BigDecimal.valueOf(5000.00)) // Not > 10000, no premium
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(650) // Not > 700, no discount
                .version(0L)
                .build();
        // Base 10% = 10%

        when(loanRepository.findById(loanId)).thenReturn(Mono.just(baseRateLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(baseRateLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> offer.getInterestRate().compareTo(BigDecimal.valueOf(10.00)) == 0)
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldCalculateMonthlyPaymentCorrectly() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(scoredLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(scoredLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> {
                    // Verify monthly payment is calculated
                    BigDecimal monthlyPayment = offer.getMonthlyPayment();
                    BigDecimal totalPayable = offer.getTotalPayable();
                    
                    // Total payable should be monthly payment * term months
                    BigDecimal expectedTotal = monthlyPayment.multiply(BigDecimal.valueOf(12));
                    
                    return monthlyPayment.compareTo(BigDecimal.ZERO) > 0 
                            && totalPayable.compareTo(expectedTotal) == 0;
                })
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldSetOfferExpirationTo7Days() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(scoredLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenAnswer(invocation -> {
            LoanOffer offer = invocation.getArgument(0);
            return Mono.just(offer);
        });
        when(loanRepository.update(any(Loan.class))).thenReturn(Mono.just(scoredLoan));
        when(eventPublisher.publishLoanOfferGenerated(anyString(), anyString())).thenReturn(Mono.empty());
        when(auditLogService.logStatusChange(any(), any(), any(), anyString(), any(), anyString())).thenReturn(Mono.empty());

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectNextMatches(offer -> {
                    LocalDateTime now = LocalDateTime.now();
                    LocalDateTime expectedExpiry = now.plusDays(7);
                    
                    // Allow 1 second tolerance
                    return offer.getExpiresAt().isAfter(expectedExpiry.minusSeconds(1))
                            && offer.getExpiresAt().isBefore(expectedExpiry.plusSeconds(1));
                })
                .verifyComplete();

        // Then
        verify(offerRepository).save(any(LoanOffer.class));
    }

    @Test
    void shouldHandleLoanRepositoryError() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.error(new RuntimeException("Database error")));

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(offerRepository, never()).save(any(LoanOffer.class));
    }

    @Test
    void shouldHandleOfferRepositoryError() {
        // Given
        when(loanRepository.findById(loanId)).thenReturn(Mono.just(scoredLoan));
        when(offerRepository.save(any(LoanOffer.class))).thenReturn(Mono.error(new RuntimeException("Offer save error")));

        // When
        StepVerifier.create(offerGenerationService.generateOffer(loanId))
                .expectError(RuntimeException.class)
                .verify();

        // Then
        verify(loanRepository).findById(loanId);
        verify(offerRepository).save(any(LoanOffer.class));
    }
}
