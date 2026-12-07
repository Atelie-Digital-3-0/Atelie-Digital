package br.com.ateliedigital.orders.entities;

import java.util.UUID;
import java.time.Instant;
import jakarta.persistence.*;
import br.com.ateliedigital.orders.enums.OrderStatus;

@Entity
@Table(name = "orders", schema = "orders")
public class Order {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checkout_id", nullable = false, updatable = false) private Checkout checkout;
    private UUID storeId;
    @Enumerated(EnumType.STRING) @Column(length = 32) private OrderStatus status = OrderStatus.PENDING;
    private long productsAmount;
    private long shippingAmount;
    private long totalAmount;
    private long commissionAmount;
    @Column(columnDefinition = "text", updatable = false) private String deliveryAddressSnapshot;
    @Column(columnDefinition = "text", updatable = false) private String originSnapshot;
    private Instant createdAt;
    private Instant updatedAt;
    protected Order() {}
    public UUID id() { return id; }
    public UUID storeId() { return storeId; }
    public long productsAmount() { return productsAmount; }
    public long shippingAmount() { return shippingAmount; }
    public long totalAmount() { return totalAmount; }
    public OrderStatus status() { return status; }
    public long commissionAmount() { return commissionAmount; }
    public Checkout checkout() { return checkout; }
    public String originSnapshot() { return originSnapshot; }
    public String deliveryAddressSnapshot() { return deliveryAddressSnapshot; }
    public void markPaid() { transition(OrderStatus.PENDING, OrderStatus.PAID); }
    public void markProcessing() { transition(OrderStatus.PAID, OrderStatus.PROCESSING); }
    public void markShipped() { transition(OrderStatus.PROCESSING, OrderStatus.SHIPPED); }
    public void markDelivered() { transition(OrderStatus.SHIPPED, OrderStatus.DELIVERED); }
    public void cancel() { transition(OrderStatus.PENDING, OrderStatus.CANCELLED); }

    private void transition(OrderStatus from, OrderStatus to) {
        if (status == to) return;
        if (status != from) throw new IllegalStateException("Invalid order transition from " + status + " to " + to);
        status = to;
    }
    public Order(Checkout checkout, UUID storeId, CheckoutAmounts.StoreSplit amounts, long shipping,
                 String deliveryAddress, String originAddress, Instant now) {
        if (checkout == null || storeId == null || amounts == null || !storeId.equals(amounts.storeId())
                || shipping < 0 || amounts.products() <= 0 || deliveryAddress == null || deliveryAddress.isBlank()
                || originAddress == null || originAddress.isBlank() || now == null) throw new IllegalArgumentException("Invalid order snapshot");
        this.checkout = checkout;
        this.storeId = storeId;
        productsAmount = amounts.products();
        commissionAmount = amounts.commission();
        shippingAmount = shipping;
        totalAmount = Math.addExact(productsAmount, shipping);
        deliveryAddressSnapshot = deliveryAddress;
        originSnapshot = originAddress;
        createdAt = now;
        updatedAt = now;
    }
}
