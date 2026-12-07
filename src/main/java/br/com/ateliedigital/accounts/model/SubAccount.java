package br.com.ateliedigital.accounts.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sub_accounts", schema = "accounts")
public class SubAccount {
    public enum Status { REQUESTED, ACTIVE, UNKNOWN, FAILED }

    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID storeId;
    @Column(length = 200)
    private String providerExternalId;
    @Column(nullable = false, updatable = false)
    private UUID correlationId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32)
    private Status status;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Version
    private long version;

    protected SubAccount() {}

    public SubAccount(UUID storeId, UUID correlationId, Instant createdAt) {
        if (storeId == null || correlationId == null || createdAt == null) {
            throw new IllegalArgumentException("Subaccount identity required");
        }
        this.storeId = storeId;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
        this.status = Status.REQUESTED;
    }

    public UUID id() { return id; }
    public UUID storeId() { return storeId; }
    public UUID correlationId() { return correlationId; }
    public Status status() { return status; }
    public String providerExternalId() { return providerExternalId; }
    public void activate(String providerExternalId) {
        if (providerExternalId == null || !providerExternalId.startsWith("sacc_")) {
            throw new IllegalArgumentException("Invalid provider subaccount ID");
        }
        if (this.providerExternalId != null && !this.providerExternalId.equals(providerExternalId)) {
            throw new IllegalStateException("Provider subaccount identity changed");
        }
        this.providerExternalId = providerExternalId;
        status = Status.ACTIVE;
    }
    public void markUnknown() {
        if (status == Status.REQUESTED) status = Status.UNKNOWN;
    }
    public void failCreation() {
        if (status == Status.REQUESTED) status = Status.FAILED;
    }
    public void retryCreation() {
        if (status != Status.FAILED) throw new IllegalStateException("Only failed subaccounts can be retried");
        status = Status.REQUESTED;
    }
}
