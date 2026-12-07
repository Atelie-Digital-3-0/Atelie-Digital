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
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequestMapping("/api/accounts/stores/{storeId}/withdrawals")
@PreAuthorize("hasRole('ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class WithdrawalController {
    private final WithdrawalService service;
    public WithdrawalController(WithdrawalService service) { this.service = service; }
    public record Request(@Min(100) long amount) {}
    @PostMapping
    @Operation(summary = "Solicitar saque da subconta própria com chave de idempotência")
    public ResponseEntity<WithdrawalService.View> request(@PathVariable UUID storeId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request body,
            JwtAuthenticationToken authentication) {
        Instant authenticatedAt = authentication.getToken().getClaimAsInstant("auth_time");
        Instant now = Instant.now();
        if (authenticatedAt == null || authenticatedAt.isAfter(now.plusSeconds(30))
                || Duration.between(authenticatedAt, now).toMinutes() >= 2) {
            throw new AccessDeniedException("Recent authentication required for withdrawal");
        }
        var result = service.request(storeId, AccountService.keycloakId(authentication), key, body.amount());
        return ResponseEntity.status(result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.UNKNOWN
                || result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.REQUESTED
                || result.status() == br.com.ateliedigital.accounts.model.Withdrawal.Status.PROCESSING
                ? HttpStatus.ACCEPTED : HttpStatus.OK).body(result);
    }
    @GetMapping
    @Operation(summary = "Consultar histórico de saques da subconta própria")
    public Page<WithdrawalService.View> list(@PathVariable UUID storeId, JwtAuthenticationToken authentication,
                                              @PageableDefault(size = 20) Pageable pageable) {
        return service.list(storeId, AccountService.keycloakId(authentication), pageable);
    }
    @GetMapping("/balance")
    @Operation(summary = "Consultar saldo disponível para saque da própria loja")
    public WithdrawalService.Balance balance(@PathVariable UUID storeId, JwtAuthenticationToken authentication) {
        return service.balance(storeId, AccountService.keycloakId(authentication));
    }
}
