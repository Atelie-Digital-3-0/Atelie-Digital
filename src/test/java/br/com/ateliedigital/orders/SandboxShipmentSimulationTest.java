package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.orders.services.SandboxShipmentSimulation;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SandboxShipmentSimulationTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final ShipmentRepository shipments = mock(ShipmentRepository.class);
    private final StoreOwnership ownership = mock(StoreOwnership.class);

    private SandboxShipmentSimulation simulation() {
        return new SandboxShipmentSimulation(orders, shipments, ownership,
                "https://sandbox.melhorenvio.com.br/api/v2/me", Duration.ZERO, Duration.ZERO);
    }

    @Test void rejectsProductionEndpoint() {
        assertThrows(IllegalStateException.class, () -> new SandboxShipmentSimulation(
                orders, shipments, ownership, "https://melhorenvio.com.br/api/v2/me",
                Duration.ZERO, Duration.ZERO));
    }

    @Test void onlyOwnerCanGenerateTestLabelForPaidOrder() {
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var orderId = UUID.randomUUID();
        var order = mock(Order.class); var shipment = mock(Shipment.class);
        when(ownership.ownedStoreId(seller)).thenReturn(store);
        when(orders.findByIdAndStoreId(orderId, store)).thenReturn(Optional.of(order));
        when(shipments.findByOrderId(orderId)).thenReturn(Optional.of(shipment));
        when(order.status()).thenReturn(OrderStatus.PAID);
        when(shipment.status()).thenReturn(ShipmentStatus.PENDING);

        simulation().generateTestLabel(seller, orderId);

        verify(shipment).requestLabel();
        verify(shipment).markLabelPurchased();
        verify(shipment).markLabelGenerated();
        verify(orders).findByIdAndStoreId(orderId, store);
    }

    @Test void advancesGeneratedAndShippedStatuses() {
        var generated = mock(Shipment.class); var shipped = mock(Shipment.class);
        var paidOrder = mock(Order.class); var shippedOrder = mock(Order.class);
        when(generated.order()).thenReturn(paidOrder);
        when(paidOrder.status()).thenReturn(OrderStatus.PAID, OrderStatus.PROCESSING);
        when(shipped.order()).thenReturn(shippedOrder);
        when(shippedOrder.status()).thenReturn(OrderStatus.SHIPPED);
        when(shipments.findTop50ByStatusAndStatusChangedAtBeforeOrderByStatusChangedAtAsc(
                eq(ShipmentStatus.LABEL_GENERATED), any(Instant.class))).thenReturn(List.of(generated));
        when(shipments.findTop50ByStatusAndStatusChangedAtBeforeOrderByStatusChangedAtAsc(
                eq(ShipmentStatus.SHIPPED), any(Instant.class))).thenReturn(List.of(shipped));

        simulation().advance();

        verify(paidOrder).markProcessing();
        verify(paidOrder).markShipped();
        verify(generated).markShipped();
        verify(shippedOrder).markDelivered();
        verify(shipped).markDelivered();
    }
}
