package br.com.ateliedigital.product.unit.audit;

import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Trilha de auditoria do produto: o que gera log (mudanca de preco/estoque, exclusao) e o que nao gera
 * (atualizacao sem mudanca nos campos auditados).
 */
class ProductAuditTrailTest {

    private static final UUID VARIATION_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private final AuditManagement audit = mock(AuditManagement.class);
    private final ProductAuditTrail trail = new ProductAuditTrail(audit);

    @SuppressWarnings("unchecked")
    private final ArgumentCaptor<Map<String, AuditChange>> changes = ArgumentCaptor.forClass(Map.class);

    private static ProductVariationModel variation(String price, Integer stock) {
        ProductVariationModel variation = new ProductVariationModel();
        variation.setId(VARIATION_ID);
        variation.setPrice(price == null ? null : new BigDecimal(price));
        variation.setStock(stock);
        return variation;
    }

    @Test
    @DisplayName("snapshot normaliza o preco para 2 casas e converte o estoque em texto")
    void snapshotNormalizesPriceScaleAndStock() {
        Map<String, String> snapshot = trail.snapshot(variation("10", 7));

        assertThat(snapshot).containsExactly(
                Map.entry("price", "10.00"),
                Map.entry("stock", "7"));
    }

    @Test
    @DisplayName("snapshot arredonda HALF_UP e mantem nulos como nulos")
    void snapshotRoundsHalfUpAndKeepsNulls() {
        assertThat(trail.snapshot(variation("10.005", 0)))
                .containsEntry("price", "10.01")
                .containsEntry("stock", "0");
        assertThat(trail.snapshot(variation(null, null)))
                .containsEntry("price", null)
                .containsEntry("stock", null);
    }

    @Test
    @DisplayName("atualizacao sem mudanca de preco/estoque nao gera log (10 == 10.00)")
    void variationUpdatedWithoutChangesDoesNotRecord() {
        Map<String, String> before = trail.snapshot(variation("10.00", 3));

        trail.variationUpdated(before, variation("10", 3));

        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("mudanca de preco gera log UPDATE em product_variations so com o campo alterado")
    void variationUpdatedRecordsOnlyChangedFields() {
        Map<String, String> before = trail.snapshot(variation("10.00", 3));

        trail.variationUpdated(before, variation("12.50", 3));

        verify(audit).record(eq(AuditAction.UPDATE), eq("product_variations"), eq(VARIATION_ID),
                changes.capture(), eq("Atualização de registro em product_variations."));
        assertThat(changes.getValue())
                .containsExactly(Map.entry("price", new AuditChange("10.00", "12.50")));
    }

    @Test
    @DisplayName("stockChanged com estoque igual nao gera log")
    void stockChangedWithSameValueDoesNotRecord() {
        trail.stockChanged(VARIATION_ID, 5, 5, "motivo");

        verify(audit, never()).record(any(), anyString(), any(), anyMap(), anyString());
    }

    @Test
    @DisplayName("stockChanged com estoque diferente registra antes/depois e o motivo")
    void stockChangedRecordsOldAndNewStock() {
        trail.stockChanged(VARIATION_ID, 5, 3, "Reserva de estoque");

        verify(audit).record(eq(AuditAction.UPDATE), eq("product_variations"), eq(VARIATION_ID),
                changes.capture(), eq("Reserva de estoque"));
        assertThat(changes.getValue())
                .containsExactly(Map.entry("stock", new AuditChange("5", "3")));
    }

    @Test
    @DisplayName("exclusao logica do produto gera um log is_deleted false -> true")
    void productDeletedRecordsSoftDelete() {
        ProductModel product = new ProductModel();
        product.setId(PRODUCT_ID);

        trail.productDeleted(product);

        verify(audit).record(eq(AuditAction.UPDATE), eq("products"), eq(PRODUCT_ID),
                changes.capture(), eq("Exclusão lógica de registro em products."));
        assertThat(changes.getValue())
                .containsExactly(Map.entry("is_deleted", new AuditChange("false", "true")));
    }
}
