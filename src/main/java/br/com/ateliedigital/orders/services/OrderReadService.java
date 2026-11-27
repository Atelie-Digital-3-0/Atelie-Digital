package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public interface OrderReadService {
    record View(UUID id, UUID storeId, OrderStatus status, long productsAmount,
                long shippingAmount, long totalAmount) {}
    Page<View> customerOrders(UUID customerId, Pageable pageable);
    Page<View> sellerOrders(UUID sellerId, Pageable pageable);
    View customerOrder(UUID customerId, UUID orderId);
    View sellerOrder(UUID sellerId, UUID orderId);
}
