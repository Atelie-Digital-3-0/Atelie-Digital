package br.com.ateliedigital.product.repository;

import br.com.ateliedigital.product.model.ProductModel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<ProductModel, UUID> {

    @Query("""
            SELECT p
            FROM ProductModel p
            WHERE p.id = :productId
              AND p.isDeleted = false
            """)
    Optional<ProductModel> findActiveById(
            @Param("productId") UUID productId
    );

    @Query("""
            SELECT p
            FROM ProductModel p
            WHERE p.id IN :productIds
              AND p.isDeleted = false
            """)
    List<ProductModel> findActiveByIdIn(
            @Param("productIds") Collection<UUID> productIds
    );

    @Query("""
            SELECT p
            FROM ProductModel p
            WHERE p.storeId = :storeId
              AND p.isDeleted = false
            """)
    Page<ProductModel> findActiveByStoreId(
            @Param("storeId") UUID storeId,
            Pageable pageable
    );

    @Query("""
            SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END
            FROM ProductModel p
            WHERE p.id = :productId
              AND p.storeId = :storeId
              AND p.isDeleted = false
            """)
    boolean existsActiveByIdAndStoreId(
            @Param("productId") UUID productId,
            @Param("storeId") UUID storeId
    );

    @Query("""
            SELECT DISTINCT p
            FROM ProductModel p, StoreModel s
            WHERE p.storeId = s.id
              AND p.isDeleted = false
              AND s.deletedAt IS NULL
              AND (:namePattern IS NULL OR LOWER(p.name) LIKE :namePattern)
              AND (:categoryId IS NULL OR s.category.id = :categoryId)
              AND (:maxPrice IS NULL OR (
                    SELECT MIN(v.price)
                    FROM ProductVariationModel v
                    WHERE v.product = p
                      AND v.isDeleted = false
                  ) <= :maxPrice)
            """)
    Page<ProductModel> search(
            @Param("namePattern") String namePattern,
            @Param("categoryId") UUID categoryId,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable
    );

    @Query("""
            SELECT p
            FROM ProductModel p
            WHERE p.storeId = :storeId
              AND p.isDeleted = false
              AND EXISTS (
                    SELECT v
                    FROM ProductVariationModel v
                    WHERE v.product = p
                      AND v.isDeleted = false
                      AND v.stock > 0
                  )
            """)
    Page<ProductModel> findAvailableByStoreId(
            @Param("storeId") UUID storeId,
            Pageable pageable
    );
}
