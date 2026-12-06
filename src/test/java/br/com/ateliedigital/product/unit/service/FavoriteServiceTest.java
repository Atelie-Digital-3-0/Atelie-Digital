package br.com.ateliedigital.product.unit.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses;
import br.com.ateliedigital.product.favorite.entity.FavoriteModel;
import br.com.ateliedigital.product.favorite.repository.FavoriteRepository;
import br.com.ateliedigital.product.favorite.service.FavoriteService;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FavoriteServiceTest {

    private FavoriteRepository favoriteRepository;
    private ProductRepository productRepository;
    private StoreManagement storeManagement;
    private FavoriteService favoriteService;

    private UUID userId;
    private UUID productId;
    private UUID storeId;
    private ProductModel activeProduct;

    @BeforeEach
    void setUp() {
        favoriteRepository = mock(FavoriteRepository.class);
        productRepository = mock(ProductRepository.class);
        storeManagement = mock(StoreManagement.class);
        favoriteService = new FavoriteService(favoriteRepository, productRepository, storeManagement);

        userId = UUID.randomUUID();
        productId = UUID.randomUUID();
        storeId = UUID.randomUUID();
        activeProduct = new ProductModel();
        activeProduct.setId(productId);
        activeProduct.setStoreId(storeId);
        activeProduct.setName("Vaso Artesanal");
    }

    @Test
    void shouldAddFavoriteForActiveProduct() {
        UUID favoriteId = UUID.randomUUID();
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(favoriteRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(false);
        when(favoriteRepository.saveAndFlush(any(FavoriteModel.class))).thenAnswer(invocation -> {
            FavoriteModel saved = invocation.getArgument(0);
            saved.setId(favoriteId);
            return saved;
        });

        FavoriteResponses.FavoriteResponse response = favoriteService.addFavorite(userId, productId);

        assertThat(response.id()).isEqualTo(favoriteId);
        assertThat(response.userId()).isEqualTo(userId);
        assertThat(response.productId()).isEqualTo(productId);
    }

    @Test
    void shouldRejectAddFavoriteWhenProductNotFound() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> favoriteService.addFavorite(userId, productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");
    }

    @Test
    void shouldRejectAddFavoriteWhenStoreIsInactive() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        doThrow(new ResourceNotFoundException("Store not found"))
                .when(storeManagement).validateActiveStore(storeId);

        assertThatThrownBy(() -> favoriteService.addFavorite(userId, productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");
    }

    @Test
    void shouldRejectDuplicateFavorite() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(favoriteRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(true);

        assertThatThrownBy(() -> favoriteService.addFavorite(userId, productId))
                .isInstanceOf(RuleConflit.class)
                .hasMessage("Product already favorited");
    }

    @Test
    void shouldTranslateConcurrentDuplicateConstraintToConflict() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(favoriteRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(false);
        when(favoriteRepository.saveAndFlush(any(FavoriteModel.class)))
                .thenThrow(new DataIntegrityViolationException("uq_favorite_user_product"));

        assertThatThrownBy(() -> favoriteService.addFavorite(userId, productId))
                .isInstanceOf(RuleConflit.class)
                .hasMessage("Product already favorited");
    }

    @Test
    void shouldRemoveFavoriteWithoutValidatingProductState() {
        FavoriteModel favorite = new FavoriteModel(userId, activeProduct);
        when(favoriteRepository.findByUserIdAndProductId(userId, productId))
                .thenReturn(Optional.of(favorite));

        favoriteService.removeFavorite(userId, productId);

        verify(favoriteRepository).delete(favorite);
    }

    @Test
    void shouldThrowNotFoundWhenRemovingNonExistentFavorite() {
        when(favoriteRepository.findByUserIdAndProductId(userId, productId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> favoriteService.removeFavorite(userId, productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Favorite not found");
    }

    @Test
    void shouldListUserFavorites() {
        FavoriteModel favorite = new FavoriteModel(userId, activeProduct);
        favorite.setId(UUID.randomUUID());
        when(favoriteRepository.findAllByUserId(userId)).thenReturn(List.of(favorite));

        FavoriteResponses.FavoriteListResponse response = favoriteService.listFavorites(userId);

        assertThat(response.favorites()).hasSize(1);
        assertThat(response.favorites().getFirst().productId()).isEqualTo(productId);
    }
}
