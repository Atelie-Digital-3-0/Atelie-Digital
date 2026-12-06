package br.com.ateliedigital.product;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

class ProductManagementTest {

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final ProductVariationRepository repository = mock(ProductVariationRepository.class);
    private final StoreManagement storeManagement = mock(StoreManagement.class);
    private final ProductManagement management = new ProductManagement(productRepository, repository, storeManagement);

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

    @Test
    @DisplayName("Lote: devolve so as variacoes de lojas ativas e checa cada loja uma unica vez")
    void batchFiltersInactiveStoresOnce() {
        UUID otherVariationId = UUID.randomUUID();
        UUID inactiveStoreId = UUID.randomUUID();
        ProductVariationModel sameStore = variation();
        sameStore.setId(otherVariationId);
        ProductVariationModel inactive = variation();
        inactive.setId(UUID.randomUUID());
        ProductModel inactiveProduct = new ProductModel();
        inactiveProduct.setId(UUID.randomUUID());
        inactiveProduct.setStoreId(inactiveStoreId);
        inactive.setProduct(inactiveProduct);
        List<UUID> ids = List.of(variationId, otherVariationId, inactive.getId());
        when(repository.findActiveByIdIn(ids)).thenReturn(List.of(variation(), sameStore, inactive));
        doThrow(new ResourceNotFoundException("Store not found"))
                .when(storeManagement).validateActiveStore(inactiveStoreId);

        Map<UUID, ProductVariationDetails> result = management.findAvailableVariations(ids);

        assertThat(result).containsOnlyKeys(variationId, otherVariationId);
        assertThat(result.get(variationId).price()).isEqualByComparingTo("49.90");
        verify(storeManagement, times(1)).validateActiveStore(storeId);
    }

    @Test
    @DisplayName("Lote vazio nao consulta o banco")
    void emptyBatch() {
        assertThat(management.findAvailableVariations(List.of())).isEmpty();
        verifyNoInteractions(repository, storeManagement);
    }

    @Test
    @DisplayName("Valida produto ativo pertencente a loja ativa")
    void validateActiveProductSucceeds() {
        ProductModel product = new ProductModel();
        product.setId(productId);
        product.setStoreId(storeId);
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(product));

        assertThatCode(() -> management.validateActiveProduct(productId)).doesNotThrowAnyException();
        verify(storeManagement).validateActiveStore(storeId);
    }

    @Test
    @DisplayName("Produto inexistente ou excluido lanca ResourceNotFoundException")
    void validateActiveProductMissing() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> management.validateActiveProduct(productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");
        verifyNoInteractions(storeManagement);
    }

    @Test
    @DisplayName("Produto de loja inativa lanca ResourceNotFoundException como Product not found")
    void validateActiveProductInactiveStore() {
        ProductModel product = new ProductModel();
        product.setId(productId);
        product.setStoreId(storeId);
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(product));
        doThrow(new ResourceNotFoundException("Store not found")).when(storeManagement).validateActiveStore(storeId);

        assertThatThrownBy(() -> management.validateActiveProduct(productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");
    }
}
