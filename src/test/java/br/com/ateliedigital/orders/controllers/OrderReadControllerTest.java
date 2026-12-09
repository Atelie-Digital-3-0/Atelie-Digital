package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.exceptions.GlobalExceptionHandler;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.services.CustomerPurchaseService;
import br.com.ateliedigital.orders.services.DropOffService;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.SellerOrderItemsService;
import br.com.ateliedigital.orders.services.ShipmentViewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes de API (camada HTTP) de {@link OrderReadController}: MockMvc standalone, servicos mockados e o
 * {@link GlobalExceptionHandler} real, com o mesmo {@code SNAKE_CASE} do {@code application.yml}.
 * <p>
 * Tecnicas: <b>classes de equivalencia</b> por rota (sucesso, lista vazia, recurso inexistente/de outro usuario,
 * identificador invalido, filtro invalido) e <b>valores-limite</b> da paginacao (padrao 20, pagina/tamanho
 * informados). A autorizacao por papel (401/403) e coberta em {@code OrdersApiSecurityTest}, com a cadeia real.
 * <p>
 * Regra de acesso a recurso de outro usuario: o servico filtra pelo dono (cliente ou loja do vendedor) e responde
 * {@link ResourceNotFoundException}, portanto a API devolve <b>404</b> (nao revela a existencia do pedido).
 */
class OrderReadControllerTest {
    private static final UUID CUSTOMER_KEYCLOAK_ID = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID CUSTOMER_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID SELLER_KEYCLOAK_ID = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID CHECKOUT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID SKU_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final UUID SHIPMENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000301");
    private static final Instant CREATED_AT = Instant.parse("2026-11-20T12:00:00Z");

