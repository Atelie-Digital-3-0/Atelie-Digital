package br.com.ateliedigital.product;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProductManagementTest {

    private final ProductVariationRepository repository = mock(ProductVariationRepository.class);
    private final StoreManagement storeManagement = mock(StoreManagement.class);
    private final ProductManagement management = new ProductManagement(repository, storeManagement);

    private final UUID variationId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();
    private final UUID storeId = UUID.randomUUID();

    private ProductVariationModel variation() {
        ProductModel product = new ProductModel();
        product.setId(productId);
        product.setStoreId(storeId);
        ProductVariationModel variation = new ProductVariationModel();
        variation.setId(variationId);
        variation.setProduct(product);
        variation.setPrice(new BigDecimal("49.90"));
        variation.setStock(10);
        variation.setSku("CAN-AZUL-M");
        variation.setColor("azul");
        variation.setSize("M");
        return variation;
    }

    @Test
    @DisplayName("Retorna os dados da variacao ativa de loja ativa")
    void availableVariation() {
        when(repository.findActiveById(variationId)).thenReturn(Optional.of(variation()));

        assertThat(management.findAvailableVariation(variationId)).contains(new ProductVariationDetails(
                variationId, productId, storeId, new BigDecimal("49.90"), 10, "CAN-AZUL-M", "azul", "M"));
    }

    @Test
    @DisplayName("Variacao inexistente ou excluida (ou de produto excluido) retorna vazio")
    void missingVariation() {
        when(repository.findActiveById(variationId)).thenReturn(Optional.empty());

        assertThat(management.findAvailableVariation(variationId)).isEmpty();
        verifyNoInteractions(storeManagement);
    }

    @Test
    @DisplayName("Variacao de loja inativa retorna vazio")
    void inactiveStore() {
        when(repository.findActiveById(variationId)).thenReturn(Optional.of(variation()));
        doThrow(new ResourceNotFoundException("Store not found")).when(storeManagement).validateActiveStore(storeId);

        assertThat(management.findAvailableVariation(variationId)).isEmpty();
    }
}
