package br.com.ateliedigital.orders.messaging;

import java.time.Instant;
import java.time.Duration;
import java.util.UUID;

public interface PaymentExpirationPublisher {
    void publish(UUID paymentId, UUID checkoutId, Instant expiresAt);
    void retry(UUID paymentId, UUID checkoutId, Instant expiresAt, int attempt, Duration delay);
}
