package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import java.util.UUID;

public interface CheckoutDraftService {
    Result create(UUID customerId, String idempotencyKey, CheckoutRequest request);

    record Result(UUID checkoutId, UUID paymentId, boolean created) {}
}
