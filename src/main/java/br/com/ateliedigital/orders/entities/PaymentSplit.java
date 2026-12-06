package br.com.ateliedigital.orders.entities;

import java.util.UUID;
import jakarta.persistence.*;

@Entity
@Table(name = "payment_splits", schema = "orders")
public class PaymentSplit {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false) private Payment payment;
    private UUID storeId;
    @Column(length = 200, updatable = false) private String subAccountExternalId;
    private long productsAmount;
    private long commissionAmount;
    private long transferAmount;
    protected PaymentSplit() {}
    public String subAccountExternalId() { return subAccountExternalId; }
    public long transferAmount() { return transferAmount; }
    public PaymentSplit(Payment payment, CheckoutAmounts.StoreSplit split, String subAccountExternalId) {
        if (payment == null || split == null || subAccountExternalId == null || subAccountExternalId.isBlank()) {
            throw new IllegalArgumentException("Invalid payment split");
        }
        this.payment = payment;
        this.storeId = split.storeId();
        this.subAccountExternalId = subAccountExternalId;
        productsAmount = split.products();
        commissionAmount = split.commission();
        transferAmount = split.transfer();
    }
}
