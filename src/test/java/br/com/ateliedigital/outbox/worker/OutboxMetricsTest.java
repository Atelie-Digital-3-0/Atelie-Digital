package br.com.ateliedigital.outbox.worker;

import br.com.ateliedigital.outbox.OutboxEventHandler;
import br.com.ateliedigital.outbox.model.OutboxStatus;
import br.com.ateliedigital.outbox.repository.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OutboxMetricsTest {
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void publishesBacklogPerTypeAndStatusAndOldestPendingAge() {
        OutboxEventHandler handler = new OutboxEventHandler() {
            @Override
            public String eventType() {
                return "AUDIT_LOG_REGISTER";
            }

            @Override
            public void handle(Map<String, Object> payload) {
            }
        };
        when(repository.countByTypeAndStatus()).thenReturn(List.of(
                backlog("AUDIT_LOG_REGISTER", OutboxStatus.PENDING, 3),
                backlog("AUDIT_LOG_REGISTER", OutboxStatus.DEAD, 1)));
        when(repository.findOldestPendingByType()).thenReturn(List.of(
                oldest("AUDIT_LOG_REGISTER", NOW.minusSeconds(90))));
        var metrics = new OutboxMetrics(repository, List.of(handler), registry, Clock.fixed(NOW, ZoneOffset.UTC));

        metrics.refresh();

        assertThat(backlogValue("PENDING")).isEqualTo(3);
        assertThat(backlogValue("DEAD")).isEqualTo(1);
        // status sem eventos aparece com 0 (alertas de DEAD/PROCESSING nunca ficam sem serie)
        assertThat(backlogValue("PROCESSING")).isZero();
        assertThat(registry.get(OutboxMetrics.OLDEST_PENDING_METRIC).tag("event_type", "AUDIT_LOG_REGISTER")
                .gauge().value()).isEqualTo(90.0);
    }

    @Test
    void repositoryFailureDoesNotPropagate() {
        when(repository.countByTypeAndStatus()).thenThrow(new IllegalStateException("db down"));
        var metrics = new OutboxMetrics(repository, List.of(), registry, Clock.fixed(NOW, ZoneOffset.UTC));

        metrics.refresh();
    }

    private double backlogValue(String status) {
        return registry.get(OutboxMetrics.BACKLOG_METRIC)
                .tags("event_type", "AUDIT_LOG_REGISTER", "status", status).gauge().value();
    }

    private static OutboxEventRepository.BacklogRow backlog(String type, OutboxStatus status, long total) {
        return new OutboxEventRepository.BacklogRow() {
            public String getEventType() { return type; }
            public OutboxStatus getStatus() { return status; }
            public long getTotal() { return total; }
        };
    }

    private static OutboxEventRepository.OldestPendingRow oldest(String type, Instant createdAt) {
        return new OutboxEventRepository.OldestPendingRow() {
            public String getEventType() { return type; }
            public Instant getOldestCreatedAt() { return createdAt; }
        };
    }
}
