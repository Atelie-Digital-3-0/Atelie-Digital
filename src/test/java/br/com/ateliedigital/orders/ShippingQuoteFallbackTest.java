package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import br.com.ateliedigital.orders.services.ShippingQuoteService;
import br.com.ateliedigital.orders.services.ShippingQuoteServiceImpl;
import br.com.ateliedigital.product.testsupport.TestProductsAdapter;
import br.com.ateliedigital.store.service.StoreShippingOrigins;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShippingQuoteFallbackTest {
    @Test void unavailableProviderOffersSameFixedServiceToEveryStore() {
        var customer = UUID.randomUUID(); var address = UUID.randomUUID();
        var catalog = new CheckoutCatalogServiceImpl(new TestProductsAdapter());
        var destinations = mock(CustomerAddressAccess.class);
        when(destinations.destination(customer, address))
                .thenReturn(new CustomerAddressAccess.Destination("01018020", "destination"));
        var origins = mock(StoreShippingOrigins.class);
        for (var store : catalog.resolve(List.of(
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1),
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_B, TestProductsAdapter.SKU_B, 1))).keySet()) {
            when(origins.origin(store)).thenReturn(new StoreShippingOrigins.Origin("20040002", "origin"));
        }
        var gateway = mock(ShippingGateway.class);
        when(gateway.quote(any())).thenThrow(new ResourceAccessException("timeout"));
        var quotes = mock(ShippingQuoteRepository.class);
        when(quotes.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        var service = new ShippingQuoteServiceImpl(destinations, origins, catalog, gateway, quotes,
                Clock.systemUTC(), 2500);

        var options = service.quote(customer, new ShippingQuoteService.Request(address, List.of(
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1),
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_B, TestProductsAdapter.SKU_B, 1))));

        assertEquals(2, options.size());
        assertTrue(options.stream().allMatch(option -> option.priceInCents() == 2500
                && option.serviceId().equals("fallback-25")
                && option.carrier().equals("Frete de contingência")));
    }
}
