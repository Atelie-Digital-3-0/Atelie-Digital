package br.com.ateliedigital.outbox.worker;

import br.com.ateliedigital.outbox.OutboxEventHandler;
import br.com.ateliedigital.outbox.model.OutboxStatus;
import br.com.ateliedigital.outbox.repository.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Backlog da outbox para o Prometheus: {@code atelie.outbox.backlog} (por {@code event_type} e {@code status}) e
 * {@code atelie.outbox.oldest_pending.age} em segundos (por {@code event_type}). Uma consulta agregada a cada
 * {@code atelie.outbox.metrics-interval-ms}; tipos conhecidos sempre aparecem (com 0) para os alertas de DEAD.
 */
@Component
@ConditionalOnProperty(prefix = "atelie.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxMetrics {
    static final String BACKLOG_METRIC = "atelie.outbox.backlog";
    static final String OLDEST_PENDING_METRIC = "atelie.outbox.oldest_pending.age";

    private static final Logger log = LoggerFactory.getLogger(OutboxMetrics.class);

    private final OutboxEventRepository repository;
    private final Set<String> knownTypes;
    private final Clock clock;
    private final MultiGauge backlog;
    private final MultiGauge oldestPending;

    @Autowired
    public OutboxMetrics(OutboxEventRepository repository, List<OutboxEventHandler> handlers,
                         MeterRegistry meterRegistry) {
        this(repository, handlers, meterRegistry, Clock.systemUTC());
    }

    OutboxMetrics(OutboxEventRepository repository, List<OutboxEventHandler> handlers, MeterRegistry meterRegistry,
                  Clock clock) {
        this.repository = repository;
        this.clock = clock;
        this.knownTypes = new TreeSet<>(handlers.stream().map(OutboxEventHandler::eventType).toList());
        this.backlog = MultiGauge.builder(BACKLOG_METRIC)
                .description("Eventos da outbox por tipo e status")
                .register(meterRegistry);
        this.oldestPending = MultiGauge.builder(OLDEST_PENDING_METRIC)
                .description("Idade do evento PENDING mais antigo da outbox")
                .baseUnit("seconds")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${atelie.outbox.metrics-interval-ms:15000}",
            initialDelayString = "${atelie.outbox.metrics-initial-delay-ms:5000}")
    public void refresh() {
        try {
            Map<Tags, Long> counts = new LinkedHashMap<>();
            Map<String, Double> ages = new LinkedHashMap<>();
            List<OutboxEventRepository.BacklogRow> rows = repository.countByTypeAndStatus();
            Set<String> types = new TreeSet<>(knownTypes);
            rows.forEach(row -> types.add(row.getEventType()));
            for (String type : types) {
                for (OutboxStatus status : OutboxStatus.values()) {
                    counts.put(Tags.of("event_type", type, "status", status.name()), 0L);
                }
                ages.put(type, 0.0);
            }
            rows.forEach(row -> counts.put(
                    Tags.of("event_type", row.getEventType(), "status", row.getStatus().name()), row.getTotal()));
            repository.findOldestPendingByType().forEach(row -> ages.put(row.getEventType(),
                    Math.max(0, Duration.between(row.getOldestCreatedAt(), clock.instant()).toMillis() / 1000.0)));

            List<MultiGauge.Row<?>> backlogRows = new ArrayList<>();
            counts.forEach((tags, total) -> backlogRows.add(MultiGauge.Row.of(tags, total)));
            backlog.register(backlogRows, true);

            List<MultiGauge.Row<?>> ageRows = new ArrayList<>();
            ages.forEach((type, age) -> ageRows.add(MultiGauge.Row.of(Tags.of("event_type", type), age)));
            oldestPending.register(ageRows, true);
        } catch (RuntimeException exception) {
            // Metrica nunca derruba o agendador; o ultimo valor publicado continua valendo.
            log.warn("Failed to refresh outbox metrics", exception);
        }
    }
}
