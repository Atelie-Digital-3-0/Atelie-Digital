package br.com.ateliedigital.product.integration.orders;

import br.com.ateliedigital.product.api.ProductCatalog;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.api.ProductSnapshot;
import br.com.ateliedigital.product.api.StockReservations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bridges Orders to the Product-owned catalog and stock. */
@Component
public class ProductOrdersAdapter implements ProductCatalog, StockReservations {
    private static final String SNAPSHOT_SQL = """
            select p.id product_id, p.store_id, p.name, p.is_deleted product_deleted,
                   v.id variation_id, v.price, v.stock, v.weight, v.height, v.width, v.length,
                   v.is_deleted variation_deleted
              from product.products p
              join product.product_variations v on v.product_id = p.id
             where p.id = ?
               and ((cast(? as uuid) is null and v.is_primary = true) or v.id = ?)
             order by v.is_deleted asc
             limit 1
            """;

    private final JdbcTemplate jdbc;
    private final ProductAuditTrail auditTrail;

    public ProductOrdersAdapter(JdbcTemplate jdbc, ProductAuditTrail auditTrail) {
        this.jdbc = jdbc;
        this.auditTrail = auditTrail;
    }

    @Override
    @Transactional(readOnly = true)
    public ProductSnapshot find(UUID productId, UUID skuId) {
        if (productId == null) throw new IllegalArgumentException("Product is required");
        var snapshots = jdbc.query(SNAPSHOT_SQL, (rs, row) -> new ProductSnapshot(
                rs.getObject("product_id", UUID.class),
                rs.getObject("variation_id", UUID.class),
                rs.getObject("store_id", UUID.class),
                rs.getString("name"),
                !rs.getBoolean("product_deleted") && !rs.getBoolean("variation_deleted"),
                cents(rs.getBigDecimal("price")),
                rs.getInt("stock"),
                scaledInt(rs.getBigDecimal("weight"), 1_000),
                scaledInt(rs.getBigDecimal("height"), 10),
                scaledInt(rs.getBigDecimal("width"), 10),
                scaledInt(rs.getBigDecimal("length"), 10)), productId, skuId, skuId);
        if (snapshots.isEmpty()) throw new IllegalArgumentException("Unknown product or variation");
        return snapshots.getFirst();
    }

    @Override
    @Transactional
    public void reserve(UUID checkoutId, List<ReservationRequest> items) {
        var requested = normalize(checkoutId, items);
        var state = reservationState(checkoutId, true);
        if (state != null) {
            if ("RESERVED".equals(state) && reservationItems(checkoutId).equals(requested)) return;
            throw new IllegalStateException("Reservation already finalized or differs");
        }

        var locked = new ArrayList<LockedVariation>();
        for (var entry : requested.entrySet()) {
            var key = entry.getKey();
            var rows = jdbc.query("""
                    select v.id, v.stock, p.is_deleted product_deleted, v.is_deleted variation_deleted
                      from product.product_variations v
                      join product.products p on p.id = v.product_id
                     where p.id = ? and v.id = ?
                     for update of v
                    """, (rs, row) -> new LockedVariation(rs.getObject("id", UUID.class),
                    rs.getInt("stock"), rs.getBoolean("product_deleted") || rs.getBoolean("variation_deleted")),
                    key.productId(), key.variationId());
            if (rows.isEmpty() || rows.getFirst().deleted() || rows.getFirst().stock() < entry.getValue()) {
                throw new IllegalStateException("Product unavailable");
            }
            locked.add(rows.getFirst());
        }

        jdbc.update("insert into product.stock_reservations (checkout_id, status) values (?, 'RESERVED')", checkoutId);
        int index = 0;
        for (var entry : requested.entrySet()) {
            var variation = locked.get(index++);
            jdbc.update("update product.product_variations set stock = stock - ?, updated_at = current_timestamp where id = ?",
                    entry.getValue(), variation.id());
            auditTrail.stockChanged(variation.id(), variation.stock(), variation.stock() - entry.getValue(),
                    "Reserva de estoque do checkout " + checkoutId + ".");
            jdbc.update("""
                    insert into product.stock_reservation_items (checkout_id, product_id, variation_id, quantity)
                    values (?, ?, ?, ?)
                    """, checkoutId, entry.getKey().productId(), entry.getKey().variationId(), entry.getValue());
        }
    }

