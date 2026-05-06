CREATE TABLE repayment_schedule (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    loan_id UUID NOT NULL REFERENCES loans(id),
    installment_number INTEGER NOT NULL,
    due_date DATE NOT NULL,
    principal_amount DECIMAL(15,2) NOT NULL,
    interest_amount DECIMAL(15,2) NOT NULL,
    total_amount DECIMAL(15,2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    CONSTRAINT uq_repayment_schedule_loan_installment UNIQUE (loan_id, installment_number)
);

CREATE INDEX idx_repayment_schedule_loan_id ON repayment_schedule(loan_id);
CREATE INDEX idx_repayment_schedule_due_date ON repayment_schedule(due_date);
CREATE INDEX idx_repayment_schedule_status ON repayment_schedule(status);

