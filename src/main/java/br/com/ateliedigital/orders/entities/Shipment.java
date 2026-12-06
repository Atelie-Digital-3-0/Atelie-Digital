package br.com.ateliedigital.orders.entities;

import jakarta.persistence.*;
import java.util.UUID;
import java.time.Instant;
import br.com.ateliedigital.orders.enums.ShipmentStatus;

@Entity
@Table(name = "shipments", schema = "orders")
public class Shipment {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false, unique = true) private Order order;
    @Enumerated(EnumType.STRING) @Column(length = 32) private ShipmentStatus status = ShipmentStatus.PENDING;
    @Column(columnDefinition = "text", updatable = false) private String quoteSnapshot;
    private long quotedAmount;
    private Long actualAmount;
    protected Shipment() {}
    public ShipmentStatus status() { return status; }
    public UUID id() { return id; }
    public long quotedAmount() { return quotedAmount; }
    public Long actualAmount() { return actualAmount; }
    public void requestLabel() { transition(ShipmentStatus.PENDING, ShipmentStatus.LABEL_REQUESTED); }
    public void markLabelPurchased() { transition(ShipmentStatus.LABEL_REQUESTED, ShipmentStatus.LABEL_PURCHASED); }
    public void markLabelGenerated() { transition(ShipmentStatus.LABEL_PURCHASED, ShipmentStatus.LABEL_GENERATED); }
    public void markShipped() { transition(ShipmentStatus.LABEL_GENERATED, ShipmentStatus.SHIPPED); }
    public void markDelivered() { transition(ShipmentStatus.SHIPPED, ShipmentStatus.DELIVERED); }
    public void cancel() { transition(ShipmentStatus.PENDING, ShipmentStatus.CANCELLED); }

    private void transition(ShipmentStatus from, ShipmentStatus to) {
        if (status == to) return;
        if (status != from) throw new IllegalStateException("Invalid shipment transition from " + status + " to " + to);
        status = to;
    }
    public Shipment(Order order, String quoteSnapshot, long quotedAmount) {
        if (order == null || quoteSnapshot == null || quoteSnapshot.isBlank() || quotedAmount < 0) {
            throw new IllegalArgumentException("Invalid shipment snapshot");
        }
        this.order = order;
        this.quoteSnapshot = quoteSnapshot;
        this.quotedAmount = quotedAmount;
    }
}
