package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public interface OrderReadService {
    record DeliveryAddress(String postalCode, String street, String number,
                           String neighborhood, String city, String state) {}
    record ShippingAddresses(DeliveryAddress origin, DeliveryAddress destination) {}
    record View(UUID id, UUID checkoutId, UUID storeId, OrderStatus status, long productsAmount,
                long shippingAmount, long totalAmount, long commissionAmount, long abacatePayFeeAmount,
                boolean abacatePayFeeEstimated, String customerName) {}
    Page<View> customerOrders(UUID customerId, Pageable pageable);
    Page<View> sellerOrders(UUID sellerId, Pageable pageable);
    Page<View> sellerOrders(UUID sellerId, OrderStatus status, Pageable pageable);
    View customerOrder(UUID customerId, UUID orderId);
    View sellerOrder(UUID sellerId, UUID orderId);
    DeliveryAddress sellerDeliveryAddress(UUID sellerId, UUID orderId);
    ShippingAddresses customerAddresses(UUID customerId, UUID orderId);
    ShippingAddresses sellerAddresses(UUID sellerId, UUID orderId);
}
