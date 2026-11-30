package br.com.ateliedigital.product.api;

import java.util.UUID;

/** Public Product-module API used to resolve checkout product data. */
public interface ProductCatalog {
    ProductSnapshot find(UUID productId, UUID variationId);
}
