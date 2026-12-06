package br.com.ateliedigital.review.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "review_summaries", schema = "product")
public class ReviewSummary {

    @Id
    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String summary;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    protected ReviewSummary() {
    }

    public ReviewSummary(UUID productId, String summary, Instant generatedAt) {
        this.productId = productId;
        this.summary = summary;
        this.generatedAt = generatedAt;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSummary() {
        return summary;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public boolean isFresh(Instant now, Duration ttl) {
        return ttl != null && !ttl.isNegative() && !ttl.isZero()
                && now.isBefore(generatedAt.plus(ttl));
    }
}
