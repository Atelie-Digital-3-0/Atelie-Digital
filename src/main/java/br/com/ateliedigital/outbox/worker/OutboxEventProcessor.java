package br.com.ateliedigital.outbox.worker;

import br.com.ateliedigital.outbox.OutboxEventHandler;
import br.com.ateliedigital.outbox.OutboxTraceContext;
import br.com.ateliedigital.outbox.model.OutboxStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import br.com.ateliedigital.outbox.service.ClaimedEvent;
import br.com.ateliedigital.outbox.service.OutboxClaimService;
import br.com.ateliedigital.outbox.service.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@ConditionalOnProperty(
        prefix = "atelie.outbox",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
// coordena o processamento dos eventos.
public class OutboxEventProcessor {
    private static final Logger log =
            LoggerFactory.getLogger(OutboxEventProcessor.class);

    private static final int MAX_EVENTS_PER_RUN = 20;

    static final String PROCESSED_METRIC = "atelie.outbox.processed";

    private final OutboxClaimService claimService;
    private final OutboxService outboxService;
    private final Map<String, OutboxEventHandler> handlers;
    private final OutboxTraceContext traceContext;
    private final MeterRegistry meterRegistry;

    public OutboxEventProcessor(
            OutboxClaimService claimService,
            OutboxService outboxService,
            List<OutboxEventHandler> handlers,
            OutboxTraceContext traceContext,
            MeterRegistry meterRegistry) {

        this.claimService = claimService;
        this.outboxService = outboxService;
        this.traceContext = traceContext;
        this.meterRegistry = meterRegistry;

        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(
                        OutboxEventHandler::eventType,
                        Function.identity()
                ));
    }

    @Scheduled(
            fixedDelayString = "${atelie.outbox.poll-interval-ms:5000}"
    )
    public void processPending() {

        List<String> pausedTypes = handlers.values().stream()
                .filter(handler -> !handler.isEnabled())
                .map(OutboxEventHandler::eventType)
                .toList();

        for (int i = 0; i < MAX_EVENTS_PER_RUN; i++) {

            Optional<ClaimedEvent> claimed = claimService.claimNext(pausedTypes);

            if (claimed.isEmpty()) {
                return;
            }

            process(claimed.get());
        }
    }

    private void process(ClaimedEvent event) {
        // Continua o trace de quem gravou o evento (coluna trace_context); payload intocado.
        Span span = traceContext.startProcessingSpan(event.traceContext(), "outbox process " + event.eventType());
        span.tag("outbox.event_type", event.eventType());
        span.tag("outbox.event_id", String.valueOf(event.id()));
        span.tag("outbox.attempt", String.valueOf(event.attempts()));
        try (Tracer.SpanInScope ignored = traceContext.withSpan(span);
             MDC.MDCCloseable eventId = MDC.putCloseable("event_id", String.valueOf(event.id()))) {
            dispatch(event, span);
        } finally {
            span.end();
        }
    }

    private void dispatch(ClaimedEvent event, Span span) {

        try {
            OutboxEventHandler handler = handlers.get(event.eventType());

            if (handler == null) {
                throw new IllegalStateException(
                        "No handler registered for event type: "
                                + event.eventType()
                );
            }

            handler.handle(event.payload());

            outboxService.markProcessed(event.id());
            countProcessed(event, "success");

            log.info(
                    "Outbox event processed successfully. eventId={}, type={}",
                    event.id(),
                    event.eventType()
            );

        } catch (Exception exception) {

            span.error(exception);
            log.error(
                    "Failed to process outbox event. eventId={}, type={}",
                    event.id(),
                    event.eventType(),
                    exception
            );

            recordFailure(event, exception);
        }
    }

    private void recordFailure(ClaimedEvent event, Exception cause) {

        try {
            OutboxEventHandler handler = handlers.get(event.eventType());
            OutboxStatus status = outboxService.markFailed(event.id(), cause.getMessage(),
                    handler != null && handler.retryUntilDelivered());
            countProcessed(event, status == OutboxStatus.DEAD ? "dead" : "retry");

        } catch (Exception exception) {

            log.error(
                    "Failed to record outbox event failure. eventId={}",
                    event.id(),
                    exception
            );
        }
    }

    /** {@code event_type} vem dos handlers registrados (conjunto fechado): baixa cardinalidade. */
    private void countProcessed(ClaimedEvent event, String outcome) {
        meterRegistry.counter(PROCESSED_METRIC, "event_type", event.eventType(), "outcome", outcome).increment();
    }
}
