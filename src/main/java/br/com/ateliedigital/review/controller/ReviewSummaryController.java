package br.com.ateliedigital.review.controller;

import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.service.ReviewSummaryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Resumo das avaliacoes de um produto gerado pela atelie-ia-api. Publico como o restante da vitrine
 * ({@code GET /api/products/**}).
 */
@RestController
public class ReviewSummaryController {
    private final ReviewSummaryService reviewSummaryService;

    public ReviewSummaryController(ReviewSummaryService reviewSummaryService) {
        this.reviewSummaryService = reviewSummaryService;
    }

    @GetMapping("/api/products/{productId}/reviews/summary")
    public ResponseEntity<ReviewSummaryResponse> summary(@PathVariable UUID productId) {
        return ResponseEntity.ok(reviewSummaryService.getSummary(productId));
    }
}
