package br.com.ateliedigital.orders.entities;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;

@Entity
@Table(name = "webhook_events", schema = "orders", uniqueConstraints =
        @UniqueConstraint(name = "uk_orders_webhook_event_id", columnNames = "event_id"))
public class WebhookEvent {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, length = 200, updatable = false)
    private String eventId;
    @Column(nullable = false, length = 64, updatable = false)
    private String payloadHash;
    @Column(nullable = false, length = 200, updatable = false)
    private String paymentExternalId;
    @Column(nullable = false, updatable = false)
    private Instant receivedAt;
    private Instant processedAt;
    private Long amount;
    private Long fee;
    @Version private long version;

    protected WebhookEvent() {}
    public WebhookEvent(String eventId, String payloadHash, String paymentExternalId, Instant receivedAt) {
        this(eventId, payloadHash, paymentExternalId, receivedAt, null, null);
    }
    public WebhookEvent(String eventId, String payloadHash, String paymentExternalId, Instant receivedAt,
                        Long amount, Long fee) {
        if (eventId == null || eventId.isBlank() || payloadHash == null || !payloadHash.matches("[0-9a-f]{64}")
                || paymentExternalId == null || paymentExternalId.isBlank() || receivedAt == null
                || (amount != null && amount <= 0) || (fee != null && fee < 0)) {
            throw new IllegalArgumentException("Invalid webhook event");
        }
        this.eventId = eventId;
        this.payloadHash = payloadHash;
        this.paymentExternalId = paymentExternalId;
        this.receivedAt = receivedAt;
        this.amount = amount;
        this.fee = fee;
    }
    public UUID id() { return id; }
    public String eventId() { return eventId; }
    public String payloadHash() { return payloadHash; }
    public Instant processedAt() { return processedAt; }
    public String paymentExternalId() { return paymentExternalId; }
    public Long amount() { return amount; }
    public Long fee() { return fee; }
    public void processed(Instant at) { processedAt = at; }
}
