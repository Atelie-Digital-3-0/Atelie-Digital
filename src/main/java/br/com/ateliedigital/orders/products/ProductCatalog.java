package br.com.ateliedigital.orders.products;

import java.util.UUID;

public interface ProductCatalog {
    ProductSnapshot find(UUID productId, UUID skuId);
}
