package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.CheckoutStatus;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.util.UUID;

public class CheckoutCancellationServiceImpl implements CheckoutCancellationService {
    private record Plan(UUID paymentId, CheckoutStatus status) {}
    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    private final PaymentSettlementService settlement;
    private final TransactionTemplate transactions;
    private final Clock clock;
    public CheckoutCancellationServiceImpl(CheckoutRepository checkouts, PaymentRepository payments,
                                           PaymentSettlementService settlement,
                                           TransactionTemplate transactions, Clock clock) {
        this.checkouts = checkouts;
        this.payments = payments;
        this.settlement = settlement;
        this.transactions = transactions;
        this.clock = clock;
    }
    @Override public CheckoutStatus request(UUID customerId, UUID checkoutId) {
        if (customerId == null || checkoutId == null) throw new IllegalArgumentException("Checkout identity required");
        var plan = transactions.execute(tx -> {
            var checkout = checkouts.lockById(checkoutId)
                    .filter(c -> customerId.equals(c.customerId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Checkout not found"));
            if (checkout.status() == CheckoutStatus.PAID) throw new RuleConflit("Paid checkout cannot be cancelled");
            checkout.requestCancellation(clock.instant());
            var payment = payments.findTopByCheckoutIdOrderByAttemptNumberDesc(checkoutId).orElseThrow();
            return new Plan(payment.providerExternalId() != null && payment.status() != PaymentStatus.FAILED
                    ? payment.id() : null, checkout.status());
        });
        if (plan.status() == CheckoutStatus.CANCELLED || plan.paymentId() == null) return plan.status();
        settlement.reconcile(plan.paymentId());
        return transactions.execute(tx -> checkouts.findByIdAndCustomerId(checkoutId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Checkout not found")).status());
    }
}
