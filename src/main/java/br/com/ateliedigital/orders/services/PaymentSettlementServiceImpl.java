package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.product.api.StockReservations;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.util.UUID;

public class PaymentSettlementServiceImpl implements PaymentSettlementService {
    private record Lookup(UUID checkoutId, String externalId, PaymentStatus status) {}
    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    private final EntityManager em;
    private final PaymentGateway gateway;
    private final StockReservations stock;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final OrderAuditTrail orderAudit;
    private final PaymentAuditTrail paymentAudit;
    private final PaymentStatusEvents statusEvents;
    public PaymentSettlementServiceImpl(CheckoutRepository checkouts, PaymentRepository payments,
                                        EntityManager em, PaymentGateway gateway,
                                        StockReservations stock, TransactionTemplate transactions,
                                        Clock clock, OrderAuditTrail orderAudit,
                                        PaymentAuditTrail paymentAudit, PaymentStatusEvents statusEvents) {
        this.checkouts = checkouts;
        this.payments = payments;
        this.em = em;
        this.gateway = gateway;
        this.stock = stock;
        this.transactions = transactions;
        this.clock = clock;
        this.orderAudit = orderAudit;
        this.paymentAudit = paymentAudit;
        this.statusEvents = statusEvents;
    }
    @Override public PaymentStatus reconcile(UUID paymentId) {
        if (paymentId == null) throw new IllegalArgumentException("Payment required");
        var lookup = transactions.execute(tx -> {
            var payment = payments.findById(paymentId).orElseThrow();
            return new Lookup(payment.checkout().id(), payment.providerExternalId(), payment.status());
        });
        if (lookup.status() == PaymentStatus.PAID || lookup.externalId() == null) return lookup.status();
        PaymentGateway.Observation observed;
        try {
            observed = gateway.get(lookup.externalId()); // HTTP happens outside the database transaction.
        } catch (RuntimeException failure) {
            if (lookup.status() == PaymentStatus.PENDING) {
                deferPendingReconciliation(paymentId, clock.instant().plusSeconds(60));
            }
            throw failure;
        }
        if (!lookup.externalId().equals(observed.externalId())) {
            throw new IllegalStateException("Provider payment identity changed");
        }
        var result = transactions.execute(tx -> {
            var checkout = checkouts.lockById(lookup.checkoutId()).orElseThrow();
            var current = payments.findById(paymentId).orElseThrow();
            if (!observed.externalId().equals(current.providerExternalId())) {
                throw new IllegalStateException("Provider observation no longer matches payment");
            }
            if (current.status() == PaymentStatus.PAID) return PaymentStatus.PAID;
            if ("PAID".equals(observed.status())) {
                var paymentBefore = paymentAudit.snapshot(current);
                current.confirm(current.amount(), (Long) null, clock.instant());
                paymentAudit.paymentConfirmed(paymentBefore, current);
                checkout.confirmPayment(clock.instant());
                if (checkout.status() != CheckoutStatus.CANCELLED) {
                    for (var order : orders(checkout.id())) {
                        var orderBefore = orderAudit.snapshot(order);
                        order.markPaid();
                        orderAudit.orderPaid(orderBefore, order);
                    }
                    stock.confirm(checkout.id());
                }
            } else if (("EXPIRED".equals(observed.status()) || "CANCELLED".equals(observed.status()))
                    && current.status() == PaymentStatus.PENDING) {
                var paymentBefore = paymentAudit.snapshot(current);
                current.expireConfirmed();
                paymentAudit.paymentExpired(paymentBefore, current);
                for (var order : orders(checkout.id())) {
                    var orderBefore = orderAudit.snapshot(order);
                    order.cancel();
                    orderAudit.orderCancelledByExpiredPayment(orderBefore, order);
                    for (var shipment : em.createQuery("select s from Shipment s where s.order.id=:id", Shipment.class)
                            .setParameter("id", order.id()).getResultList()) shipment.cancel();
                }
                checkout.cancelDefinitively();
                stock.release(checkout.id());
            } else if ("PENDING".equals(observed.status()) && current.status() == PaymentStatus.PENDING) {
                current.scheduleReconciliation(clock.instant().plusSeconds(60));
            }
            return current.status();
        });
        if (result == PaymentStatus.PAID || result == PaymentStatus.EXPIRED)
            statusEvents.publish(lookup.checkoutId(), result);
        return result;
    }

    private void deferPendingReconciliation(UUID paymentId, java.time.Instant nextCheck) {
        transactions.executeWithoutResult(tx -> payments.findById(paymentId)
                .filter(payment -> payment.status() == PaymentStatus.PENDING)
                .ifPresent(payment -> payment.scheduleReconciliation(nextCheck)));
    }

    private java.util.List<Order> orders(UUID checkoutId) {
        return em.createQuery("select o from Order o where o.checkout.id=:id", Order.class)
                .setParameter("id", checkoutId).getResultList();
    }

    @Override public PaymentStatus confirmFromWebhook(UUID paymentId, String externalId, long amount, long fee) {
        if (paymentId == null || externalId == null || externalId.isBlank() || amount <= 0 || fee < 0)
            throw new IllegalArgumentException("Invalid webhook payment evidence");
        var checkoutId = transactions.execute(tx -> {
            var payment = payments.findById(paymentId).orElseThrow();
            var checkout = checkouts.lockById(payment.checkout().id()).orElseThrow();
            var current = payments.findById(paymentId).orElseThrow();
            if (!externalId.equals(current.providerExternalId()) || current.amount() != amount)
                throw new IllegalStateException("Webhook does not match payment");
            var before = paymentAudit.snapshot(current);
            if (current.status() == PaymentStatus.PAID) {
                current.confirm(amount, fee, clock.instant());
                paymentAudit.feeRecorded(before, current);
                if (current.feeDivergence()) checkout.requireReconciliation();
                return checkout.id();
            }
            current.confirm(amount, fee, clock.instant());
            paymentAudit.paymentConfirmed(before, current);
            checkout.confirmPayment(clock.instant());
            if (current.feeDivergence()) checkout.requireReconciliation();
            if (checkout.status() != CheckoutStatus.CANCELLED) {
                for (var order : orders(checkout.id())) {
                    var orderBefore = orderAudit.snapshot(order);
                    order.markPaid();
                    orderAudit.orderPaid(orderBefore, order);
                }
                stock.confirm(checkout.id());
            }
            return checkout.id();
        });
        statusEvents.publish(checkoutId, PaymentStatus.PAID);
        return PaymentStatus.PAID;
    }

    @Override public void recordTrustedFee(UUID paymentId, long amount, long fee) {
        if (paymentId == null || fee < 0) throw new IllegalArgumentException("Invalid payment fee evidence");
        transactions.executeWithoutResult(tx -> {
            var payment = payments.findById(paymentId).orElseThrow();
            var checkout = checkouts.lockById(payment.checkout().id()).orElseThrow();
            if (payment.status() != PaymentStatus.PAID) throw new IllegalStateException("Payment is not confirmed");
            var before = paymentAudit.snapshot(payment);
            payment.confirm(amount, fee, clock.instant());
            paymentAudit.feeRecorded(before, payment);
            if (payment.feeDivergence()) checkout.requireReconciliation();
        });
    }
}
