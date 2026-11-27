package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.messaging.PaymentExpirationConsumer;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.services.PaymentSettlementService;
import com.rabbitmq.client.ConnectionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RabbitPaymentExpirationConsumerIntegrationTest {
    @Test void ackRemovesConfirmedPaymentAndNackRoutesInvalidMessageToDlq() throws Exception {
        try (var rabbit = new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-alpine"))
                .withExposedPorts(5672)
                .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forLogMessage(
                        ".*Server startup complete.*\\n", 1))) {
            rabbit.start();
            var factory = new ConnectionFactory();
            factory.setHost(rabbit.getHost());
            factory.setPort(rabbit.getMappedPort(5672));
            try (var connection = factory.newConnection(); var channel = connection.createChannel()) {
                channel.queueDeclare("expired.dlq", true, false, false, null);
                channel.queueDeclare("orders.payment.expiration", true, false, false,
                        java.util.Map.of("x-dead-letter-exchange", "",
                                "x-dead-letter-routing-key", "expired.dlq"));
                var settlement = mock(PaymentSettlementService.class);
                var consumer = new PaymentExpirationConsumer(settlement,
                        mock(PaymentExpirationPublisher.class), new ObjectMapper(), Clock.systemUTC());
                var paymentId = UUID.randomUUID();
                when(settlement.reconcile(paymentId)).thenReturn(PaymentStatus.PAID);
                var valid = ("{\"schemaVersion\":1,\"paymentId\":\"" + paymentId
                        + "\",\"checkoutId\":\"" + UUID.randomUUID()
                        + "\",\"expiresAt\":\"" + Instant.now().minusSeconds(1)
                        + "\",\"attempt\":0}").getBytes(StandardCharsets.UTF_8);
                channel.basicPublish("", "orders.payment.expiration", null, valid);
                var delivered = channel.basicGet("orders.payment.expiration", false);
                assertNotNull(delivered);
                consumer.handle(message(delivered), channel);
                assertNull(channel.basicGet("orders.payment.expiration", true));
                verify(settlement).reconcile(paymentId);

                var invalid = "{\"schemaVersion\":9}".getBytes(StandardCharsets.UTF_8);
                channel.basicPublish("", "orders.payment.expiration", null, invalid);
                var rejected = channel.basicGet("orders.payment.expiration", false);
                assertNotNull(rejected);
                consumer.handle(message(rejected), channel);
                assertNull(channel.basicGet("orders.payment.expiration", true));
                var deadLetter = channel.basicGet("expired.dlq", true);
                assertNotNull(deadLetter);
                assertArrayEquals(invalid, deadLetter.getBody());

                var redeliveredPaymentId = UUID.randomUUID();
                when(settlement.reconcile(redeliveredPaymentId)).thenReturn(PaymentStatus.PAID);
                var redeliveryBody = ("{\"schemaVersion\":1,\"paymentId\":\"" + redeliveredPaymentId
                        + "\",\"checkoutId\":\"" + UUID.randomUUID()
                        + "\",\"expiresAt\":\"" + Instant.now().minusSeconds(1)
                        + "\",\"attempt\":0}").getBytes(StandardCharsets.UTF_8);
                channel.basicPublish("", "orders.payment.expiration", null, redeliveryBody);
                try (var abandoned = connection.createChannel()) {
                    assertNotNull(abandoned.basicGet("orders.payment.expiration", false));
                }
                var redelivery = channel.basicGet("orders.payment.expiration", false);
                assertNotNull(redelivery);
                assertTrue(redelivery.getEnvelope().isRedeliver());
                consumer.handle(message(redelivery), channel);
                assertNull(channel.basicGet("orders.payment.expiration", true));
                verify(settlement).reconcile(redeliveredPaymentId);
                verifyNoMoreInteractions(settlement);
            }
        }
    }

    private static Message message(com.rabbitmq.client.GetResponse delivered) {
        var properties = new MessageProperties();
        properties.setDeliveryTag(delivered.getEnvelope().getDeliveryTag());
        return new Message(delivered.getBody(), properties);
    }
}
