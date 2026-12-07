package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.controllers.CheckoutStatusEventsController;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.services.CheckoutOperations;
import br.com.ateliedigital.orders.services.PaymentStatusEvents;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CheckoutStatusEventsControllerTest {
    @Test void subscribesOnlyAfterCheckoutOwnershipIsVerified() {
        var accounts = mock(AccountService.class);
        var checkouts = mock(CheckoutOperations.class);
        var events = mock(PaymentStatusEvents.class);
        var account = mock(Account.class);
        var auth = new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg", "none")
                .subject(UUID.randomUUID().toString()).build());
        var customerId = UUID.randomUUID();
        var checkoutId = UUID.randomUUID();
        var view = new CheckoutOperations.CheckoutView(checkoutId, UUID.randomUUID(), PaymentStatus.PENDING, "PIX", false);
        var emitter = new SseEmitter();
        when(accounts.getCurrent(auth)).thenReturn(account);
        when(account.getId()).thenReturn(customerId);
        when(checkouts.get(customerId, checkoutId)).thenReturn(view);
        when(events.subscribe(eq(checkoutId), any())).thenReturn(emitter);
        var controller = new CheckoutStatusEventsController(accounts, checkouts, events);

        assertSame(emitter, controller.events(auth, checkoutId));
        verify(checkouts).get(customerId, checkoutId);
        verify(events).subscribe(eq(checkoutId), any());

        var unknownCheckout = UUID.randomUUID();
        when(checkouts.get(customerId, unknownCheckout)).thenThrow(new IllegalArgumentException("not owned"));
        assertThrows(IllegalArgumentException.class, () -> controller.events(auth, unknownCheckout));
        verify(events, never()).subscribe(eq(unknownCheckout), any());
    }
}
