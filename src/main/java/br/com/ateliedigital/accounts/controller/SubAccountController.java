package br.com.ateliedigital.accounts.controller;

import br.com.ateliedigital.accounts.service.SubAccountService;
import br.com.ateliedigital.accounts.service.AccountService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/accounts/stores/{storeId}/subaccount")
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class SubAccountController {
    private final SubAccountService service;
    public SubAccountController(SubAccountService service) { this.service = service; }
    @PostMapping @PreAuthorize("hasAnyRole('CLIENT', 'ARTISAN')")
    public ResponseEntity<SubAccountService.View> provision(@PathVariable UUID storeId,
                                                              JwtAuthenticationToken authentication) {
        return ResponseEntity.ok(service.provision(storeId, AccountService.keycloakId(authentication)));
    }
    @GetMapping @PreAuthorize("hasAnyRole('CLIENT', 'ARTISAN')")
    public ResponseEntity<SubAccountService.View> get(@PathVariable UUID storeId,
                                                        JwtAuthenticationToken authentication) {
        return ResponseEntity.ok(service.get(storeId, AccountService.keycloakId(authentication)));
    }
}
