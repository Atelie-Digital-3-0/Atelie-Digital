package br.com.ateliedigital.orders.services;

public interface PaymentWebhookIngestion {
    void receive(byte[] rawBody, String secret, String signature);
    int recoverPending(int limit);
}
