package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    List<Order> findByCheckoutId(UUID checkoutId);
    List<Order> findByCheckoutIdIn(List<UUID> checkoutIds);
    Page<Order> findByCheckoutCustomerId(UUID customerId, Pageable pageable);
    Page<Order> findByStoreId(UUID storeId, Pageable pageable);
    Page<Order> findByStoreIdAndStatus(UUID storeId, br.com.ateliedigital.orders.enums.OrderStatus status, Pageable pageable);
    Optional<Order> findByIdAndCheckoutCustomerId(UUID id, UUID customerId);
    Optional<Order> findByIdAndStoreId(UUID id, UUID storeId);

    @Query("""
            SELECT CASE WHEN COUNT(oi) > 0 THEN true ELSE false END
            FROM OrderItem oi
            JOIN oi.order o
            JOIN o.checkout c
            WHERE c.customerId = :customerId
              AND o.status = br.com.ateliedigital.orders.enums.OrderStatus.DELIVERED
              AND oi.productId = :productId
            """)
    boolean existsDeliveredOrderWithProduct(
            @Param("customerId") UUID customerId,
            @Param("productId") UUID productId
    );
}
