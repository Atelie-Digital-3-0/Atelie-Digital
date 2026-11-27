package br.com.ateliedigital.accounts.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** Minimal trusted financial evidence; no recipient or raw webhook payload is stored. */
@Entity
@Table(name = "withdrawal_events", schema = "accounts")
public class WithdrawalEvent {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(nullable = false, unique = true, length = 200, updatable = false) private String eventId;
    @Column(nullable = false, length = 64, updatable = false) private String payloadHash;
    @Column(nullable = false, length = 100, updatable = false) private String externalId;
    @Column(nullable = false, length = 200, updatable = false) private String providerId;
    @Column(nullable = false, updatable = false) private long amount;
    @Column(nullable = false, updatable = false) private long fee;
    @Column(nullable = false, length = 16, updatable = false) private String providerStatus;
    @Column(nullable = false, updatable = false) private Instant receivedAt;
    private Instant processedAt;
    protected WithdrawalEvent() {}
    public WithdrawalEvent(String eventId, String payloadHash, String externalId, String providerId,
                           long amount, long fee, String providerStatus, Instant receivedAt) {
        if (eventId == null || eventId.isBlank() || eventId.length() > 200 || payloadHash == null
                || !payloadHash.matches("[0-9a-f]{64}") || externalId == null || externalId.isBlank()
                || providerId == null || !providerId.startsWith("tran_") || amount < 100
                || fee < 0 || fee > amount || !java.util.Set.of("COMPLETE", "FAILED").contains(providerStatus)
                || receivedAt == null) throw new IllegalArgumentException("Invalid withdrawal event");
        this.eventId = eventId; this.payloadHash = payloadHash; this.externalId = externalId;
        this.providerId = providerId; this.amount = amount; this.fee = fee;
        this.providerStatus = providerStatus; this.receivedAt = receivedAt;
    }
    public String payloadHash() { return payloadHash; }
    public String externalId() { return externalId; }
    public String providerId() { return providerId; }
    public long amount() { return amount; }
    public long fee() { return fee; }
    public String providerStatus() { return providerStatus; }
    public Instant processedAt() { return processedAt; }
    public void processed(Instant at) { if (processedAt == null) processedAt = at; }
}
