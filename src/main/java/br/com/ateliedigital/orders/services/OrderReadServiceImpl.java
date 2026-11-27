package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public class OrderReadServiceImpl implements OrderReadService {
    private final OrderRepository orders;
    private final StoreOwnership ownership;
    public OrderReadServiceImpl(OrderRepository orders, StoreOwnership ownership) {
        this.orders = orders;
        this.ownership = ownership;
    }
    @Override public Page<View> customerOrders(UUID customerId, Pageable pageable) {
        validate(pageable);
        return orders.findByCheckoutCustomerId(customerId, pageable).map(OrderReadServiceImpl::view);
    }
    @Override public Page<View> sellerOrders(UUID sellerId, Pageable pageable) {
        validate(pageable);
        return orders.findByStoreId(ownership.ownedStoreId(sellerId), pageable).map(OrderReadServiceImpl::view);
    }
    @Override public View customerOrder(UUID customerId, UUID orderId) {
        return view(orders.findByIdAndCheckoutCustomerId(orderId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found")));
    }
    @Override public View sellerOrder(UUID sellerId, UUID orderId) {
        return view(orders.findByIdAndStoreId(orderId, ownership.ownedStoreId(sellerId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found")));
    }
    private static void validate(Pageable pageable) {
        if (pageable == null || pageable.getPageSize() < 1 || pageable.getPageSize() > 100)
            throw new IllegalArgumentException("Invalid page size");
    }
    private static View view(Order order) {
        return new View(order.id(), order.storeId(), order.status(), order.productsAmount(),
                order.shippingAmount(), order.totalAmount());
    }
}
