package br.com.ateliedigital.orders.entities;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.time.Instant;

public class Payment {
    private final Checkout checkout;
    private final int attemptNumber;
    private final long amount;
    private final long expectedFee;
    private final Instant createdAt;
    private PaymentStatus status = PaymentStatus.CREATING;
    private String providerExternalId;
    private Instant expiresAt;
    private String brCode;
    private Instant nextReconcileAt;
    private Instant paidAt;
    private Long actualFee;

    public Payment(Checkout checkout, int attempt, long amount, long expectedFee, Instant now) {
        if (checkout == null || attempt < 1 || amount <= 0 || amount != checkout.totalAmount()
                || expectedFee < 0 || now == null) throw new IllegalArgumentException("Invalid payment attempt");
        this.checkout = checkout;
        this.attemptNumber = attempt;
        this.amount = amount;
        this.expectedFee = expectedFee;
        this.createdAt = now;
    }
    public PaymentStatus status() { return status; }
    public boolean feeDivergence() { return actualFee != null && actualFee > expectedFee; }
    public void creationUnknown(Instant nextCheck) {
        if (nextCheck == null || nextCheck.isBefore(createdAt)) throw new IllegalArgumentException("Invalid reconciliation time");
        if (status == PaymentStatus.CREATING || status == PaymentStatus.CREATION_UNKNOWN) {
            status = PaymentStatus.CREATION_UNKNOWN;
            nextReconcileAt = nextCheck;
        }
    }
    public void recordCreated(String externalId, Instant expiresAt, String code) {
        if (externalId == null || externalId.isBlank() || expiresAt == null || !expiresAt.isAfter(createdAt)
                || code == null || code.isBlank()) throw new IllegalArgumentException("Invalid PIX response");
        if (providerExternalId != null && !providerExternalId.equals(externalId)) {
            throw new IllegalStateException("Remote payment identity cannot change");
        }
        if (status == PaymentStatus.FAILED) throw new IllegalStateException("Creation contradicts definitive failure");
        providerExternalId = externalId;
        this.expiresAt = expiresAt;
        brCode = code;
        if (status == PaymentStatus.CREATING || status == PaymentStatus.CREATION_UNKNOWN) {
            status = PaymentStatus.PENDING;
            nextReconcileAt = expiresAt;
        }
    }
    /** Requires authenticated, correlated provider evidence; caller applies checkout/stock changes atomically. */
    public void confirm(long observedAmount, long fee, Instant at) {
        if (observedAmount != amount || fee < 0 || at == null || at.isBefore(createdAt)) {
            throw new IllegalArgumentException("Payment evidence does not match attempt");
        }
        if (actualFee != null && actualFee != fee) throw new IllegalStateException("Conflicting financial evidence");
        if (paidAt == null) paidAt = at;
        actualFee = fee;
        status = PaymentStatus.PAID;
        nextReconcileAt = null;
    }
    /** Local clock expiry is insufficient; caller must have confirmed irrevocable remote expiration. */
    public void expireConfirmed() {
        if (status == PaymentStatus.PENDING) {
            status = PaymentStatus.EXPIRED;
            nextReconcileAt = null;
        }
    }
    public void failCreationDefinitively() {
        if (status == PaymentStatus.FAILED) return;
        if (status != PaymentStatus.CREATING) throw new IllegalStateException("Attempt may already be liquidatable");
        status = PaymentStatus.FAILED;
    }
}
