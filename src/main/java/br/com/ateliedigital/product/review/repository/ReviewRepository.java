package br.com.ateliedigital.product.review.repository;

import br.com.ateliedigital.product.review.entity.ReviewModel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<ReviewModel, UUID> {

    Optional<ReviewModel> findByUserIdAndProductId(UUID userId, UUID productId);

    boolean existsByUserIdAndProductId(UUID userId, UUID productId);

    List<ReviewModel> findAllByProductId(UUID productId);
}
