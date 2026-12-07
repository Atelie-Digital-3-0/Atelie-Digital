package br.com.ateliedigital.orders;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.OrderItem;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.OrderItemRepository;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.services.CustomerPurchaseService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerPurchaseServiceTest {
    @Test void groupsOrdersAndItemsFromEveryStoreInOneCustomerPurchase() {
        var checkouts = mock(CheckoutRepository.class);
        var orders = mock(OrderRepository.class);
        var items = mock(OrderItemRepository.class);
        var customerId = UUID.randomUUID();
        var checkoutId = UUID.randomUUID();
        var firstId = UUID.randomUUID();
        var secondId = UUID.randomUUID();
        var checkout = mock(Checkout.class);
        var first = mock(Order.class);
        var second = mock(Order.class);
        var firstItem = mock(OrderItem.class);
        var secondItem = mock(OrderItem.class);
        var page = PageRequest.of(0, 20);
        when(checkout.id()).thenReturn(checkoutId);
        when(checkout.createdAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        when(checkout.productsAmount()).thenReturn(3000L);
        when(checkout.shippingAmount()).thenReturn(500L);
        when(checkout.totalAmount()).thenReturn(3500L);
        when(first.id()).thenReturn(firstId);
        when(second.id()).thenReturn(secondId);
        when(first.checkout()).thenReturn(checkout);
        when(second.checkout()).thenReturn(checkout);
        when(first.storeId()).thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        when(second.storeId()).thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        when(firstItem.order()).thenReturn(first);
        when(secondItem.order()).thenReturn(second);
        when(firstItem.productNameSnapshot()).thenReturn("Vaso");
        when(secondItem.productNameSnapshot()).thenReturn("Bolsa");
        when(checkouts.findPurchasesByCustomerId(customerId, page))
                .thenReturn(new PageImpl<>(List.of(checkout), page, 1));
        when(orders.findByCheckoutIdIn(List.of(checkoutId))).thenReturn(List.of(first, second));
        when(items.findByOrderIdIn(List.of(firstId, secondId))).thenReturn(List.of(firstItem, secondItem));

        var result = new CustomerPurchaseService(checkouts, orders, items).list(customerId, page);

        assertEquals(1, result.getTotalElements());
        var purchase = result.getContent().getFirst();
        assertEquals(checkoutId, purchase.id());
        assertEquals(3500L, purchase.totalAmount());
        assertEquals(2, purchase.orders().size());
        assertEquals("Vaso", purchase.orders().get(0).items().getFirst().name());
        assertEquals("Bolsa", purchase.orders().get(1).items().getFirst().name());
    }

    @Test void cannotOpenAnotherCustomersPurchase() {
        var checkouts = mock(CheckoutRepository.class);
        var orders = mock(OrderRepository.class);
        var items = mock(OrderItemRepository.class);
        var customerId = UUID.randomUUID();
        var checkoutId = UUID.randomUUID();
        when(checkouts.findByIdAndCustomerId(checkoutId, customerId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> new CustomerPurchaseService(checkouts, orders, items).get(customerId, checkoutId));
        verifyNoInteractions(orders, items);
    }
}
