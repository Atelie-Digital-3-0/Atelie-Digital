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
    @Column(nullable = false) private Instant statusChangedAt = Instant.now();
    @Column(columnDefinition = "text", updatable = false) private String quoteSnapshot;
    private long quotedAmount;
    private Long actualAmount;
    @Column(length = 100) private String providerLabelId;
    @Column(columnDefinition = "text") private String printUrl;
    protected Shipment() {}
    public ShipmentStatus status() { return status; }
    public UUID id() { return id; }
    public Order order() { return order; }
    public Instant statusChangedAt() { return statusChangedAt; }
    public long quotedAmount() { return quotedAmount; }
    public Long actualAmount() { return actualAmount; }
    public String providerLabelId() { return providerLabelId; }
    public String printUrl() { return printUrl; }
    public String quoteSnapshot() { return quoteSnapshot; }
    public void attachProviderLabel(String id, long amount) {
        if (status != ShipmentStatus.LABEL_REQUESTED || providerLabelId != null
                || id == null || id.isBlank() || amount < 0) throw new IllegalStateException("Invalid label attachment");
        providerLabelId = id;
        actualAmount = amount;
    }
    public void attachPrintUrl(String url) {
        if (status != ShipmentStatus.LABEL_GENERATED || url == null || !url.startsWith("https://"))
            throw new IllegalStateException("Invalid label print URL");
        printUrl = url;
    }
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
        statusChangedAt = Instant.now();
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
