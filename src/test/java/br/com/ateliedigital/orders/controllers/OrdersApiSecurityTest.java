package br.com.ateliedigital.orders.controllers;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.security.AccountCompletionInterceptor;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.services.CheckoutCancellationService;
import br.com.ateliedigital.orders.services.CheckoutOperations;
import br.com.ateliedigital.orders.services.CustomerPurchaseService;
import br.com.ateliedigital.orders.services.DropOffService;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import br.com.ateliedigital.orders.services.SandboxShipmentSimulation;
import br.com.ateliedigital.orders.services.SellerOrderItemsService;
import br.com.ateliedigital.orders.services.ShipmentLabelService;
import br.com.ateliedigital.orders.services.ShipmentViewService;
import br.com.ateliedigital.orders.services.ShippingQuoteService;
import br.com.ateliedigital.security.SecurityConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes de API do modulo orders com a cadeia de seguranca real ({@link SecurityConfiguration}) e o Jackson do
 * {@code application.yml} ({@code @WebMvcTest}, sem banco e sem Docker). Os servicos sao mockados.
 * <p>
 * Tecnica: <b>tabela de decisao</b> autenticacao x papel x rota (sem token -> 401; papel errado -> 403; papel
 * certo -> 2xx), mais os ramos de status HTTP de {@link CheckoutApiController} (201/202/200) e a escolha do segredo
 * do webhook em {@link AbacatePayWebhookController} (cabecalho x query string).
 */
@WebMvcTest(controllers = {OrderReadController.class, CheckoutApiController.class, AbacatePayWebhookController.class,
        ShipmentLabelController.class, SandboxShipmentController.class})
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = {
        "atelie.orders.enabled=true",
        "atelie.orders.melhorenvio.labels.enabled=true",
        "atelie.orders.melhorenvio.sandbox-simulation.enabled=true"})
class OrdersApiSecurityTest {
    private static final UUID CLIENT_SUB = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID ARTISAN_SUB = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID CHECKOUT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID PAYMENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID ADDRESS_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a9");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID SKU_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final String INVOICE_KEY = "1".repeat(44);

    @Autowired MockMvc mvc;
    @MockitoBean AccountService accounts;
    @MockitoBean OrderReadService orders;
    @MockitoBean ShipmentViewService shipments;
    @MockitoBean DropOffService dropOff;
    @MockitoBean CustomerPurchaseService purchases;
    @MockitoBean SellerOrderItemsService sellerItems;
    @MockitoBean CheckoutOperations checkouts;
    @MockitoBean ShippingQuoteService quotes;
    @MockitoBean CheckoutCancellationService cancellation;
    @MockitoBean PaymentWebhookIngestion ingestion;
    @MockitoBean ShipmentLabelService labels;
    @MockitoBean SandboxShipmentSimulation sandbox;
    @MockitoBean AccountCompletionInterceptor accountCompletion;

    @BeforeEach
    void setUp() throws Exception {
        when(accountCompletion.preHandle(any(), any(), any())).thenReturn(true);
        Account account = org.mockito.Mockito.mock(Account.class);
        when(account.getId()).thenReturn(ACCOUNT_ID);
        when(accounts.getCurrent(any())).thenReturn(account);
    }

    @Nested
    @DisplayName("Autenticacao e papeis")
    class Authorization {
        @ParameterizedTest(name = "{0} {1} sem token -> 401")
        @CsvSource({
                "GET,/api/orders",
                "GET,/api/orders/customer/purchases",
                "GET,/api/orders/artisans",
                "POST,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/drop-off",
                "POST,/api/orders/checkouts/quotes",
                "GET,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/label"})
        void anonymousIsUnauthorized(String method, String path) throws Exception {
            MockHttpServletRequestBuilder request = "GET".equals(method) ? get(path) : post(path);
            mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            verifyNoInteractions(orders, checkouts, quotes, dropOff, labels);
        }

