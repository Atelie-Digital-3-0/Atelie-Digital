package br.com.ateliedigital.orders.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shipping_quotes", schema = "orders")
public class ShippingQuote {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false, updatable = false) private UUID customerId;
    @Column(nullable = false, updatable = false) private UUID storeId;
    @Column(nullable = false, updatable = false) private UUID addressId;
    @Column(nullable = false, length = 64, updatable = false) private String compositionHash;
    @Column(nullable = false, length = 128, updatable = false) private String serviceId;
    @Column(nullable = false, updatable = false) private long priceInCents;
    @Column(nullable = false, columnDefinition = "text", updatable = false) private String originSnapshot;
    @Column(nullable = false, columnDefinition = "text", updatable = false) private String destinationSnapshot;
    @Column(nullable = false, columnDefinition = "text", updatable = false) private String providerSnapshot;
    @Column(nullable = false, updatable = false) private Instant expiresAt;

    protected ShippingQuote() {}

    public ShippingQuote(UUID customerId, UUID storeId, UUID addressId, String compositionHash,
                         String serviceId, long priceInCents, String originSnapshot,
                         String destinationSnapshot, String providerSnapshot, Instant expiresAt) {
        if (customerId == null || storeId == null || addressId == null || compositionHash == null
                || !compositionHash.matches("[0-9a-f]{64}") || serviceId == null || serviceId.isBlank()
                || priceInCents < 0 || originSnapshot == null || originSnapshot.isBlank()
                || destinationSnapshot == null || destinationSnapshot.isBlank()
                || providerSnapshot == null || providerSnapshot.isBlank() || expiresAt == null) {
            throw new IllegalArgumentException("Invalid shipping quote");
        }
        this.customerId = customerId;
        this.storeId = storeId;
        this.addressId = addressId;
        this.compositionHash = compositionHash;
        this.serviceId = serviceId;
        this.priceInCents = priceInCents;
        this.originSnapshot = originSnapshot;
        this.destinationSnapshot = destinationSnapshot;
        this.providerSnapshot = providerSnapshot;
        this.expiresAt = expiresAt;
    }

    public UUID id() { return id; }
    public UUID storeId() { return storeId; }
    public String serviceId() { return serviceId; }
    public long priceInCents() { return priceInCents; }
    public String originSnapshot() { return originSnapshot; }
    public String destinationSnapshot() { return destinationSnapshot; }
    public String providerSnapshot() { return providerSnapshot; }

    public boolean matches(UUID customerId, UUID storeId, UUID addressId,
                           String compositionHash, String serviceId, Instant now) {
        return this.customerId.equals(customerId) && this.storeId.equals(storeId)
                && this.addressId.equals(addressId) && this.compositionHash.equals(compositionHash)
                && this.serviceId.equals(serviceId) && now != null && now.isBefore(expiresAt);
    }
}
