package br.com.ateliedigital.review.controller;

import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.service.ReviewSummaryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReviewSummaryControllerTest {

    @Test
    @DisplayName("Returns the product id with the summary from ReviewSummaryService")
    void summary() {
        UUID productId = UUID.randomUUID();
        ReviewSummaryService service = mock(ReviewSummaryService.class);
        ReviewSummaryResponse expected = new ReviewSummaryResponse(productId, "Clientes satisfeitos.");
        when(service.getSummary(productId)).thenReturn(expected);

        ResponseEntity<ReviewSummaryResponse> response = new ReviewSummaryController(service).summary(productId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(expected);
    }
}
