package az.yelobank.loan.domain.enums;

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
    ACTIVE,                     // Stage 9: Repayment schedule active
}

