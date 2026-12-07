package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.messaging.PaymentExpirationConsumer;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.services.PaymentSettlementService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import static org.mockito.Mockito.*;

class PaymentExpirationConsumerTest {
    private final PaymentSettlementService settlement = mock(PaymentSettlementService.class);
    private final PaymentExpirationPublisher publisher = mock(PaymentExpirationPublisher.class);
    private final Channel channel = mock(Channel.class);
    private final Instant now = Instant.parse("2026-11-27T12:00:00Z");
    private final PaymentExpirationConsumer consumer = new PaymentExpirationConsumer(settlement, publisher,
            new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC));
    private final UUID paymentId = UUID.randomUUID(), checkoutId = UUID.randomUUID();

    private Message message(Instant expiry, int attempt) {
        var json = """
                {"eventId":"%s","paymentId":"%s","checkoutId":"%s","expiresAt":"%s",
                 "attempt":%d,"schemaVersion":1}
                """.formatted(UUID.randomUUID(), paymentId, checkoutId, expiry, attempt);
        var properties = new MessageProperties();
        properties.setDeliveryTag(42);
        return new Message(json.getBytes(java.nio.charset.StandardCharsets.UTF_8), properties);
    }

    @Test void paidPaymentIsAcknowledgedAfterSettlement() throws Exception {
        when(settlement.reconcile(paymentId)).thenReturn(PaymentStatus.PAID);
        consumer.handle(message(now.minusSeconds(1), 0), channel);
        verify(settlement).reconcile(paymentId);
        verify(channel).basicAck(42, false);
        verifyNoInteractions(publisher);
    }

    @Test void earlyDeliveryIsRepublishedBeforeAcknowledgement() throws Exception {
        var expiry = now.plusSeconds(30);
        consumer.handle(message(expiry, 0), channel);
        var order = inOrder(publisher, channel);
        order.verify(publisher).retry(paymentId, checkoutId, expiry, 1, Duration.ofSeconds(30));
        order.verify(channel).basicAck(42, false);
        verifyNoInteractions(settlement);
    }

    @Test void pendingAfterExpiryRetriesThenDeadLetters() throws Exception {
        var expiry = now.minusSeconds(1);
        when(settlement.reconcile(paymentId)).thenReturn(PaymentStatus.PENDING);
        consumer.handle(message(expiry, 0), channel);
        verify(publisher).retry(paymentId, checkoutId, expiry, 1, Duration.ofSeconds(30));
        consumer.handle(message(expiry, 3), channel);
        verify(channel).basicNack(42, false, false);
    }

    @Test void malformedMessageIsNackedWithoutRequeueOrPaymentCall() throws Exception {
        var properties = new MessageProperties();
        properties.setDeliveryTag(99);
        consumer.handle(new Message("{invalid".getBytes(java.nio.charset.StandardCharsets.UTF_8), properties), channel);
        verify(channel).basicNack(99, false, false);
        verifyNoInteractions(settlement, publisher);
    }
}
