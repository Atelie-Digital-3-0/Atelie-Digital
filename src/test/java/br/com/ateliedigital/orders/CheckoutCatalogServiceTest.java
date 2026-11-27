package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.products.InMemoryProductsAdapter;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CheckoutCatalogServiceTest {
    private final CheckoutCatalogServiceImpl service = new CheckoutCatalogServiceImpl(new InMemoryProductsAdapter());

    @Test void groupsTwoStoresUsingCurrentCatalogPrices() {
        var groups = service.resolve(List.of(
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_A, null, 2),
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_B, InMemoryProductsAdapter.SKU_B, 1)));
        assertEquals(2, groups.size());
        assertEquals(40_000, groups.values().stream().flatMap(List::stream)
                .mapToLong(line -> line.subtotalInCents()).sum());
        assertTrue(groups.values().stream().flatMap(List::stream)
                .allMatch(line -> line.product().weightGrams() > 0));
    }

    @Test void rejectsInactiveSkuMismatchAndInsufficientStock() {
        assertThrows(IllegalStateException.class, () -> service.resolve(List.of(
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_INACTIVE, null, 1))));
        assertThrows(IllegalArgumentException.class, () -> service.resolve(List.of(
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_B, UUID.randomUUID(), 1))));
        assertThrows(IllegalStateException.class, () -> service.resolve(List.of(
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_A, null, 6))));
    }

    @Test void rejectsEmptyAndInvalidQuantities() {
        assertThrows(IllegalArgumentException.class, () -> service.resolve(List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.resolve(List.of(
                new CheckoutRequest.Item(InMemoryProductsAdapter.PRODUCT_A, null, 0))));
    }
}