        @ParameterizedTest(name = "CLIENT em {0} {1} -> 403")
        @CsvSource({
                "GET,/api/orders/artisans",
                "GET,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/items",
                "POST,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/drop-off",
                "GET,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/label",
                "POST,/api/orders/artisans/00000000-0000-0000-0000-0000000000d1/sandbox-label"})
        void clientCannotUseSellerRoutes(String method, String path) throws Exception {
            MockHttpServletRequestBuilder request = "GET".equals(method) ? get(path) : post(path);
            mvc.perform(request.with(client()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Access denied"));
            verifyNoInteractions(orders, sellerItems, dropOff, labels, sandbox);
        }

        @ParameterizedTest(name = "ARTISAN em {0} {1} -> 403")
        @CsvSource({
                "GET,/api/orders",
                "GET,/api/orders/customer/00000000-0000-0000-0000-0000000000d1",
                "GET,/api/orders/customer/purchases",
                "POST,/api/orders/checkouts/00000000-0000-0000-0000-0000000000e1/cancel"})
        void artisanCannotUseCustomerRoutes(String method, String path) throws Exception {
            MockHttpServletRequestBuilder request = "GET".equals(method) ? get(path) : post(path);
            mvc.perform(request.with(artisan()))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(orders, purchases, cancellation);
        }

        @Test
        @DisplayName("token sem nenhum papel conhecido -> 403 mesmo nas rotas de leitura")
        void tokenWithoutRoles() throws Exception {
            mvc.perform(get("/api/orders").with(jwt().jwt(j -> j.subject(CLIENT_SUB.toString()))))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("CLIENT le os proprios pedidos: 200 em snake_case com o Jackson da aplicacao")
        void clientReadsOrdersWithApplicationJackson() throws Exception {
            when(orders.customerOrders(eq(ACCOUNT_ID), any())).thenReturn(new PageImpl<>(List.of(
                    new OrderReadService.View(ORDER_ID, CHECKOUT_ID, STORE_ID, OrderStatus.PAID, 10000, 2500, 12500,
                            1000, 80, false, "Maria")), PageRequest.of(0, 20), 1));

            mvc.perform(get("/api/orders").with(client()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].checkout_id").value(CHECKOUT_ID.toString()))
                    .andExpect(jsonPath("$.content[0].abacate_pay_fee_estimated").value(false))
                    .andExpect(jsonPath("$.content[0].checkoutId").doesNotExist());
        }

        @Test
        @DisplayName("ARTISAN le os pedidos da loja usando o sub do JWT como identidade")
        void artisanReadsStoreOrders() throws Exception {
            when(orders.sellerOrders(eq(ARTISAN_SUB), isNull(), any()))
                    .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

            mvc.perform(get("/api/orders/artisans").with(artisan()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").isEmpty());
            verify(orders).sellerOrders(eq(ARTISAN_SUB), isNull(), any());
        }
    }

    @Nested
    @DisplayName("Checkout: /api/orders/checkouts")
    class Checkout {
        private static final String BODY = """
                {"address_id":"00000000-0000-0000-0000-0000000000a9",
                 "items":[{"product_id":"00000000-0000-0000-0000-000000000101",
                           "sku_id":"00000000-0000-0000-0000-000000000201","quantity":2}],
                 "shipping_selections":[{"store_id":"00000000-0000-0000-0000-0000000000f1",
                           "quote_id":"00000000-0000-0000-0000-0000000000f2","service_id":"1"}]}
                """;

        @ParameterizedTest(name = "pagamento {0}, criado={1} -> HTTP {2}")
        @CsvSource({
                "PENDING,true,201",
                "PENDING,false,200",
                "PAID,false,200",
                "CREATING,true,202",
                "CREATION_UNKNOWN,false,202"})
        void createStatusFollowsPaymentState(PaymentStatus paymentStatus, boolean created, int httpStatus)
                throws Exception {
            when(checkouts.create(eq(ACCOUNT_ID), eq("key-1"), any())).thenReturn(
                    new CheckoutOperations.CheckoutView(CHECKOUT_ID, PAYMENT_ID, paymentStatus, "000201br", created));

            mvc.perform(post("/api/orders/checkouts").with(client()).header("Idempotency-Key", "key-1")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().is(httpStatus))
                    .andExpect(jsonPath("$.checkout_id").value(CHECKOUT_ID.toString()))
                    .andExpect(jsonPath("$.payment_status").value(paymentStatus.name()))
                    .andExpect(jsonPath("$.br_code").value("000201br"));
        }

        @Test
        @DisplayName("o corpo em snake_case chega ao servico como CheckoutRequest")
        void createBindsRequestBody() throws Exception {
            when(checkouts.create(eq(ACCOUNT_ID), eq("key-2"), any())).thenReturn(
                    new CheckoutOperations.CheckoutView(CHECKOUT_ID, PAYMENT_ID, PaymentStatus.PENDING, null, true));

            mvc.perform(post("/api/orders/checkouts").with(client()).header("Idempotency-Key", "key-2")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isCreated());

            var captor = org.mockito.ArgumentCaptor.forClass(CheckoutRequest.class);
            verify(checkouts).create(eq(ACCOUNT_ID), eq("key-2"), captor.capture());
            org.assertj.core.api.Assertions.assertThat(captor.getValue().addressId()).isEqualTo(ADDRESS_ID);
            org.assertj.core.api.Assertions.assertThat(captor.getValue().items())
                    .containsExactly(new CheckoutRequest.Item(PRODUCT_ID, SKU_ID, 2));
        }

        @Test
        @DisplayName("400 quando o corpo e malformado (servico nao e chamado)")
        void malformedBody() throws Exception {
            mvc.perform(post("/api/orders/checkouts").with(client()).header("Idempotency-Key", "key-3")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"items\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Malformed or unreadable request body"));
            verifyNoInteractions(checkouts);
        }

        @Test
        @DisplayName("400 quando falta o cabecalho Idempotency-Key (servico nao e chamado)")
        void missingIdempotencyKey() throws Exception {
            mvc.perform(post("/api/orders/checkouts").with(client())
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(checkouts);
        }

        @ParameterizedTest(name = "GET {0}")
        @CsvSource({"/api/orders/checkouts/00000000-0000-0000-0000-0000000000e1",
                "/api/orders/checkouts/00000000-0000-0000-0000-0000000000e1/payment"})
        void getCheckout(String path) throws Exception {
            when(checkouts.get(ACCOUNT_ID, CHECKOUT_ID)).thenReturn(
                    new CheckoutOperations.CheckoutView(CHECKOUT_ID, PAYMENT_ID, PaymentStatus.PAID, null, false));

            mvc.perform(get(path).with(client()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payment_id").value(PAYMENT_ID.toString()))
                    .andExpect(jsonPath("$.payment_status").value("PAID"));
        }

        @Test
        @DisplayName("404 quando o checkout e de outro cliente")
        void getOtherCustomersCheckout() throws Exception {
            when(checkouts.get(ACCOUNT_ID, CHECKOUT_ID))
                    .thenThrow(new br.com.ateliedigital.exceptions.ResourceNotFoundException("Checkout not found"));

            mvc.perform(get("/api/orders/checkouts/{id}", CHECKOUT_ID).with(client()))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("POST /quotes devolve as opcoes de frete por loja")
        void quotes() throws Exception {
            Instant expires = Instant.parse("2026-11-20T13:00:00Z");
            when(quotes.quote(eq(ACCOUNT_ID), any())).thenReturn(List.of(
                    new ShippingQuoteService.Option(STORE_ID, UUID.fromString("00000000-0000-0000-0000-0000000000f2"),
                            "1", "Correios", 2500, 5, expires)));

            mvc.perform(post("/api/orders/checkouts/quotes").with(client()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"address_id\":\"" + ADDRESS_ID + "\",\"items\":[]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].carrier").value("Correios"))
                    .andExpect(jsonPath("$[0].price_in_cents").value(2500))
                    .andExpect(jsonPath("$[0].delivery_days").value(5));
        }

        @ParameterizedTest(name = "cancelamento {0} -> HTTP {1}")
        @CsvSource({"CANCEL_REQUESTED,202", "CANCELLED,200", "PAID,200"})
        void cancelStatus(CheckoutStatus result, int httpStatus) throws Exception {
            when(cancellation.request(ACCOUNT_ID, CHECKOUT_ID)).thenReturn(result);

            mvc.perform(post("/api/orders/checkouts/{id}/cancel", CHECKOUT_ID).with(client()))
                    .andExpect(status().is(httpStatus))
                    .andExpect(jsonPath("$").value(result.name()));
        }

        @Test
        @DisplayName("409 quando o checkout nao pode mais ser cancelado")
        void cancelConflict() throws Exception {
            when(cancellation.request(ACCOUNT_ID, CHECKOUT_ID))
                    .thenThrow(new br.com.ateliedigital.exceptions.RuleConflit("Checkout already paid"));

            mvc.perform(post("/api/orders/checkouts/{id}/cancel", CHECKOUT_ID).with(client()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Checkout already paid"));
        }
    }

    @Nested
    @DisplayName("Webhook AbacatePay: POST /api/orders/webhooks/abacatepay (publico)")
    class Webhook {
        private static final String PATH = "/api/orders/webhooks/abacatepay";
        private static final String BODY = "{\"event\":\"billing.paid\"}";

        @Test
        @DisplayName("sem token: 200 e repassa o corpo original e o segredo do cabecalho")
        void headerSecret() throws Exception {
            mvc.perform(post(PATH).header("X-Webhook-Secret", "s3cret").header("X-Webhook-Signature", "sig")
                            .param("webhookSecret", "ignored").contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isOk());
            verify(ingestion).receive(BODY.getBytes(StandardCharsets.UTF_8), "s3cret", "sig");
        }

        @Test
        @DisplayName("cabecalho em branco: usa o segredo da query string")
        void blankHeaderFallsBackToQuery() throws Exception {
            mvc.perform(post(PATH).header("X-Webhook-Secret", " ").header("X-Webhook-Signature", "sig")
                            .param("webhookSecret", "from-url").contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isOk());
            verify(ingestion).receive(BODY.getBytes(StandardCharsets.UTF_8), "from-url", "sig");
        }

        @Test
        @DisplayName("sem cabecalho de segredo: usa a query string")
        void missingHeaderFallsBackToQuery() throws Exception {
            mvc.perform(post(PATH).header("X-Webhook-Signature", "sig").param("webhookSecret", "from-url")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isOk());
            verify(ingestion).receive(BODY.getBytes(StandardCharsets.UTF_8), "from-url", "sig");
        }

        @Test
        @DisplayName("400 quando falta o cabecalho X-Webhook-Signature (ingestao nao e chamada)")
        void missingSignature() throws Exception {
            mvc.perform(post(PATH).header("X-Webhook-Secret", "s3cret")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(ingestion);
        }

        @Test
        @DisplayName("autenticacao do webhook invalida -> 401")
        void invalidAuthentication() throws Exception {
            doThrow(new SecurityException("invalid")).when(ingestion).receive(any(), any(), any());

            mvc.perform(post(PATH).header("X-Webhook-Secret", "bad").header("X-Webhook-Signature", "bad")
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid webhook authentication"));
        }
    }

    @Nested
    @DisplayName("Etiqueta e simulacao de frete do vendedor")
    class Labels {
        private static final String PATH = "/api/orders/artisans/{id}/label";

        @Test
        @DisplayName("GET devolve a etiqueta da loja")
        void view() throws Exception {
            when(labels.view(ARTISAN_SUB, ORDER_ID))
                    .thenReturn(new ShipmentLabelService.View(ShipmentStatus.LABEL_GENERATED, "https://print", 2350L));

            mvc.perform(get(PATH, ORDER_ID).with(artisan()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("LABEL_GENERATED"))
                    .andExpect(jsonPath("$.print_url").value("https://print"))
                    .andExpect(jsonPath("$.actual_amount").value(2350));
        }

        @Test
        @DisplayName("POST gera a etiqueta com chave da NF-e e inscricao estadual validas")
        void create() throws Exception {
            when(labels.create(ARTISAN_SUB, ORDER_ID, INVOICE_KEY, "ISENTO"))
                    .thenReturn(new ShipmentLabelService.View(ShipmentStatus.LABEL_PURCHASED, null, 2500L));

            mvc.perform(post(PATH, ORDER_ID).with(artisan()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"invoice_key\":\"" + INVOICE_KEY + "\",\"state_register\":\"ISENTO\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("LABEL_PURCHASED"));
        }

        @ParameterizedTest(name = "chave da NF-e \"{0}\" -> 400")
        @CsvSource({"123", "'11111111111111111111111111111111111111111111x'", "'1111111111111111111111111111111111111111111'"})
        void invalidInvoiceKey(String invoiceKey) throws Exception {
            mvc.perform(post(PATH, ORDER_ID).with(artisan()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"invoice_key\":\"" + invoiceKey + "\"}"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(labels);
        }

        @Test
        @DisplayName("inscricao estadual com 21 caracteres -> 400 (limite e 20)")
        void stateRegisterTooLong() throws Exception {
            mvc.perform(post(PATH, ORDER_ID).with(artisan()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"invoice_key\":\"" + INVOICE_KEY + "\",\"state_register\":\"" + "A".repeat(21) + "\"}"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(labels);
        }

        @Test
        @DisplayName("POST /print e /reconcile delegam ao servico de etiquetas")
        void printAndReconcile() throws Exception {
            var view = new ShipmentLabelService.View(ShipmentStatus.LABEL_GENERATED, "https://print/2", 2350L);
            when(labels.refreshPrint(ARTISAN_SUB, ORDER_ID)).thenReturn(view);
            when(labels.reconcile(ARTISAN_SUB, ORDER_ID)).thenReturn(view);

            mvc.perform(post(PATH + "/print", ORDER_ID).with(artisan()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.print_url").value("https://print/2"));
            mvc.perform(post(PATH + "/reconcile", ORDER_ID).with(artisan()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LABEL_GENERATED"));
            verify(labels).refreshPrint(ARTISAN_SUB, ORDER_ID);
            verify(labels).reconcile(ARTISAN_SUB, ORDER_ID);
        }

        @ParameterizedTest(name = "frete simulado em {0}")
        @EnumSource(value = ShipmentStatus.class, names = {"LABEL_GENERATED", "SHIPPED"})
        void sandboxLabel(ShipmentStatus shipmentStatus) throws Exception {
            when(sandbox.generateTestLabel(ARTISAN_SUB, ORDER_ID))
                    .thenReturn(new ShipmentViewService.View(ORDER_ID, shipmentStatus, 2500, null));

            mvc.perform(post("/api/orders/artisans/{id}/sandbox-label", ORDER_ID).with(artisan()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(shipmentStatus.name()))
                    .andExpect(jsonPath("$.quoted_amount").value(2500));
        }
    }

    private static JwtRequestPostProcessor client() {
        return jwt().jwt(j -> j.subject(CLIENT_SUB.toString())).authorities(new SimpleGrantedAuthority("ROLE_CLIENT"));
    }

    private static JwtRequestPostProcessor artisan() {
        return jwt().jwt(j -> j.subject(ARTISAN_SUB.toString())).authorities(new SimpleGrantedAuthority("ROLE_ARTISAN"));
    }
}
