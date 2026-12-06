-- Callback do Flyway executado antes de cada migrate (idempotente, nao entra no historico/checksum).
--
-- Bancos criados por uma versao anterior do projeto (historico em shared.flyway_schema_history, migrations
-- V1/V100..V901) ja tem tabelas em accounts/orders com o mesmo nome e outro formato das criadas aqui
-- (ex.: accounts.addresses com profile_id). Nesses bancos a V1 deste projeto nunca foi aplicada, entao as tabelas
-- existentes em accounts/orders sao legadas: elas sao movidas para o schema "legacy" (com o schema original no
-- prefixo do nome) para as migrations atuais criarem o formato novo. Os dados sao preservados em legacy.*.
--
-- Banco novo ou ja migrado por este projeto (V1 aplicada): nao faz nada.
DO $$
DECLARE
    legacy_table record;
BEGIN
    IF to_regclass('accounts.flyway_schema_history') IS NOT NULL
       AND EXISTS (SELECT 1 FROM accounts.flyway_schema_history WHERE version = '1' AND success) THEN
        RETURN;
    END IF;

    FOR legacy_table IN
        SELECT table_schema, table_name
        FROM information_schema.tables
        WHERE table_schema IN ('accounts', 'orders')
          AND table_type = 'BASE TABLE'
          AND table_name <> 'flyway_schema_history'
    LOOP
        CREATE SCHEMA IF NOT EXISTS legacy;
        IF to_regclass(format('legacy.%I', legacy_table.table_schema || '_' || legacy_table.table_name)) IS NOT NULL THEN
            RAISE EXCEPTION 'legacy.%_% ja existe: resolva manualmente antes de migrar',
                legacy_table.table_schema, legacy_table.table_name;
        END IF;
        EXECUTE format('ALTER TABLE %I.%I RENAME TO %I', legacy_table.table_schema, legacy_table.table_name,
                       legacy_table.table_schema || '_' || legacy_table.table_name);
        EXECUTE format('ALTER TABLE %I.%I SET SCHEMA legacy', legacy_table.table_schema,
                       legacy_table.table_schema || '_' || legacy_table.table_name);
        RAISE NOTICE 'Tabela legada %.% movida para legacy.%_%', legacy_table.table_schema, legacy_table.table_name,
            legacy_table.table_schema, legacy_table.table_name;
    END LOOP;
END
$$;
