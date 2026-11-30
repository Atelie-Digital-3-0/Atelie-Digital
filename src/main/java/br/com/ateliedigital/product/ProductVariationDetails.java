package br.com.ateliedigital.product;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Dados de uma variacao de produto disponivel para venda, expostos aos demais modulos (ex.: carrinho).
 */
public record ProductVariationDetails(
        UUID id,
        UUID productId,
        UUID storeId,
        BigDecimal price,
        Integer stock,
        String sku,
        String color,
        String size
) { }
