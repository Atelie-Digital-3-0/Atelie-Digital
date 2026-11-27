package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.services.CheckoutOperations;
import br.com.ateliedigital.orders.services.ShippingQuoteService;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders/checkouts")
@PreAuthorize("hasRole('CLIENT')")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class CheckoutApiController {
    private final AccountService accounts;
    private final CheckoutOperations checkouts;
    private final ShippingQuoteService quotes;

    public CheckoutApiController(AccountService accounts, CheckoutOperations checkouts, ShippingQuoteService quotes) {
        this.accounts = accounts;
        this.checkouts = checkouts;
        this.quotes = quotes;
    }

    @PostMapping
    public ResponseEntity<CheckoutOperations.CheckoutView> create(JwtAuthenticationToken authentication,
            @RequestHeader("Idempotency-Key") String key, @RequestBody CheckoutRequest request) {
        var response = checkouts.create(accounts.getCurrent(authentication).getId(), key, request);
        var status = response.paymentStatus() == br.com.ateliedigital.orders.enums.PaymentStatus.CREATING
                || response.paymentStatus() == br.com.ateliedigital.orders.enums.PaymentStatus.CREATION_UNKNOWN
                ? HttpStatus.ACCEPTED : response.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping({"/{checkoutId}", "/{checkoutId}/payment"})
    public CheckoutOperations.CheckoutView get(JwtAuthenticationToken authentication,
                                                @PathVariable UUID checkoutId) {
        return checkouts.get(accounts.getCurrent(authentication).getId(), checkoutId);
    }

    @PostMapping("/quotes")
    public java.util.List<ShippingQuoteService.Option> quote(JwtAuthenticationToken authentication,
                                                               @RequestBody ShippingQuoteService.Request request) {
        return quotes.quote(accounts.getCurrent(authentication).getId(), request);
    }
}
