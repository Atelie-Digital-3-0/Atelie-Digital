CREATE TABLE orders.orders (
 id uuid PRIMARY KEY,
 checkout_id uuid NOT NULL REFERENCES orders.checkouts(id),
 store_id uuid NOT NULL,
 status varchar(32) NOT NULL CHECK (status IN ('PENDING','PAID','PROCESSING','SHIPPED','DELIVERED','CANCELLED')),
 products_amount bigint NOT NULL CHECK (products_amount > 0),
 shipping_amount bigint NOT NULL CHECK (shipping_amount >= 0),
 total_amount bigint NOT NULL CHECK (total_amount::numeric = products_amount::numeric + shipping_amount::numeric),
 commission_amount bigint NOT NULL CHECK (commission_amount >= 0 AND commission_amount <= products_amount),
 delivery_address_snapshot text NOT NULL,
 origin_snapshot text NOT NULL,
 created_at timestamptz NOT NULL,
 updated_at timestamptz NOT NULL,
 UNIQUE(checkout_id, store_id)
);
CREATE INDEX ix_orders_store_created ON orders.orders(store_id,created_at DESC);
CREATE TABLE orders.order_items (
 id uuid PRIMARY KEY,
 order_id uuid NOT NULL REFERENCES orders.orders(id),
 product_id uuid NOT NULL,
 sku_id uuid,
 product_name_snapshot text NOT NULL,
 sku_snapshot text,
 unit_price_in_cents bigint NOT NULL CHECK (unit_price_in_cents > 0),
 quantity integer NOT NULL CHECK (quantity > 0),
 subtotal bigint NOT NULL CHECK (subtotal::numeric = unit_price_in_cents::numeric * quantity)
);
CREATE INDEX ix_order_item_order ON orders.order_items(order_id);
CREATE TABLE orders.shipments (
 id uuid PRIMARY KEY,
 order_id uuid NOT NULL UNIQUE REFERENCES orders.orders(id),
 status varchar(32) NOT NULL CHECK (status IN ('PENDING','LABEL_REQUESTED','LABEL_PURCHASED','LABEL_GENERATED','SHIPPED','DELIVERED','CANCELLED')),
 quote_snapshot text NOT NULL,
 quoted_amount bigint NOT NULL CHECK (quoted_amount >= 0),
 actual_amount bigint CHECK (actual_amount >= 0)
);
CREATE TABLE orders.payment_splits (
 id uuid PRIMARY KEY,
 payment_id uuid NOT NULL REFERENCES orders.payments(id),
 store_id uuid NOT NULL,
 sub_account_external_id varchar(200) NOT NULL,
 products_amount bigint NOT NULL CHECK (products_amount > 0),
 commission_amount bigint NOT NULL CHECK (commission_amount >= 0),
 transfer_amount bigint NOT NULL CHECK (transfer_amount >= 0 AND transfer_amount::numeric + commission_amount::numeric = products_amount::numeric),
 UNIQUE(payment_id, store_id),
 UNIQUE(payment_id, sub_account_external_id)
);
