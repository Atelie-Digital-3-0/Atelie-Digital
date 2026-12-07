package br.com.ateliedigital.orders.entities;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;

@Entity
@Table(name = "payments", schema = "orders")
public class Payment {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checkout_id", nullable = false, updatable = false)
    private Checkout checkout;
    @Column(nullable = false, updatable = false)
    private int attemptNumber;
    @Column(nullable = false, updatable = false)
    private UUID correlationId = UUID.randomUUID();
    private long amount;
    private long expectedFee;
    private Instant createdAt;
    private Instant updatedAt;
    @Enumerated(EnumType.STRING) @Column(length = 32, nullable = false)
    private PaymentStatus status = PaymentStatus.CREATING;
    @Column(length = 200)
    private String providerExternalId;
    private Instant expiresAt;
    @Column(columnDefinition = "text") private String brCode;
    @Column(columnDefinition = "text") private String brCodeBase64;
    @Column(length = 64) private String providerStatus;
    @Column(length = 100) private String lastErrorCode;
    private Instant nextReconcileAt;
    private Instant paidAt;
    private Long actualFee;
    @Version private long version;

    protected Payment() {}
    public UUID id() { return id; }
    public UUID correlationId() { return correlationId; }
    public long amount() { return amount; }
    public String brCode() { return brCode; }
    public Long actualFee() { return actualFee; }
    public Checkout checkout() { return checkout; }
    public String providerExternalId() { return providerExternalId; }
    public Instant expiresAt() { return expiresAt; }

    public Payment(Checkout checkout, int attempt, long amount, long expectedFee, Instant now) {
        if (checkout == null || attempt < 1 || amount <= 0 || amount != checkout.totalAmount()
                || expectedFee < 0 || now == null) throw new IllegalArgumentException("Invalid payment attempt");
        this.checkout = checkout;
        this.attemptNumber = attempt;
        this.amount = amount;
        this.expectedFee = expectedFee;
        this.createdAt = now;
        this.updatedAt = now;
    }
    public PaymentStatus status() { return status; }
    public int attemptNumber() { return attemptNumber; }
    public long expectedFee() { return expectedFee; }
    public Instant paidAt() { return paidAt; }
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
    public void scheduleReconciliation(Instant nextCheck) {
        if (status != PaymentStatus.PENDING || nextCheck == null) return;
        nextReconcileAt = nextCheck.isAfter(expiresAt) ? expiresAt : nextCheck;
    }
    /** Requires authenticated, correlated provider evidence; caller applies checkout/stock changes atomically. */
    public void confirm(long observedAmount, long fee, Instant at) {
        confirm(observedAmount, Long.valueOf(fee), at);
    }
    public void confirm(long observedAmount, Long fee, Instant at) {
        if (observedAmount != amount || (fee != null && fee < 0) || at == null || at.isBefore(createdAt)) {
            throw new IllegalArgumentException("Payment evidence does not match attempt");
        }
        if (actualFee != null && fee != null && !actualFee.equals(fee)) {
            throw new IllegalStateException("Conflicting financial evidence");
        }
        if (paidAt == null) paidAt = at;
        updatedAt = at.isAfter(updatedAt) ? at : updatedAt;
        if (fee != null) actualFee = fee;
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
