package br.com.ateliedigital.product;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * API publica do modulo product para os demais modulos do monolito.
 */
@Service
public class ProductManagement {

    private final ProductVariationRepository variationRepository;
    private final StoreManagement storeManagement;

    public ProductManagement(ProductVariationRepository variationRepository, StoreManagement storeManagement) {
        this.variationRepository = variationRepository;
        this.storeManagement = storeManagement;
    }

    /**
     * Busca uma variacao que pode ser vendida: variacao e produto nao excluidos e loja ativa.
     * Retorna vazio quando qualquer uma dessas condicoes falha.
     */
    @Transactional(readOnly = true)
    public Optional<ProductVariationDetails> findAvailableVariation(UUID variationId) {
        return variationRepository.findActiveById(variationId)
                .filter(variation -> isStoreActive(variation.getProduct().getStoreId()))
                .map(ProductManagement::toDetails);
    }

    private boolean isStoreActive(UUID storeId) {
        try {
            storeManagement.validateActiveStore(storeId);
            return true;
        } catch (ResourceNotFoundException exception) {
            return false;
        }
    }

    private static ProductVariationDetails toDetails(ProductVariationModel variation) {
        return new ProductVariationDetails(
                variation.getId(),
                variation.getProduct().getId(),
                variation.getProduct().getStoreId(),
                variation.getPrice(),
                variation.getStock(),
                variation.getSku(),
                variation.getColor(),
                variation.getSize()
        );
    }
}
