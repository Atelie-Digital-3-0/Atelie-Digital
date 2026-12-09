package br.com.ateliedigital.orders.messaging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Teste unitario (sem RabbitMQ e sem Docker) do publicador de expiracao de pagamento: {@link RabbitTemplate}
 * mockado e {@link Clock} fixo. O teste com broker real continua em {@code RabbitPaymentExpirationPublisherTest}.
 * <p>
 * Tecnicas: <b>valores-limite</b> do TTL (expiracao no passado -> 1 ms; tentativa 1..3; atraso de 1 ms a 5 min) e
 * <b>tabela de decisao</b> da confirmacao do broker (ack + roteada -> ok; nack; devolvida; falha; interrupcao).
 */
class RabbitPaymentExpirationPublisherUnitTest {
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");
    private static final UUID PAYMENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKOUT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    private RabbitTemplate rabbit;
    private RabbitPaymentExpirationPublisher publisher;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        rabbit = mock(RabbitTemplate.class);
        publisher = new RabbitPaymentExpirationPublisher(rabbit, mapper, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    /** Simula a resposta do broker completando (ou nao) a confirmacao associada a mensagem. */
    private void brokerAnswers(Consumer<CorrelationData> answer) {
        doAnswer(invocation -> {
            answer.accept(invocation.getArgument(3, CorrelationData.class));
            return null;
        }).when(rabbit).send(eq("orders.payment.delay"), eq("wait"), any(Message.class), any(CorrelationData.class));
    }

    private static void ack(CorrelationData correlation) {
        correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
    }

    private Message sentMessage() {
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq("orders.payment.delay"), eq("wait"), captor.capture(), any(CorrelationData.class));
        return captor.getValue();
    }

    @Nested
    @DisplayName("publish")
    class Publish {
        @Test
        @DisplayName("mensagem persistente em JSON com TTL = tempo ate a expiracao e tentativa 0")
        void publishesPersistentMessageWithTtl() {
            brokerAnswers(RabbitPaymentExpirationPublisherUnitTest::ack);

            publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusSeconds(900));

            Message message = sentMessage();
            MessageProperties properties = message.getMessageProperties();
            assertThat(properties.getExpiration()).isEqualTo("900000");
            assertThat(properties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
            assertThat(properties.getContentType()).isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
            JsonNode json = mapper.readTree(message.getBody());
            assertThat(json.get("paymentId").asString()).isEqualTo(PAYMENT_ID.toString());
            assertThat(json.get("checkoutId").asString()).isEqualTo(CHECKOUT_ID.toString());
            assertThat(json.get("expiresAt").asString()).isEqualTo("2026-11-20T12:15:00Z");
            assertThat(json.get("attempt").asInt()).isZero();
            assertThat(json.get("schemaVersion").asInt()).isEqualTo(1);
            assertThat(UUID.fromString(json.get("eventId").asString())).isNotNull();
        }

        @ParameterizedTest(name = "expira em {0} ms a partir de agora -> TTL {1}")
        @MethodSource("br.com.ateliedigital.orders.messaging.RabbitPaymentExpirationPublisherUnitTest#ttlBoundaries")
        void ttlNeverBelowOneMillisecond(long offsetMillis, String expectedTtl) {
            brokerAnswers(RabbitPaymentExpirationPublisherUnitTest::ack);

            publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusMillis(offsetMillis));

            assertThat(sentMessage().getMessageProperties().getExpiration()).isEqualTo(expectedTtl);
        }

