package br.com.ateliedigital.product.unit.orders;

import br.com.ateliedigital.product.api.ProductSnapshot;
import br.com.ateliedigital.product.api.StockReservations.ReservationRequest;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.integration.orders.ProductOrdersAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Logica pura do adaptador de estoque/catalogo usado pelo modulo orders, sem banco: um {@link JdbcTemplate}
 * roteirizado devolve as linhas de cada consulta e registra os comandos executados. O comportamento com
 * Postgres real (locks, SQL) continua coberto por {@code ProductOrdersAdapterJpaTest} e
 * {@code StockAuditIntegrationTest}.
 */
class ProductOrdersAdapterTest {

    private static final UUID PRODUCT_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID PRODUCT_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID VARIATION_1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID VARIATION_2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID STORE = UUID.fromString("00000000-0000-0000-0000-0000000000ff");
    private static final UUID CHECKOUT = UUID.fromString("00000000-0000-0000-0000-0000000000c0");

    private final ScriptedJdbc jdbc = new ScriptedJdbc();
    private final ProductAuditTrail auditTrail = mock(ProductAuditTrail.class);
    private final ProductOrdersAdapter adapter = new ProductOrdersAdapter(jdbc, auditTrail);

    // ------------------------------------------------------------------ find

    @Nested
    @DisplayName("find (snapshot do produto)")
    class Find {

        private Map<String, Object> snapshotRow(boolean productDeleted, boolean variationDeleted) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("product_id", PRODUCT_A);
            row.put("variation_id", VARIATION_1);
            row.put("store_id", STORE);
            row.put("name", "Vaso");
            row.put("product_deleted", productDeleted);
            row.put("variation_deleted", variationDeleted);
            row.put("price", new BigDecimal("49.90"));
            row.put("stock", 7);
            row.put("weight", new BigDecimal("0.3505"));
            row.put("height", new BigDecimal("10.05"));
            row.put("width", new BigDecimal("15.04"));
            row.put("length", new BigDecimal("20.0"));
            return row;
        }

        @Test
        @DisplayName("converte preco em centavos e medidas em gramas/milimetros (HALF_UP)")
        void convertsUnits() {
            jdbc.on("from product.products p", call -> List.of(snapshotRow(false, false)));

            ProductSnapshot snapshot = adapter.find(PRODUCT_A, VARIATION_1);

            assertThat(snapshot).isEqualTo(new ProductSnapshot(PRODUCT_A, VARIATION_1, STORE, "Vaso",
                    true, 4990L, 7, 351, 101, 150, 200));
            assertThat(jdbc.queries.getFirst().args()).containsExactly(PRODUCT_A, VARIATION_1, VARIATION_1);
        }

        @Test
        @DisplayName("produto ou variacao excluidos geram snapshot inativo")
        void deletedProductOrVariationIsInactive() {
            jdbc.on("from product.products p", call -> List.of(snapshotRow(true, false)));
            assertThat(adapter.find(PRODUCT_A, null).active()).isFalse();

            jdbc.on("from product.products p", call -> List.of(snapshotRow(false, true)));
            assertThat(adapter.find(PRODUCT_A, null).active()).isFalse();
        }

        @Test
        @DisplayName("valores nulos de preco e medidas viram zero")
        void nullMeasuresBecomeZero() {
            Map<String, Object> row = snapshotRow(false, false);
            row.put("price", null);
            row.put("weight", null);
            row.put("height", null);
            row.put("width", null);
            row.put("length", null);
            jdbc.on("from product.products p", call -> List.of(row));

            ProductSnapshot snapshot = adapter.find(PRODUCT_A, VARIATION_1);

            assertThat(snapshot.priceInCents()).isZero();
            assertThat(snapshot.weightGrams()).isZero();
            assertThat(snapshot.heightMm()).isZero();
            assertThat(snapshot.widthMm()).isZero();
            assertThat(snapshot.lengthMm()).isZero();
        }

        @Test
        @DisplayName("preco com mais de 2 casas decimais e rejeitado (sem arredondar dinheiro)")
        void priceWithFractionOfCentIsRejected() {
            Map<String, Object> row = snapshotRow(false, false);
            row.put("price", new BigDecimal("10.005"));
            jdbc.on("from product.products p", call -> List.of(row));

            assertThatThrownBy(() -> adapter.find(PRODUCT_A, VARIATION_1))
                    .isInstanceOf(ArithmeticException.class);
        }

