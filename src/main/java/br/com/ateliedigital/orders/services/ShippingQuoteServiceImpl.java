package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.store.service.StoreShippingOrigins;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class ShippingQuoteServiceImpl implements ShippingQuoteService {
    private final CustomerAddressAccess destinations;
    private final StoreShippingOrigins origins;
    private final CheckoutCatalogService catalog;
    private final ShippingGateway gateway;
    private final ShippingQuoteRepository quotes;
    private final Clock clock;
    private final long fallbackAmount;
    private record Group(UUID storeId, StoreShippingOrigins.Origin origin,
                         ShippingGateway.QuoteRequest request) {}
    public ShippingQuoteServiceImpl(CustomerAddressAccess destinations, StoreShippingOrigins origins,
                                    CheckoutCatalogService catalog, ShippingGateway gateway,
                                    ShippingQuoteRepository quotes, Clock clock) {
        this(destinations, origins, catalog, gateway, quotes, clock, 2500);
    }
    public ShippingQuoteServiceImpl(CustomerAddressAccess destinations, StoreShippingOrigins origins,
                                    CheckoutCatalogService catalog, ShippingGateway gateway,
                                    ShippingQuoteRepository quotes, Clock clock, long fallbackAmount) {
        if (fallbackAmount < 0) throw new IllegalArgumentException("Invalid fallback shipping amount");
        this.destinations = destinations;
        this.origins = origins;
        this.catalog = catalog;
        this.gateway = gateway;
        this.quotes = quotes;
        this.clock = clock;
        this.fallbackAmount = fallbackAmount;
    }
    @Override public List<Option> quote(UUID customerId, Request request) {
        if (customerId == null || request == null) throw new IllegalArgumentException("Quote identity required");
        var composition = new CheckoutRequest(request.addressId(), request.items(), List.of());
        var hash = composition.compositionHash();
        var destination = destinations.destination(customerId, request.addressId());
        var groups = catalog.resolve(request.items());
        var now = clock.instant();
        var expiry = now.plusSeconds(300);
        var prepared = new ArrayList<Group>();
        for (var group : groups.entrySet()) {
            var origin = origins.origin(group.getKey());
            var products = group.getValue().stream().map(line -> {
                var p = line.product();
                return new ShippingGateway.Product(p.productId().toString(), p.widthMm(),
                        p.heightMm(), p.lengthMm(), p.weightGrams(), p.priceInCents(), line.quantity());
            }).toList();
            prepared.add(new Group(group.getKey(), origin, new ShippingGateway.QuoteRequest(
                    origin.postalCode(), destination.postalCode(), products)));
        }
        Map<UUID, List<ShippingGateway.Quote>> quoted = new LinkedHashMap<>();
        boolean unavailable = false;
        for (var group : prepared) {
            try {
                quoted.put(group.storeId(), gateway.quote(group.request()));
            } catch (RestClientResponseException failure) {
                int status = failure.getStatusCode().value();
                boolean temporaryProviderFailure = status == 408 || status == 425 || status == 429 || status >= 500;
                if (!temporaryProviderFailure) throw failure;
                unavailable = true;
                break;
            } catch (ResourceAccessException failure) {
                unavailable = true;
                break;
            }
        }
        if (unavailable) {
            quoted.clear();
            for (var group : prepared) {
                String snapshot = new tools.jackson.databind.ObjectMapper().writeValueAsString(
                        Map.of("fallback", true, "quoteRequest", group.request()));
                quoted.put(group.storeId(), List.of(new ShippingGateway.Quote(
                        "fallback-25", "Frete de contingência", fallbackAmount, 0, snapshot)));
            }
        }
        var pending = new ArrayList<ShippingQuote>();
        var providerOptions = new ArrayList<ShippingGateway.Quote>();
        for (var group : prepared) {
            var options = quoted.get(group.storeId());
            if (options == null || options.isEmpty()) throw new IllegalStateException("No shipping service available");
            var seen = new HashSet<String>();
            for (var option : options) {
                if (option == null || option.serviceId() == null || !seen.add(option.serviceId())
                        || option.priceInCents() < 0 || option.deliveryDays() < 0) {
                    throw new IllegalStateException("Invalid or duplicate shipping option");
                }
                pending.add(new ShippingQuote(customerId, group.storeId(), request.addressId(), hash,
                        option.serviceId(), option.priceInCents(), group.origin().snapshot(), destination.snapshot(),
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
