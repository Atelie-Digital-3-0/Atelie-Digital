package br.com.ateliedigital.orders.entities;

import br.com.ateliedigital.orders.enums.CheckoutStatus;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;

/** Checkout lifecycle. Persistence orchestration must lock and update all children atomically. */
@Entity
@Table(name = "checkouts", schema = "orders")
public class Checkout {
    public Checkout(UUID customerId, String key, String hash, Instant at, CheckoutAmounts amounts) {
        this(customerId, key, hash, at);
        if (amounts == null) throw new IllegalArgumentException("Financial snapshot is required");
        productsAmount = amounts.products();
        shippingAmount = amounts.shipping();
        totalAmount = amounts.total();
        commissionAmount = amounts.commission();
    }
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID customerId;
    @Column(nullable = false, updatable = false, length = 200)
    private String idempotencyKey;
    @Column(nullable = false, updatable = false, length = 64)
    private String requestHash;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32)
    private CheckoutStatus status = CheckoutStatus.CREATING;
    private Instant paidAt;
    private Instant cancelRequestedAt;
    private boolean reconciliationRequired;
    private long productsAmount;
    private long shippingAmount;
    private long totalAmount;
    private long commissionAmount;
    @Version private long version;

    protected Checkout() {}
    public UUID id() { return id; }
    public UUID customerId() { return customerId; }
    public String requestHash() { return requestHash; }
    public long totalAmount() { return totalAmount; }
    public long productsAmount() { return productsAmount; }
    public long shippingAmount() { return shippingAmount; }
    public Instant createdAt() { return createdAt; }

    public Checkout(UUID customerId, String idempotencyKey, String requestHash, Instant createdAt) {
        if (customerId == null || idempotencyKey == null || idempotencyKey.isBlank()
                || requestHash == null || requestHash.isBlank() || createdAt == null) {
            throw new IllegalArgumentException("Checkout identity and creation time are required");
        }
        this.customerId = customerId;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }
    public CheckoutStatus status() { return status; }
    public boolean reconciliationRequired() { return reconciliationRequired; }
    public void requireReconciliation() { reconciliationRequired = true; }
    public Instant paidAt() { return paidAt; }
    public void paymentCreated() {
        if (status == CheckoutStatus.CREATING) status = CheckoutStatus.PENDING_PAYMENT;
    }
    public void requestCancellation(Instant at) {
        validateTime(at);
        if (status == CheckoutStatus.PAID) throw new IllegalStateException("Paid checkout cannot be cancelled");
        if (status == CheckoutStatus.CANCELLED || status == CheckoutStatus.CANCEL_REQUESTED) return;
        cancelRequestedAt = at;
        updatedAt = at.isAfter(updatedAt) ? at : updatedAt;
        status = CheckoutStatus.CANCEL_REQUESTED;
    }
    public void confirmPayment(Instant at) {
        validateTime(at);
        if (paidAt == null) paidAt = at;
        updatedAt = at.isAfter(updatedAt) ? at : updatedAt;
        if (status == CheckoutStatus.CANCELLED) {
            reconciliationRequired = true;
        } else {
            status = CheckoutStatus.PAID;
        }
    }
    /** Caller must establish that no payment remains liquidatable before using this transition. */
    public void cancelDefinitively() {
        if (status != CheckoutStatus.PAID) status = CheckoutStatus.CANCELLED;
    }
    private void validateTime(Instant at) {
        if (at == null || at.isBefore(createdAt)) throw new IllegalArgumentException("Invalid event time");
    }
}
