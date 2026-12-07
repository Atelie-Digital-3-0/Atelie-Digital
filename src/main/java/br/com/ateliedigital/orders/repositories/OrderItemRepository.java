package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {
    List<OrderItem> findByOrderIdIn(List<UUID> orderIds);
    List<OrderItem> findByOrderId(UUID orderId);
}
