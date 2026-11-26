package br.com.ateliedigital.orders.entities;

import br.com.ateliedigital.orders.enums.CheckoutStatus;
import java.time.Instant;
import java.util.UUID;

/** Checkout lifecycle. Persistence orchestration must lock and update all children atomically. */
public class Checkout {
    private final UUID customerId;
    private final String idempotencyKey;
    private final String requestHash;
    private final Instant createdAt;
    private CheckoutStatus status = CheckoutStatus.CREATING;
    private Instant paidAt;
    private Instant cancelRequestedAt;
    private boolean reconciliationRequired;

    public Checkout(UUID customerId, String idempotencyKey, String requestHash, Instant createdAt) {
        if (customerId == null || idempotencyKey == null || idempotencyKey.isBlank()
                || requestHash == null || requestHash.isBlank() || createdAt == null) {
            throw new IllegalArgumentException("Checkout identity and creation time are required");
        }
        this.customerId = customerId;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.createdAt = createdAt;
    }
    public CheckoutStatus status() { return status; }
    public boolean reconciliationRequired() { return reconciliationRequired; }
    public Instant paidAt() { return paidAt; }
    public void paymentCreated() {
        if (status == CheckoutStatus.CREATING) status = CheckoutStatus.PENDING_PAYMENT;
    }
    public void requestCancellation(Instant at) {
        validateTime(at);
        if (status == CheckoutStatus.PAID) throw new IllegalStateException("Paid checkout cannot be cancelled");
        if (status == CheckoutStatus.CANCELLED || status == CheckoutStatus.CANCEL_REQUESTED) return;
        cancelRequestedAt = at;
        status = CheckoutStatus.CANCEL_REQUESTED;
    }
    public void confirmPayment(Instant at) {
        validateTime(at);
        if (paidAt == null) paidAt = at;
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
