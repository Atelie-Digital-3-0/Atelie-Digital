package br.com.ateliedigital.orders.products;

import java.util.UUID;

public record ProductSnapshot(UUID productId, UUID skuId, UUID storeId, String name,
                              boolean active, long priceInCents, int available,
                              int weightGrams, int heightMm, int widthMm, int lengthMm) {
}
