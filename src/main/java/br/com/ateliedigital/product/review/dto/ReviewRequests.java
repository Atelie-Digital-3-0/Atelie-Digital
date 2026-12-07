package br.com.ateliedigital.product.review.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class ReviewRequests {

    private ReviewRequests() {
    }

    public record CreateReviewRequest(
            @NotNull(message = "Rating is required")
            @Min(value = 1, message = "Rating must be at least 1")
            @Max(value = 5, message = "Rating must be at most 5")
            Integer rating,

            @Size(max = 500, message = "Comment must have at most 500 characters")
            String comment,
            UUID variationId
    ) {
        public CreateReviewRequest(Integer rating, String comment) {
            this(rating, comment, null);
        }
    }

    public static final class UpdateReviewRequest {

        @Min(value = 1, message = "Rating must be at least 1")
        @Max(value = 5, message = "Rating must be at most 5")
        private Integer rating;

        @Size(max = 500, message = "Comment must have at most 500 characters")
        private String comment;

        private boolean ratingPresent;
        private boolean commentPresent;

        public Integer getRating() {
            return rating;
        }

        public void setRating(Integer rating) {
            this.rating = rating;
            this.ratingPresent = true;
        }

        public String getComment() {
            return comment;
        }

        public void setComment(String comment) {
            this.comment = comment;
            this.commentPresent = true;
        }

        public boolean isRatingPresent() {
            return ratingPresent;
        }

        public boolean isCommentPresent() {
            return commentPresent;
        }
    }
}
