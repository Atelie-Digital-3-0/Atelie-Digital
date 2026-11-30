package br.com.ateliedigital.product.api;

import java.util.UUID;

/** Immutable Product-owned view exposed to consumers such as Orders. */
public record ProductSnapshot(UUID productId, UUID skuId, UUID storeId, String name,
                              boolean active, long priceInCents, int available,
                              int weightGrams, int heightMm, int widthMm, int lengthMm) {
}
