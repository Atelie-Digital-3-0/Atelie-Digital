package br.com.ateliedigital.product.review.service;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.api.PurchaseValidationPort;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.review.dto.ReviewRequests;
import br.com.ateliedigital.product.review.dto.ReviewResponses;
import br.com.ateliedigital.product.review.entity.ReviewModel;
import br.com.ateliedigital.product.review.repository.ReviewRepository;
import br.com.ateliedigital.review.repository.ReviewSummaryRepository;
import br.com.ateliedigital.store.StoreManagement;
import br.com.ateliedigital.storage.service.StorageService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final ProductRepository productRepository;
    private final StoreManagement storeManagement;
    private final PurchaseValidationPort purchaseValidationPort;
    private final AccountRepository accounts;
    private final StorageService storageService;
    private final ProductVariationRepository variations;
    private final ReviewSummaryRepository summaries;

    public ReviewService(
            ReviewRepository reviewRepository,
            ProductRepository productRepository,
            StoreManagement storeManagement,
            PurchaseValidationPort purchaseValidationPort,
            AccountRepository accounts,
            StorageService storageService,
            ProductVariationRepository variations,
            ReviewSummaryRepository summaries
    ) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
        this.storeManagement = storeManagement;
        this.purchaseValidationPort = purchaseValidationPort;
        this.accounts = accounts;
        this.storageService = storageService;
        this.variations = variations;
        this.summaries = summaries;
    }

    @Transactional
    public ReviewResponses.ReviewResponse createReview(
            UUID userId,
            UUID productId,
            ReviewRequests.CreateReviewRequest request
    ) {
        ProductModel product = findActiveProduct(productId);

        if (!purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You can only review products you have purchased"
            );
        }

        if (reviewRepository.existsByUserIdAndProductId(userId, productId)) {
            throw new RuleConflit("You have already reviewed this product");
        }

        ProductVariationModel selectedVariation = null;
        if (request.variationId() != null) {
            selectedVariation = variations.findActiveById(request.variationId())
                    .filter(variation -> variation.getProduct().getId().equals(productId))
                    .orElseThrow(() -> new ResourceNotFoundException("Product variation not found"));
        }

        try {
            ReviewModel review = new ReviewModel(userId, product, request.rating(), request.comment());
            if (selectedVariation != null) {
                review.setVariationId(selectedVariation.getId());
                review.setVariantName(variantName(selectedVariation));
            }
            ReviewModel saved = reviewRepository.saveAndFlush(review);
            summaries.deleteById(productId);
            return toResponse(saved, accounts.findById(userId).orElse(null));
        } catch (DataIntegrityViolationException exception) {
            throw new RuleConflit("You have already reviewed this product");
        }
    }

    @Transactional(readOnly = true)
    public ReviewResponses.ReviewListResponse listReviews(UUID productId) {
        findActiveProduct(productId);

        List<ReviewModel> reviews = reviewRepository.findAllByProductId(productId);
        int total = reviews.size();
        double averageRating = total == 0
                ? 0.0
                : BigDecimal.valueOf(
                        reviews.stream()
                                .mapToInt(ReviewModel::getRating)
                                .average()
                                .orElse(0.0)
                ).setScale(1, RoundingMode.HALF_UP).doubleValue();

        Map<UUID, Account> authors = accounts.findAllById(reviews.stream()
                        .map(ReviewModel::getUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(Account::getId, account -> account));
        List<ReviewResponses.ReviewResponse> responseItems = reviews.stream()
                .map(review -> toResponse(review, authors.get(review.getUserId())))
                .toList();

        return new ReviewResponses.ReviewListResponse(responseItems, total, averageRating);
    }

    @Transactional
    public ReviewResponses.ReviewResponse updateReview(
            UUID userId,
            UUID productId,
            ReviewRequests.UpdateReviewRequest request
    ) {
        if (request.isRatingPresent() && request.getRating() == null) {
            throw new IllegalArgumentException("Rating cannot be null");
        }

        ReviewModel review = reviewRepository.findByUserIdAndProductId(userId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));

        if (request.isRatingPresent()) {
            review.setRating(request.getRating());
        }
        if (request.isCommentPresent()) {
            review.setComment(request.getComment());
        }

        ReviewModel saved = reviewRepository.saveAndFlush(review);
        summaries.deleteById(productId);
        return toResponse(saved, accounts.findById(userId).orElse(null));
    }

    @Transactional
    public void deleteReview(UUID userId, UUID productId) {
        ReviewModel review = reviewRepository.findByUserIdAndProductId(userId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));

        reviewRepository.delete(review);
        summaries.deleteById(productId);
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

    private static String displayName(Account account) {
        return (account.getFirstName() + " " + account.getLastName()).trim();
    }

    private static String variantName(ProductVariationModel variation) {
        String label = java.util.stream.Stream.of(variation.getColor(), variation.getSize())
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.joining(" / "));
        return label.isBlank() ? (variation.getSku() == null || variation.getSku().isBlank() ? "Padrão" : variation.getSku()) : label;
    }

    private ReviewResponses.ReviewResponse toResponse(ReviewModel review, Account author) {
        return new ReviewResponses.ReviewResponse(
                review.getId(),
                review.getUserId(),
                review.getProduct().getId(),
                review.getRating(),
                review.getComment(),
                author == null ? null : displayName(author),
                author == null || author.getProfileImage() == null ? null
                        : storageService.getPublicUrl(author.getProfileImage()),
                review.getVariantName()
        );
    }
}
