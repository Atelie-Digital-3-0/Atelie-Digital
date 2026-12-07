package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface ShipmentRepository extends JpaRepository<Shipment, UUID> {
    List<Shipment> findByOrderCheckoutId(UUID checkoutId);
    java.util.Optional<Shipment> findByOrderId(UUID orderId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shipment s where s.order.id = :orderId")
    java.util.Optional<Shipment> lockByOrderId(@Param("orderId") UUID orderId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shipment s where s.id = :id")
    java.util.Optional<Shipment> lockById(@Param("id") UUID id);
    List<Shipment> findTop50ByStatusAndStatusChangedAtBeforeOrderByStatusChangedAtAsc(
            br.com.ateliedigital.orders.enums.ShipmentStatus status, java.time.Instant cutoff);
    List<Shipment> findTop50ByStatusAndProviderLabelIdIsNotNullOrderByStatusChangedAtAsc(
            br.com.ateliedigital.orders.enums.ShipmentStatus status);
}
