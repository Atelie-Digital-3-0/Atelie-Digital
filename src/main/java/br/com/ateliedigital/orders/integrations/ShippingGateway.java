package br.com.ateliedigital.orders.integrations;

import java.util.List;

public interface ShippingGateway {
    List<Quote> quote(QuoteRequest request);

    record Product(String id, int widthMm, int heightMm, int lengthMm,
                   int weightGrams, long unitPriceInCents, int quantity) {}
    record QuoteRequest(String originPostalCode, String destinationPostalCode,
                        List<Product> products) {}
    record Quote(String serviceId, String carrier, long priceInCents,
                 int deliveryDays, String providerSnapshot) {}
}
