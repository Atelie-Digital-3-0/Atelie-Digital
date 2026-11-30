package br.com.ateliedigital.cart.model;

import br.com.ateliedigital.product.ProductVariationDetails;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Testes unitarios do snapshot gravado no Redis ({@link CartItem}). */
class CartItemTest {
    private static final Instant ADDED = Instant.parse("2026-11-19T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");
    private static final String VARIANT_ID = "00000000-0000-0000-0000-000000000007";
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000070");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-000000000700");

    @Test
    @DisplayName("create copia os dados da variacao e usa o mesmo instante para added_at e updated_at")
    void createCopiesProductData() {
        ProductVariationDetails product = new ProductVariationDetails(UUID.fromString(VARIANT_ID), PRODUCT_ID,
                STORE_ID, new BigDecimal("49.90"), 10, "SKU-7", "azul", "M");

        CartItem item = CartItem.create(VARIANT_ID, product, 3, NOW);

        assertThat(item).isEqualTo(new CartItem(VARIANT_ID, PRODUCT_ID.toString(), STORE_ID.toString(), 3,
                new BigDecimal("49.90"), "SKU-7", "azul", "M", NOW, NOW));
    }

    @Test
    @DisplayName("refresh troca quantidade e snapshot, mas preserva o id da variante e o added_at original")
    void refreshKeepsIdentityAndAddedAt() {
        CartItem current = new CartItem(VARIANT_ID, "70", "700", 1, new BigDecimal("49.90"), "SKU-7", "azul", "M",
                ADDED, ADDED);
        ProductVariationDetails updated = new ProductVariationDetails(UUID.randomUUID(), PRODUCT_ID, STORE_ID,
                new BigDecimal("59.90"), 10, "SKU-7B", "verde", "G");

        CartItem refreshed = current.refresh(updated, 4, NOW);

        assertThat(refreshed).isEqualTo(new CartItem(VARIANT_ID, PRODUCT_ID.toString(), STORE_ID.toString(), 4,
                new BigDecimal("59.90"), "SKU-7B", "verde", "G", ADDED, NOW));
    }
}
