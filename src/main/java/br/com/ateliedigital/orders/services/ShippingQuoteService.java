package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ShippingQuoteService {
    record Request(UUID addressId, List<CheckoutRequest.Item> items) {}
    record Option(UUID storeId, UUID quoteId, String serviceId, String carrier,
                  long priceInCents, int deliveryDays, Instant expiresAt) {}
    List<Option> quote(UUID customerId, Request request);
}
