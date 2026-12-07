package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.orders.services.ShipmentTrackingJob;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShipmentTrackingJobTest {
    @Test void confirmsPostedAndDeliveredFromProvider() {
        var order = mock(Order.class);
        var orderStatus = new AtomicReference<>(OrderStatus.PAID);
        when(order.status()).thenAnswer(call -> orderStatus.get());
        doAnswer(call -> { orderStatus.set(OrderStatus.PROCESSING); return null; }).when(order).markProcessing();
        doAnswer(call -> { orderStatus.set(OrderStatus.SHIPPED); return null; }).when(order).markShipped();
        doAnswer(call -> { orderStatus.set(OrderStatus.DELIVERED); return null; }).when(order).markDelivered();
        var shipment = new Shipment(order, "snapshot", 2000);
        var id = UUID.randomUUID();
        ReflectionTestUtils.setField(shipment, "id", id);
        shipment.requestLabel();
        shipment.attachProviderLabel("provider-label", 1500);
        shipment.markLabelPurchased();
        shipment.markLabelGenerated();
        var repository = mock(ShipmentRepository.class);
        when(repository.findTop50ByStatusAndProviderLabelIdIsNotNullOrderByStatusChangedAtAsc(ShipmentStatus.LABEL_GENERATED))
                .thenReturn(List.of(shipment));
        when(repository.lockById(id)).thenReturn(Optional.of(shipment));
        var gateway = mock(MelhorEnvioLabelGateway.class);
        when(gateway.status("provider-label")).thenReturn("delivered");
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        new ShipmentTrackingJob(repository, gateway, manager).poll();

        assertEquals(ShipmentStatus.DELIVERED, shipment.status());
        assertEquals(OrderStatus.DELIVERED, orderStatus.get());
    }
}
