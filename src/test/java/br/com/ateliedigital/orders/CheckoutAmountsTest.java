package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.CheckoutAmounts;
import br.com.ateliedigital.orders.entities.CheckoutAmounts.StoreAmount;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class CheckoutAmountsTest {
    StoreAmount store(long products, long shipping) {
        return new StoreAmount(UUID.randomUUID(), products, shipping);
    }
    @Test void splitsProductsAndRetainsFreightAndCommission() {
        var result = CheckoutAmounts.calculate(List.of(store(10000, 1000), store(20000, 2000)), 80);
        assertEquals(30000, result.products());
        assertEquals(3000, result.shipping());
        assertEquals(1500, result.commission());
        assertEquals(33000, result.total());
        assertEquals(List.of(9500L, 19000L), result.splits().stream().map(s -> s.transfer()).toList());
    }
    @Test void roundsHalfUpPerStoreRatherThanOnAggregate() {
        var result = CheckoutAmounts.calculate(List.of(store(10, 0), store(10, 0)), 2);
        assertEquals(2, result.commission());
        assertEquals(18, result.splits().stream().mapToLong(s -> s.transfer()).sum());
    }
    @Test void validatesActualRoundedMinimum() {
        assertEquals(80, CheckoutAmounts.calculate(List.of(store(1590, 0)), 80).commission());
        assertThrows(IllegalArgumentException.class,
                () -> CheckoutAmounts.calculate(List.of(store(1589, 10000)), 80));
    }
    @Test void rejectsInvalidAmountsStoresAndFees() {
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(List.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(List.of(store(-1, 0)), 0));
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(List.of(store(1, -1)), 0));
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(List.of(store(1, 0)), -1));
        var same = store(100, 0);
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(List.of(same, same), 0));
        assertThrows(IllegalArgumentException.class, () -> CheckoutAmounts.calculate(
                IntStream.range(0, 11).mapToObj(i -> store(100, 0)).toList(), 0));
        assertEquals(10, CheckoutAmounts.calculate(
                IntStream.range(0, 10).mapToObj(i -> store(100, 0)).toList(), 0).splits().size());
    }
    @Test void detectsOverflowButAcceptsRepresentableMaximum() {
        assertThrows(ArithmeticException.class,
                () -> CheckoutAmounts.calculate(List.of(store(Long.MAX_VALUE, 1)), 0));
        assertThrows(ArithmeticException.class,
                () -> CheckoutAmounts.calculate(List.of(store(Long.MAX_VALUE, 0), store(1, 0)), 0));
        assertEquals(Long.MAX_VALUE, CheckoutAmounts.calculate(List.of(store(Long.MAX_VALUE, 0)), 0).total());
    }
}
