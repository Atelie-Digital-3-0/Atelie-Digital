package br.com.ateliedigital.product.testsupport;

import br.com.ateliedigital.product.api.ProductCatalog;
import br.com.ateliedigital.product.api.ProductSnapshot;
import br.com.ateliedigital.product.api.StockReservations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Deterministic test fixture. Production uses ProductOrdersAdapter. */
public class TestProductsAdapter implements ProductCatalog, StockReservations {
    public static final UUID PRODUCT_A = UUID.fromString("00000000-0000-0000-0000-000000000101");
    public static final UUID PRODUCT_B = UUID.fromString("00000000-0000-0000-0000-000000000102");
    public static final UUID PRODUCT_INACTIVE = UUID.fromString("00000000-0000-0000-0000-000000000103");
    public static final UUID SKU_A = UUID.fromString("00000000-0000-0000-0000-000000000200");
    public static final UUID SKU_B = UUID.fromString("00000000-0000-0000-0000-000000000201");
    public static final UUID SKU_INACTIVE = UUID.fromString("00000000-0000-0000-0000-000000000202");
    private static final UUID STORE_A = UUID.fromString("00000000-0000-0000-0000-000000000301");
    private static final UUID STORE_B = UUID.fromString("00000000-0000-0000-0000-000000000302");
    private final Map<Key, ProductSnapshot> catalog = new HashMap<>();
    private final Map<Key, Integer> available = new HashMap<>();
    private final Map<UUID, Reservation> reservations = new HashMap<>();

    private record Key(UUID productId, UUID skuId) {}
    private enum State { RESERVED, CONFIRMED, RELEASED }
    private record Reservation(Map<Key, Integer> items, State state) {}

    public TestProductsAdapter() {
        add(new ProductSnapshot(PRODUCT_A, SKU_A, STORE_A, "Produto A", true,
                10_000, 5, 500, 100, 100, 100), true);
        add(new ProductSnapshot(PRODUCT_B, SKU_B, STORE_B, "Produto B", true,
                20_000, 2, 750, 120, 100, 150), false);
        add(new ProductSnapshot(PRODUCT_INACTIVE, SKU_INACTIVE, STORE_A, "Produto inativo", false,
                5_000, 1, 300, 80, 80, 80), true);
    }

    private void add(ProductSnapshot snapshot, boolean primary) {
        var key = new Key(snapshot.productId(), snapshot.skuId());
        catalog.put(key, snapshot);
        if (primary) catalog.put(new Key(snapshot.productId(), null), snapshot);
        available.put(key, snapshot.available());
    }

    @Override public synchronized ProductSnapshot find(UUID productId, UUID skuId) {
        var key = new Key(productId, skuId);
        var snapshot = catalog.get(key);
        if (snapshot == null) throw new IllegalArgumentException("Unknown product or SKU");
        var stockKey = new Key(snapshot.productId(), snapshot.skuId());
        return new ProductSnapshot(snapshot.productId(), snapshot.skuId(), snapshot.storeId(),
                snapshot.name(), snapshot.active(), snapshot.priceInCents(), available.get(stockKey),
                snapshot.weightGrams(), snapshot.heightMm(), snapshot.widthMm(), snapshot.lengthMm());
    }

    @Override public synchronized void reserve(UUID checkoutId, List<ReservationRequest> items) {
        if (checkoutId == null || items == null || items.isEmpty()) throw new IllegalArgumentException("Invalid reservation");
        var quantities = new HashMap<Key, Integer>();
        for (var item : items) {
            if (item == null || item.quantity() <= 0) throw new IllegalArgumentException("Invalid quantity");
            quantities.merge(new Key(item.productId(), item.variationId()), item.quantity(), Math::addExact);
        }
        var previous = reservations.get(checkoutId);
        if (previous != null) {
            if (previous.state() == State.RESERVED && previous.items().equals(quantities)) return;
            throw new IllegalStateException("Reservation already finalized or differs");
        }
        for (var entry : quantities.entrySet()) {
            var product = catalog.get(entry.getKey());
            if (product == null || !product.active() || available.get(entry.getKey()) < entry.getValue()) {
                throw new IllegalStateException("Product unavailable");
            }
        }
        quantities.forEach((key, quantity) -> available.put(key, available.get(key) - quantity));
        reservations.put(checkoutId, new Reservation(Map.copyOf(quantities), State.RESERVED));
    }

    @Override public synchronized void confirm(UUID checkoutId) {
        var reservation = reservations.get(checkoutId);
        if (reservation == null || reservation.state() == State.RELEASED) throw new IllegalStateException("Reservation missing or released");
        reservations.put(checkoutId, new Reservation(reservation.items(), State.CONFIRMED));
    }

    @Override public synchronized void release(UUID checkoutId) {
        var reservation = reservations.get(checkoutId);
        if (reservation == null || reservation.state() == State.RELEASED) return;
        if (reservation.state() == State.CONFIRMED) throw new IllegalStateException("Confirmed stock cannot be released");
        reservation.items().forEach((key, quantity) -> available.put(key, Math.addExact(available.get(key), quantity)));
        reservations.put(checkoutId, new Reservation(reservation.items(), State.RELEASED));
    }
}
