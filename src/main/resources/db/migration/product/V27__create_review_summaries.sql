CREATE TABLE product.review_summaries (
    product_id   UUID PRIMARY KEY,
    summary      TEXT NOT NULL,
    generated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_review_summaries_product
        FOREIGN KEY (product_id) REFERENCES product.products(id) ON DELETE CASCADE
);
