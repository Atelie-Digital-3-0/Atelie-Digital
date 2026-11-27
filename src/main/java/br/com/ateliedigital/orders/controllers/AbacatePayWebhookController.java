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
    public void receive(@RequestBody byte[] body, @RequestHeader("X-Webhook-Secret") String secret,
                        @RequestHeader("X-Webhook-Signature") String signature) {
        try {
            ingestion.receive(body, secret, signature);
        } catch (SecurityException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook authentication");
        }
    }
}
