package br.com.ateliedigital.audit.cleanup;

import br.com.ateliedigital.audit.event.AuditLogPublishHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Testes unitarios (sem banco e sem Docker) da limpeza dos logs de auditoria ja entregues.
 * <p>
 * {@link AuditCleanupService} usa {@code Instant.now()} diretamente (nao recebe {@code Clock}); para nao alterar o
 * codigo de producao, o limite {@code deliveredUntil} e verificado dentro da janela [antes, depois] da chamada menos a
 * retencao. O efeito real do DELETE no Postgres e exercitado pelos testes de integracao de auditoria.
 * <p>
 * Tecnicas: <b>classes de equivalencia</b> do resultado do job (nada removido x removidos) e <b>valores-limite</b> da
 * retencao (0s, padrao, e um valor positivo).
 */
class AuditCleanupTest {
    private JdbcClient jdbc;
    private StatementSpec statement;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcClient.class);
        statement = mock(StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(statement);
        when(statement.param(anyString(), any())).thenReturn(statement);
    }

    @ParameterizedTest(name = "retencao {0}")
    @ValueSource(strings = {"PT0S", "PT1H", "P7D"})
    @DisplayName("apaga so eventos de auditoria PROCESSED anteriores a agora - retencao e devolve a quantidade")
    void purgesDeliveredAuditEventsOlderThanRetention(String retentionText) {
        Duration retention = Duration.parse(retentionText);
        when(statement.update()).thenReturn(3);
        AuditCleanupService service = new AuditCleanupService(jdbc, retention);

        Instant before = Instant.now();
        int removed = service.purgeDelivered();
        Instant after = Instant.now();

        assertThat(removed).isEqualTo(3);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).sql(sql.capture());
        assertThat(sql.getValue())
                .contains("DELETE FROM integration.outbox_event")
                .contains("event_type = :eventType")
                .contains("status = 'PROCESSED'")
                .contains("processed_at <= :deliveredUntil");
        verify(statement).param("eventType", AuditLogPublishHandler.EVENT_TYPE);
        ArgumentCaptor<Object> until = ArgumentCaptor.forClass(Object.class);
        verify(statement).param(eq("deliveredUntil"), until.capture());
        Instant deliveredUntil = ((Timestamp) until.getValue()).toInstant();
        assertThat(deliveredUntil).isBetween(before.minus(retention), after.minus(retention));
    }

    @Test
    @DisplayName("job: chama a limpeza a cada execucao, tenha removido eventos ou nao")
    void schedulerDelegatesToService() {
        AuditCleanupService service = mock(AuditCleanupService.class);
        when(service.purgeDelivered()).thenReturn(0, 5);
        AuditCleanupScheduler scheduler = new AuditCleanupScheduler(service);

        scheduler.run();
        scheduler.run();

        verify(service, org.mockito.Mockito.times(2)).purgeDelivered();
    }
}
