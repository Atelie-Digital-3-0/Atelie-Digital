package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.product.testsupport.TestProductsAdapter;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.services.CheckoutCatalogServiceImpl;
import br.com.ateliedigital.orders.services.CheckoutDraftServiceImpl;
import br.com.ateliedigital.orders.services.ShippingQuoteService;
import br.com.ateliedigital.orders.services.ShippingQuoteServiceImpl;
import br.com.ateliedigital.store.service.StoreShippingOrigins;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShippingQuoteFlowJpaTest extends PostgresIntegrationTest {
    @Autowired ShippingQuoteRepository quotes;
    @Autowired CheckoutRepository checkouts;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderAuditTrail orderAudit;
    @Autowired PaymentAuditTrail paymentAudit;

    @Test void quotesTwoStoresAndCheckoutAcceptsSelectedOptions() {
        var now = Instant.parse("2026-11-27T12:00:00Z");
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var stock = new TestProductsAdapter();
        var catalog = new CheckoutCatalogServiceImpl(stock);
        var items = List.of(new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_A, null, 1),
                new CheckoutRequest.Item(TestProductsAdapter.PRODUCT_B, TestProductsAdapter.SKU_B, 1));
        var groups = catalog.resolve(items);
        var destinations = mock(CustomerAddressAccess.class);
        when(destinations.destination(customer, address)).thenReturn(new CustomerAddressAccess.Destination("60000000", "destination"));
        var origins = mock(StoreShippingOrigins.class);
        var accounts = mock(StorePaymentAccounts.class);
        for (var store : groups.keySet()) {
            when(origins.origin(store)).thenReturn(new StoreShippingOrigins.Origin("01000000", "origin " + store));
            when(accounts.activeProviderId(store)).thenReturn("sacc_" + store);
        }
        var gateway = mock(ShippingGateway.class);
        when(gateway.quote(any())).thenAnswer(call -> {
            ShippingGateway.QuoteRequest sent = call.getArgument(0);
            assertEquals("60000000", sent.destinationPostalCode());
            assertEquals(1, sent.products().size());
            return List.of(new ShippingGateway.Quote("1", "Carrier", 1500, 4, "provider snapshot"));
        });
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        var quoteService = new ShippingQuoteServiceImpl(destinations, origins, catalog, gateway, quotes, clock);
        var options = quoteService.quote(customer, new ShippingQuoteService.Request(address, items));
        assertEquals(2, options.size());
        assertEquals(2, jdbc.queryForObject("select count(*) from orders.shipping_quotes where customer_id=?",
                Integer.class, customer));
        var selections = options.stream().map(o -> new CheckoutRequest.ShippingSelection(
                o.storeId(), o.quoteId(), o.serviceId())).toList();
        var checkout = new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em,
                new TransactionTemplate(manager), clock, 80, orderAudit, paymentAudit).create(customer, "quoted", new CheckoutRequest(address, items, selections));
        assertEquals(33_000L, jdbc.queryForObject("select total_amount from orders.checkouts where id=?",
                Long.class, checkout.checkoutId()));
        verify(gateway, times(2)).quote(any());
    }
}
