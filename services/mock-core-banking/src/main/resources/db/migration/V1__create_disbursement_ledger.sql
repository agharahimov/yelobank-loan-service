CREATE SCHEMA IF NOT EXISTS mock_core_banking;

CREATE TABLE mock_core_banking.accounts (
    customer_id UUID PRIMARY KEY,
    balance DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL CHECK (currency = 'AZN'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE mock_core_banking.disbursements (
    idempotency_key UUID PRIMARY KEY,
    loan_id UUID NOT NULL UNIQUE,
    customer_id UUID NOT NULL,
    amount DECIMAL(15, 2) NOT NULL CHECK (amount > 0),
    currency VARCHAR(3) NOT NULL CHECK (currency = 'AZN'),
    transaction_id UUID NOT NULL UNIQUE,
    disbursed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_mock_cbs_disbursements_customer_id
    ON mock_core_banking.disbursements (customer_id);
