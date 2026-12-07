package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.PaymentGatewayException;
import br.com.ateliedigital.product.testsupport.TestProductsAdapter;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutDraftServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutPixServiceImpl;
import br.com.ateliedigital.orders.services.PaymentSettlementServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutCancellationServiceImpl;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import br.com.ateliedigital.exceptions.RuleConflit;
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
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CheckoutPixServiceJpaTest extends PostgresIntegrationTest {
    @Autowired CheckoutRepository checkouts;
    @Autowired PaymentRepository payments;
    @Autowired ShippingQuoteRepository quotes;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderAuditTrail orderAudit;
    @Autowired PaymentAuditTrail paymentAudit;
    private final Instant now = Instant.parse("2026-11-27T12:00:00Z");

    private record Fixture(CheckoutDraftServiceImpl drafts, CheckoutPixServiceImpl pix,
                           PaymentGateway gateway, PaymentExpirationPublisher publisher, TestProductsAdapter stock,
                           UUID customer, CheckoutRequest request) {}

    private Fixture fixture() {
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var stock = new TestProductsAdapter();
        var item = new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1);
        var catalog = new CheckoutCatalogServiceImpl(stock);
        var store = catalog.resolve(List.of(item)).keySet().iterator().next();
        var quote = new ShippingQuote(customer, store, address, "a".repeat(64), "1", 500,
                "origin", "destination", "provider quote", now.plusSeconds(600));
        var saved = new TransactionTemplate(manager).execute(tx -> quotes.saveAndFlush(quote));
        var request = new CheckoutRequest(address, List.of(item),
                List.of(new CheckoutRequest.ShippingSelection(store, saved.id(), "1")));
        jdbc.update("update orders.shipping_quotes set composition_hash=? where id=?",
                request.compositionHash(), saved.id());
        var accounts = mock(StorePaymentAccounts.class);
        when(accounts.activeProviderId(store)).thenReturn("sacc_" + store);
        var gateway = mock(PaymentGateway.class);
        var publisher = mock(PaymentExpirationPublisher.class);
        var tx = new TransactionTemplate(manager);
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        return new Fixture(new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em, tx, clock, 80, orderAudit, paymentAudit),
                new CheckoutPixServiceImpl(checkouts, payments, em, gateway, stock, tx, clock, publisher, orderAudit, paymentAudit), gateway, publisher,
                stock, customer, request);
    }

    @Test void validPixPersistsPendingAndReplayDoesNotCreateAgain() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "pix-success", f.request());
        when(f.gateway().create(any())).thenAnswer(invocation -> {
            PaymentGateway.CreatePix sent = invocation.getArgument(0);
            assertEquals(10_500, sent.amount());
            assertEquals(1, sent.splits().size());
            assertEquals(9_500, sent.splits().getFirst().amount());
            return new PaymentGateway.Pix("pix_123", 10_500, "PENDING", now.plusSeconds(900),
                    "000201PIX", null, null, true);
        });
        var created = f.pix().issue(draft);
        var replay = f.pix().issue(f.drafts().create(f.customer(), "pix-success", f.request()));
        assertEquals(PaymentStatus.PENDING, created.status());
        assertEquals("000201PIX", replay.brCode());
        assertEquals("pix_123", jdbc.queryForObject("select provider_external_id from orders.payments where id=?",
                String.class, draft.paymentId()));
        verify(f.gateway(), times(1)).create(any());
        verify(f.publisher(), times(1)).publish(draft.paymentId(), draft.checkoutId(), now.plusSeconds(900));
    }

    @Test void definiteRejectionCancelsGraphAndReleasesStock() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "pix-rejected", f.request());
        when(f.gateway().create(any())).thenThrow(new PaymentGatewayException(PaymentGatewayException.Outcome.REJECTED));
        var result = f.pix().issue(draft);
        assertEquals(PaymentStatus.FAILED, result.status());
        assertEquals(5, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        assertEquals("CANCELLED", jdbc.queryForObject("select status from orders.checkouts where id=?",
                String.class, draft.checkoutId()));
        assertEquals("CANCELLED", jdbc.queryForObject("select status from orders.orders where checkout_id=?",
                String.class, draft.checkoutId()));
    }

    @Test void publisherFailureAfterPixCommitLeavesPaymentForDatabaseRecovery() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "publisher-failed", f.request());
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix("pix_publish_failed", 10_500,
                "PENDING", now.plusSeconds(900), "PIX", null, null, true));
        doThrow(new IllegalStateException("broker unavailable")).when(f.publisher())
                .publish(draft.paymentId(), draft.checkoutId(), now.plusSeconds(900));
        assertEquals(PaymentStatus.PENDING, f.pix().issue(draft).status());
        assertEquals(PaymentStatus.PENDING, f.pix().issue(f.drafts().create(f.customer(), "publisher-failed", f.request())).status());
        assertEquals("PENDING", jdbc.queryForObject("select status from orders.payments where id=?", String.class, draft.paymentId()));
        verify(f.gateway(), times(1)).create(any());
        verify(f.publisher(), times(1)).publish(draft.paymentId(), draft.checkoutId(), now.plusSeconds(900));
    }

    @Test void ambiguousFailureKeepsReservationAndNeverRetriesOnReplay() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "pix-unknown", f.request());
        when(f.gateway().create(any())).thenThrow(new PaymentGatewayException(PaymentGatewayException.Outcome.UNKNOWN));
        var result = f.pix().issue(draft);
        var replay = f.pix().issue(f.drafts().create(f.customer(), "pix-unknown", f.request()));
        assertEquals(PaymentStatus.CREATION_UNKNOWN, result.status());
        assertEquals(PaymentStatus.CREATION_UNKNOWN, replay.status());
        assertEquals(4, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        assertTrue(jdbc.queryForObject("select reconciliation_required from orders.checkouts where id=?",
                Boolean.class, draft.checkoutId()));
        verify(f.gateway(), times(1)).create(any());
    }

    @Test void remotePaidConfirmsOrdersAndStockExactlyOnce() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "settled", f.request());
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix("pix_paid", 10_500,
                "PENDING", now.plusSeconds(900), "PIX", null, null, true));
        f.pix().issue(draft);
        when(f.gateway().get("pix_paid")).thenReturn(new PaymentGateway.Observation("pix_paid", "PAID", now.plusSeconds(900)));
        var settlement = new PaymentSettlementServiceImpl(checkouts, payments, em, f.gateway(), f.stock(),
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(20), ZoneOffset.UTC), orderAudit, paymentAudit,
                mock(br.com.ateliedigital.orders.services.PaymentStatusEvents.class));
        assertEquals(PaymentStatus.PAID, settlement.reconcile(draft.paymentId()));
        assertEquals(PaymentStatus.PAID, settlement.reconcile(draft.paymentId()));
        assertEquals(4, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        assertEquals("PAID", jdbc.queryForObject("select status from orders.checkouts where id=?", String.class, draft.checkoutId()));
        assertEquals("PAID", jdbc.queryForObject("select status from orders.orders where checkout_id=?", String.class, draft.checkoutId()));
        settlement.recordTrustedFee(draft.paymentId(), 10_500, 100);
        assertEquals(100L, jdbc.queryForObject("select actual_fee from orders.payments where id=?", Long.class, draft.paymentId()));
        assertTrue(jdbc.queryForObject("select reconciliation_required from orders.checkouts where id=?", Boolean.class, draft.checkoutId()));
        settlement.recordTrustedFee(draft.paymentId(), 10_500, 100);
        assertThrows(IllegalStateException.class, () -> settlement.recordTrustedFee(draft.paymentId(), 10_500, 80));
        var cancellation = new CheckoutCancellationServiceImpl(checkouts, payments, settlement,
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(30), ZoneOffset.UTC));
        assertThrows(RuleConflit.class, () -> cancellation.request(f.customer(), draft.checkoutId()));
    }

    @Test void signedWebhookEvidenceConfirmsWithoutCheckingProviderAgain() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "webhook-paid", f.request());
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix("pix_webhook", 10_500,
                "PENDING", now.plusSeconds(900), "PIX", null, null, true));
        f.pix().issue(draft);
        var notifications = mock(br.com.ateliedigital.orders.services.PaymentStatusEvents.class);
        var settlement = new PaymentSettlementServiceImpl(checkouts, payments, em, f.gateway(), f.stock(),
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(20), ZoneOffset.UTC), orderAudit, paymentAudit,
                notifications);

        assertEquals(PaymentStatus.PAID, settlement.confirmFromWebhook(draft.paymentId(), "pix_webhook", 10_500, 80));
        assertEquals(PaymentStatus.PAID, settlement.confirmFromWebhook(draft.paymentId(), "pix_webhook", 10_500, 80));
        verify(f.gateway(), never()).get(any());
        assertEquals("PAID", jdbc.queryForObject("select status from orders.checkouts where id=?",
                String.class, draft.checkoutId()));
        assertEquals("PAID", jdbc.queryForObject("select status from orders.orders where checkout_id=?",
                String.class, draft.checkoutId()));
        verify(notifications, times(2)).publish(draft.checkoutId(), PaymentStatus.PAID);
    }

    @Test void onlyRemoteExpiryCancelsAndReleasesStock() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "expired", f.request());
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix("pix_expired", 10_500,
                "PENDING", now.plusSeconds(900), "PIX", null, null, true));
        f.pix().issue(draft);
        when(f.gateway().get("pix_expired")).thenReturn(new PaymentGateway.Observation("pix_expired", "PENDING", now.plusSeconds(900)));
        var settlement = new PaymentSettlementServiceImpl(checkouts, payments, em, f.gateway(), f.stock(),
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(901), ZoneOffset.UTC), orderAudit, paymentAudit,
                mock(br.com.ateliedigital.orders.services.PaymentStatusEvents.class));
        assertEquals(PaymentStatus.PENDING, settlement.reconcile(draft.paymentId()));
        assertEquals(4, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        when(f.gateway().get("pix_expired")).thenReturn(new PaymentGateway.Observation("pix_expired", "EXPIRED", now.plusSeconds(900)));
        assertEquals(PaymentStatus.EXPIRED, settlement.reconcile(draft.paymentId()));
        assertEquals(PaymentStatus.EXPIRED, settlement.reconcile(draft.paymentId()));
        assertEquals(5, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        assertEquals("CANCELLED", jdbc.queryForObject("select status from orders.checkouts where id=?", String.class, draft.checkoutId()));
        when(f.gateway().get("pix_expired")).thenReturn(new PaymentGateway.Observation("pix_expired", "PAID", now.plusSeconds(900)));
        assertEquals(PaymentStatus.PAID, settlement.reconcile(draft.paymentId()));
        assertEquals("CANCELLED", jdbc.queryForObject("select status from orders.checkouts where id=?", String.class, draft.checkoutId()));
        assertTrue(jdbc.queryForObject("select reconciliation_required from orders.checkouts where id=?", Boolean.class, draft.checkoutId()));
        assertEquals(5, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
    }

    @Test void manualCancellationWaitsForRemoteFinalityAndIsIdempotent() {
        var f = fixture();
        var draft = f.drafts().create(f.customer(), "manual-cancel", f.request());
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix("pix_cancel", 10_500,
                "PENDING", now.plusSeconds(900), "PIX", null, null, true));
        f.pix().issue(draft);
        when(f.gateway().get("pix_cancel")).thenReturn(new PaymentGateway.Observation("pix_cancel", "PENDING", now.plusSeconds(900)));
        var settlement = new PaymentSettlementServiceImpl(checkouts, payments, em, f.gateway(), f.stock(),
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(20), ZoneOffset.UTC), orderAudit, paymentAudit,
                mock(br.com.ateliedigital.orders.services.PaymentStatusEvents.class));
        var cancellation = new CheckoutCancellationServiceImpl(checkouts, payments, settlement,
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(20), ZoneOffset.UTC));
        assertEquals(CheckoutStatus.CANCEL_REQUESTED, cancellation.request(f.customer(), draft.checkoutId()));
        assertEquals(4, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        when(f.gateway().get("pix_cancel")).thenReturn(new PaymentGateway.Observation("pix_cancel", "EXPIRED", now.plusSeconds(900)));
        assertEquals(CheckoutStatus.CANCELLED, cancellation.request(f.customer(), draft.checkoutId()));
        assertEquals(CheckoutStatus.CANCELLED, cancellation.request(f.customer(), draft.checkoutId()));
        assertEquals(5, f.stock().find(TestProductsAdapter.PRODUCT_A, null).available());
        assertThrows(RuntimeException.class, () -> cancellation.request(UUID.randomUUID(), draft.checkoutId()));
    }
}
