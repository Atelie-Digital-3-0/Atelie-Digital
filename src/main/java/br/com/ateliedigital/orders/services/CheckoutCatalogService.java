package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.products.ProductSnapshot;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface CheckoutCatalogService {
    Map<UUID, List<Line>> resolve(List<CheckoutRequest.Item> items);

    record Line(ProductSnapshot product, int quantity, long subtotalInCents) {
    }
}
