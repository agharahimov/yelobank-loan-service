CREATE TABLE loan_idempotency (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id UUID NOT NULL REFERENCES customers(id),
    idempotency_key UUID NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    loan_id UUID NOT NULL REFERENCES loans(id),
    response_body TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_loan_idempotency_customer_key UNIQUE (customer_id, idempotency_key)
);

CREATE INDEX idx_loan_idempotency_loan_id ON loan_idempotency(loan_id);
