package br.com.ateliedigital.review.repository;

import br.com.ateliedigital.review.model.ReviewSummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface ReviewSummaryRepository extends JpaRepository<ReviewSummary, UUID> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO product.review_summaries (product_id, summary, generated_at)
            VALUES (:productId, :summary, :generatedAt)
            ON CONFLICT (product_id) DO UPDATE
            SET summary = EXCLUDED.summary,
                generated_at = EXCLUDED.generated_at
            """, nativeQuery = true)
    void saveSummary(
            @Param("productId") UUID productId,
            @Param("summary") String summary,
            @Param("generatedAt") Instant generatedAt
    );
}
