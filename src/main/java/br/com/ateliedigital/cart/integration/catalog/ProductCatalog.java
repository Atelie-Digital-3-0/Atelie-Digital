package br.com.ateliedigital.cart.integration.catalog;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Porta do modulo cart para o catalogo de produtos.
 * <p>
 * A implementacao e o {@link ProductModuleCatalog}, que delega para a API publica do modulo product
 * ({@code ProductManagement}) dentro do monolito.
 * <p>
 * Implementacoes nunca lancam excecao por falha na consulta: devolvem {@link VariantLookup.Failed}.
 */
public interface ProductCatalog {

    VariantLookup lookup(String productVariantId);

    /** Consulta varias variantes; o mapa preserva a ordem (sem repeticao) dos ids recebidos. */
    default Map<String, VariantLookup> lookupAll(Collection<String> productVariantIds) {
        Map<String, VariantLookup> result = new LinkedHashMap<>();
        productVariantIds.forEach(id -> result.computeIfAbsent(id, this::lookup));
        return result;
    }
}
