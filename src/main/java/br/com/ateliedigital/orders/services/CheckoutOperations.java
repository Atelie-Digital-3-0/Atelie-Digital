package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.util.UUID;

public interface CheckoutOperations {
    record CheckoutView(UUID checkoutId, UUID paymentId, PaymentStatus paymentStatus,
                        String brCode, boolean created) {}
    CheckoutView create(UUID customerId, String key, CheckoutRequest request);
    CheckoutView get(UUID customerId, UUID checkoutId);
}
