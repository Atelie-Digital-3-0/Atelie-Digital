package br.com.ateliedigital.audit.event;

import br.com.ateliedigital.audit.AuditChange;

import java.util.Map;

/** Contrato consumido pelo serviço de logs. Os nomes saem em {@code snake_case} pela configuração do Jackson. */
public record AuditLogPayload(
        String logId,
        String timestamp,
        String microservice,
        Actor actor,
        String action,
        String resource,
        String resourceId,
        Map<String, AuditChange> changes,
        String reason
) {
    public record Actor(String userId) { }
}
