package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.controllers.CheckoutApiController;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.services.CheckoutOperations;
import br.com.ateliedigital.orders.services.ShippingQuoteService;
import br.com.ateliedigital.orders.services.CheckoutCancellationService;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutApiControllerTest {
    @Test void usesAuthenticatedAccountAndReturnsCreatedOrAccepted() {
        var accounts = mock(AccountService.class);
        var checkouts = mock(CheckoutOperations.class);
        var account = mock(Account.class);
        var auth = new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg", "none")
                .subject(UUID.randomUUID().toString()).build());
        var customer = UUID.randomUUID();
        when(account.getId()).thenReturn(customer);
        when(accounts.getCurrent(auth)).thenReturn(account);
        var request = new CheckoutRequest(UUID.randomUUID(), List.of(), List.of());
        var created = new CheckoutOperations.CheckoutView(UUID.randomUUID(), UUID.randomUUID(),
                PaymentStatus.PENDING, "PIX", true);
        when(checkouts.create(customer, "key", request)).thenReturn(created);
        var quotes = mock(ShippingQuoteService.class);
        var cancellation = mock(CheckoutCancellationService.class);
        var controller = new CheckoutApiController(accounts, checkouts, quotes, cancellation);
        var result = controller.create(auth, "key", request);
        assertEquals(201, result.getStatusCode().value());
        assertEquals(created, result.getBody());
        verify(checkouts).create(customer, "key", request);
        var uncertain = new CheckoutOperations.CheckoutView(created.checkoutId(), created.paymentId(),
                PaymentStatus.CREATION_UNKNOWN, null, true);
        when(checkouts.create(customer, "uncertain", request)).thenReturn(uncertain);
        assertEquals(202, controller.create(auth, "uncertain", request).getStatusCode().value());
        var replay = new CheckoutOperations.CheckoutView(created.checkoutId(), created.paymentId(),
                PaymentStatus.PENDING, "PIX", false);
        when(checkouts.create(customer, "replay", request)).thenReturn(replay);
        assertEquals(200, controller.create(auth, "replay", request).getStatusCode().value());
        when(checkouts.get(customer, created.checkoutId())).thenReturn(replay);
        assertEquals(replay, controller.get(auth, created.checkoutId()));
        var quoteRequest = new ShippingQuoteService.Request(request.addressId(), request.items());
        var option = new ShippingQuoteService.Option(UUID.randomUUID(), UUID.randomUUID(), "1",
                "Carrier", 500, 4, java.time.Instant.now().plusSeconds(300));
        when(quotes.quote(customer, quoteRequest)).thenReturn(List.of(option));
        assertEquals(List.of(option), controller.quote(auth, quoteRequest));
        when(cancellation.request(customer, created.checkoutId())).thenReturn(CheckoutStatus.CANCEL_REQUESTED);
        assertEquals(202, controller.cancel(auth, created.checkoutId()).getStatusCode().value());
        verify(cancellation).request(customer, created.checkoutId());
    }
}
