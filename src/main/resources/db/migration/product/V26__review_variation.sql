ALTER TABLE product.reviews
    ADD COLUMN variation_id UUID REFERENCES product.product_variations(id),
    ADD COLUMN variant_name VARCHAR(200);
