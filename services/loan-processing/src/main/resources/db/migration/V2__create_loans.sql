CREATE TABLE loans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id UUID NOT NULL REFERENCES customers(id),
    amount DECIMAL(15,2) NOT NULL,
    term_months INTEGER NOT NULL,
    purpose VARCHAR(255) NOT NULL,
    status VARCHAR(64) NOT NULL,
    credit_score INTEGER,
    interest_rate DECIMAL(5,2),
    version INTEGER NOT NULL DEFAULT 0,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_loans_customer_id ON loans(customer_id);
CREATE INDEX idx_loans_status ON loans(status);
CREATE INDEX idx_loans_correlation_id ON loans(correlation_id);

