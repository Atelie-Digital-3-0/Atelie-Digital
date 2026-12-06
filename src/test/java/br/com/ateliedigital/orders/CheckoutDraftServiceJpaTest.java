package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.product.testsupport.TestProductsAdapter;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutDraftServiceImpl;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutDraftServiceJpaTest extends PostgresIntegrationTest {
    @Autowired CheckoutRepository checkouts;
    @Autowired ShippingQuoteRepository quotes;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderAuditTrail orderAudit;
    @Autowired PaymentAuditTrail paymentAudit;

    @Test void twoStoresCreateOneCheckoutOnePaymentAndReplayDoesNotReserveAgain() {
        var now = Instant.parse("2026-11-27T12:00:00Z");
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var stock = new TestProductsAdapter();
        var items = List.of(new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1),
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_B, TestProductsAdapter.SKU_B, 1));
        var accounts = mock(StorePaymentAccounts.class);
        var catalog = new CheckoutCatalogServiceImpl(stock);
        var groups = catalog.resolve(items);
        var selections = new java.util.ArrayList<CheckoutRequest.ShippingSelection>();
        for (var storeId : groups.keySet()) {
            when(accounts.activeProviderId(storeId)).thenReturn("sacc_" + storeId);
            var quote = new ShippingQuote(customer, storeId, address, "a".repeat(64), "1", 1500,
                    "origin", "destination", "provider quote", now.plusSeconds(300));
            var saved = new TransactionTemplate(manager).execute(tx -> quotes.saveAndFlush(quote));
            selections.add(new CheckoutRequest.ShippingSelection(storeId, saved.id(), "1"));
        }
        var request = new CheckoutRequest(address, items, selections);
        // Quotes are tied to the canonical request composition.
        for (var selection : selections) {
            jdbc.update("update orders.shipping_quotes set composition_hash=? where id=?",
                    request.compositionHash(), selection.quoteId());
        }
        var service = new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em,
                new TransactionTemplate(manager), clock, 80, orderAudit, paymentAudit);
        var first = service.create(customer, "same-key", request);
        var replay = service.create(customer, "same-key", request);
        assertTrue(first.created());
        assertFalse(replay.created());
        assertEquals(first.checkoutId(), replay.checkoutId());
        assertEquals(2, jdbc.queryForObject("select count(*) from orders.orders where checkout_id=?",
                Integer.class, first.checkoutId()));
        assertEquals(2, jdbc.queryForObject("select count(*) from orders.shipments s join orders.orders o on o.id=s.order_id where o.checkout_id=?",
                Integer.class, first.checkoutId()));
        assertEquals(2, jdbc.queryForObject("select count(*) from orders.payment_splits where payment_id=?",
                Integer.class, first.paymentId()));
        assertEquals(33_000L, jdbc.queryForObject("select total_amount from orders.checkouts where id=?",
                Long.class, first.checkoutId()));
        assertEquals(28_500L, jdbc.queryForObject("select sum(transfer_amount) from orders.payment_splits where payment_id=?",
                Long.class, first.paymentId()));
        assertEquals(4, stock.find(TestProductsAdapter.PRODUCT_A, null).available());
        var altered = new CheckoutRequest(address, List.of(new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 2)), selections);
        assertThrows(IllegalStateException.class, () -> service.create(customer, "same-key", altered));
        assertEquals(4, stock.find(TestProductsAdapter.PRODUCT_A, null).available());
    }

    @Test void simultaneousSameKeyCreatesOneCheckoutAndReleasesLoserReservation() throws Exception {
        var now = Instant.parse("2026-11-27T12:00:00Z");
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var stock = new TestProductsAdapter();
        var items = List.of(new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1));
        var catalog = new CheckoutCatalogServiceImpl(stock);
        var store = catalog.resolve(items).keySet().iterator().next();
        var quote = new ShippingQuote(customer, store, address, "a".repeat(64), "1", 100,
                "origin", "destination", "provider quote", now.plusSeconds(300));
        var saved = new TransactionTemplate(manager).execute(tx -> quotes.saveAndFlush(quote));
        var request = new CheckoutRequest(address, items,
                List.of(new CheckoutRequest.ShippingSelection(store, saved.id(), "1")));
        jdbc.update("update orders.shipping_quotes set composition_hash=? where id=?",
                request.compositionHash(), saved.id());
        var ready = new CountDownLatch(2);
        var proceed = new CountDownLatch(1);
        var accounts = mock(StorePaymentAccounts.class);
        when(accounts.activeProviderId(store)).thenAnswer(invocation -> {
            ready.countDown();
            if (!proceed.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test rendezvous timed out");
            return "sacc_" + store;
        });
        var service = new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em,
                new TransactionTemplate(manager), Clock.fixed(now, ZoneOffset.UTC), 80, orderAudit, paymentAudit);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> service.create(customer, "concurrent-key", request));
            var b = pool.submit(() -> service.create(customer, "concurrent-key", request));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            proceed.countDown();
            var first = a.get(15, TimeUnit.SECONDS);
            var second = b.get(15, TimeUnit.SECONDS);
            assertEquals(first.checkoutId(), second.checkoutId());
            assertNotEquals(first.created(), second.created());
        }
        assertEquals(4, stock.find(TestProductsAdapter.PRODUCT_A, null).available());
        assertEquals(1, jdbc.queryForObject("select count(*) from orders.checkouts where customer_id=? and idempotency_key=?",
                Integer.class, customer, "concurrent-key"));
    }
}
