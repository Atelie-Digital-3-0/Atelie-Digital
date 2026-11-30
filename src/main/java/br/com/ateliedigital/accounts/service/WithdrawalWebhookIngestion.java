package br.com.ateliedigital.accounts.service;

public interface WithdrawalWebhookIngestion {
    void receive(byte[] rawBody, String secret, String signature);
    int recoverPending(int limit);
}
