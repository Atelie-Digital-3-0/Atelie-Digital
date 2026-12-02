package br.com.ateliedigital.product.favorite.repository;

import br.com.ateliedigital.product.favorite.entity.FavoriteModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface FavoriteRepository extends JpaRepository<FavoriteModel, UUID> {

    Optional<FavoriteModel> findByUserIdAndProductId(UUID userId, UUID productId);

    boolean existsByUserIdAndProductId(UUID userId, UUID productId);

    List<FavoriteModel> findAllByUserId(UUID userId);

    @Query("""
            SELECT f.product.id
            FROM FavoriteModel f
            WHERE f.userId = :userId
              AND f.product.id IN :productIds
            """)
    Set<UUID> findFavoritedProductIds(
            @Param("userId") UUID userId,
            @Param("productIds") Collection<UUID> productIds
    );
}
