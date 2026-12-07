package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.ShipmentViewService;
import br.com.ateliedigital.orders.services.DropOffService;
import br.com.ateliedigital.orders.services.CustomerPurchaseService;
import br.com.ateliedigital.orders.services.SellerOrderItemsService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
@PreAuthorize("hasAnyRole('CLIENT','ARTISAN')")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class OrderReadController {
    private final AccountService accounts;
    private final OrderReadService orders;
    private final ShipmentViewService shipments;
    private final DropOffService dropOff;
    private final CustomerPurchaseService purchases;
    private final SellerOrderItemsService sellerItems;
    public OrderReadController(AccountService accounts, OrderReadService orders, ShipmentViewService shipments,
                               DropOffService dropOff, CustomerPurchaseService purchases, SellerOrderItemsService sellerItems) {
        this.accounts = accounts; this.orders = orders; this.shipments = shipments; this.dropOff = dropOff;
        this.purchases = purchases; this.sellerItems = sellerItems;
    }
    @GetMapping("/customer/purchases")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Listar compras agrupadas do cliente autenticado")
    public Page<CustomerPurchaseService.View> customerPurchases(JwtAuthenticationToken authentication,
                                                                @PageableDefault(size = 20) Pageable pageable) {
        return purchases.list(accounts.getCurrent(authentication).getId(), pageable);
    }

    @GetMapping("/customer/purchases/{id}")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Consultar todos os pedidos de uma compra do cliente autenticado")
    public CustomerPurchaseService.View customerPurchase(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return purchases.get(accounts.getCurrent(authentication).getId(), id);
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
                                                    @RequestParam(required = false) br.com.ateliedigital.orders.enums.OrderStatus status,
                                                    @PageableDefault(size = 20) Pageable pageable) {
        return orders.sellerOrders(AccountService.keycloakId(authentication), status, pageable);
    }

    @GetMapping("/artisans/{id}")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar um pedido recebido pela loja do vendedor autenticado")
    public OrderReadService.View sellerOrder(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.sellerOrder(AccountService.keycloakId(authentication), id);
    }

    @GetMapping("/artisans/{id}/delivery-address")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar o endereço de entrega registrado no pedido da própria loja")
    public OrderReadService.DeliveryAddress sellerDeliveryAddress(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.sellerDeliveryAddress(AccountService.keycloakId(authentication), id);
    }

    @GetMapping("/customer/{id}/addresses")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Consultar os endereços registrados no pedido do cliente autenticado")
    public OrderReadService.ShippingAddresses customerAddresses(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.customerAddresses(accounts.getCurrent(authentication).getId(), id);
    }

    @GetMapping("/artisans/{id}/addresses")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar os endereços do pedido pertencente à loja do artesão autenticado")
    public OrderReadService.ShippingAddresses sellerAddresses(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return orders.sellerAddresses(AccountService.keycloakId(authentication), id);
    }

    @GetMapping("/artisans/{id}/items")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Listar produtos do pedido pertencente à loja do artesão autenticado")
    public List<SellerOrderItemsService.Item> sellerOrderItems(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return sellerItems.forSeller(AccountService.keycloakId(authentication), id);
    }

    @GetMapping("/artisans/{id}/shipment")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Consultar o frete de um pedido recebido pela loja")
    public ShipmentViewService.View sellerShipment(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return shipments.forSeller(AccountService.keycloakId(authentication), id);
    }

    @PostMapping("/artisans/{id}/drop-off")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(summary = "Confirmar entrega do pedido no ponto de coleta")
    public ShipmentViewService.View confirmDropOff(JwtAuthenticationToken authentication, @PathVariable UUID id) {
        return dropOff.confirm(AccountService.keycloakId(authentication), id);
    }
}
