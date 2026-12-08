CREATE TABLE notification_deliveries (
    idempotency_key UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    notification_type VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    message TEXT NOT NULL,
    delivered_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_notification_deliveries_customer_time
    ON notification_deliveries(customer_id, delivered_at DESC);
