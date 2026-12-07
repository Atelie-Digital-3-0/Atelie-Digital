package br.com.ateliedigital.orders;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.orders.services.DropOffService;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DropOffServiceTest {
    @Test void confirmsOnlyAnOwnedOrderWithGeneratedLabel() {
        var orders = mock(OrderRepository.class);
        var shipments = mock(ShipmentRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var orderId = UUID.randomUUID();
        var order = mock(Order.class); var shipment = mock(Shipment.class);
        when(ownership.ownedStoreId(seller)).thenReturn(store);
        when(orders.findByIdAndStoreId(orderId, store)).thenReturn(Optional.of(order));
        when(shipments.findByOrderId(orderId)).thenReturn(Optional.of(shipment));
        when(order.status()).thenReturn(OrderStatus.PAID);
        when(shipment.status()).thenReturn(ShipmentStatus.LABEL_GENERATED);

        new DropOffService(orders, shipments, ownership).confirm(seller, orderId);

        verify(order).markProcessing();
        verify(order).markShipped();
        verify(shipment).markShipped();
    }

    @Test void rejectsOrdersOutsideTheSellersStore() {
        var orders = mock(OrderRepository.class);
        var shipments = mock(ShipmentRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var orderId = UUID.randomUUID();
        when(ownership.ownedStoreId(seller)).thenReturn(store);

        assertThrows(ResourceNotFoundException.class,
                () -> new DropOffService(orders, shipments, ownership).confirm(seller, orderId));
        verify(orders).findByIdAndStoreId(orderId, store);
        verifyNoInteractions(shipments);
    }

    @Test void rejectsDropOffBeforeLabelGeneration() {
        var orders = mock(OrderRepository.class);
        var shipments = mock(ShipmentRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var orderId = UUID.randomUUID();
        var order = mock(Order.class); var shipment = mock(Shipment.class);
        when(ownership.ownedStoreId(seller)).thenReturn(store);
        when(orders.findByIdAndStoreId(orderId, store)).thenReturn(Optional.of(order));
        when(shipments.findByOrderId(orderId)).thenReturn(Optional.of(shipment));
        when(order.status()).thenReturn(OrderStatus.PROCESSING);
        when(shipment.status()).thenReturn(ShipmentStatus.PENDING);

        assertThrows(RuleConflit.class,
                () -> new DropOffService(orders, shipments, ownership).confirm(seller, orderId));
        verify(order, never()).markShipped();
        verify(shipment, never()).markShipped();
    }
}
