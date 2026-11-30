package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import java.util.UUID;

public class ShipmentViewServiceImpl implements ShipmentViewService {
    private final OrderReadService orders;
    private final ShipmentRepository shipments;
    public ShipmentViewServiceImpl(OrderReadService orders, ShipmentRepository shipments) {
        this.orders = orders; this.shipments = shipments;
    }
    @Override public View forCustomer(UUID customerId, UUID orderId) {
        orders.customerOrder(customerId, orderId);
        return get(orderId);
    }
    @Override public View forSeller(UUID sellerId, UUID orderId) {
        orders.sellerOrder(sellerId, orderId);
        return get(orderId);
    }
    private View get(UUID orderId) {
        var shipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        return new View(shipment.id(), shipment.status(), shipment.quotedAmount(), shipment.actualAmount());
    }
}
