package br.com.ateliedigital.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Coloca {@code actor_id} no MDC (logs) e como atributo do span HTTP. O ator e sempre o {@code sub} do JWT do
 * Keycloak (UUID) ou {@value #ANONYMOUS}; nunca e-mail, nome ou CPF (spec 5.2). Roda depois do Spring Security,
 * quando o token ja foi validado. Registrado em {@link ObservabilityConfiguration}.
 */
class ActorContextFilter extends OncePerRequestFilter {
    static final String MDC_KEY = "actor_id";
    static final String ANONYMOUS = "anonymous";

    private final ObjectProvider<Tracer> tracer;

    ActorContextFilter(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String actorId = actorId(SecurityContextHolder.getContext().getAuthentication());
        Tracer current = tracer.getIfAvailable();
        Span span = current == null ? null : current.currentSpan();
        if (span != null) {
            span.tag(MDC_KEY, actorId);
        }
        try (MDC.MDCCloseable ignored = MDC.putCloseable(MDC_KEY, actorId)) {
            chain.doFilter(request, response);
        }
    }

    static String actorId(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String subject = jwt.getToken().getSubject();
            if (subject != null && !subject.isBlank()) {
                return subject;
            }
        }
        return ANONYMOUS;
    }
}
