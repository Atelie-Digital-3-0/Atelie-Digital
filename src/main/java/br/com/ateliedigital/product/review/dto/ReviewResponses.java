package br.com.ateliedigital.product.review.dto;

import java.util.List;
import java.util.UUID;

public final class ReviewResponses {

    private ReviewResponses() {
    }

    public record ReviewResponse(
            UUID id,
            UUID userId,
            UUID productId,
            Integer rating,
            String comment,
            String userName,
            String userProfileImageUrl,
            String variantName
    ) {
    }

    public record ReviewListResponse(
            List<ReviewResponse> reviews,
            int total,
            double averageRating
    ) {
    }
}
