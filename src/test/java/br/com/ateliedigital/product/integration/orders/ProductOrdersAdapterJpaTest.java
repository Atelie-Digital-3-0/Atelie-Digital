package br.com.ateliedigital.product.integration.orders;

import br.com.ateliedigital.product.api.StockReservations.ReservationRequest;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductOrdersAdapterJpaTest extends PostgresIntegrationTest {
    @Autowired ProductOrdersAdapter adapter;
    @Autowired JdbcTemplate jdbc;

    @Test
    void exposesRealPrimaryVariationAndPersistsReservationLifecycle() {
        var fixture = product(3, false);
        var snapshot = adapter.find(fixture.productId(), null);

        assertEquals(fixture.variationId(), snapshot.skuId());
        assertEquals(fixture.storeId(), snapshot.storeId());
        assertEquals(12_345, snapshot.priceInCents());
        assertEquals(1_250, snapshot.weightGrams());
        assertEquals(255, snapshot.heightMm());

        var checkout = UUID.randomUUID();
        var request = List.of(new ReservationRequest(fixture.productId(), fixture.variationId(), 2));
        adapter.reserve(checkout, request);
        adapter.reserve(checkout, request);
        assertEquals(1, adapter.find(fixture.productId(), fixture.variationId()).available());

        adapter.release(checkout);
        adapter.release(checkout);
        assertEquals(3, adapter.find(fixture.productId(), fixture.variationId()).available());
        assertThrows(IllegalStateException.class, () -> adapter.confirm(checkout));
    }

    @Test
    void confirmationConsumesStockAndDeletedProductCannotBeReserved() {
        var active = product(1, false);
        var checkout = UUID.randomUUID();
        adapter.reserve(checkout, List.of(new ReservationRequest(active.productId(), active.variationId(), 1)));
        adapter.confirm(checkout);
        adapter.confirm(checkout);
        assertEquals(0, adapter.find(active.productId(), active.variationId()).available());
        assertThrows(IllegalStateException.class, () -> adapter.release(checkout));

        var deleted = product(2, true);
        assertTrue(!adapter.find(deleted.productId(), deleted.variationId()).active());
        assertThrows(IllegalStateException.class, () -> adapter.reserve(UUID.randomUUID(), List.of(
                new ReservationRequest(deleted.productId(), deleted.variationId(), 1))));
    }

    @Test
    void concurrentReservationsCannotConsumeTheLastUnitTwice() throws Exception {
        var fixture = product(1, false);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var tasks = List.of(UUID.randomUUID(), UUID.randomUUID()).stream().map(checkout -> pool.submit(() -> {
                start.await();
                try {
                    adapter.reserve(checkout, List.of(
                            new ReservationRequest(fixture.productId(), fixture.variationId(), 1)));
                    successes.incrementAndGet();
                } catch (IllegalStateException expected) {
                    // The second transaction observes the stock after the first lock is released.
                }
                return null;
            })).toList();
            start.countDown();
            for (var task : tasks) task.get(5, TimeUnit.SECONDS);
        }
        assertEquals(1, successes.get());
        assertEquals(0, adapter.find(fixture.productId(), fixture.variationId()).available());
    }

    private Fixture product(int stock, boolean deleted) {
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
        jdbc.update("""
                insert into product.products (id, store_id, name, is_deleted)
                values (?, ?, 'Produto real', ?)
                """, product, store, deleted);
        jdbc.update("""
                insert into product.product_variations
                    (id, product_id, price, weight, length, width, height, stock, is_primary, is_deleted)
                values (?, ?, 123.45, 1.250, 30.0, 20.0, 25.5, ?, true, false)
                """, variation, product, stock);
        return new Fixture(store, product, variation);
    }

    private record Fixture(UUID storeId, UUID productId, UUID variationId) {}
}