    @Override
    @Transactional
    public void confirm(UUID checkoutId) {
        var state = reservationState(checkoutId, true);
        if (state == null || "RELEASED".equals(state)) {
            throw new IllegalStateException("Reservation missing or released");
        }
        if ("RESERVED".equals(state)) {
            jdbc.update("update product.stock_reservations set status = 'CONFIRMED', updated_at = current_timestamp where checkout_id = ?",
                    checkoutId);
        }
    }

    @Override
    @Transactional
    public void release(UUID checkoutId) {
        if (checkoutId == null) throw new IllegalArgumentException("Checkout is required");
        var state = reservationState(checkoutId, true);
        if (state == null || "RELEASED".equals(state)) return;
        if ("CONFIRMED".equals(state)) throw new IllegalStateException("Confirmed stock cannot be released");
        for (var entry : reservationItems(checkoutId).entrySet()) {
            var variationId = entry.getKey().variationId();
            var returned = jdbc.query("update product.product_variations set stock = stock + ?,"
                            + " updated_at = current_timestamp where id = ? returning stock",
                    (rs, row) -> rs.getInt(1), entry.getValue(), variationId);
            for (var newStock : returned) {
                auditTrail.stockChanged(variationId, newStock - entry.getValue(), newStock,
                        "Devolução de estoque do checkout " + checkoutId + ".");
            }
        }
        jdbc.update("update product.stock_reservations set status = 'RELEASED', updated_at = current_timestamp where checkout_id = ?",
                checkoutId);
    }

    private Map<Key, Integer> normalize(UUID checkoutId, List<ReservationRequest> items) {
        if (checkoutId == null || items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Invalid reservation");
        }
        if (items.stream().anyMatch(item -> item == null || item.productId() == null
                || item.variationId() == null || item.quantity() <= 0)) {
            throw new IllegalArgumentException("Invalid reservation item");
        }
        var aggregated = new LinkedHashMap<Key, Integer>();
        items.stream().sorted(Comparator
                        .comparing(ReservationRequest::productId, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ReservationRequest::variationId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(item -> {
                    aggregated.merge(new Key(item.productId(), item.variationId()), item.quantity(), Math::addExact);
                });
        return Map.copyOf(aggregated);
    }

    private String reservationState(UUID checkoutId, boolean lock) {
        if (checkoutId == null) throw new IllegalArgumentException("Checkout is required");
        var rows = jdbc.query("select status from product.stock_reservations where checkout_id = ?" +
                        (lock ? " for update" : ""), (rs, row) -> rs.getString(1), checkoutId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Map<Key, Integer> reservationItems(UUID checkoutId) {
        var result = new LinkedHashMap<Key, Integer>();
        var rows = jdbc.query("""
                select product_id, variation_id, quantity
                  from product.stock_reservation_items
                 where checkout_id = ?
                 order by product_id, variation_id
                """, (rs, row) -> Map.entry(new Key(rs.getObject("product_id", UUID.class),
                rs.getObject("variation_id", UUID.class)), rs.getInt("quantity")), checkoutId);
        rows.forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return Map.copyOf(result);
    }

    private static long cents(BigDecimal value) {
        if (value == null) return 0;
        return value.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
    }

    private static int scaledInt(BigDecimal value, int factor) {
        if (value == null) return 0;
        return value.multiply(BigDecimal.valueOf(factor)).setScale(0, RoundingMode.HALF_UP).intValueExact();
    }

    private record Key(UUID productId, UUID variationId) {}
    private record LockedVariation(UUID id, int stock, boolean deleted) {}
}
