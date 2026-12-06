package br.com.ateliedigital.review.controller;

import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.integration.ia.ReviewSummaryClient;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Resumo das avaliacoes de um produto gerado pela atelie-ia-api. Publico como o restante da vitrine
 * ({@code GET /api/products/**}).
 */
@RestController
@Validated
public class ReviewSummaryController {
    private final ReviewSummaryClient reviewSummaryClient;

    public ReviewSummaryController(ReviewSummaryClient reviewSummaryClient) {
        this.reviewSummaryClient = reviewSummaryClient;
    }

    @GetMapping("/api/products/{productId}/reviews/summary")
    public ResponseEntity<ReviewSummaryResponse> summary(@PathVariable @Positive Long productId) {
        return ResponseEntity.ok(new ReviewSummaryResponse(productId, reviewSummaryClient.summarize(productId)));
    }
}
