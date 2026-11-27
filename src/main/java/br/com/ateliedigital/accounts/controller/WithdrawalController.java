package br.com.ateliedigital.accounts.controller;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.accounts.service.WithdrawalService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/accounts/stores/{storeId}/withdrawals")
@PreAuthorize("hasRole('ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class WithdrawalController {
    private final WithdrawalService service;
    public WithdrawalController(WithdrawalService service) { this.service = service; }
    public record Request(@Min(100) long amount) {}
    @PostMapping
    public ResponseEntity<WithdrawalService.View> request(@PathVariable UUID storeId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request body,
            JwtAuthenticationToken authentication) {
        var result = service.request(storeId, AccountService.keycloakId(authentication), key, body.amount());
        return ResponseEntity.status(result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.UNKNOWN
                || result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.REQUESTED
                || result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.PROCESSING
                ? HttpStatus.ACCEPTED : HttpStatus.OK).body(result);
    }
    @GetMapping
    public List<WithdrawalService.View> list(@PathVariable UUID storeId, JwtAuthenticationToken authentication) {
        return service.list(storeId, AccountService.keycloakId(authentication));
    }
}
