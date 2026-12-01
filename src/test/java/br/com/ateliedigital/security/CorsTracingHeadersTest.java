package br.com.ateliedigital.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorsTracingHeadersTest {
    @Test
    void preflightAcceptsW3cTraceHeadersAndExposesTraceId() {
        var source = new SecurityConfiguration().corsConfigurationSource(List.of("http://localhost:5173"));
        var request = new MockHttpServletRequest("OPTIONS", "/api/products");
        request.setServletPath("/api/products");

        var configuration = source.getCorsConfiguration(request);

        assertThat(configuration).isNotNull();
        assertThat(configuration.checkHeaders(List.of("traceparent", "tracestate", "baggage", "Authorization")))
                .containsExactlyInAnyOrder("traceparent", "tracestate", "baggage", "Authorization");
        assertThat(configuration.getExposedHeaders()).contains("X-Trace-Id");
    }
}
