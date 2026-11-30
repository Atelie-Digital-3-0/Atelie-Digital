package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface ShipmentRepository extends JpaRepository<Shipment, UUID> {
    List<Shipment> findByOrderCheckoutId(UUID checkoutId);
    java.util.Optional<Shipment> findByOrderId(UUID orderId);
}
