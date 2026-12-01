package br.com.ateliedigital.support;

import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

/** Leitura dos logs de auditoria gravados na outbox, para os testes de integracao. */
public final class AuditLogs {
    private AuditLogs() { }

    public static List<JsonNode> of(JdbcTemplate jdbc, ObjectMapper objectMapper, UUID resourceId) {
        return jdbc.queryForList("""
                        SELECT payload::text FROM integration.outbox_event
                        WHERE aggregate_id = ? AND event_type = 'AUDIT_LOG_REGISTER' ORDER BY created_at
                        """, String.class, resourceId)
                .stream().map(objectMapper::readTree).toList();
    }

    public static long total(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM integration.outbox_event WHERE event_type = 'AUDIT_LOG_REGISTER'", Long.class);
    }
}
