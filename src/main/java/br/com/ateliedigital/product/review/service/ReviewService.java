package br.com.ateliedigital.product.review.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.api.PurchaseValidationPort;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.product.review.dto.ReviewRequests;
import br.com.ateliedigital.product.review.dto.ReviewResponses;
import br.com.ateliedigital.product.review.entity.ReviewModel;
import br.com.ateliedigital.product.review.repository.ReviewRepository;
import br.com.ateliedigital.store.StoreManagement;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final ProductRepository productRepository;
    private final StoreManagement storeManagement;
    private final PurchaseValidationPort purchaseValidationPort;

    public ReviewService(
            ReviewRepository reviewRepository,
            ProductRepository productRepository,
            StoreManagement storeManagement,
            PurchaseValidationPort purchaseValidationPort
    ) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
        this.storeManagement = storeManagement;
        this.purchaseValidationPort = purchaseValidationPort;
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

        try {
            ReviewModel saved = reviewRepository.saveAndFlush(
                    new ReviewModel(userId, product, request.rating(), request.comment())
            );
            return toResponse(saved);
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

        List<ReviewResponses.ReviewResponse> responseItems = reviews.stream()
                .map(this::toResponse)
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
        return toResponse(saved);
    }

    @Transactional
    public void deleteReview(UUID userId, UUID productId) {
        ReviewModel review = reviewRepository.findByUserIdAndProductId(userId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));

        reviewRepository.delete(review);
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

    private ReviewResponses.ReviewResponse toResponse(ReviewModel review) {
        return new ReviewResponses.ReviewResponse(
                review.getId(),
                review.getUserId(),
                review.getProduct().getId(),
                review.getRating(),
                review.getComment()
        );
    }
}
