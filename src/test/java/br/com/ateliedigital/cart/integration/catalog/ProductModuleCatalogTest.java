package br.com.ateliedigital.cart.integration.catalog;

import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.product.ProductVariationDetails;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProductModuleCatalogTest {

    private static final UUID VARIATION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PRODUCT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID STORE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final ProductManagement productManagement = mock(ProductManagement.class);
    private final ProductModuleCatalog catalog = new ProductModuleCatalog(productManagement);

    private static ProductVariationDetails details(UUID productId, UUID storeId, BigDecimal price, Integer stock) {
        return new ProductVariationDetails(VARIATION_ID, productId, storeId, price, stock, "CAN-AZUL-M", "azul", "M");
    }

    private void catalogReturns(ProductVariationDetails details) {
        when(productManagement.findAvailableVariation(VARIATION_ID)).thenReturn(Optional.ofNullable(details));
    }

    @Test
    @DisplayName("Variacao disponivel vira Found com os dados do modulo product")
    void foundVariation() {
        catalogReturns(details(PRODUCT_ID, STORE_ID, new BigDecimal("49.90"), 10));

        VariantLookup lookup = catalog.lookup(VARIATION_ID.toString());

        assertThat(lookup).isEqualTo(VariantLookup.found(new ProductSnapshot(VARIATION_ID.toString(),
                PRODUCT_ID.toString(), STORE_ID.toString(), new BigDecimal("49.90"), 10, "CAN-AZUL-M", "azul", "M")));
    }

    @Test
    @DisplayName("Estoque zero ainda e Found (a regra de estoque fica no carrinho)")
    void zeroStockIsFound() {
        catalogReturns(details(PRODUCT_ID, STORE_ID, BigDecimal.TEN, 0));

        assertThat(catalog.lookup(VARIATION_ID.toString())).isInstanceOf(VariantLookup.Found.class);
    }

    @Test
    @DisplayName("Variacao inexistente, excluida ou de loja inativa vira Missing")
    void unavailableVariation() {
        catalogReturns(null);

        assertThat(catalog.lookup(VARIATION_ID.toString())).isEqualTo(VariantLookup.missing());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "101", "nao-e-uuid"})
    @DisplayName("Id que nao e UUID vira Missing sem consultar o modulo product")
    void invalidId(String id) {
        assertThat(catalog.lookup(id)).isEqualTo(VariantLookup.missing());
        verifyNoInteractions(productManagement);
    }

    @Test
    @DisplayName("Dados inconsistentes (preco, estoque, produto ou loja ausentes) viram Missing")
    void inconsistentData() {
        List<ProductVariationDetails> invalid = List.of(
                details(PRODUCT_ID, STORE_ID, null, 1),
                details(PRODUCT_ID, STORE_ID, BigDecimal.ZERO, 1),
                details(PRODUCT_ID, STORE_ID, new BigDecimal("-1"), 1),
                details(PRODUCT_ID, STORE_ID, BigDecimal.ONE, null),
                details(PRODUCT_ID, STORE_ID, BigDecimal.ONE, -1),
                details(null, STORE_ID, BigDecimal.ONE, 1),
                details(PRODUCT_ID, null, BigDecimal.ONE, 1));

        for (ProductVariationDetails details : invalid) {
            catalogReturns(details);
            assertThat(catalog.lookup(VARIATION_ID.toString())).as(details.toString())
                    .isEqualTo(VariantLookup.missing());
        }
    }

    @Test
    @DisplayName("Erro inesperado na consulta vira Failed")
    void unexpectedError() {
        when(productManagement.findAvailableVariation(any())).thenThrow(new IllegalStateException("db down"));

        assertThat(catalog.lookup(VARIATION_ID.toString())).isEqualTo(VariantLookup.failed("IllegalStateException"));
    }

    @Test
    @DisplayName("lookupAll consulta cada id e preserva a ordem")
    void lookupAll() {
        catalogReturns(details(PRODUCT_ID, STORE_ID, BigDecimal.ONE, 1));

        Map<String, VariantLookup> result = catalog.lookupAll(List.of(VARIATION_ID.toString(), "x"));

        assertThat(result.keySet()).containsExactly(VARIATION_ID.toString(), "x");
        assertThat(result.get(VARIATION_ID.toString())).isInstanceOf(VariantLookup.Found.class);
        assertThat(result.get("x")).isEqualTo(VariantLookup.missing());
    }
}
