package br.com.ateliedigital.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OutboxTraceContextTest {
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private final Tracer tracer = mock(Tracer.class);
    private final Propagator propagator = mock(Propagator.class);
    private final OutboxTraceContext context = new OutboxTraceContext(tracer, propagator);

    @Test
    void capturesTraceparentAndTracestateOfCurrentSpan() {
        Span span = mock(Span.class);
        TraceContext traceContext = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(traceContext);
        doAnswer(invocation -> {
            Propagator.Setter<Object> setter = invocation.getArgument(2);
            setter.set(invocation.getArgument(1), "traceparent", TRACEPARENT);
            setter.set(invocation.getArgument(1), "tracestate", "atelie=1");
            setter.set(invocation.getArgument(1), "baggage", "ignored=1");
            return null;
        }).when(propagator).inject(eq(traceContext), any(), any());

        assertThat(context.capture()).isEqualTo(TRACEPARENT + "|atelie=1");
    }

    @Test
    void capturesNothingWithoutActiveTrace() {
        when(tracer.currentSpan()).thenReturn(null);

        assertThat(context.capture()).isNull();
    }

    @Test
    void encodingRoundTripsAndFitsTheColumn() {
        assertThat(OutboxTraceContext.decode(OutboxTraceContext.encode(TRACEPARENT, "a=1,b=2")))
                .containsExactlyInAnyOrderEntriesOf(Map.of("traceparent", TRACEPARENT, "tracestate", "a=1,b=2"));
        assertThat(OutboxTraceContext.decode(OutboxTraceContext.encode(TRACEPARENT, null)))
                .containsExactlyEntriesOf(Map.of("traceparent", TRACEPARENT));
        // tracestate grande demais e descartado; o traceparent sozinho mantem o vinculo
        assertThat(OutboxTraceContext.encode(TRACEPARENT, "x=" + "a".repeat(600))).isEqualTo(TRACEPARENT);
        assertThat(OutboxTraceContext.encode(null, "a=1")).isNull();
        assertThat(OutboxTraceContext.decode(null)).isEmpty();
    }

    @Test
    void processingSpanContinuesTheRecordedTrace() {
        Span.Builder builder = mock(Span.Builder.class, RETURNS_SELF);
        Span started = mock(Span.class);
        when(builder.start()).thenReturn(started);
        when(propagator.extract(any(), any())).thenReturn(builder);

        Span span = context.startProcessingSpan(TRACEPARENT + "|atelie=1", "outbox process X");

        assertThat(span).isSameAs(started);
        verify(propagator).extract(eq(Map.of("traceparent", TRACEPARENT, "tracestate", "atelie=1")), any());
        verify(builder).kind(Span.Kind.CONSUMER);
        verify(builder).name("outbox process X");
    }

    @Test
    void processingSpanWithoutRecordedContextStartsLocally() {
        Span.Builder builder = mock(Span.Builder.class, RETURNS_SELF);
        when(builder.start()).thenReturn(mock(Span.class));
        when(tracer.spanBuilder()).thenReturn(builder);

        context.startProcessingSpan(null, "outbox process X");

        verify(propagator, never()).extract(any(), any());
        verify(builder).kind(Span.Kind.CONSUMER);
    }
}
