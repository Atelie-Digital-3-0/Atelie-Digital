package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.products.InMemoryProductsAdapter;
import br.com.ateliedigital.orders.products.StockReservations.ReservationRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryProductsAdapterTest {
    @Test void catalogExposesTwoStoresAndSkuLogistics() {
        var products = new InMemoryProductsAdapter();
        var first = products.find(InMemoryProductsAdapter.PRODUCT_A, null);
        var second = products.find(InMemoryProductsAdapter.PRODUCT_B, InMemoryProductsAdapter.SKU_B);
        assertNotEquals(first.storeId(), second.storeId());
        assertTrue(first.active());
        assertEquals(InMemoryProductsAdapter.SKU_B, second.skuId());
        assertTrue(second.priceInCents() > 0);
        assertTrue(second.weightGrams() > 0);
        assertThrows(IllegalArgumentException.class,
                () -> products.find(InMemoryProductsAdapter.PRODUCT_B, UUID.randomUUID()));
    }

    @Test void multiItemReservationIsAtomicAndReleaseIsIdempotent() {
        var products = new InMemoryProductsAdapter();
        var checkout = UUID.randomUUID();
        int available = products.find(InMemoryProductsAdapter.PRODUCT_A, null).available();
        assertThrows(IllegalStateException.class, () -> products.reserve(checkout, List.of(
                new ReservationRequest(InMemoryProductsAdapter.PRODUCT_A, null, 1),
                new ReservationRequest(InMemoryProductsAdapter.PRODUCT_B, InMemoryProductsAdapter.SKU_B, 999))));
        assertEquals(available, products.find(InMemoryProductsAdapter.PRODUCT_A, null).available());
        products.reserve(checkout, List.of(new ReservationRequest(InMemoryProductsAdapter.PRODUCT_A, null, 1)));
        assertEquals(available - 1, products.find(InMemoryProductsAdapter.PRODUCT_A, null).available());
        products.release(checkout);
        products.release(checkout);
        assertEquals(available, products.find(InMemoryProductsAdapter.PRODUCT_A, null).available());
        assertThrows(IllegalStateException.class, () -> products.confirm(checkout));
    }

    @Test void concurrentReservationsCannotSellTheLastUnitTwice() throws Exception {
        var products = new InMemoryProductsAdapter();
        int available = products.find(InMemoryProductsAdapter.PRODUCT_A, null).available();
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var tasks = List.of(UUID.randomUUID(), UUID.randomUUID()).stream().map(id -> executor.submit(() -> {
                start.await();
                try {
                    products.reserve(id, List.of(new ReservationRequest(InMemoryProductsAdapter.PRODUCT_A, null, available)));
                    successes.incrementAndGet();
                } catch (IllegalStateException expected) {
                }
                return null;
            })).toList();
            start.countDown();
            for (var task : tasks) task.get(5, TimeUnit.SECONDS);
        }
        assertEquals(1, successes.get());
        assertEquals(0, products.find(InMemoryProductsAdapter.PRODUCT_A, null).available());
    }

    @Test void inactiveProductIsVisibleButCannotBeReserved() {
        var products = new InMemoryProductsAdapter();
        var inactive = products.find(InMemoryProductsAdapter.PRODUCT_INACTIVE, null);
        assertFalse(inactive.active());
        assertThrows(IllegalStateException.class, () -> products.reserve(UUID.randomUUID(), List.of(
                new ReservationRequest(InMemoryProductsAdapter.PRODUCT_INACTIVE, null, 1))));
    }
}
