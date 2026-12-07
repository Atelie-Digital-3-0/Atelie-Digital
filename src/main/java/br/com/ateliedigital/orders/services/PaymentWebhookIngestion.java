package br.com.ateliedigital.orders.services;

import java.util.UUID;

public interface PaymentWebhookIngestion {
    void receive(byte[] rawBody, String secret, String signature);
    int recoverForPayment(UUID paymentId);
    int recoverPending(int limit);
}
