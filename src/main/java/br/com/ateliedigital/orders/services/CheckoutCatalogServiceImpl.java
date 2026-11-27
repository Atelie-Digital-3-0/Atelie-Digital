package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.products.ProductCatalog;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnBean(ProductCatalog.class)
public class CheckoutCatalogServiceImpl implements CheckoutCatalogService {
    private final ProductCatalog catalog;

    public CheckoutCatalogServiceImpl(ProductCatalog catalog) {
        this.catalog = java.util.Objects.requireNonNull(catalog);
    }

    @Override
    public Map<UUID, List<Line>> resolve(List<CheckoutRequest.Item> items) {
        if (items == null || items.isEmpty() || items.size() > 1000) {
            throw new IllegalArgumentException("Invalid checkout items");
        }
        record Key(UUID productId, UUID skuId) {}
        var quantities = new HashMap<Key, Integer>();
        for (var item : items) {
            if (item == null || item.productId() == null || item.quantity() <= 0) {
                throw new IllegalArgumentException("Invalid checkout item");
            }
            quantities.merge(new Key(item.productId(), item.skuId()), item.quantity(), Math::addExact);
        }
        var grouped = new LinkedHashMap<UUID, List<Line>>();
        for (var entry : quantities.entrySet()) {
            var product = catalog.find(entry.getKey().productId(), entry.getKey().skuId());
            if (!product.active() || product.available() < entry.getValue()) {
                throw new IllegalStateException("Product unavailable");
            }
            if (product.priceInCents() <= 0 || product.storeId() == null || product.name() == null
                    || product.weightGrams() <= 0 || product.heightMm() <= 0
                    || product.widthMm() <= 0 || product.lengthMm() <= 0) {
                throw new IllegalStateException("Invalid catalog snapshot");
            }
            grouped.computeIfAbsent(product.storeId(), ignored -> new ArrayList<>())
                    .add(new Line(product, entry.getValue(),
                            Math.multiplyExact(product.priceInCents(), entry.getValue())));
        }
        if (grouped.size() > 10) throw new IllegalArgumentException("Too many stores");
        var result = new LinkedHashMap<UUID, List<Line>>();
        grouped.forEach((storeId, lines) -> result.put(storeId, List.copyOf(lines)));
        return Map.copyOf(result);
    }
}
