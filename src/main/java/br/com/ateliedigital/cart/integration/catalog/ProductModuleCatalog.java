package br.com.ateliedigital.cart.integration.catalog;

import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.product.ProductVariationDetails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador da porta {@link ProductCatalog} para o modulo product do monolito (via {@link ProductManagement}).
 * <p>
 * Alem de traduzir a variacao, valida a <b>integridade</b> dos dados: produto e loja presentes, preco positivo e
 * estoque nao negativo. Ids que nao sao UUID, variacoes excluidas/inexistentes, de produto excluido ou loja inativa e
 * dados inconsistentes sao tratados como inexistentes. Falhas inesperadas (ex.: banco indisponivel) viram
 * {@link VariantLookup.Failed}.
 */
@Component
public class ProductModuleCatalog implements ProductCatalog {
    private static final Logger log = LoggerFactory.getLogger(ProductModuleCatalog.class);

    private final ProductManagement productManagement;

    public ProductModuleCatalog(ProductManagement productManagement) {
        this.productManagement = productManagement;
    }

    @Override
    public VariantLookup lookup(String productVariantId) {
        UUID variationId = parse(productVariantId);
        if (variationId == null) {
            return VariantLookup.missing();
        }
        try {
            Optional<ProductVariationDetails> variation = productManagement.findAvailableVariation(variationId);
            return variation.map(details -> toLookup(productVariantId, details)).orElseGet(VariantLookup::missing);
        } catch (RuntimeException exception) {
            log.warn("Falha ao consultar a variante {} no catalogo: {}", productVariantId, exception.toString());
            return VariantLookup.failed(exception.getClass().getSimpleName());
        }
    }

    private static UUID parse(String productVariantId) {
        try {
            return productVariantId == null ? null : UUID.fromString(productVariantId);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static VariantLookup toLookup(String requestedId, ProductVariationDetails details) {
        String inconsistency = inconsistency(details);
        if (inconsistency != null) {
            log.warn("Variante {} ignorada: dados inconsistentes no catalogo ({})", requestedId, inconsistency);
            return VariantLookup.missing();
        }
        return VariantLookup.found(new ProductSnapshot(requestedId, details.productId().toString(),
                details.storeId().toString(), details.price(), details.stock(), details.sku(), details.color(),
                details.size()));
    }

    private static String inconsistency(ProductVariationDetails details) {
        if (details.productId() == null) return "missing product_id";
        if (details.storeId() == null) return "missing store_id";
        if (details.price() == null || details.price().signum() <= 0) return "invalid price " + details.price();
        if (details.stock() == null || details.stock() < 0) return "invalid stock " + details.stock();
        return null;
    }
}
