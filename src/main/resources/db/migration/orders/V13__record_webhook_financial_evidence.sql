
ALTER TABLE orders.webhook_events
    ADD COLUMN amount BIGINT,
    ADD COLUMN fee BIGINT,
    ADD CONSTRAINT ck_orders_webhook_amount CHECK (amount IS NULL OR amount > 0),
    ADD CONSTRAINT ck_orders_webhook_fee CHECK (fee IS NULL OR fee >= 0);
