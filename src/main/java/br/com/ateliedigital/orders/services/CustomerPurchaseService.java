package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.OrderItem;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.OrderItemRepository;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class CustomerPurchaseService {
    public record Item(UUID productId, UUID skuId, String name, String variation,
                       long unitPriceInCents, int quantity, long subtotal) {}
    public record StoreOrder(UUID id, UUID storeId, OrderStatus status, long productsAmount,
                             long shippingAmount, long totalAmount, List<Item> items) {}
    public record View(UUID id, Instant createdAt, long productsAmount, long shippingAmount,
                       long totalAmount, List<StoreOrder> orders) {}

    private final CheckoutRepository checkouts;
    private final OrderRepository orders;
    private final OrderItemRepository items;

    public CustomerPurchaseService(CheckoutRepository checkouts, OrderRepository orders, OrderItemRepository items) {
        this.checkouts = checkouts;
        this.orders = orders;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public Page<View> list(UUID customerId, Pageable pageable) {
        if (customerId == null || pageable == null || pageable.getPageSize() < 1 || pageable.getPageSize() > 100)
            throw new IllegalArgumentException("Invalid customer purchase page");
        var page = checkouts.findPurchasesByCustomerId(customerId, pageable);
        if (page.isEmpty()) return page.map(checkout -> view(checkout, Map.of(), Map.of()));
        var checkoutIds = page.getContent().stream().map(Checkout::id).toList();
        var storeOrders = orders.findByCheckoutIdIn(checkoutIds);
        var orderIds = storeOrders.stream().map(Order::id).toList();
        var orderItems = orderIds.isEmpty() ? List.<OrderItem>of() : items.findByOrderIdIn(orderIds);
        var byCheckout = storeOrders.stream().collect(Collectors.groupingBy(order -> order.checkout().id()));
        var byOrder = orderItems.stream().collect(Collectors.groupingBy(item -> item.order().id()));
        return page.map(checkout -> view(checkout, byCheckout, byOrder));
    }

    @Transactional(readOnly = true)
    public View get(UUID customerId, UUID checkoutId) {
        if (customerId == null || checkoutId == null) throw new IllegalArgumentException("Purchase identity required");
        var checkout = checkouts.findByIdAndCustomerId(checkoutId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found"));
        var storeOrders = orders.findByCheckoutId(checkoutId);
        var orderIds = storeOrders.stream().map(Order::id).toList();
        var orderItems = orderIds.isEmpty() ? List.<OrderItem>of() : items.findByOrderIdIn(orderIds);
        var byOrder = orderItems.stream().collect(Collectors.groupingBy(item -> item.order().id()));
        return view(checkout, Map.of(checkoutId, storeOrders), byOrder);
    }

    private static View view(Checkout checkout, Map<UUID, List<Order>> byCheckout,
                             Map<UUID, List<OrderItem>> byOrder) {
        var storeOrders = byCheckout.getOrDefault(checkout.id(), List.of()).stream()
                .sorted(Comparator.comparing(Order::storeId))
                .map(order -> new StoreOrder(order.id(), order.storeId(), order.status(),
                        order.productsAmount(), order.shippingAmount(), order.totalAmount(),
                        byOrder.getOrDefault(order.id(), List.of()).stream()
                                .map(CustomerPurchaseService::item).toList()))
                .toList();
        return new View(checkout.id(), checkout.createdAt(), checkout.productsAmount(),
                checkout.shippingAmount(), checkout.totalAmount(), storeOrders);
    }

    private static Item item(OrderItem item) {
        return new Item(item.productId(), item.skuId(), item.productNameSnapshot(), item.skuSnapshot(),
                item.unitPriceInCents(), item.quantity(), item.subtotal());
    }
}
