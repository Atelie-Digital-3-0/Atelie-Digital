package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.*;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentLifecycleTest {
    private Shipment shipment() {
        UUID storeId = UUID.randomUUID();
        var amounts = CheckoutAmounts.calculate(List.of(
                new CheckoutAmounts.StoreAmount(storeId, 10_000, 1_000)), 80);
        var checkout = new Checkout(UUID.randomUUID(), "key", "hash", Instant.now(), amounts);
        var order = new Order(checkout, storeId, amounts.splits().getFirst(), 1_000,
                "delivery", "origin", Instant.now());
        return new Shipment(order, "quote", 1_000);
    }

    @Test void labelAndDeliveryFollowTheDocumentedSequence() {
        var shipment = shipment();
        assertThrows(IllegalStateException.class, shipment::markLabelPurchased);
        shipment.requestLabel();
        shipment.markLabelPurchased();
        shipment.markLabelGenerated();
        shipment.markShipped();
        shipment.markDelivered();
        shipment.markDelivered();
        assertEquals(ShipmentStatus.DELIVERED, shipment.status());
        assertThrows(IllegalStateException.class, shipment::requestLabel);
    }

    @Test void cancellationCannotDiscardAPurchasedLabel() {
        var pending = shipment();
        pending.cancel();
        pending.cancel();
        assertEquals(ShipmentStatus.CANCELLED, pending.status());
        assertThrows(IllegalStateException.class, pending::requestLabel);

        var purchased = shipment();
        purchased.requestLabel();
        purchased.markLabelPurchased();
        assertThrows(IllegalStateException.class, purchased::cancel);
    }
}
