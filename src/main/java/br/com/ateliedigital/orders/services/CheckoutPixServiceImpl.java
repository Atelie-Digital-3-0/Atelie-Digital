package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.PaymentSplit;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.PaymentGatewayException;
import br.com.ateliedigital.product.api.StockReservations;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;

public class CheckoutPixServiceImpl implements CheckoutPixService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CheckoutPixServiceImpl.class);
    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    private final EntityManager em;
    private final PaymentGateway gateway;
    private final StockReservations stock;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final PaymentExpirationPublisher expirationPublisher;
    private final OrderAuditTrail orderAudit;
    private final PaymentAuditTrail paymentAudit;
    public CheckoutPixServiceImpl(CheckoutRepository checkouts, PaymentRepository payments,
                                  EntityManager em, PaymentGateway gateway, StockReservations stock,
                                  TransactionTemplate transactions, Clock clock,
                                  PaymentExpirationPublisher expirationPublisher,
                                  OrderAuditTrail orderAudit, PaymentAuditTrail paymentAudit) {
        this.checkouts = checkouts;
        this.payments = payments;
        this.em = em;
        this.gateway = gateway;
        this.stock = stock;
        this.transactions = transactions;
        this.clock = clock;
        this.expirationPublisher = expirationPublisher;
        this.orderAudit = orderAudit;
        this.paymentAudit = paymentAudit;
    }

    @Override public Result issue(CheckoutDraftService.Result draft) {
        if (draft == null) throw new IllegalArgumentException("Checkout draft required");
        if (!draft.created()) return snapshot(draft);
        var request = transactions.execute(tx -> {
            var payment = payments.findById(draft.paymentId()).orElseThrow();
            if (!payment.checkout().id().equals(draft.checkoutId()) || payment.status() != PaymentStatus.CREATING) {
                throw new IllegalStateException("Payment attempt is not ready for creation");
            }
            var splits = em.createQuery("select s from PaymentSplit s where s.payment.id=:id", PaymentSplit.class)
                    .setParameter("id", payment.id()).getResultList().stream()
                    .map(s -> new PaymentGateway.Split(s.subAccountExternalId(), s.transferAmount())).toList();
            return new PaymentGateway.CreatePix(payment.correlationId(), payment.amount(), splits);
        });
        try {
            var pix = gateway.create(request);
            if (pix == null || pix.amount() != request.amount() || !"PENDING".equals(pix.status())
                    || pix.externalId() == null || pix.externalId().isBlank() || pix.brCode() == null
                    || pix.brCode().isBlank() || pix.expiresAt() == null
                    || !pix.expiresAt().isAfter(clock.instant())
                    || pix.expiresAt().isAfter(clock.instant().plusSeconds(900))) {
                return unknown(draft);
            }
            var result = transactions.execute(tx -> {
                var checkout = checkouts.lockById(draft.checkoutId()).orElseThrow();
                var payment = payments.findById(draft.paymentId()).orElseThrow();
                var before = paymentAudit.snapshot(payment);
                payment.recordCreated(pix.externalId(), pix.expiresAt(), pix.brCode());
                paymentAudit.pixCreated(before, payment);
                checkout.paymentCreated();
                return new Result(checkout.id(), payment.id(), payment.status(), payment.brCode());
            });
            try {
                expirationPublisher.publish(draft.paymentId(), draft.checkoutId(), pix.expiresAt());
            } catch (RuntimeException publicationFailure) {
                // Payment remains PENDING in the database; periodic reconciliation can recover it.
                log.warn("PIX expiration publication failed for payment {}", draft.paymentId());
            }
            return result;
        } catch (PaymentGatewayException failure) {
            return failure.outcome() == PaymentGatewayException.Outcome.REJECTED
                    ? rejected(draft) : unknown(draft);
        }
    }

    private Result snapshot(CheckoutDraftService.Result draft) {
        return transactions.execute(tx -> {
            var payment = payments.findById(draft.paymentId()).orElseThrow();
            if (!payment.checkout().id().equals(draft.checkoutId())) throw new IllegalStateException("Mismatched checkout");
            return new Result(draft.checkoutId(), payment.id(), payment.status(), payment.brCode());
        });
    }

    private Result unknown(CheckoutDraftService.Result draft) {
        return transactions.execute(tx -> {
            var checkout = checkouts.lockById(draft.checkoutId()).orElseThrow();
            var payment = payments.findById(draft.paymentId()).orElseThrow();
            var before = paymentAudit.snapshot(payment);
            payment.creationUnknown(clock.instant().plusSeconds(60));
            paymentAudit.creationUnknown(before, payment);
            checkout.requireReconciliation();
            return new Result(checkout.id(), payment.id(), payment.status(), null);
        });
    }

    private Result rejected(CheckoutDraftService.Result draft) {
        return transactions.execute(tx -> {
            var checkout = checkouts.lockById(draft.checkoutId()).orElseThrow();
            var payment = payments.findById(draft.paymentId()).orElseThrow();
            var paymentBefore = paymentAudit.snapshot(payment);
            payment.failCreationDefinitively();
            paymentAudit.creationRejected(paymentBefore, payment);
            for (var order : em.createQuery("select o from Order o where o.checkout.id=:id", Order.class)
                    .setParameter("id", checkout.id()).getResultList()) {
                var orderBefore = orderAudit.snapshot(order);
                order.cancel();
                orderAudit.orderCancelledByRejectedPix(orderBefore, order);
                for (var shipment : em.createQuery("select s from Shipment s where s.order.id=:id", Shipment.class)
                        .setParameter("id", order.id()).getResultList()) shipment.cancel();
            }
            checkout.cancelDefinitively();
            stock.release(checkout.id());
            return new Result(checkout.id(), payment.id(), payment.status(), null);
        });
    }
}
