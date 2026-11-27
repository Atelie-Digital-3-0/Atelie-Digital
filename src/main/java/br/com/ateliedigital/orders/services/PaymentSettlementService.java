package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.util.UUID;

public interface PaymentSettlementService {
    PaymentStatus reconcile(UUID paymentId);
    void recordTrustedFee(UUID paymentId, long amount, long fee);
}
