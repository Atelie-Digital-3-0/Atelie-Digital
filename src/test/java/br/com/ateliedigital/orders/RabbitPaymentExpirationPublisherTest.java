package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.messaging.RabbitPaymentExpirationPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class RabbitPaymentExpirationPublisherTest {
    @Test void persistentMessageExpiresIntoDurableProcessingQueue() throws Exception {
        try (var rabbit = new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-alpine"))
                .withExposedPorts(5672)
                .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*Server startup complete.*\\n", 1))) {
            rabbit.start();
            var connection = new CachingConnectionFactory(rabbit.getHost(), rabbit.getMappedPort(5672));
            try {
                connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
                var admin = new RabbitAdmin(connection);
                var delayExchange = new DirectExchange("orders.payment.delay", true, false);
                var readyExchange = new DirectExchange("orders.payment.ready", true, false);
                var delay = QueueBuilder.durable("orders.payment.delay")
                        .deadLetterExchange("orders.payment.ready").deadLetterRoutingKey("expired").build();
                var ready = QueueBuilder.durable("orders.payment.expiration").build();
                admin.declareExchange(delayExchange);
                admin.declareExchange(readyExchange);
                admin.declareQueue(delay);
                admin.declareQueue(ready);
                admin.declareBinding(BindingBuilder.bind(delay).to(delayExchange).with("wait"));
                admin.declareBinding(BindingBuilder.bind(ready).to(readyExchange).with("expired"));
                var template = new RabbitTemplate(connection);
                template.setMandatory(true);
                var paymentId = UUID.randomUUID();
                var checkoutId = UUID.randomUUID();
                var publisher = new RabbitPaymentExpirationPublisher(template, new ObjectMapper(), Clock.systemUTC());
                publisher.publish(paymentId, checkoutId, Instant.now().plusSeconds(10));
                var delayed = template.receive("orders.payment.delay", 2_000);
                assertNotNull(delayed);
                assertEquals(org.springframework.amqp.core.MessageDeliveryMode.PERSISTENT,
                        delayed.getMessageProperties().getReceivedDeliveryMode());
                publisher.publish(paymentId, checkoutId, Instant.now().plusMillis(500));
                var received = template.receive("orders.payment.expiration", 10_000);
                assertNotNull(received);
                var json = new ObjectMapper().readTree(received.getBody());
                assertEquals(paymentId.toString(), json.get("paymentId").asText());
                assertEquals(checkoutId.toString(), json.get("checkoutId").asText());
            } finally {
                connection.destroy();
            }
        }
    }
}
