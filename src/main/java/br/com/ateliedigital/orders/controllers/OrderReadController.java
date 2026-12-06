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
    @GetMapping({"", "/customer"})
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Listar compras do cliente autenticado")
    public Page<OrderReadService.View> customerOrders(JwtAuthenticationToken authentication,
                                                      @PageableDefault(size = 20) Pageable pageable) {
        return orders.customerOrders(accounts.getCurrent(authentication).getId(), pageable);
    }

    @GetMapping({"/{id}", "/customer/{id}"})
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Consultar uma compra do cliente autenticado")
    public OrderReadService.View customerOrder(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.customerOrder(accounts.getCurrent(authentication).getId(), id);
    }

    @GetMapping({"/{id}/shipment", "/customer/{id}/shipment"})
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Consultar o frete de uma compra do cliente autenticado")
    public ShipmentViewService.View customerShipment(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return shipments.forCustomer(accounts.getCurrent(authentication).getId(), id);
    }

    @GetMapping("/artisans")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Listar pedidos recebidos pela loja do vendedor autenticado")
    public Page<OrderReadService.View> sellerOrders(JwtAuthenticationToken authentication,
                                                    @PageableDefault(size = 20) Pageable pageable) {
        return orders.sellerOrders(AccountService.keycloakId(authentication), pageable);
    }

    @GetMapping("/artisans/{id}")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar um pedido recebido pela loja do vendedor autenticado")
    public OrderReadService.View sellerOrder(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.sellerOrder(AccountService.keycloakId(authentication), id);
    }

    @GetMapping("/artisans/{id}/shipment")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar o frete de um pedido recebido pela loja")
    public ShipmentViewService.View sellerShipment(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return shipments.forSeller(AccountService.keycloakId(authentication), id);
    }
}
