package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.ShipmentViewService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@PreAuthorize("hasAnyRole('CLIENT','ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class OrderReadController {
    private final AccountService accounts;
    private final OrderReadService orders;
    private final ShipmentViewService shipments;
    public OrderReadController(AccountService accounts, OrderReadService orders, ShipmentViewService shipments) {
        this.accounts = accounts; this.orders = orders; this.shipments = shipments;
    }
    @GetMapping
    @Operation(summary = "Listar pedidos visíveis ao cliente ou vendedor autenticado")
    public Page<OrderReadService.View> list(JwtAuthenticationToken authentication,
                                            @PageableDefault(size = 20) Pageable pageable) {
        if (artisan(authentication)) return orders.sellerOrders(AccountService.keycloakId(authentication), pageable);
        return orders.customerOrders(accounts.getCurrent(authentication).getId(), pageable);
    }
    @GetMapping("/{id}")
    @Operation(summary = "Consultar pedido próprio sem dados financeiros internos")
    public OrderReadService.View get(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        if (artisan(authentication)) return orders.sellerOrder(AccountService.keycloakId(authentication), id);
        return orders.customerOrder(accounts.getCurrent(authentication).getId(), id);
    }
    @GetMapping("/{id}/shipment")
    @Operation(summary = "Consultar estado do frete do pedido autorizado")
    public ShipmentViewService.View shipment(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        if (artisan(authentication)) return shipments.forSeller(AccountService.keycloakId(authentication), id);
        return shipments.forCustomer(accounts.getCurrent(authentication).getId(), id);
    }
    private static boolean artisan(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ARTISAN"));
    }
}
