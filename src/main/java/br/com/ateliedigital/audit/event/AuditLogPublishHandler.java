package br.com.ateliedigital.audit.event;

import br.com.ateliedigital.outbox.OutboxEventHandler;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Entrega o log de auditoria ao RabbitMQ. Só termina com sucesso quando o broker confirma o recebimento e a mensagem
 * é roteada para uma fila; em qualquer outro caso lança exceção e a outbox tenta novamente, sem limite de tentativas.
 */
@Component
public class AuditLogPublishHandler implements OutboxEventHandler {
    public static final String EVENT_TYPE = "AUDIT_LOG_REGISTER";

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String exchange;
    private final String routingKey;
    private final Duration confirmTimeout;

    public AuditLogPublishHandler(
            RabbitTemplate rabbitTemplate,
            ObjectMapper objectMapper,
            @Value("${atelie.audit.publish-enabled:false}") boolean enabled,
            @Value("${atelie.audit.exchange:logs.events}") String exchange,
            @Value("${atelie.audit.routing-key:logs.register}") String routingKey,
            @Value("${atelie.audit.confirm-timeout:5s}") Duration confirmTimeout) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.exchange = exchange;
        this.routingKey = routingKey;
        this.confirmTimeout = confirmTimeout;
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public boolean retryUntilDelivered() {
        return true;
    }

    @Override
    public void handle(Map<String, Object> payload) {
        String logId = String.valueOf(payload.get("log_id"));
        Message message = MessageBuilder.withBody(objectMapper.writeValueAsBytes(payload))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(logId)
                .build();
        // Identificador unico por envio: o mesmo log pode ser reenviado em outra tentativa.
        CorrelationData correlation = new CorrelationData(logId + ":" + UUID.randomUUID());

        rabbitTemplate.send(exchange, routingKey, message, correlation);

        awaitDelivery(correlation, logId);
    }

    private void awaitDelivery(CorrelationData correlation, String logId) {
        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for broker confirmation of log " + logId,
                    exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new IllegalStateException("No broker confirmation for audit log " + logId, exception);
        }
        if (!confirm.ack()) {
            throw new IllegalStateException("Broker rejected audit log " + logId + ": " + confirm.reason());
        }
        // Com mandatory=true, uma mensagem sem fila de destino e devolvida antes da confirmacao.
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("Audit log " + logId + " was not routed to any queue: "
                    + correlation.getReturned().getReplyText());
        }
    }
}
