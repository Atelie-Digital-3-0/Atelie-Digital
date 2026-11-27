package br.com.ateliedigital.orders.messaging;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class RabbitPaymentExpirationPublisher implements PaymentExpirationPublisher {
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final Clock clock;
    public RabbitPaymentExpirationPublisher(RabbitTemplate rabbit, ObjectMapper mapper, Clock clock) {
        this.rabbit = rabbit;
        this.mapper = mapper;
        this.clock = clock;
    }
    @Override public void publish(UUID paymentId, UUID checkoutId, Instant expiresAt) {
        if (paymentId == null || checkoutId == null || expiresAt == null) {
            throw new IllegalArgumentException("Expiration identity required");
        }
        long delay = Math.max(1, Duration.between(clock.instant(), expiresAt).toMillis());
        send(paymentId, checkoutId, expiresAt, 0, delay);
    }

    @Override public void retry(UUID paymentId, UUID checkoutId, Instant expiresAt, int attempt, Duration delay) {
        if (paymentId == null || checkoutId == null || expiresAt == null || attempt < 1 || attempt > 3
                || delay == null || delay.isNegative() || delay.isZero() || delay.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("Invalid expiration retry");
        }
        send(paymentId, checkoutId, expiresAt, attempt, delay.toMillis());
    }

    private void send(UUID paymentId, UUID checkoutId, Instant expiresAt, int attempt, long delay) {
        var body = mapper.writeValueAsBytes(Map.of(
                "eventId", UUID.randomUUID().toString(), "paymentId", paymentId.toString(),
                "checkoutId", checkoutId.toString(), "expiresAt", expiresAt.toString(),
                "attempt", attempt, "schemaVersion", 1));
        var properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setExpiration(Long.toString(delay));
        var correlation = new CorrelationData(UUID.randomUUID().toString());
        rabbit.send("orders.payment.delay", "wait", new Message(body, properties), correlation);
        try {
            var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null) {
                throw new IllegalStateException("Expiration message not confirmed or routed");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Expiration confirm interrupted", interrupted);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new IllegalStateException("Expiration confirm unavailable", failure);
        }
    }
}
