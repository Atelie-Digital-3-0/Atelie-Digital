package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.dtos.CheckoutRequest.Item;
import br.com.ateliedigital.orders.dtos.CheckoutRequest.ShippingSelection;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CheckoutRequestTest {
    private final UUID address = UUID.randomUUID(), product = UUID.randomUUID(), sku = UUID.randomUUID();
    private final ShippingSelection shipping = new ShippingSelection(UUID.randomUUID(), UUID.randomUUID(), "1");
    private CheckoutRequest request(Item... items) { return new CheckoutRequest(address, List.of(items), List.of(shipping)); }

    @Test void normalizesDuplicatesAndOrderForStableHash() {
        var first = request(new Item(product, null, 1), new Item(product, sku, 2), new Item(product, null, 2));
        var second = request(new Item(product, sku, 2), new Item(product, null, 3));
        assertEquals(second.normalized(), first.normalized());
        assertEquals(second.requestHash(), first.requestHash());
        assertEquals(64, first.requestHash().length());
    }
    @Test void includesEveryBusinessFieldInHash() {
        var original = request(new Item(product, sku, 1));
        assertNotEquals(original.requestHash(), request(new Item(product, sku, 2)).requestHash());
        assertNotEquals(original.requestHash(), request(new Item(product, null, 1)).requestHash());
        assertNotEquals(original.requestHash(), new CheckoutRequest(UUID.randomUUID(), original.items(), original.shippingSelections()).requestHash());
        assertNotEquals(original.requestHash(), new CheckoutRequest(address, original.items(), List.of(
                new ShippingSelection(shipping.storeId(), UUID.randomUUID(), "1"))).requestHash());
        assertNotEquals(original.requestHash(), new CheckoutRequest(address, original.items(), List.of(
                new ShippingSelection(shipping.storeId(), shipping.quoteId(), "2"))).requestHash());
    }
    @Test void rejectsInvalidInputAndDuplicateShippingSelections() {
        assertThrows(IllegalArgumentException.class, () -> request().normalized());
        assertThrows(IllegalArgumentException.class, () -> request(new Item(product, null, 0)).normalized());
        assertThrows(IllegalArgumentException.class, () -> request(new Item(null, null, 1)).normalized());
        assertThrows(IllegalArgumentException.class, () -> new CheckoutRequest(address,
                List.of(new Item(product, null, 1)), List.of(shipping, shipping)).normalized());
        assertThrows(ArithmeticException.class, () -> request(new Item(product, null, Integer.MAX_VALUE),
                new Item(product, null, 1)).normalized());
    }
    @Test void requiresOneShippingServiceAcrossAllStores() {
        var secondStore = UUID.randomUUID();
        var matching = new ShippingSelection(secondStore, UUID.randomUUID(), shipping.serviceId());
        var mixed = new ShippingSelection(secondStore, UUID.randomUUID(), "different-service");
        var item = new Item(product, null, 1);
        assertEquals(2, new CheckoutRequest(address, List.of(item), List.of(shipping, matching))
                .normalized().shippingSelections().size());
        assertThrows(IllegalArgumentException.class, () -> new CheckoutRequest(address,
                List.of(item), List.of(shipping, mixed)).normalized());
    }
    @Test void compositionHashBindsAddressAndItemsWithoutDependingOnQuoteSelection() {
        var original = request(new Item(product, null, 1), new Item(product, sku, 2));
        var reordered = request(new Item(product, sku, 2), new Item(product, null, 1));
        var differentQuote = new CheckoutRequest(address, original.items(), List.of(
                new ShippingSelection(shipping.storeId(), UUID.randomUUID(), "2")));
        assertEquals(original.compositionHash(), reordered.compositionHash());
        assertEquals(original.compositionHash(), differentQuote.compositionHash());
        assertNotEquals(original.compositionHash(), request(new Item(product, null, 2),
                new Item(product, sku, 2)).compositionHash());
        assertNotEquals(original.compositionHash(), new CheckoutRequest(UUID.randomUUID(),
                original.items(), original.shippingSelections()).compositionHash());
        assertEquals(original.compositionHash(), new CheckoutRequest(address, original.items(), List.of()).compositionHash());
    }
}
