package br.com.ateliedigital.product.api;

import java.util.List;
import java.util.UUID;

/** Product-module API responsible for the complete stock reservation lifecycle. */
public interface StockReservations {
    void reserve(UUID checkoutId, List<ReservationRequest> items);

    void confirm(UUID checkoutId);

    void release(UUID checkoutId);

    record ReservationRequest(UUID productId, UUID variationId, int quantity) {
    }
}
