CREATE TABLE orders.shipping_quotes (
    id uuid PRIMARY KEY,
    customer_id uuid NOT NULL,
    store_id uuid NOT NULL,
    address_id uuid NOT NULL,
    composition_hash varchar(64) NOT NULL,
    service_id varchar(128) NOT NULL,
    price_in_cents bigint NOT NULL CHECK (price_in_cents >= 0),
    origin_snapshot text NOT NULL,
    destination_snapshot text NOT NULL,
    provider_snapshot text NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX ix_shipping_quotes_customer_expiry
    ON orders.shipping_quotes(customer_id, expires_at);