        @Test
        @DisplayName("produto nulo e produto desconhecido sao rejeitados")
        void invalidProduct() {
            assertThatThrownBy(() -> adapter.find(null, VARIATION_1))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Product is required");
            assertThat(jdbc.queries).isEmpty();

            assertThatThrownBy(() -> adapter.find(PRODUCT_A, VARIATION_1))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Unknown product or variation");
        }
    }

    // ------------------------------------------------------------------ reserve

    @Nested
    @DisplayName("reserve")
    class Reserve {

        private void lockedStock(UUID variation, int stock, boolean productDeleted, boolean variationDeleted) {
            jdbc.on("for update of v", call -> call.args()[1].equals(variation)
                    ? List.of(Map.of("id", variation, "stock", stock,
                    "product_deleted", productDeleted, "variation_deleted", variationDeleted))
                    : List.of());
        }

        @Test
        @DisplayName("agrega itens repetidos, baixa o estoque, audita e grava a reserva")
        void reservesAggregatedItems() {
            jdbc.on("for update of v", call -> {
                UUID variation = (UUID) call.args()[1];
                int stock = variation.equals(VARIATION_1) ? 10 : 4;
                return List.of(Map.of("id", variation, "stock", stock,
                        "product_deleted", false, "variation_deleted", false));
            });

            adapter.reserve(CHECKOUT, List.of(
                    new ReservationRequest(PRODUCT_A, VARIATION_1, 2),
                    new ReservationRequest(PRODUCT_B, VARIATION_2, 4),
                    new ReservationRequest(PRODUCT_A, VARIATION_1, 3)));

            assertThat(jdbc.updatesContaining("insert into product.stock_reservations "))
                    .containsExactly(List.of(CHECKOUT));
            assertThat(jdbc.updatesContaining("set stock = stock - ?"))
                    .containsExactlyInAnyOrder(List.of(5, VARIATION_1), List.of(4, VARIATION_2));
            assertThat(jdbc.updatesContaining("insert into product.stock_reservation_items"))
                    .containsExactlyInAnyOrder(
                            List.of(CHECKOUT, PRODUCT_A, VARIATION_1, 5),
                            List.of(CHECKOUT, PRODUCT_B, VARIATION_2, 4));
            verify(auditTrail).stockChanged(VARIATION_1, 10, 5,
                    "Reserva de estoque do checkout " + CHECKOUT + ".");
            verify(auditTrail).stockChanged(VARIATION_2, 4, 0,
                    "Reserva de estoque do checkout " + CHECKOUT + ".");
        }

        @Test
        @DisplayName("estoque exatamente igual a quantidade e aceito (valor-limite)")
        void stockEqualToQuantityIsAccepted() {
            lockedStock(VARIATION_1, 3, false, false);

            adapter.reserve(CHECKOUT, List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 3)));

            assertThat(jdbc.updatesContaining("set stock = stock - ?")).containsExactly(List.of(3, VARIATION_1));
        }

        @Test
        @DisplayName("estoque uma unidade abaixo da quantidade e recusado sem gravar nada")
        void insufficientStockIsRejected() {
            lockedStock(VARIATION_1, 2, false, false);

            assertThatThrownBy(() -> adapter.reserve(CHECKOUT,
                    List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 3))))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Product unavailable");
            assertThat(jdbc.updates).isEmpty();
            verifyNoInteractions(auditTrail);
        }

        @Test
        @DisplayName("variacao inexistente, produto excluido ou variacao excluida: indisponivel")
        void unavailableVariations() {
            List<ReservationRequest> items = List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 1));

            jdbc.on("for update of v", call -> List.of());
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items)).hasMessage("Product unavailable");

            lockedStock(VARIATION_1, 10, true, false);
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items)).hasMessage("Product unavailable");

            lockedStock(VARIATION_1, 10, false, true);
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items)).hasMessage("Product unavailable");

            assertThat(jdbc.updates).isEmpty();
        }

        @Test
        @DisplayName("reserva repetida e identica e idempotente")
        void identicalRetryIsIdempotent() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RESERVED")));
            jdbc.on("from product.stock_reservation_items", call -> List.of(
                    Map.of("product_id", PRODUCT_A, "variation_id", VARIATION_1, "quantity", 2)));

            adapter.reserve(CHECKOUT, List.of(
                    new ReservationRequest(PRODUCT_A, VARIATION_1, 1),
                    new ReservationRequest(PRODUCT_A, VARIATION_1, 1)));

            assertThat(jdbc.updates).isEmpty();
            assertThat(jdbc.sqlContaining("for update of v")).isEmpty();
            assertThat(jdbc.sqlContaining("from product.stock_reservations where").getFirst())
                    .endsWith(" for update");
        }

        @Test
        @DisplayName("reserva existente com itens diferentes ou ja finalizada e recusada")
        void conflictingOrFinalizedReservation() {
            List<ReservationRequest> items = List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 3));
            jdbc.on("from product.stock_reservation_items", call -> List.of(
                    Map.of("product_id", PRODUCT_A, "variation_id", VARIATION_1, "quantity", 2)));

            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RESERVED")));
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Reservation already finalized or differs");

            jdbc.on("from product.stock_reservation_items", call -> List.of(
                    Map.of("product_id", PRODUCT_A, "variation_id", VARIATION_1, "quantity", 3)));
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "CONFIRMED")));
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items))
                    .hasMessage("Reservation already finalized or differs");

            assertThat(jdbc.updates).isEmpty();
        }

        @Test
        @DisplayName("checkout nulo, lista nula ou vazia: reserva invalida")
        void invalidReservation() {
            List<ReservationRequest> one = List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 1));

            assertThatThrownBy(() -> adapter.reserve(null, one)).hasMessage("Invalid reservation");
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, null)).hasMessage("Invalid reservation");
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, List.of())).hasMessage("Invalid reservation");
            assertThat(jdbc.queries).isEmpty();
        }

        @Test
        @DisplayName("item nulo, sem produto, sem variacao ou com quantidade <= 0: item invalido")
        void invalidItems() {
            List<List<ReservationRequest>> invalid = List.of(
                    Arrays.asList((ReservationRequest) null),
                    List.of(new ReservationRequest(null, VARIATION_1, 1)),
                    List.of(new ReservationRequest(PRODUCT_A, null, 1)),
                    List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 0)),
                    List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, -1)));

            for (List<ReservationRequest> items : invalid) {
                assertThatThrownBy(() -> adapter.reserve(CHECKOUT, items))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("Invalid reservation item");
            }
            assertThat(jdbc.queries).isEmpty();
        }

        @Test
        @DisplayName("quantidade 1 e o menor valor valido (valor-limite)")
        void quantityOneIsValid() {
            lockedStock(VARIATION_1, 1, false, false);

            adapter.reserve(CHECKOUT, List.of(new ReservationRequest(PRODUCT_A, VARIATION_1, 1)));

            assertThat(jdbc.updatesContaining("set stock = stock - ?")).containsExactly(List.of(1, VARIATION_1));
        }

        @Test
        @DisplayName("soma de quantidades que estoura int e rejeitada (Math::addExact)")
        void aggregatedQuantityOverflowIsRejected() {
            assertThatThrownBy(() -> adapter.reserve(CHECKOUT, List.of(
                    new ReservationRequest(PRODUCT_A, VARIATION_1, Integer.MAX_VALUE),
                    new ReservationRequest(PRODUCT_A, VARIATION_1, 1))))
                    .isInstanceOf(ArithmeticException.class);
        }
    }

    // ------------------------------------------------------------------ confirm

    @Nested
    @DisplayName("confirm")
    class Confirm {

        @Test
        @DisplayName("reserva RESERVED passa a CONFIRMED")
        void confirmsReservedReservation() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RESERVED")));

            adapter.confirm(CHECKOUT);

            assertThat(jdbc.updatesContaining("set status = 'CONFIRMED'")).containsExactly(List.of(CHECKOUT));
            assertThat(jdbc.sqlContaining("from product.stock_reservations where").getFirst())
                    .endsWith(" for update");
        }

        @Test
        @DisplayName("confirmar de novo uma reserva CONFIRMED e idempotente")
        void confirmIsIdempotent() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "CONFIRMED")));

            adapter.confirm(CHECKOUT);

            assertThat(jdbc.updates).isEmpty();
        }

        @Test
        @DisplayName("reserva inexistente ou liberada nao pode ser confirmada; checkout nulo e invalido")
        void missingOrReleasedReservation() {
            assertThatThrownBy(() -> adapter.confirm(CHECKOUT))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Reservation missing or released");

            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RELEASED")));
            assertThatThrownBy(() -> adapter.confirm(CHECKOUT))
                    .hasMessage("Reservation missing or released");

            assertThatThrownBy(() -> adapter.confirm(null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Checkout is required");
            assertThat(jdbc.updates).isEmpty();
        }
    }

    // ------------------------------------------------------------------ release

    @Nested
    @DisplayName("release")
    class Release {

        @Test
        @DisplayName("devolve o estoque de cada item, audita com o estoque novo e marca RELEASED")
        void releasesReservedStock() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RESERVED")));
            jdbc.on("from product.stock_reservation_items", call -> List.of(
                    Map.of("product_id", PRODUCT_A, "variation_id", VARIATION_1, "quantity", 2),
                    Map.of("product_id", PRODUCT_B, "variation_id", VARIATION_2, "quantity", 5)));
            jdbc.on("returning stock", call -> List.of(Map.of("stock",
                    call.args()[1].equals(VARIATION_1) ? 9 : 5)));

            adapter.release(CHECKOUT);

            assertThat(jdbc.queries).filteredOn(call -> call.sql().contains("returning stock"))
                    .extracting(call -> List.of(call.args()))
                    .containsExactlyInAnyOrder(List.of(2, VARIATION_1), List.of(5, VARIATION_2));
            verify(auditTrail).stockChanged(VARIATION_1, 7, 9,
                    "Devolução de estoque do checkout " + CHECKOUT + ".");
            verify(auditTrail).stockChanged(VARIATION_2, 0, 5,
                    "Devolução de estoque do checkout " + CHECKOUT + ".");
            assertThat(jdbc.updatesContaining("set status = 'RELEASED'")).containsExactly(List.of(CHECKOUT));
        }

        @Test
        @DisplayName("variacao que nao existe mais nao gera auditoria, mas a reserva e liberada")
        void missingVariationIsSkippedInAudit() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RESERVED")));
            jdbc.on("from product.stock_reservation_items", call -> List.of(
                    Map.of("product_id", PRODUCT_A, "variation_id", VARIATION_1, "quantity", 2)));
            jdbc.on("returning stock", call -> List.of());

            adapter.release(CHECKOUT);

            verifyNoInteractions(auditTrail);
            assertThat(jdbc.updatesContaining("set status = 'RELEASED'")).containsExactly(List.of(CHECKOUT));
        }

        @Test
        @DisplayName("reserva inexistente ou ja liberada: nada a fazer (idempotente)")
        void missingOrReleasedIsNoOp() {
            adapter.release(CHECKOUT);

            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "RELEASED")));
            adapter.release(CHECKOUT);

            assertThat(jdbc.updates).isEmpty();
            assertThat(jdbc.sqlContaining("stock_reservation_items")).isEmpty();
            verifyNoInteractions(auditTrail);
        }

        @Test
        @DisplayName("reserva confirmada nao pode ser liberada; checkout nulo e invalido")
        void confirmedOrNullCheckout() {
            jdbc.on("from product.stock_reservations where", call -> List.of(Map.of("status", "CONFIRMED")));
            assertThatThrownBy(() -> adapter.release(CHECKOUT))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Confirmed stock cannot be released");

            assertThatThrownBy(() -> adapter.release(null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Checkout is required");
            assertThat(jdbc.updates).isEmpty();
        }
    }

    // ------------------------------------------------------------------ apoio

    /**
     * JdbcTemplate sem banco: cada consulta e respondida pela regra cujo trecho de SQL aparece no comando
     * (a ultima registrada vence); sem regra, devolve lista vazia. Os {@code update} so sao registrados.
     */
    static final class ScriptedJdbc extends JdbcTemplate {

        record Call(String sql, Object[] args) {
        }

        private final Map<String, Function<Call, List<Map<String, Object>>>> rules = new LinkedHashMap<>();
        final List<Call> queries = new ArrayList<>();
        final List<Call> updates = new ArrayList<>();

        void on(String sqlFragment, Function<Call, List<Map<String, Object>>> rows) {
            rules.remove(sqlFragment);
            rules.put(sqlFragment, rows);
        }

        List<List<Object>> updatesContaining(String fragment) {
            return updates.stream().filter(call -> call.sql().contains(fragment))
                    .map(call -> Arrays.asList(call.args())).toList();
        }

        List<String> sqlContaining(String fragment) {
            return queries.stream().map(Call::sql).filter(sql -> sql.contains(fragment)).toList();
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
            Call call = new Call(sql, args);
            queries.add(call);
            List<Map<String, Object>> rows = List.of();
            for (var rule : rules.entrySet()) {
                if (sql.contains(rule.getKey())) {
                    rows = rule.getValue().apply(call);
                }
            }
            List<T> result = new ArrayList<>();
            try {
                for (int i = 0; i < rows.size(); i++) {
                    result.add(rowMapper.mapRow(resultSet(rows.get(i)), i));
                }
            } catch (SQLException exception) {
                throw new IllegalStateException(exception);
            }
            return result;
        }

        @Override
        public int update(String sql, Object... args) {
            updates.add(new Call(sql, args));
            return 1;
        }

        private static ResultSet resultSet(Map<String, Object> row) {
            List<Object> byIndex = new ArrayList<>(row.values());
            return mock(ResultSet.class, invocation -> {
                Object key = invocation.getArgument(0);
                Object value = key instanceof Integer index ? byIndex.get(index - 1) : row.get(key);
                return switch (invocation.getMethod().getName()) {
                    case "getInt" -> value == null ? 0 : ((Number) value).intValue();
                    case "getBoolean" -> value != null && (Boolean) value;
                    default -> value;
                };
            });
        }
    }
}
