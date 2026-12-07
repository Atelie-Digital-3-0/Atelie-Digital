package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.services.CheckoutOperations;
import br.com.ateliedigital.orders.services.PaymentStatusEvents;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders/checkouts")
@PreAuthorize("hasRole('CLIENT')")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class CheckoutStatusEventsController {
    private final AccountService accounts;
    private final CheckoutOperations checkouts;
    private final PaymentStatusEvents statusEvents;

    public CheckoutStatusEventsController(AccountService accounts, CheckoutOperations checkouts,
                                          PaymentStatusEvents statusEvents) {
        this.accounts = accounts;
        this.checkouts = checkouts;
        this.statusEvents = statusEvents;
    }

    @GetMapping(value = "/{checkoutId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(JwtAuthenticationToken authentication, @PathVariable UUID checkoutId) {
        var customerId = accounts.getCurrent(authentication).getId();
        checkouts.get(customerId, checkoutId);
        return statusEvents.subscribe(checkoutId, () -> checkouts.get(customerId, checkoutId).paymentStatus());
    }
}
