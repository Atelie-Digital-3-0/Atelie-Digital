package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.sandbox-simulation", name = "enabled", havingValue = "true")
public class SandboxShipmentSimulation {
    private final OrderRepository orders;
    private final ShipmentRepository shipments;
    private final StoreOwnership ownership;
    private final Duration postDelay;
    private final Duration deliveryDelay;

    public SandboxShipmentSimulation(OrderRepository orders, ShipmentRepository shipments, StoreOwnership ownership,
                                     @Value("${atelie.orders.melhorenvio.base-url}") String baseUrl,
                                     @Value("${atelie.orders.melhorenvio.sandbox-simulation.post-delay:PT2M}") Duration postDelay,
                                     @Value("${atelie.orders.melhorenvio.sandbox-simulation.delivery-delay:PT5M}") Duration deliveryDelay) {
        if (!baseUrl.startsWith("https://sandbox.melhorenvio.com.br/")
                || postDelay.isNegative() || deliveryDelay.isNegative()) {
            throw new IllegalStateException("Sandbox shipment simulation requires the Melhor Envio sandbox URL and nonnegative delays");
        }
        this.orders = orders;
        this.shipments = shipments;
        this.ownership = ownership;
        this.postDelay = postDelay;
        this.deliveryDelay = deliveryDelay;
    }

    @Transactional
    public ShipmentViewService.View generateTestLabel(UUID sellerId, UUID orderId) {
        UUID storeId = ownership.ownedStoreId(sellerId);
        var order = orders.findByIdAndStoreId(orderId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        var shipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        if (order.status() != OrderStatus.PAID || shipment.status() != ShipmentStatus.PENDING) {
            throw new RuleConflit("Test label requires a paid order and pending shipment");
        }
        shipment.requestLabel();
        shipment.markLabelPurchased();
        shipment.markLabelGenerated();
        return view(shipment);
    }

    @Scheduled(fixedDelayString = "${atelie.orders.melhorenvio.sandbox-simulation.poll-ms:30000}")
    @Transactional
    public void advance() {
        Instant now = Instant.now();
        for (var shipment : shipments.findTop50ByStatusAndStatusChangedAtBeforeOrderByStatusChangedAtAsc(
                ShipmentStatus.LABEL_GENERATED, now.minus(postDelay))) {
            var order = shipment.order();
            if (order.status() == OrderStatus.PAID) order.markProcessing();
            if (order.status() == OrderStatus.PROCESSING) {
                shipment.markShipped();
                order.markShipped();
            }
        }
        for (var shipment : shipments.findTop50ByStatusAndStatusChangedAtBeforeOrderByStatusChangedAtAsc(
                ShipmentStatus.SHIPPED, now.minus(deliveryDelay))) {
            var order = shipment.order();
            if (order.status() == OrderStatus.SHIPPED) {
                shipment.markDelivered();
                order.markDelivered();
            }
        }
    }

    private static ShipmentViewService.View view(br.com.ateliedigital.orders.entities.Shipment shipment) {
        return new ShipmentViewService.View(shipment.id(), shipment.status(),
                shipment.quotedAmount(), shipment.actualAmount());
    }
}
