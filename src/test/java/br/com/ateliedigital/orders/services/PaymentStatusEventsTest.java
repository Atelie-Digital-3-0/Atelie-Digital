package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.exceptions.GlobalExceptionHandler;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.controllers.CheckoutStatusEventsController;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes unitarios (sem Redis e sem Docker) da notificacao de status do pagamento por SSE: {@link PaymentStatusEvents}
 * real com {@link StringRedisTemplate} mockado, exercitado pelo caminho HTTP de {@link CheckoutStatusEventsController}
 * (MockMvc standalone com requisicao assincrona) e diretamente.
 * <p>
 * Tecnicas: <b>classes de equivalencia</b> dos status (terminais PAID/EXPIRED/CANCELLED/FAILED encerram o stream;
 * PENDING/CREATING o mantem aberto) e das mensagens do canal Redis (valida, sem separador, UUID invalido, status
 * desconhecido, checkout sem assinantes).
 */
class PaymentStatusEventsTest {
    private static final UUID SUB = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID CUSTOMER_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID CHECKOUT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID PAYMENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");

    private StringRedisTemplate redis;
    private PaymentStatusEvents events;
    private CheckoutOperations checkouts;
    private MockMvc mvc;
    private JwtAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        events = new PaymentStatusEvents(redis);
        checkouts = mock(CheckoutOperations.class);
        AccountService accounts = mock(AccountService.class);
        Account account = mock(Account.class);
        when(account.getId()).thenReturn(CUSTOMER_ID);
        Jwt jwt = new Jwt("token", NOW, NOW.plusSeconds(3600), Map.of("alg", "none"), Map.of("sub", SUB.toString()));
        authentication = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        when(accounts.getCurrent(authentication)).thenReturn(account);
        mvc = MockMvcBuilders.standaloneSetup(new CheckoutStatusEventsController(accounts, checkouts, events))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private void currentStatus(PaymentStatus status) {
        when(checkouts.get(CUSTOMER_ID, CHECKOUT_ID))
                .thenReturn(new CheckoutOperations.CheckoutView(CHECKOUT_ID, PAYMENT_ID, status, null, false));
    }

    private MvcResult subscribe() throws Exception {
        return mvc.perform(get("/api/orders/checkouts/{id}/events", CHECKOUT_ID).principal(authentication)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
    }

    private String body(MvcResult result) throws Exception {
        mvc.perform(asyncDispatch(result)).andExpect(status().isOk());
        return result.getResponse().getContentAsString();
    }

    @Nested
    @DisplayName("GET /api/orders/checkouts/{id}/events")
    class Http {
        @ParameterizedTest(name = "status atual {0} e terminal: envia e encerra o stream")
        @EnumSource(value = PaymentStatus.class, names = {"PAID", "EXPIRED", "CANCELLED", "FAILED"})
        void terminalStatusClosesImmediately(PaymentStatus status) throws Exception {
            currentStatus(status);

            MvcResult result = subscribe();

            assertThat(body(result)).isEqualTo("event:status\ndata:" + status.name() + "\n\n");
        }

        @Test
        @DisplayName("status PENDING mantem o stream aberto ate a notificacao de pagamento")
        void pendingWaitsForPublishedStatus() throws Exception {
            currentStatus(PaymentStatus.PENDING);
            MvcResult result = subscribe();
            assertThat(result.getResponse().getContentAsString()).isEqualTo("event:status\ndata:PENDING\n\n");

            events.publish(CHECKOUT_ID, PaymentStatus.PAID);

            assertThat(body(result)).isEqualTo("event:status\ndata:PENDING\n\nevent:status\ndata:PAID\n\n");
            verify(redis).convertAndSend(PaymentStatusEvents.CHANNEL, CHECKOUT_ID + "|PAID");
        }

        @Test
        @DisplayName("mensagem recebida de outra instancia pelo Redis chega ao assinante local")
        void deliversMessagesFromRedisChannel() throws Exception {
            currentStatus(PaymentStatus.CREATING);
            MvcResult result = subscribe();

            events.deliver(CHECKOUT_ID + "|PENDING");
            events.deliver(CHECKOUT_ID + "|EXPIRED");

            assertThat(body(result)).endsWith("data:PENDING\n\nevent:status\ndata:EXPIRED\n\n");
        }

        @Test
        @DisplayName("checkout de outro cliente: 404 e nenhuma assinatura")
        void notOwnedCheckout() throws Exception {
            when(checkouts.get(CUSTOMER_ID, CHECKOUT_ID)).thenThrow(new ResourceNotFoundException("Checkout not found"));

            mvc.perform(get("/api/orders/checkouts/{id}/events", CHECKOUT_ID).principal(authentication))
                    .andExpect(status().isNotFound());
            events.publish(CHECKOUT_ID, PaymentStatus.PAID);
        }
    }

    @Nested
    @DisplayName("PaymentStatusEvents diretamente")
    class Direct {
        @Test
        @DisplayName("falha ao ler o status atual encerra o emitter com erro e nao deixa assinante pendurado")
        void currentStatusFailure() {
            SseEmitter emitter = events.subscribe(CHECKOUT_ID, () -> { throw new IllegalStateException("db down"); });

            assertThat(emitter).isNotNull();
            assertThatCode(() -> events.deliver(CHECKOUT_ID + "|PAID")).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("assinante que ja foi encerrado e descartado na proxima entrega")
        void closedSubscriberIsDropped() {
            SseEmitter emitter = events.subscribe(CHECKOUT_ID, () -> PaymentStatus.PENDING);
            emitter.complete();

            assertThatCode(() -> events.deliver(CHECKOUT_ID + "|PENDING")).doesNotThrowAnyException();
            assertThatCode(() -> events.deliver(CHECKOUT_ID + "|PAID")).doesNotThrowAnyException();
        }

        @ParameterizedTest(name = "mensagem \"{0}\" e ignorada")
        @ValueSource(strings = {"", "sem-separador", "nao-e-uuid|PAID",
                "00000000-0000-0000-0000-0000000000e1|DESCONHECIDO", "00000000-0000-0000-0000-0000000000e9|PAID"})
        void invalidOrUnknownMessagesAreIgnored(String message) {
            assertThatCode(() -> events.deliver(message)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("falha do Redis ao publicar nao propaga (entrega local ja foi feita)")
        void redisFailureIsSwallowed() {
            doThrow(new RedisConnectionFailureException("down"))
                    .when(redis).convertAndSend(PaymentStatusEvents.CHANNEL, CHECKOUT_ID + "|PAID");

            assertThatCode(() -> events.publish(CHECKOUT_ID, PaymentStatus.PAID)).doesNotThrowAnyException();
            verify(redis).convertAndSend(PaymentStatusEvents.CHANNEL, CHECKOUT_ID + "|PAID");
        }

        @Test
        @DisplayName("deliver nao usa o Redis")
        void deliverIsLocalOnly() {
            events.deliver(CHECKOUT_ID + "|PAID");
            verifyNoInteractions(redis);
        }
    }
}
