package br.com.ateliedigital.orders.services;

public interface PaymentReconciliationSweep {
    int runBatch(int limit);
}
