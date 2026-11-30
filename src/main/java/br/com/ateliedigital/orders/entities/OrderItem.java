package br.com.ateliedigital.orders.entities;

import java.util.UUID;
import jakarta.persistence.*;

@Entity
@Table(name = "order_items", schema = "orders")
public class OrderItem {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false) private Order order;
    private UUID productId;
    private UUID skuId;
    @Column(columnDefinition = "text", updatable = false) private String productNameSnapshot;
    @Column(columnDefinition = "text", updatable = false) private String skuSnapshot;
    private long unitPriceInCents;
    private int quantity;
    private long subtotal;
    protected OrderItem() {}
    public OrderItem(Order order, UUID productId, UUID skuId, String name, String skuSnapshot,
                     long unitPrice, int quantity) {
        if (order == null || productId == null || name == null || name.isBlank() || unitPrice <= 0 || quantity <= 0) {
            throw new IllegalArgumentException("Invalid order item");
        }
        this.order = order;
        this.productId = productId;
        this.skuId = skuId;
        this.productNameSnapshot = name;
        this.skuSnapshot = skuSnapshot;
        this.unitPriceInCents = unitPrice;
        this.quantity = quantity;
        subtotal = Math.multiplyExact(unitPrice, quantity);
    }
}
