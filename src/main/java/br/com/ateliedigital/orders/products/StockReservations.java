package br.com.ateliedigital.orders.products;

import java.util.List;
import java.util.UUID;

public interface StockReservations {
    void reserve(UUID checkoutId, List<ReservationRequest> items);
    void confirm(UUID checkoutId);
    void release(UUID checkoutId);

    record ReservationRequest(UUID productId, UUID skuId, int quantity) {
    }
}
