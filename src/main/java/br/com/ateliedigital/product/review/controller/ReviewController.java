package br.com.ateliedigital.product.review.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.product.review.dto.ReviewRequests;
import br.com.ateliedigital.product.review.dto.ReviewResponses;
import br.com.ateliedigital.product.review.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {

    private final ReviewService reviewService;
    private final AccountManagement accountManagement;

    public ReviewController(
            ReviewService reviewService,
            AccountManagement accountManagement
    ) {
        this.reviewService = reviewService;
        this.accountManagement = accountManagement;
    }

    @PostMapping("/{productId}")
    @Operation(summary = "Criar avaliacao para um produto comprado e entregue")
    public ResponseEntity<ReviewResponses.ReviewResponse> createReview(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @Valid @RequestBody ReviewRequests.CreateReviewRequest request
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        ReviewResponses.ReviewResponse response = reviewService.createReview(userId, productId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{productId}")
    @Operation(summary = "Listar avaliacoes de um produto")
    public ResponseEntity<ReviewResponses.ReviewListResponse> listReviews(
            @PathVariable UUID productId
    ) {
        return ResponseEntity.ok(reviewService.listReviews(productId));
    }

    @PatchMapping("/{productId}")
    @Operation(summary = "Atualizar avaliacao do usuario autenticado")
    public ResponseEntity<ReviewResponses.ReviewResponse> updateReview(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @Valid @RequestBody ReviewRequests.UpdateReviewRequest request
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        return ResponseEntity.ok(reviewService.updateReview(userId, productId, request));
    }

    @DeleteMapping("/{productId}")
    @Operation(summary = "Remover avaliacao do usuario autenticado")
    public ResponseEntity<Void> deleteReview(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId
    ) {
        UUID userId = accountManagement.resolveAccountId(authentication);
        reviewService.deleteReview(userId, productId);
        return ResponseEntity.noContent().build();
    }
}