        @Test
        @DisplayName("identidade incompleta -> IllegalArgumentException sem enviar nada")
        void requiresIdentity() {
            Instant expires = NOW.plusSeconds(60);
            assertThatThrownBy(() -> publisher.publish(null, CHECKOUT_ID, expires)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Expiration identity required");
            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, null, expires)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, CHECKOUT_ID, null)).isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(rabbit);
        }
    }

    static Stream<Arguments> ttlBoundaries() {
        return Stream.of(
                Arguments.of(-60_000L, "1"),
                Arguments.of(0L, "1"),
                Arguments.of(1L, "1"),
                Arguments.of(2L, "2"));
    }

    @Nested
    @DisplayName("retry")
    class Retry {
        @ParameterizedTest(name = "tentativa {0} valida")
        @ValueSource(ints = {1, 2, 3})
        void validAttempts(int attempt) {
            brokerAnswers(RabbitPaymentExpirationPublisherUnitTest::ack);

            publisher.retry(PAYMENT_ID, CHECKOUT_ID, NOW, attempt, Duration.ofSeconds(30));

            Message message = sentMessage();
            assertThat(message.getMessageProperties().getExpiration()).isEqualTo("30000");
            assertThat(mapper.readTree(message.getBody()).get("attempt").asInt()).isEqualTo(attempt);
        }

        @ParameterizedTest(name = "atraso {0} valido")
        @ValueSource(strings = {"PT0.001S", "PT5M"})
        void delayBoundaries(String delay) {
            brokerAnswers(RabbitPaymentExpirationPublisherUnitTest::ack);

            publisher.retry(PAYMENT_ID, CHECKOUT_ID, NOW, 1, Duration.parse(delay));

            assertThat(sentMessage().getMessageProperties().getExpiration())
                    .isEqualTo(Long.toString(Duration.parse(delay).toMillis()));
        }

        @ParameterizedTest(name = "tentativa {0} invalida")
        @ValueSource(ints = {-1, 0, 4})
        void invalidAttempts(int attempt) {
            assertThatThrownBy(() -> publisher.retry(PAYMENT_ID, CHECKOUT_ID, NOW, attempt, Duration.ofSeconds(30)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid expiration retry");
            verifyNoInteractions(rabbit);
        }

        @ParameterizedTest(name = "atraso {0} invalido")
        @ValueSource(strings = {"PT0S", "-PT1S", "PT5M0.001S", "PT1H"})
        void invalidDelays(String delay) {
            assertThatThrownBy(() -> publisher.retry(PAYMENT_ID, CHECKOUT_ID, NOW, 1, Duration.parse(delay)))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(rabbit);
        }

        @Test
        @DisplayName("atraso nulo ou identidade incompleta -> IllegalArgumentException")
        void nullArguments() {
            Duration delay = Duration.ofSeconds(1);
            assertThatThrownBy(() -> publisher.retry(PAYMENT_ID, CHECKOUT_ID, NOW, 1, null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> publisher.retry(null, CHECKOUT_ID, NOW, 1, delay)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> publisher.retry(PAYMENT_ID, null, NOW, 1, delay)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> publisher.retry(PAYMENT_ID, CHECKOUT_ID, null, 1, delay)).isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(rabbit);
        }
    }

    @Nested
    @DisplayName("confirmacao do broker")
    class Confirmation {
        @Test
        @DisplayName("nack -> IllegalStateException")
        void nack() {
            brokerAnswers(correlation -> correlation.getFuture().complete(new CorrelationData.Confirm(false, "nack")));

            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusSeconds(60)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Expiration message not confirmed or routed");
        }

        @Test
        @DisplayName("ack mas mensagem devolvida (sem fila) -> IllegalStateException")
        void returned() {
            brokerAnswers(correlation -> {
                correlation.setReturned(new ReturnedMessage(new Message(new byte[0], new MessageProperties()), 312,
                        "NO_ROUTE", "orders.payment.delay", "wait"));
                ack(correlation);
            });

            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusSeconds(60)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Expiration message not confirmed or routed");
        }

        @Test
        @DisplayName("falha da confirmacao -> IllegalStateException com a causa")
        void confirmationFailure() {
            brokerAnswers(correlation -> correlation.getFuture().completeExceptionally(new RuntimeException("channel closed")));

            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusSeconds(60)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Expiration confirm unavailable")
                    .hasCauseInstanceOf(java.util.concurrent.ExecutionException.class);
        }

        @Test
        @DisplayName("thread interrompida esperando a confirmacao -> IllegalStateException e flag de interrupcao restaurada")
        void interrupted() {
            brokerAnswers(correlation -> Thread.currentThread().interrupt());

            assertThatThrownBy(() -> publisher.publish(PAYMENT_ID, CHECKOUT_ID, NOW.plusSeconds(60)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Expiration confirm interrupted")
                    .hasCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.interrupted()).isTrue();
        }
    }
}