    private AccountService accounts;
    private OrderReadService orders;
    private ShipmentViewService shipments;
    private DropOffService dropOff;
    private CustomerPurchaseService purchases;
    private SellerOrderItemsService sellerItems;
    private MockMvc mvc;
    private JwtAuthenticationToken customer;
    private JwtAuthenticationToken seller;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountService.class);
        orders = mock(OrderReadService.class);
        shipments = mock(ShipmentViewService.class);
        dropOff = mock(DropOffService.class);
        purchases = mock(CustomerPurchaseService.class);
        sellerItems = mock(SellerOrderItemsService.class);
        JsonMapper jsonMapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .build();
        mvc = MockMvcBuilders.standaloneSetup(
                        new OrderReadController(accounts, orders, shipments, dropOff, purchases, sellerItems))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(jsonMapper))
                .build();
        customer = token(CUSTOMER_KEYCLOAK_ID.toString(), "ROLE_CLIENT");
        seller = token(SELLER_KEYCLOAK_ID.toString(), "ROLE_ARTISAN");
        Account account = mock(Account.class);
        when(account.getId()).thenReturn(CUSTOMER_ACCOUNT_ID);
        when(accounts.getCurrent(customer)).thenReturn(account);
    }

    @Nested
    @DisplayName("Cliente: GET /api/orders e /api/orders/customer")
    class CustomerOrders {
        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"/api/orders", "/api/orders/customer"})
        @DisplayName("200 com a pagina de pedidos da conta autenticada, em snake_case e tamanho padrao 20")
        void listsOrdersOfAuthenticatedAccount(String path) throws Exception {
            when(orders.customerOrders(eq(CUSTOMER_ACCOUNT_ID), any()))
                    .thenReturn(new PageImpl<>(List.of(view()), PageRequest.of(0, 20), 1));

            mvc.perform(get(path).principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(ORDER_ID.toString()))
                    .andExpect(jsonPath("$.content[0].checkout_id").value(CHECKOUT_ID.toString()))
                    .andExpect(jsonPath("$.content[0].store_id").value(STORE_ID.toString()))
                    .andExpect(jsonPath("$.content[0].status").value("PAID"))
                    .andExpect(jsonPath("$.content[0].products_amount").value(10000))
                    .andExpect(jsonPath("$.content[0].shipping_amount").value(2500))
                    .andExpect(jsonPath("$.content[0].total_amount").value(12500))
                    .andExpect(jsonPath("$.content[0].commission_amount").value(1000))
                    .andExpect(jsonPath("$.content[0].abacate_pay_fee_amount").value(80))
                    .andExpect(jsonPath("$.content[0].abacate_pay_fee_estimated").value(true))
                    .andExpect(jsonPath("$.content[0].customer_name").value("Maria Silva"))
                    .andExpect(jsonPath("$.content[0].productsAmount").doesNotExist())
                    .andExpect(jsonPath("$.total_elements").value(1));

            Pageable pageable = capturedCustomerPageable();
            assertThat(pageable.getPageNumber()).isZero();
            assertThat(pageable.getPageSize()).isEqualTo(20);
        }

        @Test
        @DisplayName("200 com pagina vazia quando o cliente ainda nao comprou")
        void emptyPage() throws Exception {
            when(orders.customerOrders(eq(CUSTOMER_ACCOUNT_ID), any()))
                    .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

            mvc.perform(get("/api/orders").principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").isEmpty())
                    .andExpect(jsonPath("$.total_elements").value(0));
        }

        @Test
        @DisplayName("repassa pagina, tamanho e ordenacao informados na query string")
        void forwardsPagination() throws Exception {
            when(orders.customerOrders(eq(CUSTOMER_ACCOUNT_ID), any()))
                    .thenReturn(new PageImpl<>(List.of(), PageRequest.of(2, 5), 10));

            mvc.perform(get("/api/orders/customer").principal(customer)
                            .param("page", "2").param("size", "5").param("sort", "createdAt,desc"))
                    .andExpect(status().isOk());

            Pageable pageable = capturedCustomerPageable();
            assertThat(pageable.getPageNumber()).isEqualTo(2);
            assertThat(pageable.getPageSize()).isEqualTo(5);
            assertThat(pageable.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        }

        @Test
        @DisplayName("404 quando o usuario autenticado ainda nao tem conta local (servico de pedidos nao e chamado)")
        void accountNotFound() throws Exception {
            JwtAuthenticationToken withoutAccount = token(UUID.randomUUID().toString(), "ROLE_CLIENT");
            when(accounts.getCurrent(withoutAccount)).thenThrow(new ResourceNotFoundException("Account not found"));

            mvc.perform(get("/api/orders").principal(withoutAccount))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Account not found"))
                    .andExpect(jsonPath("$.path").value("/api/orders"));
            verifyNoInteractions(orders);
        }

        private Pageable capturedCustomerPageable() {
            ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
            verify(orders).customerOrders(eq(CUSTOMER_ACCOUNT_ID), captor.capture());
            return captor.getValue();
        }
    }

    @Nested
    @DisplayName("Cliente: GET /api/orders/{id} e /api/orders/customer/{id}")
    class CustomerOrder {
        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"/api/orders/{id}", "/api/orders/customer/{id}"})
        @DisplayName("200 com o pedido do proprio cliente")
        void returnsOwnOrder(String path) throws Exception {
            when(orders.customerOrder(CUSTOMER_ACCOUNT_ID, ORDER_ID)).thenReturn(view());

            mvc.perform(get(path, ORDER_ID).principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(ORDER_ID.toString()))
                    .andExpect(jsonPath("$.total_amount").value(12500));
        }

        @Test
        @DisplayName("404 quando o pedido nao existe ou pertence a outro cliente")
        void otherCustomersOrderIsNotFound() throws Exception {
            when(orders.customerOrder(CUSTOMER_ACCOUNT_ID, ORDER_ID))
                    .thenThrow(new ResourceNotFoundException("Order not found"));

            mvc.perform(get("/api/orders/{id}", ORDER_ID).principal(customer))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.message").value("Order not found"));
        }

        @Test
        @DisplayName("400 quando o id nao e um UUID (servico nao e chamado)")
        void invalidId() throws Exception {
            mvc.perform(get("/api/orders/customer/{id}", "nao-e-uuid").principal(customer))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
            verifyNoInteractions(orders);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"/api/orders/{id}/shipment", "/api/orders/customer/{id}/shipment"})
        @DisplayName("200 com o frete da compra do cliente")
        void customerShipment(String path) throws Exception {
            when(shipments.forCustomer(CUSTOMER_ACCOUNT_ID, ORDER_ID)).thenReturn(shipment(null));

            mvc.perform(get(path, ORDER_ID).principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(SHIPMENT_ID.toString()))
                    .andExpect(jsonPath("$.status").value("LABEL_GENERATED"))
                    .andExpect(jsonPath("$.quoted_amount").value(2500))
                    .andExpect(jsonPath("$.actual_amount").isEmpty());
        }

        @Test
        @DisplayName("404 quando a compra ainda nao tem frete")
        void customerShipmentNotFound() throws Exception {
            when(shipments.forCustomer(CUSTOMER_ACCOUNT_ID, ORDER_ID))
                    .thenThrow(new ResourceNotFoundException("Shipment not found"));

            mvc.perform(get("/api/orders/{id}/shipment", ORDER_ID).principal(customer))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Shipment not found"));
        }

        @Test
        @DisplayName("200 com origem e destino registrados no pedido")
        void customerAddresses() throws Exception {
            when(orders.customerAddresses(CUSTOMER_ACCOUNT_ID, ORDER_ID)).thenReturn(addresses());

            mvc.perform(get("/api/orders/customer/{id}/addresses", ORDER_ID).principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.origin.postal_code").value("59900000"))
                    .andExpect(jsonPath("$.destination.city").value("Natal"))
                    .andExpect(jsonPath("$.destination.state").value("RN"));
        }
    }

    @Nested
    @DisplayName("Cliente: compras agrupadas (/api/orders/customer/purchases)")
    class CustomerPurchases {
        @Test
        @DisplayName("200 com a pagina de compras e os itens de cada pedido")
        void listsPurchases() throws Exception {
            when(purchases.list(eq(CUSTOMER_ACCOUNT_ID), any()))
                    .thenReturn(new PageImpl<>(List.of(purchase()), PageRequest.of(0, 20), 1));

            mvc.perform(get("/api/orders/customer/purchases").principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(CHECKOUT_ID.toString()))
                    .andExpect(jsonPath("$.content[0].created_at").exists())
                    .andExpect(jsonPath("$.content[0].orders[0].store_id").value(STORE_ID.toString()))
                    .andExpect(jsonPath("$.content[0].orders[0].items[0].unit_price_in_cents").value(5000))
                    .andExpect(jsonPath("$.content[0].orders[0].items[0].quantity").value(2))
                    .andExpect(jsonPath("$.content[0].orders[0].items[0].subtotal").value(10000));

            ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
            verify(purchases).list(eq(CUSTOMER_ACCOUNT_ID), captor.capture());
            assertThat(captor.getValue().getPageSize()).isEqualTo(20);
        }

        @Test
        @DisplayName("200 com uma compra do cliente")
        void getsPurchase() throws Exception {
            when(purchases.get(CUSTOMER_ACCOUNT_ID, CHECKOUT_ID)).thenReturn(purchase());

            mvc.perform(get("/api/orders/customer/purchases/{id}", CHECKOUT_ID).principal(customer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total_amount").value(12500))
                    .andExpect(jsonPath("$.orders[0].status").value("PAID"));
        }

        @Test
        @DisplayName("404 quando a compra e de outro cliente")
        void otherCustomersPurchase() throws Exception {
            when(purchases.get(CUSTOMER_ACCOUNT_ID, CHECKOUT_ID))
                    .thenThrow(new ResourceNotFoundException("Purchase not found"));

            mvc.perform(get("/api/orders/customer/purchases/{id}", CHECKOUT_ID).principal(customer))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Vendedor: /api/orders/artisans/**")
    class Seller {
        @Test
        @DisplayName("200 com os pedidos da loja, sem filtro de status (status nulo)")
        void listsWithoutFilter() throws Exception {
            when(orders.sellerOrders(eq(SELLER_KEYCLOAK_ID), isNull(), any()))
                    .thenReturn(new PageImpl<>(List.of(view()), PageRequest.of(0, 20), 1));

            mvc.perform(get("/api/orders/artisans").principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].customer_name").value("Maria Silva"));
            verifyNoInteractions(accounts);
        }

        @Test
        @DisplayName("repassa o filtro de status e a paginacao")
        void forwardsStatusFilter() throws Exception {
            when(orders.sellerOrders(eq(SELLER_KEYCLOAK_ID), eq(OrderStatus.SHIPPED), any()))
                    .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 10), 10));

            mvc.perform(get("/api/orders/artisans").principal(seller)
                            .param("status", "SHIPPED").param("page", "1").param("size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").isEmpty());

            ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
            verify(orders).sellerOrders(eq(SELLER_KEYCLOAK_ID), eq(OrderStatus.SHIPPED), captor.capture());
            assertThat(captor.getValue().getPageNumber()).isEqualTo(1);
            assertThat(captor.getValue().getPageSize()).isEqualTo(10);
        }

        @Test
        @DisplayName("400 quando o status do filtro nao existe")
        void invalidStatusFilter() throws Exception {
            mvc.perform(get("/api/orders/artisans").principal(seller).param("status", "EXTRAVIADO"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(orders);
        }

        @Test
        @DisplayName("401 quando o sub do JWT nao e um UUID do Keycloak")
        void subjectIsNotUuid() throws Exception {
            mvc.perform(get("/api/orders/artisans").principal(token("service-account", "ROLE_ARTISAN")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("JWT subject is not a Keycloak UUID"));
            verifyNoInteractions(orders);
        }

        @Test
        @DisplayName("200 com um pedido da propria loja e 404 para pedido de outra loja")
        void sellerOrder() throws Exception {
            UUID otherStoreOrder = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
            when(orders.sellerOrder(SELLER_KEYCLOAK_ID, ORDER_ID)).thenReturn(view());
            when(orders.sellerOrder(SELLER_KEYCLOAK_ID, otherStoreOrder))
                    .thenThrow(new ResourceNotFoundException("Order not found"));

            mvc.perform(get("/api/orders/artisans/{id}", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.commission_amount").value(1000));
            mvc.perform(get("/api/orders/artisans/{id}", otherStoreOrder).principal(seller))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("200 com o endereco de entrega do pedido")
        void deliveryAddress() throws Exception {
            when(orders.sellerDeliveryAddress(SELLER_KEYCLOAK_ID, ORDER_ID)).thenReturn(addresses().destination());

            mvc.perform(get("/api/orders/artisans/{id}/delivery-address", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.postal_code").value("59000000"))
                    .andExpect(jsonPath("$.street").value("Av. Brasil"))
                    .andExpect(jsonPath("$.neighborhood").value("Centro"));
        }

        @Test
        @DisplayName("200 com origem e destino do pedido da loja")
        void sellerAddresses() throws Exception {
            when(orders.sellerAddresses(SELLER_KEYCLOAK_ID, ORDER_ID)).thenReturn(addresses());

            mvc.perform(get("/api/orders/artisans/{id}/addresses", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.origin.city").value("Pau dos Ferros"))
                    .andExpect(jsonPath("$.destination.number").value("100"));
        }

        @Test
        @DisplayName("200 com os itens do pedido e lista vazia quando nao ha itens")
        void items() throws Exception {
            when(sellerItems.forSeller(SELLER_KEYCLOAK_ID, ORDER_ID)).thenReturn(List.of(
                    new SellerOrderItemsService.Item(PRODUCT_ID, SKU_ID, "Bolsa de croche", "Azul / M", 5000, 2, 10000)));
            UUID emptyOrder = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
            when(sellerItems.forSeller(SELLER_KEYCLOAK_ID, emptyOrder)).thenReturn(List.of());

            mvc.perform(get("/api/orders/artisans/{id}/items", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].product_id").value(PRODUCT_ID.toString()))
                    .andExpect(jsonPath("$[0].sku_id").value(SKU_ID.toString()))
                    .andExpect(jsonPath("$[0].name").value("Bolsa de croche"))
                    .andExpect(jsonPath("$[0].unit_price_in_cents").value(5000));
            mvc.perform(get("/api/orders/artisans/{id}/items", emptyOrder).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isEmpty());
        }

        @Test
        @DisplayName("200 com o frete do pedido da loja")
        void sellerShipment() throws Exception {
            when(shipments.forSeller(SELLER_KEYCLOAK_ID, ORDER_ID)).thenReturn(shipment(2350L));

            mvc.perform(get("/api/orders/artisans/{id}/shipment", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.actual_amount").value(2350));
        }

        @Test
        @DisplayName("POST drop-off: 200 com o frete atualizado")
        void confirmDropOff() throws Exception {
            when(dropOff.confirm(SELLER_KEYCLOAK_ID, ORDER_ID))
                    .thenReturn(new ShipmentViewService.View(SHIPMENT_ID, ShipmentStatus.SHIPPED, 2500, 2350L));

            mvc.perform(post("/api/orders/artisans/{id}/drop-off", ORDER_ID).principal(seller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SHIPPED"));
            verify(dropOff).confirm(SELLER_KEYCLOAK_ID, ORDER_ID);
        }

        @Test
        @DisplayName("POST drop-off: 409 quando a etiqueta ainda nao foi gerada")
        void dropOffConflict() throws Exception {
            when(dropOff.confirm(SELLER_KEYCLOAK_ID, ORDER_ID))
                    .thenThrow(new RuleConflit("Shipment label is not generated"));

            mvc.perform(post("/api/orders/artisans/{id}/drop-off", ORDER_ID).principal(seller))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Shipment label is not generated"));
        }
    }

    static OrderReadService.View view() {
        return new OrderReadService.View(ORDER_ID, CHECKOUT_ID, STORE_ID, OrderStatus.PAID, 10000, 2500, 12500,
                1000, 80, true, "Maria Silva");
    }

    static OrderReadService.ShippingAddresses addresses() {
        return new OrderReadService.ShippingAddresses(
                new OrderReadService.DeliveryAddress("59900000", "Rua Principal", "10", "Centro", "Pau dos Ferros", "RN"),
                new OrderReadService.DeliveryAddress("59000000", "Av. Brasil", "100", "Centro", "Natal", "RN"));
    }

    private static ShipmentViewService.View shipment(Long actualAmount) {
        return new ShipmentViewService.View(SHIPMENT_ID, ShipmentStatus.LABEL_GENERATED, 2500, actualAmount);
    }

    private static CustomerPurchaseService.View purchase() {
        var item = new CustomerPurchaseService.Item(PRODUCT_ID, SKU_ID, "Bolsa de croche", "Azul / M", 5000, 2, 10000);
        var order = new CustomerPurchaseService.StoreOrder(ORDER_ID, STORE_ID, OrderStatus.PAID, 10000, 2500, 12500,
                List.of(item));
        return new CustomerPurchaseService.View(CHECKOUT_ID, CREATED_AT, 10000, 2500, 12500, List.of(order));
    }

    static JwtAuthenticationToken token(String subject, String role) {
        Jwt jwt = new Jwt("token", CREATED_AT, CREATED_AT.plusSeconds(3600), Map.of("alg", "none"), Map.of("sub", subject));
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(role)));
    }
}
