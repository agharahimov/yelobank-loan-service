package az.yelobank.loan.domain.enums;

import az.yelobank.loan.domain.exception.InvalidLoanStateException;

/**
 * Enumeration of all possible loan statuses across the 9-stage workflow.
 */
public enum LoanStatus {
    PENDING,                    // Stage 1: Initial application
    SCORED,                     // Stage 2: Credit score received
    SCORING_FAILED,             // Stage 2: Credit bureau or customer identity lookup failed
    REJECTED,                   // Stage 2: Score < 500
    OFFER_GENERATED,            // Stage 3: Offer calculated and saved
    OFFER_ACCEPTED,             // Stage 4: Customer accepts offer
    KYC_PENDING,                // Stage 5: Customer submitted KYC documents
    KYC_PASSED,                 // Stage 5: Biometric verification passed
    KYC_FAILED,                 // Stage 5: Biometric verification failed
    PENDING_MANUAL_REVIEW,      // Stage 5: Manual review required
    DOCUMENTS_SIGNED,           // Stage 6: E-signature completed
    APPROVED,                   // Stage 7: Final approval
    DISBURSED,                  // Stage 8: Money transferred
    DISBURSED_FAILED,           // Stage 8: Disbursement failed and requires manual intervention
    ACTIVE;                     // Stage 9: Repayment schedule active

    public boolean canTransitionTo(LoanStatus next) {
        return switch (this) {
            case PENDING -> next == SCORED || next == SCORING_FAILED || next == REJECTED;
            case SCORING_FAILED -> next == PENDING || next == SCORED || next == REJECTED;
            case SCORED -> next == OFFER_GENERATED || next == REJECTED;
            case OFFER_GENERATED -> next == OFFER_ACCEPTED;
            case OFFER_ACCEPTED -> next == KYC_PENDING;
            case KYC_PENDING -> next == KYC_PASSED || next == KYC_FAILED;
            case KYC_FAILED -> next == PENDING_MANUAL_REVIEW;
            case PENDING_MANUAL_REVIEW -> next == KYC_PASSED || next == REJECTED;
            case KYC_PASSED -> next == DOCUMENTS_SIGNED;
            case DOCUMENTS_SIGNED -> next == APPROVED;
            case APPROVED -> next == DISBURSED || next == DISBURSED_FAILED;
            case DISBURSED_FAILED -> next == APPROVED || next == DISBURSED;
            case DISBURSED -> next == ACTIVE;
            case REJECTED, ACTIVE -> false;
        };
    }

    public void requireTransitionTo(LoanStatus next) {
        if (!canTransitionTo(next)) {
            throw new InvalidLoanStateException("Loan status cannot transition from " + this + " to " + next);
        }
    }
}

