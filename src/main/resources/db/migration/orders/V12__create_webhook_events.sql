CREATE TABLE orders.webhook_events (
    id UUID PRIMARY KEY,
    event_id VARCHAR(200) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    payment_external_id VARCHAR(200) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_orders_webhook_event_id UNIQUE (event_id)
);
CREATE INDEX ix_orders_webhook_pending ON orders.webhook_events (received_at)
    WHERE processed_at IS NULL;
