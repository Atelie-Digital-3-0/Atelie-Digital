package br.com.ateliedigital.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Devolve {@value #HEADER} com o trace id (32 hex) em toda resposta HTTP, inclusive 4xx/5xx e respostas da propria
 * cadeia do Spring Security (spec 4.1). Roda logo depois do {@code ServerHttpObservationFilter}, que abre o span.
 * Registrado em {@link ObservabilityConfiguration} (nao e bean: o Spring Modulith observability criaria um proxy
 * CGLIB e os metodos {@code final} do {@code GenericFilterBean} rodariam sem estado).
 */
public class TraceIdResponseFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Trace-Id";

    private final ObjectProvider<Tracer> tracer;

    public TraceIdResponseFilter(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Tracer current = tracer.getIfAvailable();
        Span span = current == null ? null : current.currentSpan();
        if (span != null) {
            String traceId = span.context().traceId();
            if (traceId != null && !traceId.isBlank()) {
                // Antes da cadeia: o header precisa estar la mesmo quando a resposta e commitada por um erro.
                response.setHeader(HEADER, traceId);
            }
        }
        chain.doFilter(request, response);
    }
}
