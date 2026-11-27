package br.com.ateliedigital.orders.messaging;

import br.com.ateliedigital.orders.services.PaymentSettlementService;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.Message;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.UUID;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

public class PaymentExpirationConsumer {
    private final PaymentSettlementService settlement;
    private final PaymentExpirationPublisher publisher;
    private final ObjectMapper mapper;
    private final Clock clock;
    public PaymentExpirationConsumer(PaymentSettlementService settlement, PaymentExpirationPublisher publisher,
                                     ObjectMapper mapper, Clock clock) {
        this.settlement = settlement;
        this.publisher = publisher;
        this.mapper = mapper;
        this.clock = clock;
    }
    @RabbitListener(queues = "orders.payment.expiration", ackMode = "MANUAL")
    public void handle(Message message, Channel channel) throws java.io.IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            var json = mapper.readTree(message.getBody());
            if (json == null || json.path("schemaVersion").asInt(-1) != 1) {
                throw new IllegalArgumentException("Unsupported expiration message");
            }
            var paymentId = UUID.fromString(json.path("paymentId").asText());
            var checkoutId = UUID.fromString(json.path("checkoutId").asText());
            var expiry = Instant.parse(json.path("expiresAt").asText());
            int attempt = json.path("attempt").asInt(-1);
            if (attempt < 0 || attempt > 3) throw new IllegalArgumentException("Invalid expiration attempt");
            if (clock.instant().isBefore(expiry)) {
                retry(paymentId, checkoutId, expiry, attempt,
                        Duration.between(clock.instant(), expiry));
                channel.basicAck(tag, false);
                return;
            }
            var status = settlement.reconcile(paymentId);
            if (status == PaymentStatus.PENDING || status == PaymentStatus.CREATION_UNKNOWN) {
                retry(paymentId, checkoutId, expiry, attempt, switch (attempt) {
                    case 0 -> Duration.ofSeconds(30);
                    case 1 -> Duration.ofMinutes(2);
                    default -> Duration.ofMinutes(5);
                });
            }
            channel.basicAck(tag, false);
        } catch (RuntimeException nonprocessable) {
            channel.basicNack(tag, false, false);
        }
    }

    private void retry(UUID paymentId, UUID checkoutId, Instant expiry, int attempt, Duration delay) {
        if (attempt >= 3) throw new IllegalStateException("Expiration retry limit reached");
        publisher.retry(paymentId, checkoutId, expiry, attempt + 1, delay);
    }
}
