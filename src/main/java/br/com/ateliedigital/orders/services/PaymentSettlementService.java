package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.util.UUID;

public interface PaymentSettlementService {
    PaymentStatus reconcile(UUID paymentId);
    PaymentStatus confirmFromWebhook(UUID paymentId, String externalId, long amount, long fee);
    void recordTrustedFee(UUID paymentId, long amount, long fee);
}
