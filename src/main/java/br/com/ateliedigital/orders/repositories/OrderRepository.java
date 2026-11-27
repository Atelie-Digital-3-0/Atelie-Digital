package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    List<Order> findByCheckoutId(UUID checkoutId);
}
