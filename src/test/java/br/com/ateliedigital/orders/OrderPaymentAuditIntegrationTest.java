package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.PaymentGatewayException;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutDraftServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutPixServiceImpl;
import br.com.ateliedigital.orders.services.PaymentSettlementServiceImpl;
import br.com.ateliedigital.product.api.StockReservations;
import br.com.ateliedigital.product.testsupport.TestProductsAdapter;
import br.com.ateliedigital.support.AuditLogs;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Auditoria de pedido e pagamento contra um Postgres real, pelo fluxo completo de checkout. */
class OrderPaymentAuditIntegrationTest extends PostgresIntegrationTest {
    @Autowired CheckoutRepository checkouts;
    @Autowired PaymentRepository payments;
    @Autowired ShippingQuoteRepository quotes;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired OrderAuditTrail orderAudit;
    @Autowired PaymentAuditTrail paymentAudit;
    private final Instant now = Instant.parse("2026-11-27T12:00:00Z");
    private TestUser customer;

    private record Fixture(CheckoutDraftServiceImpl drafts, CheckoutPixServiceImpl pix, PaymentGateway gateway,
                           TestProductsAdapter stock, CheckoutRequest request) {}

    @BeforeEach
    void authenticateCustomer() {
        customer = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(customer.token());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private Fixture fixture() {
        return fixture(new TestProductsAdapter(), null);
    }

    private Fixture fixture(TestProductsAdapter catalogStock, StockReservations reservations) {
        var address = UUID.randomUUID();
        var item = new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1);
        var catalog = new CheckoutCatalogServiceImpl(catalogStock);
        var store = catalog.resolve(List.of(item)).keySet().iterator().next();
        var quote = new ShippingQuote(customer.keycloakId(), store, address, "a".repeat(64), "1", 500,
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
        var stock = reservations != null ? reservations : catalogStock;
        return new Fixture(
                new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em, tx, clock, 80,
                        orderAudit, paymentAudit),
                new CheckoutPixServiceImpl(checkouts, payments, em, gateway, stock, tx, clock, publisher,
                        orderAudit, paymentAudit),
                gateway, catalogStock, request);
    }

    private PaymentSettlementServiceImpl settlement(Fixture f, long secondsAfterStart) {
        return new PaymentSettlementServiceImpl(checkouts, payments, em, f.gateway(), f.stock(),
                new TransactionTemplate(manager), Clock.fixed(now.plusSeconds(secondsAfterStart), ZoneOffset.UTC),
                orderAudit, paymentAudit, mock(br.com.ateliedigital.orders.services.PaymentStatusEvents.class));
    }

    private void pixCreated(Fixture f, String externalId) {
        when(f.gateway().create(any())).thenReturn(new PaymentGateway.Pix(externalId, 10_500,
                "PENDING", now.plusSeconds(900), "PIX-SECRET-CODE", "BASE64-SECRET", null, true));
    }

    private UUID orderOf(UUID checkoutId) {
        return jdbc.queryForObject("select id from orders.orders where checkout_id=?", UUID.class, checkoutId);
    }

    private List<JsonNode> logs(UUID resourceId) {
        return AuditLogs.of(jdbc, objectMapper, resourceId);
    }

    private static void assertChange(JsonNode changes, String field, String oldValue, String newValue) {
        if (oldValue == null) {
            assertTrue(changes.get(field).get("old_value").isNull(), field);
        } else {
            assertEquals(oldValue, changes.get(field).get("old_value").asString(), field);
        }
        assertEquals(newValue, changes.get(field).get("new_value").asString(), field);
    }

    @Test
    void creationLogsTheOrderAndThePaymentAttemptWithoutPersonalData() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-insert", f.request());

        var orderId = orderOf(draft.checkoutId());
        var orderLogs = logs(orderId);
        assertEquals(1, orderLogs.size());
        var order = orderLogs.get(0);
        assertEquals("Core", order.get("microservice").asString());
        assertEquals("INSERT", order.get("action").asString());
        assertEquals("orders", order.get("resource").asString());
        assertEquals(orderId.toString(), order.get("resource_id").asString());
        assertEquals(customer.keycloakId().toString(), order.get("actor").get("user_id").asString());
        assertEquals("Criação do pedido.", order.get("reason").asString());
        var orderChanges = order.get("changes");
        // Os enderecos de entrega e de origem (dados pessoais) nao vao no log.
        assertEquals(List.of("checkout_id", "commission_amount", "products_amount", "shipping_amount", "status",
                        "store_id", "total_amount"),
                orderChanges.propertyNames().stream().sorted().toList());
        assertChange(orderChanges, "checkout_id", null, draft.checkoutId().toString());
        assertChange(orderChanges, "status", null, "PENDING");
        assertChange(orderChanges, "products_amount", null, "10000");
        assertChange(orderChanges, "shipping_amount", null, "500");
        assertChange(orderChanges, "total_amount", null, "10500");

