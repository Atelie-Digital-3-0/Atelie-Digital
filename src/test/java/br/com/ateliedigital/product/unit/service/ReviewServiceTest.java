package br.com.ateliedigital.product.unit.service;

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
import br.com.ateliedigital.product.review.service.ReviewService;
import br.com.ateliedigital.review.repository.ReviewSummaryRepository;
import br.com.ateliedigital.store.StoreManagement;
import br.com.ateliedigital.storage.service.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewServiceTest {

    private ReviewRepository reviewRepository;
    private ProductRepository productRepository;
    private StoreManagement storeManagement;
    private PurchaseValidationPort purchaseValidationPort;
    private AccountRepository accounts;
    private StorageService storageService;
    private ProductVariationRepository variations;
    private ReviewSummaryRepository summaries;
    private ReviewService reviewService;

    private UUID userId;
    private UUID productId;
    private UUID storeId;
    private ProductModel activeProduct;

    @BeforeEach
    void setUp() {
        reviewRepository = mock(ReviewRepository.class);
        productRepository = mock(ProductRepository.class);
        storeManagement = mock(StoreManagement.class);
        purchaseValidationPort = mock(PurchaseValidationPort.class);
        accounts = mock(AccountRepository.class);
        storageService = mock(StorageService.class);
        variations = mock(ProductVariationRepository.class);
        summaries = mock(ReviewSummaryRepository.class);
        reviewService = new ReviewService(
                reviewRepository,
                productRepository,
                storeManagement,
                purchaseValidationPort,
                accounts,
                storageService,
                variations,
                summaries
        );

        userId = UUID.randomUUID();
        productId = UUID.randomUUID();
        storeId = UUID.randomUUID();
        activeProduct = new ProductModel();
        activeProduct.setId(productId);
        activeProduct.setStoreId(storeId);
        activeProduct.setName("Caneca de Ceramica");
    }

    @Test
    void shouldCreateReviewWhenPurchasedAndNotReviewedYet() {
        UUID reviewId = UUID.randomUUID();
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(true);
        when(reviewRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(false);
        when(reviewRepository.saveAndFlush(any(ReviewModel.class))).thenAnswer(invocation -> {
            ReviewModel saved = invocation.getArgument(0);
            saved.setId(reviewId);
            return saved;
        });

        ReviewResponses.ReviewResponse response = reviewService.createReview(
                userId,
                productId,
                new ReviewRequests.CreateReviewRequest(5, "Excelente!")
        );

        assertThat(response.id()).isEqualTo(reviewId);
        assertThat(response.rating()).isEqualTo(5);
        assertThat(response.comment()).isEqualTo("Excelente!");
        verify(summaries).deleteById(productId);
    }

    @Test
    void shouldReturnForbiddenWhenUserHasNotPurchasedProduct() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(false);

        assertThatThrownBy(() -> reviewService.createReview(
                userId,
                productId,
                new ReviewRequests.CreateReviewRequest(5, "Nao comprei")
        ))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(rse.getReason()).isEqualTo("You can only review products you have purchased");
                });
    }

    @Test
    void shouldReturnConflictWhenUserAlreadyReviewedProduct() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(true);
        when(reviewRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(true);

        assertThatThrownBy(() -> reviewService.createReview(
                userId,
                productId,
                new ReviewRequests.CreateReviewRequest(4, null)
        ))
                .isInstanceOf(RuleConflit.class)
                .hasMessage("You have already reviewed this product");
    }

    @Test
    void shouldTranslateConcurrentDuplicateReviewToConflict() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(true);
        when(reviewRepository.existsByUserIdAndProductId(userId, productId)).thenReturn(false);
        when(reviewRepository.saveAndFlush(any(ReviewModel.class)))
                .thenThrow(new DataIntegrityViolationException("uq_review_user_product"));

        assertThatThrownBy(() -> reviewService.createReview(
                userId,
                productId,
                new ReviewRequests.CreateReviewRequest(4, null)
        ))
                .isInstanceOf(RuleConflit.class)
                .hasMessage("You have already reviewed this product");
    }

    @Test
    void shouldReturnZeroAverageWhenProductHasNoReviews() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(reviewRepository.findAllByProductId(productId)).thenReturn(List.of());

        ReviewResponses.ReviewListResponse response = reviewService.listReviews(productId);

        assertThat(response.reviews()).isEmpty();
        assertThat(response.total()).isZero();
        assertThat(response.averageRating()).isEqualTo(0.0);
    }

    @Test
    void shouldRoundAverageRatingToOneDecimalPlace() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        ReviewModel r1 = new ReviewModel(UUID.randomUUID(), activeProduct, 5, "Otimo");
        ReviewModel r2 = new ReviewModel(UUID.randomUUID(), activeProduct, 4, "Bom");
        ReviewModel r3 = new ReviewModel(UUID.randomUUID(), activeProduct, 4, null);
        when(reviewRepository.findAllByProductId(productId)).thenReturn(List.of(r1, r2, r3));

        ReviewResponses.ReviewListResponse response = reviewService.listReviews(productId);

        assertThat(response.total()).isEqualTo(3);
        assertThat(response.averageRating()).isEqualTo(4.3);
    }

    @Test
    void shouldIncludeReviewAuthorsFullName() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        ReviewModel review = new ReviewModel(userId, activeProduct, 5, "Ótimo produto");
        review.setId(UUID.randomUUID());
        when(reviewRepository.findAllByProductId(productId)).thenReturn(List.of(review));
        Account author = new Account();
        author.setId(userId);
        author.setFirstName("Maria");
        author.setLastName("Souza");
        author.setProfileImage("accounts/profile/photo.jpg");
        when(accounts.findAllById(List.of(userId))).thenReturn(List.of(author));
        when(storageService.getPublicUrl("accounts/profile/photo.jpg"))
                .thenReturn("https://images.example.test/photo.jpg");

        var response = reviewService.listReviews(productId);

        assertThat(response.reviews().getFirst().userName()).isEqualTo("Maria Souza");
        assertThat(response.reviews().getFirst().userProfileImageUrl())
                .isEqualTo("https://images.example.test/photo.jpg");
    }

    @Test
    void shouldStoreAndDisplaySelectedVariationName() {
        var variationId = UUID.randomUUID();
        var variation = new ProductVariationModel();
        variation.setId(variationId);
        variation.setProduct(activeProduct);
        variation.setColor("Azul");
        variation.setSize("M");
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(true);
        when(variations.findActiveById(variationId)).thenReturn(Optional.of(variation));
        when(reviewRepository.saveAndFlush(any(ReviewModel.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = reviewService.createReview(userId, productId,
                new ReviewRequests.CreateReviewRequest(5, "Gostei", variationId));

        assertThat(response.variantName()).isEqualTo("Azul / M");
    }

    @Test
    void shouldRejectListReviewsWhenStoreIsInactive() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        doThrow(new ResourceNotFoundException("Store not found"))
                .when(storeManagement).validateActiveStore(storeId);

        assertThatThrownBy(() -> reviewService.listReviews(productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");
    }

    @Test
    void shouldPartiallyUpdateRatingAndPreserveComment() {
        ReviewModel existing = new ReviewModel(userId, activeProduct, 5, "Comentario original");
        existing.setId(UUID.randomUUID());
        when(reviewRepository.findByUserIdAndProductId(userId, productId)).thenReturn(Optional.of(existing));
        when(reviewRepository.saveAndFlush(existing)).thenReturn(existing);

        ReviewRequests.UpdateReviewRequest request = new ReviewRequests.UpdateReviewRequest();
        request.setRating(3);

        ReviewResponses.ReviewResponse response = reviewService.updateReview(userId, productId, request);

        assertThat(response.rating()).isEqualTo(3);
        assertThat(response.comment()).isEqualTo("Comentario original");
        verify(summaries).deleteById(productId);
    }

    @Test
    void shouldAllowClearingCommentWhenExplicitlySentAsNull() {
        ReviewModel existing = new ReviewModel(userId, activeProduct, 5, "Comentario original");
        existing.setId(UUID.randomUUID());
        when(reviewRepository.findByUserIdAndProductId(userId, productId)).thenReturn(Optional.of(existing));
        when(reviewRepository.saveAndFlush(existing)).thenReturn(existing);

        ReviewRequests.UpdateReviewRequest request = new ReviewRequests.UpdateReviewRequest();
        request.setComment(null);

        ReviewResponses.ReviewResponse response = reviewService.updateReview(userId, productId, request);

        assertThat(response.rating()).isEqualTo(5);
        assertThat(response.comment()).isNull();
    }

    @Test
    void shouldRejectExplicitNullRatingOnUpdate() {
        ReviewRequests.UpdateReviewRequest request = new ReviewRequests.UpdateReviewRequest();
        request.setRating(null);

        assertThatThrownBy(() -> reviewService.updateReview(userId, productId, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rating cannot be null");
    }

    @Test
    void shouldDeleteOwnReview() {
        ReviewModel existing = new ReviewModel(userId, activeProduct, 5, "Excelente");
        when(reviewRepository.findByUserIdAndProductId(userId, productId)).thenReturn(Optional.of(existing));

        reviewService.deleteReview(userId, productId);

        verify(reviewRepository).delete(existing);
        verify(summaries).deleteById(productId);
    }

    @Test
    void shouldThrowNotFoundWhenDeletingMissingReview() {
        when(reviewRepository.findByUserIdAndProductId(userId, productId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reviewService.deleteReview(userId, productId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Review not found");
    }

    // ---- Casos acrescentados para matar mutantes sobreviventes (docs/testes-mutacao-produto.md) ----

    private ProductVariationModel variationOf(ProductModel owner, String color, String size, String sku) {
        var variation = new ProductVariationModel();
        variation.setId(UUID.randomUUID());
        variation.setProduct(owner);
        variation.setColor(color);
        variation.setSize(size);
        variation.setSku(sku);
        when(variations.findActiveById(variation.getId())).thenReturn(Optional.of(variation));
        return variation;
    }

    private void purchasedActiveProduct() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        when(purchaseValidationPort.hasPurchasedAndReceivedProduct(userId, productId)).thenReturn(true);
        when(reviewRepository.saveAndFlush(any(ReviewModel.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void shouldPersistSelectedVariationIdWithTheReview() {
        purchasedActiveProduct();
        var variation = variationOf(activeProduct, "Azul", null, "SKU-1");
        var saved = ArgumentCaptor.forClass(ReviewModel.class);

        reviewService.createReview(userId, productId,
                new ReviewRequests.CreateReviewRequest(4, "Bom", variation.getId()));

        verify(reviewRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getVariationId()).isEqualTo(variation.getId());
        assertThat(saved.getValue().getVariantName()).isEqualTo("Azul");
    }

    @Test
    void shouldRejectVariationFromAnotherProductOrUnknownVariation() {
        purchasedActiveProduct();
        var otherProduct = new ProductModel();
        otherProduct.setId(UUID.randomUUID());
        var foreign = variationOf(otherProduct, "Azul", "M", "SKU-F");

        assertThatThrownBy(() -> reviewService.createReview(userId, productId,
                new ReviewRequests.CreateReviewRequest(5, "x", foreign.getId())))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product variation not found");
        assertThatThrownBy(() -> reviewService.createReview(userId, productId,
                new ReviewRequests.CreateReviewRequest(5, "x", UUID.randomUUID())))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product variation not found");
        verify(reviewRepository, never()).saveAndFlush(any());
    }

    @Test
    void shouldBuildVariantNameIgnoringBlankAttributesAndFallingBackToSku() {
        purchasedActiveProduct();
        record Case(String color, String size, String sku, String expected) {
        }
        List<Case> cases = List.of(
                new Case("  ", "G", "SKU-1", "G"),
                new Case("Azul", "", "SKU-1", "Azul"),
                new Case(null, null, "SKU-1", "SKU-1"),
                new Case(" ", null, null, "Padrão"),
                new Case(null, null, "   ", "Padrão"));

        for (Case scenario : cases) {
            var variation = variationOf(activeProduct, scenario.color(), scenario.size(), scenario.sku());
            var response = reviewService.createReview(userId, productId,
                    new ReviewRequests.CreateReviewRequest(5, "ok", variation.getId()));
            assertThat(response.variantName()).as(scenario.toString()).isEqualTo(scenario.expected());
        }
    }

    @Test
    void shouldNotResolveProfileImageWhenAuthorHasNoneOrIsUnknown() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.of(activeProduct));
        UUID unknownUser = UUID.randomUUID();
        ReviewModel withAuthor = new ReviewModel(userId, activeProduct, 4, "a");
        ReviewModel withoutAuthor = new ReviewModel(unknownUser, activeProduct, 2, "b");
        when(reviewRepository.findAllByProductId(productId)).thenReturn(List.of(withAuthor, withoutAuthor));
        Account author = new Account();
        author.setId(userId);
        author.setFirstName("Ana");
        author.setLastName("");
        when(accounts.findAllById(List.of(userId, unknownUser))).thenReturn(List.of(author));

        var response = reviewService.listReviews(productId);

        assertThat(response.total()).isEqualTo(2);
        assertThat(response.averageRating()).isEqualTo(3.0);
        assertThat(response.reviews()).extracting(ReviewResponses.ReviewResponse::userName)
                .containsExactly("Ana", null);
        assertThat(response.reviews()).extracting(ReviewResponses.ReviewResponse::userProfileImageUrl)
                .containsExactly(null, null);
        verifyNoInteractions(storageService);
    }

    @Test
    void shouldReturnNotFoundForMissingProductOrMissingReviewOnUpdate() {
        when(productRepository.findActiveById(productId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reviewService.createReview(userId, productId,
                new ReviewRequests.CreateReviewRequest(5, "x")))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");

        when(reviewRepository.findByUserIdAndProductId(userId, productId)).thenReturn(Optional.empty());
        var update = new ReviewRequests.UpdateReviewRequest();
        update.setComment("novo");
        assertThatThrownBy(() -> reviewService.updateReview(userId, productId, update))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Review not found");
        verify(summaries, never()).deleteById(any());
    }
}
