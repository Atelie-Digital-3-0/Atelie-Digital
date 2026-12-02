-- Contexto W3C (traceparent e tracestate) de quem gravou o evento, para o OutboxEventProcessor continuar o mesmo
-- trace ao despachar. Coluna separada: o payload JSONB (contratos de negocio, ex.: AuditLogPayload) nao muda.
-- Nullable: eventos antigos e eventos gravados sem trace ativo seguem sem contexto.
ALTER TABLE integration.outbox_event
    ADD COLUMN trace_context VARCHAR(512);
