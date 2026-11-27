package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.CheckoutAmounts;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.enums.OrderStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderLifecycleTest {
    private Order order() {
        UUID storeId = UUID.randomUUID();
        var amounts = CheckoutAmounts.calculate(List.of(
                new CheckoutAmounts.StoreAmount(storeId, 10_000, 1_000)), 80);
        var checkout = new Checkout(UUID.randomUUID(), "key", "hash", Instant.now(), amounts);
        return new Order(checkout, storeId, amounts.splits().getFirst(), 1_000,
                "delivery", "origin", Instant.now());
    }

    @Test void paidOrderMovesThroughFulfillmentWithoutRegressing() {
        var order = order();
        order.markPaid();
        order.markProcessing();
        order.markShipped();
        order.markDelivered();
        order.markDelivered();
        assertEquals(OrderStatus.DELIVERED, order.status());
        assertThrows(IllegalStateException.class, order::markProcessing);
    }

    @Test void pendingOrderCanBeCancelledButPaidOrderCannot() {
        var cancelled = order();
        cancelled.cancel();
        cancelled.cancel();
        assertEquals(OrderStatus.CANCELLED, cancelled.status());
        assertThrows(IllegalStateException.class, cancelled::markPaid);

        var paid = order();
        paid.markPaid();
        assertThrows(IllegalStateException.class, paid::cancel);
        assertEquals(OrderStatus.PAID, paid.status());
    }
}
