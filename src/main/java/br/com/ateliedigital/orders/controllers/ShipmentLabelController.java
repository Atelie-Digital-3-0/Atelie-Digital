package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.services.ShipmentLabelService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders/artisans/{id}/label")
@PreAuthorize("hasRole('ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.labels", name = "enabled", havingValue = "true")
public class ShipmentLabelController {
    private final ShipmentLabelService labels;
    public ShipmentLabelController(ShipmentLabelService labels) { this.labels = labels; }

    public record Request(@Pattern(regexp = "[0-9]{44}") String invoiceKey,
                          @Pattern(regexp = "[A-Za-z0-9]{1,20}") String stateRegister) {}

    @GetMapping
    public ShipmentLabelService.View get(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return labels.view(AccountService.keycloakId(authentication), id);
    }

    @PostMapping
    public ShipmentLabelService.View create(@PathVariable UUID id, @Valid @RequestBody Request request,
                                            JwtAuthenticationToken authentication) {
        return labels.create(AccountService.keycloakId(authentication), id,
                request.invoiceKey(), request.stateRegister());
    }

    @PostMapping("/print")
    public ShipmentLabelService.View print(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return labels.refreshPrint(AccountService.keycloakId(authentication), id);
    }

    @PostMapping("/reconcile")
    public ShipmentLabelService.View reconcile(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return labels.reconcile(AccountService.keycloakId(authentication), id);
    }
}
