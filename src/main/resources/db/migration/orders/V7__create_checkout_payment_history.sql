CREATE TABLE orders.checkouts (
 id uuid PRIMARY KEY,
 customer_id uuid NOT NULL,
 status varchar(32) NOT NULL CHECK (status IN ('CREATING','PENDING_PAYMENT','CANCEL_REQUESTED','PAID','CANCELLED')),
 idempotency_key varchar(200) NOT NULL CHECK (length(trim(idempotency_key)) > 0),
 request_hash varchar(64) NOT NULL,
 products_amount bigint NOT NULL CHECK (products_amount > 0),
 shipping_amount bigint NOT NULL CHECK (shipping_amount >= 0),
 commission_amount bigint NOT NULL CHECK (commission_amount >= 0 AND commission_amount <= products_amount),
 total_amount bigint NOT NULL CHECK (total_amount > 0 AND total_amount::numeric = products_amount::numeric + shipping_amount::numeric),
 created_at timestamptz NOT NULL,
 updated_at timestamptz NOT NULL,
 cancel_requested_at timestamptz,
 paid_at timestamptz,
 reconciliation_required boolean NOT NULL DEFAULT false,
 version bigint NOT NULL DEFAULT 0,
 CONSTRAINT uk_checkout_customer_key UNIQUE (customer_id, idempotency_key)
);
CREATE INDEX ix_checkout_customer_created ON orders.checkouts(customer_id, created_at DESC);
CREATE TABLE orders.payments (
 id uuid PRIMARY KEY,
 checkout_id uuid NOT NULL REFERENCES orders.checkouts(id),
 attempt_number integer NOT NULL CHECK (attempt_number > 0),
 correlation_id uuid NOT NULL UNIQUE,
 provider_external_id varchar(200) UNIQUE,
 status varchar(32) NOT NULL CHECK (status IN ('CREATING','PENDING','CREATION_UNKNOWN','PAID','EXPIRED','CANCELLED','FAILED')),
 amount bigint NOT NULL CHECK (amount > 0),
 expected_fee bigint NOT NULL CHECK (expected_fee >= 0),
 actual_fee bigint CHECK (actual_fee >= 0),
 paid_at timestamptz,
 expires_at timestamptz,
 br_code text,
 br_code_base64 text,
 provider_status varchar(64),
 next_reconcile_at timestamptz,
 last_error_code varchar(100),
 created_at timestamptz NOT NULL,
 updated_at timestamptz NOT NULL,
 version bigint NOT NULL DEFAULT 0,
 CONSTRAINT uk_payment_checkout_attempt UNIQUE (checkout_id, attempt_number)
);
-- Unknown creation is still liquidatable: never create another charge blindly.
CREATE UNIQUE INDEX uk_payment_active_checkout ON orders.payments(checkout_id)
 WHERE status IN ('CREATING','PENDING','CREATION_UNKNOWN');
CREATE INDEX ix_payment_reconcile ON orders.payments(status, next_reconcile_at, id);
CREATE INDEX ix_payment_expiry ON orders.payments(expires_at) WHERE status = 'PENDING';
