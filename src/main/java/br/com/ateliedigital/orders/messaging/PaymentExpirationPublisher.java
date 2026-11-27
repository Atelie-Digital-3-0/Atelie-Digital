package br.com.ateliedigital.orders.messaging;

import java.time.Instant;
import java.util.UUID;

public interface PaymentExpirationPublisher {
    void publish(UUID paymentId, UUID checkoutId, Instant expiresAt);
}
