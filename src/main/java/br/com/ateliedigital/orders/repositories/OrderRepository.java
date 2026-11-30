package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    List<Order> findByCheckoutId(UUID checkoutId);
    Page<Order> findByCheckoutCustomerId(UUID customerId, Pageable pageable);
    Page<Order> findByStoreId(UUID storeId, Pageable pageable);
    Optional<Order> findByIdAndCheckoutCustomerId(UUID id, UUID customerId);
    Optional<Order> findByIdAndStoreId(UUID id, UUID storeId);
}
