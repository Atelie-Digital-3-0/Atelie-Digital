package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class DropOffService {
    private final OrderRepository orders;
    private final ShipmentRepository shipments;
    private final StoreOwnership ownership;

    public DropOffService(OrderRepository orders, ShipmentRepository shipments, StoreOwnership ownership) {
        this.orders = orders;
        this.shipments = shipments;
        this.ownership = ownership;
    }

    @Transactional
    public ShipmentViewService.View confirm(UUID sellerId, UUID orderId) {
        UUID storeId = ownership.ownedStoreId(sellerId);
        var order = orders.findByIdAndStoreId(orderId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        var shipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        if (order.status() == OrderStatus.SHIPPED && shipment.status() == ShipmentStatus.SHIPPED) {
            return view(shipment);
        }
        if ((order.status() != OrderStatus.PAID && order.status() != OrderStatus.PROCESSING)
                || shipment.status() != ShipmentStatus.LABEL_GENERATED) {
            throw new RuleConflit("Drop-off requires a paid order with a generated label");
        }
        if (order.status() == OrderStatus.PAID) order.markProcessing();
        order.markShipped();
        shipment.markShipped();
        return view(shipment);
    }

    private static ShipmentViewService.View view(br.com.ateliedigital.orders.entities.Shipment shipment) {
        return new ShipmentViewService.View(shipment.id(), shipment.status(),
                shipment.quotedAmount(), shipment.actualAmount());
    }
}
