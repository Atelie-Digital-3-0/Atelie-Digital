CREATE TABLE product.stock_reservations (
    checkout_id UUID PRIMARY KEY,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT chk_stock_reservation_status
        CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED'))
);

CREATE TABLE product.stock_reservation_items (
    checkout_id UUID NOT NULL,
    product_id UUID NOT NULL,
    variation_id UUID NOT NULL,
    quantity INTEGER NOT NULL,
    PRIMARY KEY (checkout_id, variation_id),
    CONSTRAINT fk_stock_reservation
        FOREIGN KEY (checkout_id) REFERENCES product.stock_reservations(checkout_id),
    CONSTRAINT fk_stock_reservation_product
        FOREIGN KEY (product_id) REFERENCES product.products(id),
    CONSTRAINT fk_stock_reservation_variation
        FOREIGN KEY (variation_id) REFERENCES product.product_variations(id),
    CONSTRAINT chk_stock_reservation_quantity CHECK (quantity > 0)
);

CREATE INDEX idx_stock_reservation_items_variation
    ON product.stock_reservation_items(variation_id);
