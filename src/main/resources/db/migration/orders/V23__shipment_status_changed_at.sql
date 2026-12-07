ALTER TABLE orders.shipments
    ADD COLUMN status_changed_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX ix_shipments_status_changed_at
    ON orders.shipments (status, status_changed_at);
