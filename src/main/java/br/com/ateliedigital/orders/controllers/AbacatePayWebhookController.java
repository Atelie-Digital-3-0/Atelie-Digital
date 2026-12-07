package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/orders/webhooks/abacatepay")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class AbacatePayWebhookController {
    private final PaymentWebhookIngestion ingestion;
    public AbacatePayWebhookController(PaymentWebhookIngestion ingestion) { this.ingestion = ingestion; }

    @PostMapping
    public void receive(@RequestBody byte[] body,
                        @RequestHeader(value = "X-Webhook-Secret", required = false) String headerSecret,
                        @RequestParam(value = "webhookSecret", required = false) String urlSecret,
                        @RequestHeader("X-Webhook-Signature") String signature) {
        try {
            ingestion.receive(body, headerSecret == null || headerSecret.isBlank() ? urlSecret : headerSecret, signature);
        } catch (SecurityException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook authentication");
        }
    }
}
