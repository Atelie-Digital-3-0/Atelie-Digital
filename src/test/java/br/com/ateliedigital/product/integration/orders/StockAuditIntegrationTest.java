package br.com.ateliedigital.product.integration.orders;

import br.com.ateliedigital.product.api.StockReservations.ReservationRequest;
import br.com.ateliedigital.support.AuditLogs;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Auditoria da baixa e da devolução de estoque nas vendas, contra um Postgres real. */
class StockAuditIntegrationTest extends PostgresIntegrationTest {
    @Autowired ProductOrdersAdapter adapter;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionTemplate transaction;

    private TestUser customer;

    @BeforeEach
    void authenticateCustomer() {
        customer = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(customer.token());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void reserveLogsTheStockChangeWithTheContract() {
        var item = product(3);
        var checkout = UUID.randomUUID();

        adapter.reserve(checkout, List.of(new ReservationRequest(item.productId(), item.variationId(), 2)));

        var logs = logs(item.variationId());
        assertEquals(1, logs.size());
        var log = logs.get(0);
        assertEquals("Core", log.get("microservice").asString());
        assertEquals("UPDATE", log.get("action").asString());
        assertEquals("product_variations", log.get("resource").asString());
        assertEquals(item.variationId().toString(), log.get("resource_id").asString());
        assertEquals(customer.keycloakId().toString(), log.get("actor").get("user_id").asString());
        assertEquals("Reserva de estoque do checkout " + checkout + ".", log.get("reason").asString());
        assertEquals(1, log.get("changes").size());
        assertChange(log.get("changes"), "3", "1");
    }

    @Test
    void releaseLogsTheReturnAndTheSystemIsTheActorWithoutUser() {
        var item = product(3);
        var checkout = UUID.randomUUID();
        adapter.reserve(checkout, List.of(new ReservationRequest(item.productId(), item.variationId(), 2)));
        SecurityContextHolder.clearContext(); // a conciliacao roda sem usuario

        adapter.release(checkout);

        var logs = logs(item.variationId());
        assertEquals(2, logs.size());
        var log = logs.get(1);
        assertEquals("system", log.get("actor").get("user_id").asString());
        assertEquals("Devolução de estoque do checkout " + checkout + ".", log.get("reason").asString());
        assertChange(log.get("changes"), "1", "3");
        assertEquals(3, stockOf(item.variationId()));
    }

    @Test
    void repeatedReserveReleaseAndConfirmDoNotLogAgain() {
        var item = product(5);
        var checkout = UUID.randomUUID();
        var request = List.of(new ReservationRequest(item.productId(), item.variationId(), 2));

        adapter.reserve(checkout, request);
        adapter.reserve(checkout, request);
        adapter.confirm(checkout);
        adapter.confirm(checkout);
        assertEquals(1, logs(item.variationId()).size());

        var other = product(5);
        var otherCheckout = UUID.randomUUID();
        adapter.reserve(otherCheckout, List.of(new ReservationRequest(other.productId(), other.variationId(), 1)));
        adapter.release(otherCheckout);
        adapter.release(otherCheckout);
        assertEquals(2, logs(other.variationId()).size());
    }

    @Test
    void oneLogPerVariationInTheSameReservation() {
        var first = product(4);
        var second = product(6);

        adapter.reserve(UUID.randomUUID(), List.of(
                new ReservationRequest(first.productId(), first.variationId(), 1),
                new ReservationRequest(second.productId(), second.variationId(), 5)));

        assertChange(logs(first.variationId()).get(0).get("changes"), "4", "3");
        assertChange(logs(second.variationId()).get(0).get("changes"), "6", "1");
        assertEquals(1, logs(first.variationId()).size());
        assertEquals(1, logs(second.variationId()).size());
    }

    @Test
    void unavailableStockLeavesNoLog() {
        var item = product(1);

        assertThrows(IllegalStateException.class, () -> adapter.reserve(UUID.randomUUID(),
                List.of(new ReservationRequest(item.productId(), item.variationId(), 2))));

        assertEquals(0, logs(item.variationId()).size());
        assertEquals(1, stockOf(item.variationId()));
    }

    @Test
    void rollbackLeavesNoLogAndKeepsTheStock() {
        var item = product(3);

        transaction.executeWithoutResult(status -> {
            adapter.reserve(UUID.randomUUID(),
                    List.of(new ReservationRequest(item.productId(), item.variationId(), 2)));
            status.setRollbackOnly();
        });

        assertEquals(0, logs(item.variationId()).size());
        assertEquals(3, stockOf(item.variationId()));
    }

    private List<JsonNode> logs(UUID variationId) {
        return AuditLogs.of(jdbc, objectMapper, variationId);
    }

    private int stockOf(UUID variationId) {
        return jdbc.queryForObject("select stock from product.product_variations where id=?", Integer.class, variationId);
    }

    private static void assertChange(JsonNode changes, String oldValue, String newValue) {
        assertEquals(oldValue, changes.get("stock").get("old_value").asString(), "stock");
        assertEquals(newValue, changes.get("stock").get("new_value").asString(), "stock");
    }

    private Item product(int stock) {
        var category = UUID.randomUUID();
        var address = UUID.randomUUID();
        var store = UUID.randomUUID();
        var product = UUID.randomUUID();
        var variation = UUID.randomUUID();
        jdbc.update("insert into store.categories (id, name) values (?, ?)", category, "cat-" + category);
        jdbc.update("""
                insert into store.store_addresses
                    (id, street, address_number, neighborhood, city, state, zip_code)
                values (?, 'Rua', '1', 'Centro', 'Fortaleza', 'CE', '60000-000')
                """, address);
        jdbc.update("""
                insert into store.stores (id, artisan_id, category_id, address_id, name, phone, email)
                values (?, ?, ?, ?, ?, '+5585999999999', 'store@example.com')
                """, store, UUID.randomUUID().toString(), category, address, "store-" + store);
        jdbc.update("insert into product.products (id, store_id, name, is_deleted) values (?, ?, 'Produto real', false)",
                product, store);
        jdbc.update("""
                insert into product.product_variations
                    (id, product_id, price, weight, length, width, height, stock, is_primary, is_deleted)
                values (?, ?, 123.45, 1.250, 30.0, 20.0, 25.5, ?, true, false)
                """, variation, product, stock);
        return new Item(product, variation);
    }

    private record Item(UUID productId, UUID variationId) {}
}
