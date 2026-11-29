-- O Hibernate Envers foi removido: os logs de auditoria seguem pela outbox para o servico de logs.
DROP TABLE audit.accounts_aud;
DROP TABLE audit.addresses_aud;
DROP TABLE audit.revinfo;