        var paymentLogs = logs(draft.paymentId());
        assertEquals(1, paymentLogs.size());
        var payment = paymentLogs.get(0);
        assertEquals("INSERT", payment.get("action").asString());
        assertEquals("payments", payment.get("resource").asString());
        assertEquals(customer.keycloakId().toString(), payment.get("actor").get("user_id").asString());
        var paymentChanges = payment.get("changes");
        assertEquals(List.of("amount", "attempt_number", "checkout_id", "expected_fee", "status"),
                paymentChanges.propertyNames().stream().sorted().toList());
        assertChange(paymentChanges, "checkout_id", null, draft.checkoutId().toString());
        assertChange(paymentChanges, "attempt_number", null, "1");
        assertChange(paymentChanges, "amount", null, "10500");
        assertChange(paymentChanges, "expected_fee", null, "80");
        assertChange(paymentChanges, "status", null, "CREATING");
    }

    @Test
    void replayingTheSameCheckoutDoesNotLogAgain() {
        var f = fixture();
        var first = f.drafts().create(customer.keycloakId(), "audit-replay", f.request());
        long before = AuditLogs.total(jdbc);

        var second = f.drafts().create(customer.keycloakId(), "audit-replay", f.request());

        assertEquals(first.checkoutId(), second.checkoutId());
        assertEquals(before, AuditLogs.total(jdbc));
    }

    @Test
    void pixCreationLogsStatusAndProviderIdButNeverThePixCode() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-pix", f.request());
        var externalId = "pix_audit_" + UUID.randomUUID();
        pixCreated(f, externalId);

        f.pix().issue(draft);

        var paymentLogs = logs(draft.paymentId());
        assertEquals(2, paymentLogs.size());
        var update = paymentLogs.get(1);
        assertEquals("UPDATE", update.get("action").asString());
        assertEquals("PIX criado no provedor.", update.get("reason").asString());
        assertEquals(List.of("provider_external_id", "status"),
                update.get("changes").propertyNames().stream().sorted().toList());
        assertChange(update.get("changes"), "status", "CREATING", "PENDING");
        assertChange(update.get("changes"), "provider_external_id", null, externalId);
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM integration.outbox_event
                WHERE event_type = 'AUDIT_LOG_REGISTER'
                  AND (payload::text LIKE '%PIX-SECRET-CODE%' OR payload::text LIKE '%BASE64-SECRET%')
                """, Integer.class));
    }

    @Test
    void confirmedPaymentLogsPaymentAndOrderOnceAndTheSystemIsTheActor() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-paid", f.request());
        var externalId = "pix_paid_" + UUID.randomUUID();
        pixCreated(f, externalId);
        f.pix().issue(draft);
        when(f.gateway().get(externalId))
                .thenReturn(new PaymentGateway.Observation(externalId, "PAID", now.plusSeconds(900)));
        SecurityContextHolder.clearContext(); // webhook, job e fila nao tem usuario

        var settlement = settlement(f, 20);
        assertEquals(PaymentStatus.PAID, settlement.reconcile(draft.paymentId()));
        assertEquals(PaymentStatus.PAID, settlement.reconcile(draft.paymentId()));

        var paymentLogs = logs(draft.paymentId());
        assertEquals(3, paymentLogs.size());
        var confirmed = paymentLogs.get(2);
        assertEquals("system", confirmed.get("actor").get("user_id").asString());
        assertEquals("Pagamento confirmado pelo provedor.", confirmed.get("reason").asString());
        assertEquals(List.of("paid_at", "status"),
                confirmed.get("changes").propertyNames().stream().sorted().toList());
        assertChange(confirmed.get("changes"), "status", "PENDING", "PAID");
        assertChange(confirmed.get("changes"), "paid_at", null, now.plusSeconds(20).toString());

        var orderLogs = logs(orderOf(draft.checkoutId()));
        assertEquals(2, orderLogs.size());
        var paid = orderLogs.get(1);
        assertEquals("UPDATE", paid.get("action").asString());
        assertEquals("system", paid.get("actor").get("user_id").asString());
        assertEquals("Pagamento confirmado pelo provedor.", paid.get("reason").asString());
        assertEquals(1, paid.get("changes").size());
        assertChange(paid.get("changes"), "status", "PENDING", "PAID");

        // A taxa real e registrada uma vez; repetir o mesmo valor nao gera log.
        settlement.recordTrustedFee(draft.paymentId(), 10_500, 100);
        settlement.recordTrustedFee(draft.paymentId(), 10_500, 100);
        paymentLogs = logs(draft.paymentId());
        assertEquals(4, paymentLogs.size());
        var fee = paymentLogs.get(3);
        assertEquals("Taxa real do pagamento registrada.", fee.get("reason").asString());
        assertEquals(1, fee.get("changes").size());
        assertChange(fee.get("changes"), "actual_fee", null, "100");
    }

    @Test
    void expiredPaymentCancelsTheOrderAndLogsBothOnce() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-expired", f.request());
        var externalId = "pix_expired_" + UUID.randomUUID();
        pixCreated(f, externalId);
        f.pix().issue(draft);
        when(f.gateway().get(externalId))
                .thenReturn(new PaymentGateway.Observation(externalId, "EXPIRED", now.plusSeconds(900)));
        SecurityContextHolder.clearContext();

        var settlement = settlement(f, 901);
        assertEquals(PaymentStatus.EXPIRED, settlement.reconcile(draft.paymentId()));
        assertEquals(PaymentStatus.EXPIRED, settlement.reconcile(draft.paymentId()));

        var paymentLogs = logs(draft.paymentId());
        assertEquals(3, paymentLogs.size());
        assertEquals("Pagamento expirado ou cancelado no provedor.", paymentLogs.get(2).get("reason").asString());
        assertChange(paymentLogs.get(2).get("changes"), "status", "PENDING", "EXPIRED");
        var orderLogs = logs(orderOf(draft.checkoutId()));
        assertEquals(2, orderLogs.size());
        assertEquals("Pagamento expirado ou cancelado no provedor.", orderLogs.get(1).get("reason").asString());
        assertChange(orderLogs.get(1).get("changes"), "status", "PENDING", "CANCELLED");
    }

    @Test
    void rejectedPixLogsTheFailedPaymentAndTheCancelledOrder() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-rejected", f.request());
        when(f.gateway().create(any())).thenThrow(new PaymentGatewayException(PaymentGatewayException.Outcome.REJECTED));

        f.pix().issue(draft);

        var paymentLogs = logs(draft.paymentId());
        assertEquals(2, paymentLogs.size());
        assertEquals("Criação do PIX recusada pelo provedor.", paymentLogs.get(1).get("reason").asString());
        assertChange(paymentLogs.get(1).get("changes"), "status", "CREATING", "FAILED");
        var orderLogs = logs(orderOf(draft.checkoutId()));
        assertEquals(2, orderLogs.size());
        assertEquals("Criação do PIX recusada pelo provedor.", orderLogs.get(1).get("reason").asString());
        assertChange(orderLogs.get(1).get("changes"), "status", "PENDING", "CANCELLED");
    }

    @Test
    void unknownPixCreationLogsThePaymentButKeepsTheOrderUntouched() {
        var f = fixture();
        var draft = f.drafts().create(customer.keycloakId(), "audit-unknown", f.request());
        when(f.gateway().create(any())).thenThrow(new PaymentGatewayException(PaymentGatewayException.Outcome.UNKNOWN));

        f.pix().issue(draft);

        var paymentLogs = logs(draft.paymentId());
        assertEquals(2, paymentLogs.size());
        assertChange(paymentLogs.get(1).get("changes"), "status", "CREATING", "CREATION_UNKNOWN");
        assertEquals(1, logs(orderOf(draft.checkoutId())).size());
    }

    @Test
    void failureWhileCreatingTheCheckoutRollsBackTheLogs() {
        var failingStock = mock(StockReservations.class);
        doThrow(new IllegalStateException("Product unavailable")).when(failingStock).reserve(any(), any());
        var f = fixture(new TestProductsAdapter(), failingStock);
        long before = AuditLogs.total(jdbc);

        assertThrows(IllegalStateException.class, () -> f.drafts().create(customer.keycloakId(), "audit-fail", f.request()));

        assertEquals(before, AuditLogs.total(jdbc));
        assertEquals(0, jdbc.queryForObject("select count(*) from orders.checkouts where customer_id=?",
                Integer.class, customer.keycloakId()));
    }
}
