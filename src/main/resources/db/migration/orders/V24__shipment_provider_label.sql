ALTER TABLE orders.shipments ADD COLUMN provider_label_id varchar(100);
ALTER TABLE orders.shipments ADD COLUMN print_url text;
CREATE UNIQUE INDEX uk_shipments_provider_label_id ON orders.shipments(provider_label_id)
    WHERE provider_label_id IS NOT NULL;
