package br.com.ateliedigital.audit.cleanup;

import br.com.ateliedigital.audit.event.AuditLogPublishHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/**
 * Apaga da outbox os logs de auditoria já entregues, que passam a existir somente no banco do serviço de logs.
 * "Entregue" é o evento confirmado e roteado pelo RabbitMQ ({@code PROCESSED}); a partir daí o consumidor não pode
 * descartar a mensagem. Eventos ainda não entregues e eventos de outros tipos são preservados.
 */
@Service
public class AuditCleanupService {
    private final JdbcClient jdbc;
    private final Duration retention;

    public AuditCleanupService(
            JdbcClient jdbc,
            @Value("${atelie.audit.cleanup.retention:0s}") Duration retention) {
        this.jdbc = jdbc;
        this.retention = retention;
    }

    /** @return quantidade de eventos apagados */
    @Transactional
    public int purgeDelivered() {
        return jdbc.sql("""
                        DELETE FROM integration.outbox_event
                        WHERE event_type = :eventType AND status = 'PROCESSED' AND processed_at <= :deliveredUntil
                        """)
                .param("eventType", AuditLogPublishHandler.EVENT_TYPE)
                .param("deliveredUntil", Timestamp.from(Instant.now().minus(retention)))
                .update();
    }
}
