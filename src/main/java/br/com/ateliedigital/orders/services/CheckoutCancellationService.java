package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.CheckoutStatus;
import java.util.UUID;

public interface CheckoutCancellationService {
    CheckoutStatus request(UUID customerId, UUID checkoutId);
}
