package br.com.ateliedigital.accounts.controller;

import br.com.ateliedigital.accounts.service.WithdrawalWebhookIngestion;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/accounts/webhooks/abacatepay/withdrawals")
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class WithdrawalWebhookController {
    private final WithdrawalWebhookIngestion ingestion;
    public WithdrawalWebhookController(WithdrawalWebhookIngestion ingestion) { this.ingestion = ingestion; }
    @PostMapping
    public void receive(@RequestBody byte[] body, @RequestHeader("X-Webhook-Secret") String secret,
                        @RequestHeader("X-Webhook-Signature") String signature) {
        try { ingestion.receive(body, secret, signature); }
        catch (SecurityException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook authentication");
        }
    }
}
