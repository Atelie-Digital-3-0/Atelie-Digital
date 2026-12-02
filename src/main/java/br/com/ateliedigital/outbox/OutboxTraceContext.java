package br.com.ateliedigital.outbox;

import io.micrometer.tracing.Link;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Propagacao W3C Trace Context pela Transactional Outbox (spec de observabilidade, secao 4.3).
 * <p>
 * No {@code enqueue} o contexto do trace ativo e gravado na coluna {@code trace_context} (o payload JSONB nao muda);
 * no processamento ele e restaurado como pai do span {@code CONSUMER} que envolve o handler. Assim o trace da
 * requisicao HTTP continua ate a publicacao no RabbitMQ, cujo template injeta {@code traceparent}/{@code tracestate}
 * nos headers AMQP.
 * <p>
 * Formato gravado: {@code <traceparent>} ou {@code <traceparent>|<tracestate>} ({@code |} nunca aparece no
 * traceparent). Sem tracing configurado (ex.: testes), tudo vira no-op.
 */
@Component
public class OutboxTraceContext {
    static final String TRACEPARENT = "traceparent";
    static final String TRACESTATE = "tracestate";
    static final int MAX_LENGTH = 512;
    private static final char SEPARATOR = '|';

    private final Tracer tracer;
    private final Propagator propagator;

    @Autowired
    public OutboxTraceContext(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(tracer.getIfAvailable(() -> Tracer.NOOP), propagator.getIfAvailable(() -> Propagator.NOOP));
    }

    OutboxTraceContext(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** Contexto W3C do span atual, ou {@code null} quando nao ha trace ativo. */
    public String capture() {
        Span span = tracer.currentSpan();
        if (span == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(span.context(), carrier, Map::put);
        return encode(carrier.get(TRACEPARENT), carrier.get(TRACESTATE));
    }

    /**
     * Inicia o span {@code CONSUMER} do processamento de um evento: filho do contexto gravado no enqueue (quando
     * houver) e com link para o span corrente do agendador, para nao perder nenhum dos dois lados.
     */
    public Span startProcessingSpan(String traceContext, String name) {
        Map<String, String> carrier = decode(traceContext);
        Span current = tracer.currentSpan();
        Span.Builder builder;
        if (carrier.containsKey(TRACEPARENT)) {
            builder = propagator.extract(carrier, Map::get);
            if (current != null) {
                builder = builder.addLink(new Link(current.context()));
            }
        } else {
            builder = tracer.spanBuilder();
            if (current != null) {
                builder = builder.setParent(current.context());
            }
        }
        return builder.name(name).kind(Span.Kind.CONSUMER).start();
    }

    public Tracer.SpanInScope withSpan(Span span) {
        return tracer.withSpan(span);
    }

    static String encode(String traceparent, String tracestate) {
        if (traceparent == null || traceparent.isBlank()) {
            return null;
        }
        String value = tracestate == null || tracestate.isBlank()
                ? traceparent
                : traceparent + SEPARATOR + tracestate;
        // tracestate e opcional: se nao couber, mantem so o traceparent (que sozinho basta para o vinculo).
        return value.length() <= MAX_LENGTH ? value : traceparent;
    }

    static Map<String, String> decode(String value) {
        Map<String, String> carrier = new HashMap<>();
        if (value == null || value.isBlank()) {
            return carrier;
        }
        int separator = value.indexOf(SEPARATOR);
        if (separator < 0) {
            carrier.put(TRACEPARENT, value);
        } else {
            carrier.put(TRACEPARENT, value.substring(0, separator));
            carrier.put(TRACESTATE, value.substring(separator + 1));
        }
        return carrier;
    }
}
