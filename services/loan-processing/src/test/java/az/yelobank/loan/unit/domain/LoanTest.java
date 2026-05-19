package az.yelobank.loan.unit.domain;

import az.yelobank.loan.domain.enums.LoanStatus;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.model.Loan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for Loan domain model.
 * Tests state transitions and status validation.
 */
class LoanTest {

    @Test
    void shouldCreateLoanWithBuilder() {
        // Given
        UUID customerId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        BigDecimal amount = BigDecimal.valueOf(5000.00);
        Integer termMonths = 12;
        String purpose = "Personal loan";

        // When
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(customerId)
                .amount(amount)
                .termMonths(termMonths)
                .purpose(purpose)
                .status(LoanStatus.PENDING)
                .creditScore(null)
                .interestRate(null)
                .version(0L)
                .correlationId(correlationId)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        // Then
        assertNotNull(loan.getId());
        assertEquals(customerId, loan.getCustomerId());
        assertEquals(amount, loan.getAmount());
        assertEquals(termMonths, loan.getTermMonths());
        assertEquals(purpose, loan.getPurpose());
        assertEquals(LoanStatus.PENDING, loan.getStatus());
        assertNull(loan.getCreditScore());
        assertNull(loan.getInterestRate());
        assertEquals(0L, loan.getVersion());
        assertEquals(correlationId, loan.getCorrelationId());
        assertNotNull(loan.getCreatedAt());
        assertNotNull(loan.getUpdatedAt());
    }

    @Test
    void shouldUpdateLoanStatus() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .purpose("Personal loan")
                .status(LoanStatus.PENDING)
                .version(0L)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        // When
        loan.setStatus(LoanStatus.SCORED);
        loan.setCreditScore(720);
        loan.setUpdatedAt(LocalDateTime.now());

        // Then
        assertEquals(LoanStatus.SCORED, loan.getStatus());
        assertEquals(720, loan.getCreditScore());
        assertTrue(loan.getUpdatedAt().isAfter(loan.getCreatedAt()));
    }

    @Test
    void shouldIncrementVersionForOptimisticLocking() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.PENDING)
                .version(0L)
                .build();

        // When
        loan.setVersion(1L);

        // Then
        assertEquals(1L, loan.getVersion());
    }

    @Test
    void shouldSetInterestRateForApprovedLoan() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(10000.00))
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(750)
                .version(0L)
                .build();

        // When
        loan.setInterestRate(BigDecimal.valueOf(8.00));
        loan.setStatus(LoanStatus.OFFER_GENERATED);

        // Then
        assertEquals(BigDecimal.valueOf(8.00), loan.getInterestRate());
        assertEquals(LoanStatus.OFFER_GENERATED, loan.getStatus());
    }

    @Test
    void shouldSupportAllStatusTransitions() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.PENDING)
                .version(0L)
                .build();

        // When - simulate full loan lifecycle
        loan.setStatus(LoanStatus.SCORED);
        loan.setCreditScore(720);

        loan.setStatus(LoanStatus.OFFER_GENERATED);
        loan.setInterestRate(BigDecimal.valueOf(8.00));

        loan.setStatus(LoanStatus.OFFER_ACCEPTED);

        loan.setStatus(LoanStatus.KYC_PASSED);

        loan.setStatus(LoanStatus.DOCUMENTS_SIGNED);

        loan.setStatus(LoanStatus.APPROVED);

        loan.setStatus(LoanStatus.DISBURSED);

        loan.setStatus(LoanStatus.ACTIVE);

        // Then
        assertEquals(LoanStatus.ACTIVE, loan.getStatus());
        assertEquals(720, loan.getCreditScore());
        assertEquals(BigDecimal.valueOf(8.00), loan.getInterestRate());
    }

    @Test
    void shouldSupportRejectionStatus() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.SCORED)
                .creditScore(450) // Low score
                .version(0L)
                .build();

        // When
        loan.setStatus(LoanStatus.REJECTED);

        // Then
        assertEquals(LoanStatus.REJECTED, loan.getStatus());
        assertEquals(450, loan.getCreditScore());
    }

    @Test
    void shouldSupportKycFailureStatus() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.KYC_PENDING)
                .version(0L)
                .build();

        // When
        loan.setStatus(LoanStatus.KYC_FAILED);

        // Then
        assertEquals(LoanStatus.KYC_FAILED, loan.getStatus());
    }

    @Test
    void shouldSupportDisbursementFailureStatus() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.APPROVED)
                .version(0L)
                .build();

        // When
        loan.setStatus(LoanStatus.DISBURSED_FAILED);

        // Then
        assertEquals(LoanStatus.DISBURSED_FAILED, loan.getStatus());
    }

    @Test
    void shouldSupportPendingManualReviewStatus() {
        // Given
        Loan loan = Loan.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .amount(BigDecimal.valueOf(5000.00))
                .termMonths(12)
                .status(LoanStatus.KYC_PENDING)
                .version(0L)
                .build();

        // When
        loan.setStatus(LoanStatus.PENDING_MANUAL_REVIEW);

        // Then
        assertEquals(LoanStatus.PENDING_MANUAL_REVIEW, loan.getStatus());
    }

    @Test
    void shouldSettersAndGettersWorkCorrectly() {
        // Given
        Loan loan = new Loan();

        // When
        UUID id = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        BigDecimal amount = BigDecimal.valueOf(7500.00);
        Integer termMonths = 24;
        String purpose = "Home renovation";
        LoanStatus status = LoanStatus.PENDING;
        Integer creditScore = 680;
        BigDecimal interestRate = BigDecimal.valueOf(10.00);
        Long version = 5L;
        UUID correlationId = UUID.randomUUID();
        LocalDateTime createdAt = LocalDateTime.now();
        LocalDateTime updatedAt = LocalDateTime.now().plusMinutes(5);

        loan.setId(id);
        loan.setCustomerId(customerId);
        loan.setAmount(amount);
        loan.setTermMonths(termMonths);
        loan.setPurpose(purpose);
        loan.setStatus(status);
        loan.setCreditScore(creditScore);
        loan.setInterestRate(interestRate);
        loan.setVersion(version);
        loan.setCorrelationId(correlationId);
        loan.setCreatedAt(createdAt);
        loan.setUpdatedAt(updatedAt);

        // Then
        assertEquals(id, loan.getId());
        assertEquals(customerId, loan.getCustomerId());
        assertEquals(amount, loan.getAmount());
        assertEquals(termMonths, loan.getTermMonths());
        assertEquals(purpose, loan.getPurpose());
        assertEquals(status, loan.getStatus());
        assertEquals(creditScore, loan.getCreditScore());
        assertEquals(interestRate, loan.getInterestRate());
        assertEquals(version, loan.getVersion());
        assertEquals(correlationId, loan.getCorrelationId());
        assertEquals(createdAt, loan.getCreatedAt());
        assertEquals(updatedAt, loan.getUpdatedAt());
    }
}
