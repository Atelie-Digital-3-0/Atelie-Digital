package br.com.ateliedigital.product.audit;

import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * O que o módulo product audita: o preço e o estoque das variações e a exclusão lógica de produtos. Antes de alterar
 * uma variação, tire um retrato com {@code snapshot}; depois, informe o retrato ao registrar a atualização.
 * Atualização sem mudança nesses campos não gera log.
 */
@Component
public class ProductAuditTrail {
    private static final String PRODUCTS = "products";
    private static final String PRODUCT_VARIATIONS = "product_variations";
    private static final int PRICE_SCALE = 2;

    private final AuditManagement audit;

    public ProductAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(ProductVariationModel variation) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("price", price(variation.getPrice()));
        fields.put("stock", Objects.toString(variation.getStock(), null));
        return fields;
    }

    public void variationUpdated(Map<String, String> before, ProductVariationModel variation) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(variation));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, PRODUCT_VARIATIONS, variation.getId(), changes,
                    "Atualização de registro em " + PRODUCT_VARIATIONS + ".");
        }
    }

    /**
     * Baixa ou devolucao de estoque feita por SQL direto (reserva de estoque das vendas), que nao passa pelo retrato
     * de {@code snapshot}. Informe o estoque antes e depois da mudanca.
     */
    public void stockChanged(UUID variationId, int oldStock, int newStock, String reason) {
        if (oldStock != newStock) {
            audit.record(AuditAction.UPDATE, PRODUCT_VARIATIONS, variationId,
                    Map.of("stock", new AuditChange(String.valueOf(oldStock), String.valueOf(newStock))), reason);
        }
    }

    /** A exclusao e logica e gera um unico log, do produto: variacoes e imagens seguem em cascata. */
    public void productDeleted(ProductModel product) {
        audit.record(AuditAction.UPDATE, PRODUCTS, product.getId(),
                Map.of("is_deleted", new AuditChange("false", "true")),
                "Exclusão lógica de registro em " + PRODUCTS + ".");
    }

    /** Mesma escala da coluna: o valor lido do banco (10.00) e o recebido na requisicao (10) sao iguais. */
    private static String price(BigDecimal price) {
        return price == null ? null : price.setScale(PRICE_SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
