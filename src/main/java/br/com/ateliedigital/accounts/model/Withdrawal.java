package br.com.ateliedigital.accounts.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "withdrawals", schema = "accounts")
public class Withdrawal {
    public enum Status { REQUESTED, PROCESSING, COMPLETED, FAILED, UNKNOWN }
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(nullable = false, updatable = false) private UUID subAccountId;
    @Column(nullable = false, updatable = false, length = 100) private String externalId;
    @Column(length = 200) private String providerExternalId;
    @Column(nullable = false, updatable = false) private long amount;
    private Long fee;
    private Long netAmount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32) private Status status;
    @Column(nullable = false, updatable = false) private Instant createdAt;
    @Column(nullable = false) private Instant updatedAt;
    @Version private long version;

    protected Withdrawal() {}
    public Withdrawal(UUID subAccountId, String externalId, long amount, Instant now) {
        if (subAccountId == null || externalId == null || externalId.isBlank() || externalId.length() > 100
                || amount < 100 || now == null) throw new IllegalArgumentException("Invalid withdrawal");
        this.subAccountId = subAccountId;
        this.externalId = externalId;
        this.amount = amount;
        this.createdAt = this.updatedAt = now;
        this.status = Status.REQUESTED;
    }
    public UUID id() { return id; }
    public UUID subAccountId() { return subAccountId; }
    public String externalId() { return externalId; }
    public String providerExternalId() { return providerExternalId; }
    public long amount() { return amount; }
    public Long fee() { return fee; }
    public Long netAmount() { return netAmount; }
    public Status status() { return status; }
    public Instant createdAt() { return createdAt; }
    public boolean reservesBalance() { return status == Status.REQUESTED || status == Status.PROCESSING || status == Status.UNKNOWN; }
    public void markUnknown() {
        if (status == Status.REQUESTED || status == Status.PROCESSING) { status = Status.UNKNOWN; updatedAt = Instant.now(); }
    }
    public void apply(String providerId, long actualFee, String providerStatus) {
        if (providerId == null || !providerId.startsWith("tran_") || actualFee < 0 || actualFee > amount)
            throw new IllegalArgumentException("Invalid provider withdrawal");
        if (providerExternalId != null && !providerExternalId.equals(providerId))
            throw new IllegalStateException("Provider withdrawal identity changed");
        var next = switch (providerStatus) {
            case "COMPLETE" -> Status.COMPLETED;
            case "FAILED" -> Status.FAILED;
            case "PENDING", "PROCESSING" -> Status.PROCESSING;
            default -> throw new IllegalArgumentException("Unknown withdrawal status");
        };
        if (status == Status.COMPLETED && next != Status.COMPLETED || status == Status.FAILED && next != Status.FAILED)
            throw new IllegalStateException("Terminal withdrawal status changed");
        providerExternalId = providerId;
        fee = actualFee;
        netAmount = amount - actualFee;
        status = next;
        updatedAt = Instant.now();
    }
}
