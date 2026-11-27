package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.store.service.StoreShippingOrigins;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

public class ShippingQuoteServiceImpl implements ShippingQuoteService {
    private final CustomerAddressAccess destinations;
    private final StoreShippingOrigins origins;
    private final CheckoutCatalogService catalog;
    private final ShippingGateway gateway;
    private final ShippingQuoteRepository quotes;
    private final Clock clock;
    public ShippingQuoteServiceImpl(CustomerAddressAccess destinations, StoreShippingOrigins origins,
                                    CheckoutCatalogService catalog, ShippingGateway gateway,
                                    ShippingQuoteRepository quotes, Clock clock) {
        this.destinations = destinations;
        this.origins = origins;
        this.catalog = catalog;
        this.gateway = gateway;
        this.quotes = quotes;
        this.clock = clock;
    }
    @Override public List<Option> quote(UUID customerId, Request request) {
        if (customerId == null || request == null) throw new IllegalArgumentException("Quote identity required");
        var composition = new CheckoutRequest(request.addressId(), request.items(), List.of());
        var hash = composition.compositionHash();
        var destination = destinations.destination(customerId, request.addressId());
        var groups = catalog.resolve(request.items());
        var now = clock.instant();
        var expiry = now.plusSeconds(300);
        var pending = new ArrayList<ShippingQuote>();
        var providerOptions = new ArrayList<ShippingGateway.Quote>();
        for (var group : groups.entrySet()) {
            var origin = origins.origin(group.getKey());
            var products = group.getValue().stream().map(line -> {
                var p = line.product();
                return new ShippingGateway.Product(p.productId().toString(), p.widthMm(),
                        p.heightMm(), p.lengthMm(), p.weightGrams(), p.priceInCents(), line.quantity());
            }).toList();
            var options = gateway.quote(new ShippingGateway.QuoteRequest(origin.postalCode(),
                    destination.postalCode(), products));
            if (options == null || options.isEmpty()) throw new IllegalStateException("No shipping service available");
            var seen = new HashSet<String>();
            for (var option : options) {
                if (option == null || option.serviceId() == null || !seen.add(option.serviceId())
                        || option.priceInCents() < 0 || option.deliveryDays() < 0) {
                    throw new IllegalStateException("Invalid or duplicate shipping option");
                }
                pending.add(new ShippingQuote(customerId, group.getKey(), request.addressId(), hash,
                        option.serviceId(), option.priceInCents(), origin.snapshot(), destination.snapshot(),
                        option.providerSnapshot(), expiry));
                providerOptions.add(option);
            }
        }
        var saved = quotes.saveAll(pending);
        var result = new ArrayList<Option>();
        for (int i = 0; i < saved.size(); i++) {
            result.add(new Option(saved.get(i).storeId(), saved.get(i).id(),
                    saved.get(i).serviceId(), providerOptions.get(i).carrier(), saved.get(i).priceInCents(),
                    providerOptions.get(i).deliveryDays(), expiry));
        }
        return List.copyOf(result);
    }
}
