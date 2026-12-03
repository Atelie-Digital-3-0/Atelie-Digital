package br.com.ateliedigital.product.favorite.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses;
import br.com.ateliedigital.product.favorite.entity.FavoriteModel;
import br.com.ateliedigital.product.favorite.repository.FavoriteRepository;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class FavoriteService {

    private final FavoriteRepository favoriteRepository;
    private final ProductRepository productRepository;
    private final StoreManagement storeManagement;

    public FavoriteService(
            FavoriteRepository favoriteRepository,
            ProductRepository productRepository,
            StoreManagement storeManagement
    ) {
        this.favoriteRepository = favoriteRepository;
        this.productRepository = productRepository;
        this.storeManagement = storeManagement;
    }

    @Transactional
    public FavoriteResponses.FavoriteResponse addFavorite(UUID userId, UUID productId) {
        ProductModel product = findActiveProduct(productId);

        if (favoriteRepository.existsByUserIdAndProductId(userId, productId)) {
            throw new RuleConflit("Product already favorited");
        }

        try {
            FavoriteModel saved = favoriteRepository.saveAndFlush(new FavoriteModel(userId, product));
            return toResponse(saved);
        } catch (DataIntegrityViolationException exception) {
            throw new RuleConflit("Product already favorited");
        }
    }

    @Transactional
    public void removeFavorite(UUID userId, UUID productId) {
        FavoriteModel favorite = favoriteRepository.findByUserIdAndProductId(userId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("Favorite not found"));

        favoriteRepository.delete(favorite);
    }

    @Transactional(readOnly = true)
    public FavoriteResponses.FavoriteListResponse listFavorites(UUID userId) {
        List<FavoriteResponses.FavoriteResponse> favorites = favoriteRepository.findAllByUserId(userId)
                .stream()
                .map(this::toResponse)
                .toList();

        return new FavoriteResponses.FavoriteListResponse(favorites);
    }

    private ProductModel findActiveProduct(UUID productId) {
        ProductModel product = productRepository.findActiveById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));

        try {
            storeManagement.validateActiveStore(product.getStoreId());
        } catch (ResourceNotFoundException exception) {
            throw new ResourceNotFoundException("Product not found");
        }

        return product;
    }

    private FavoriteResponses.FavoriteResponse toResponse(FavoriteModel favorite) {
        return new FavoriteResponses.FavoriteResponse(
                favorite.getId(),
                favorite.getUserId(),
                favorite.getProduct().getId()
        );
    }
}
