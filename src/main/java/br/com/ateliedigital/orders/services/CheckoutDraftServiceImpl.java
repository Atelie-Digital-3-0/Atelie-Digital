package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.entities.*;
import br.com.ateliedigital.product.api.StockReservations;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.hibernate.exception.ConstraintViolationException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CheckoutDraftServiceImpl implements CheckoutDraftService {
    private final CheckoutRepository checkouts;
    private final ShippingQuoteRepository quotes;
    private final CheckoutCatalogService catalog;
    private final StorePaymentAccounts accounts;
    private final StockReservations stock;
    private final EntityManager em;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final long expectedPixFee;
    private final OrderAuditTrail orderAudit;
    private final PaymentAuditTrail paymentAudit;

    public CheckoutDraftServiceImpl(CheckoutRepository checkouts, ShippingQuoteRepository quotes,
                                    CheckoutCatalogService catalog, StorePaymentAccounts accounts,
                                    StockReservations stock, EntityManager em,
                                    TransactionTemplate transactions, Clock clock, long expectedPixFee,
                                    OrderAuditTrail orderAudit, PaymentAuditTrail paymentAudit) {
        this.checkouts = checkouts;
        this.quotes = quotes;
        this.catalog = catalog;
        this.accounts = accounts;
        this.stock = stock;
        this.em = em;
        this.transactions = transactions;
        this.clock = clock;
        this.expectedPixFee = expectedPixFee;
        this.orderAudit = orderAudit;
        this.paymentAudit = paymentAudit;
    }

    @Override
    public Result create(UUID customerId, String idempotencyKey, CheckoutRequest request) {
        if (customerId == null || idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 200 || request == null) {
            throw new IllegalArgumentException("Invalid checkout identity");
        }
        var normalized = request.normalized();
        var requestHash = normalized.requestHash();
        var reserved = new UUID[1];
        try {
            return transactions.execute(tx -> {
                var existing = checkouts.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
                if (existing.isPresent()) {
                    var checkout = existing.get();
                    if (!checkout.requestHash().equals(requestHash)) {
                        throw new IllegalStateException("Idempotency key used for different checkout");
                    }
                    var paymentId = em.createQuery("select p.id from Payment p where p.checkout.id = :id", UUID.class)
                            .setParameter("id", checkout.id()).getSingleResult();
                    return new Result(checkout.id(), paymentId, false);
                }
                var groups = catalog.resolve(normalized.items());
                if (groups.size() != normalized.shippingSelections().size()) {
                    throw new IllegalArgumentException("One shipping selection per store required");
                }
                var now = clock.instant();
                var selectedQuotes = new HashMap<UUID, ShippingQuote>();
                var storeAmounts = new ArrayList<CheckoutAmounts.StoreAmount>();
                var providerAccounts = new HashMap<UUID, String>();
                for (var selection : normalized.shippingSelections()) {
                    var lines = groups.get(selection.storeId());
                    if (lines == null) throw new IllegalArgumentException("Shipping selection does not match stores");
                    var quote = quotes.findById(selection.quoteId())
                            .orElseThrow(() -> new IllegalStateException("Shipping quote unavailable"));
                    if (!quote.matches(customerId, selection.storeId(), normalized.addressId(),
                            normalized.compositionHash(), selection.serviceId(), now)) {
                        throw new IllegalStateException("Shipping quote changed or expired");
                    }
                    selectedQuotes.put(selection.storeId(), quote);
                    providerAccounts.put(selection.storeId(), accounts.activeProviderId(selection.storeId()));
                    long products = 0;
                    for (var line : lines) products = Math.addExact(products, line.subtotalInCents());
                    storeAmounts.add(new CheckoutAmounts.StoreAmount(selection.storeId(), products,
                            quote.priceInCents()));
                }
                var amounts = CheckoutAmounts.calculate(storeAmounts, expectedPixFee);
                var checkout = new Checkout(customerId, idempotencyKey, requestHash, now, amounts);
                em.persist(checkout);
                var payment = new Payment(checkout, 1, amounts.total(), expectedPixFee, now);
                em.persist(payment);
                paymentAudit.paymentCreated(payment);
                var reservations = new ArrayList<StockReservations.ReservationRequest>();
                for (var split : amounts.splits()) {
                    var quote = selectedQuotes.get(split.storeId());
                    var order = new Order(checkout, split.storeId(), split, quote.priceInCents(),
                            quote.destinationSnapshot(), quote.originSnapshot(), now);
                    em.persist(order);
                    orderAudit.orderCreated(order);
                    for (var line : groups.get(split.storeId())) {
                        var product = line.product();
                        em.persist(new OrderItem(order, product.productId(), product.skuId(), product.name(),
                                product.skuId() == null ? null : product.skuId().toString(),
                                product.priceInCents(), line.quantity()));
                        reservations.add(new StockReservations.ReservationRequest(
                                product.productId(), product.skuId(), line.quantity()));
                    }
                    em.persist(new Shipment(order, quote.providerSnapshot(), quote.priceInCents()));
                    em.persist(new PaymentSplit(payment, split, providerAccounts.get(split.storeId())));
                }
                stock.reserve(checkout.id(), List.copyOf(reservations));
                reserved[0] = checkout.id();
                em.flush();
                return new Result(checkout.id(), payment.id(), true);
            });
        } catch (RuntimeException failure) {
            if (reserved[0] != null) stock.release(reserved[0]);
            if (isCheckoutKeyConflict(failure)) {
                return transactions.execute(tx -> {
                    var checkout = checkouts.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
                            .orElseThrow(() -> failure);
                    if (!checkout.requestHash().equals(requestHash)) {
                        throw new IllegalStateException("Idempotency key used for different checkout");
                    }
                    var paymentId = em.createQuery("select p.id from Payment p where p.checkout.id = :id", UUID.class)
                            .setParameter("id", checkout.id()).getSingleResult();
                    return new Result(checkout.id(), paymentId, false);
                });
            }
            throw failure;
        }
    }

    private boolean isCheckoutKeyConflict(Throwable failure) {
        for (var cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException constraint
                    && "uk_checkout_customer_key".equals(constraint.getConstraintName())) return true;
        }
        return false;
    }
}
