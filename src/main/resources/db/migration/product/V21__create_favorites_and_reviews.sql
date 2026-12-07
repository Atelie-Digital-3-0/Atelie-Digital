-- FAVORITES

CREATE TABLE product.favorites (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL,
    product_id  UUID NOT NULL,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_favorites_account
        FOREIGN KEY (user_id) REFERENCES accounts.accounts(id) ON DELETE CASCADE,
    CONSTRAINT fk_favorites_product
        FOREIGN KEY (product_id) REFERENCES product.products(id) ON DELETE CASCADE,
    CONSTRAINT uq_favorite_user_product
        UNIQUE (user_id, product_id)
);

CREATE INDEX idx_favorites_user_id
    ON product.favorites(user_id);

CREATE INDEX idx_favorites_product_id
    ON product.favorites(product_id);


-- REVIEWS

CREATE TABLE product.reviews (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL,
    product_id  UUID NOT NULL,
    rating      INTEGER NOT NULL,
    comment     TEXT NULL,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP,

    CONSTRAINT fk_reviews_account
        FOREIGN KEY (user_id) REFERENCES accounts.accounts(id) ON DELETE CASCADE,
    CONSTRAINT fk_reviews_product
        FOREIGN KEY (product_id) REFERENCES product.products(id) ON DELETE CASCADE,
    CONSTRAINT uq_review_user_product
        UNIQUE (user_id, product_id),
    CONSTRAINT chk_reviews_rating_range
        CHECK (rating >= 1 AND rating <= 5)
);

CREATE INDEX idx_reviews_product_id
    ON product.reviews(product_id);

CREATE INDEX idx_reviews_user_id
    ON product.reviews(user_id);
