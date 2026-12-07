package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.services.SandboxShipmentSimulation;
import br.com.ateliedigital.orders.services.ShipmentViewService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders/artisans")
@PreAuthorize("hasRole('ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.sandbox-simulation", name = "enabled", havingValue = "true")
public class SandboxShipmentController {
    private final SandboxShipmentSimulation simulation;

    public SandboxShipmentController(SandboxShipmentSimulation simulation) {
        this.simulation = simulation;
    }

    @PostMapping("/{id}/sandbox-label")
    public ShipmentViewService.View generateTestLabel(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return simulation.generateTestLabel(AccountService.keycloakId(authentication), id);
    }
}
