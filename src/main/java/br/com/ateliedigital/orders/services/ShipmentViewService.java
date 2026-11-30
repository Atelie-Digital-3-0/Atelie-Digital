package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.ShipmentStatus;
import java.util.UUID;

public interface ShipmentViewService {
    record View(UUID id, ShipmentStatus status, long quotedAmount, Long actualAmount) {}
    View forCustomer(UUID customerId, UUID orderId);
    View forSeller(UUID sellerId, UUID orderId);
}
