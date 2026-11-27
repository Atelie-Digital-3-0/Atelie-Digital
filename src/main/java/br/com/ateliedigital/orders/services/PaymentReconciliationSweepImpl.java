package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.repositories.PaymentRepository;
import org.springframework.data.domain.PageRequest;
import java.time.Clock;

public class PaymentReconciliationSweepImpl implements PaymentReconciliationSweep {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PaymentReconciliationSweepImpl.class);
    private final PaymentRepository payments;
    private final PaymentSettlementService settlement;
    private final PaymentWebhookIngestion webhooks;
    private final Clock clock;
    public PaymentReconciliationSweepImpl(PaymentRepository payments, PaymentSettlementService settlement,
                                          PaymentWebhookIngestion webhooks, Clock clock) {
        this.payments = payments;
        this.settlement = settlement;
        this.webhooks = webhooks;
        this.clock = clock;
    }
    @Override public int runBatch(int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid reconciliation batch size");
        int recovered = 0;
        for (var paymentId : payments.findDueForReconciliation(clock.instant(), PageRequest.of(0, limit))) {
            try {
                settlement.reconcile(paymentId);
                recovered++;
            } catch (RuntimeException failure) {
                log.warn("Payment reconciliation failed for {}", paymentId);
            }
        }
        try {
            recovered += webhooks.recoverPending(limit);
        } catch (RuntimeException failure) {
            log.warn("Webhook recovery batch failed");
        }
        return recovered;
    }
}
