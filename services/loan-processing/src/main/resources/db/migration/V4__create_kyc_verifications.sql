CREATE TABLE kyc_verifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    loan_id UUID NOT NULL REFERENCES loans(id),
    customer_id UUID NOT NULL REFERENCES customers(id),
    match_score DECIMAL(4,3) NOT NULL,
    verification_status VARCHAR(64) NOT NULL,
    extracted_fin VARCHAR(32),
    verified_at TIMESTAMP NOT NULL DEFAULT NOW(),
    manual_review_required BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_kyc_verifications_loan_id ON kyc_verifications(loan_id);
CREATE INDEX idx_kyc_verifications_customer_id ON kyc_verifications(customer_id);
CREATE INDEX idx_kyc_verifications_status ON kyc_verifications(verification_status);

