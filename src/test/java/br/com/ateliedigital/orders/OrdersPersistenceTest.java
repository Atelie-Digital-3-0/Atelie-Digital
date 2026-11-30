package br.com.ateliedigital.orders;

import br.com.ateliedigital.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class OrdersPersistenceTest extends PostgresIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private UUID checkout(UUID customer, String key) {
        assertNotNull(jdbc.queryForObject("select to_regclass('orders.checkouts')::text", String.class), "Checkout migration must exist");
        UUID id = UUID.randomUUID();
        jdbc.update("insert into orders.checkouts(id,customer_id,idempotency_key,request_hash,status,created_at,updated_at,products_amount,shipping_amount,total_amount,commission_amount) values (?,?,?,'hash','CREATING',now(),now(),10000,1000,11000,500)", id, customer, key);
        return id;
    }
    private UUID payment(UUID checkout, int attempt, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into orders.payments(id,checkout_id,attempt_number,correlation_id,status,amount,expected_fee,created_at,updated_at) values (?,?,?,?,?,11000,80,now(),now())", id, checkout, attempt, UUID.randomUUID(), status);
        return id;
    }
    @Test void idempotencyIsScopedToCustomerAndProtectedByDatabase() {
        UUID customer = UUID.randomUUID();
        checkout(customer, "same");
        assertThrows(DataIntegrityViolationException.class, () -> checkout(customer, "same"));
        assertNotNull(checkout(UUID.randomUUID(), "same"));
    }
    @Test void onlyOneLiquidatableAttemptAndFinancialHistoryCannotBeDeleted() {
        UUID checkout = checkout(UUID.randomUUID(), "history");
        UUID first = payment(checkout, 1, "CREATING");
        assertThrows(DataIntegrityViolationException.class, () -> payment(checkout, 2, "PENDING"));
        jdbc.update("update orders.payments set status='CREATION_UNKNOWN' where id=?", first);
        assertThrows(DataIntegrityViolationException.class, () -> payment(checkout, 2, "CREATING"));
        jdbc.update("update orders.payments set status='FAILED' where id=?", first);
        assertNotNull(payment(checkout, 2, "PENDING"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("delete from orders.checkouts where id=?", checkout));
        assertEquals(2, jdbc.queryForObject("select count(*) from orders.payments where checkout_id=?", Integer.class, checkout));
    }
    @Test void financialConstraintsAndTransactionRollbackAreReal() {
        UUID id = checkout(UUID.randomUUID(), "rollback");
        assertThrows(DataIntegrityViolationException.class, () -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            payment(id, 1, "CREATING");
            jdbc.update("update orders.checkouts set total_amount=-1 where id=?", id);
        }));
        assertEquals(0, jdbc.queryForObject("select count(*) from orders.payments where checkout_id=?", Integer.class, id));
        assertEquals(11000L, jdbc.queryForObject("select total_amount from orders.checkouts where id=?", Long.class, id));
    }
}
