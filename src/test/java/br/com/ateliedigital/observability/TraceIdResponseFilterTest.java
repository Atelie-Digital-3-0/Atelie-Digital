package br.com.ateliedigital.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TraceIdResponseFilterTest {
    @Test
    void returnsTraceIdHeader() throws Exception {
        Tracer tracer = mock(Tracer.class);
        Span span = mock(Span.class);
        TraceContext context = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(context);
        when(context.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
        var response = new MockHttpServletResponse();

        filter(tracer).doFilter(new MockHttpServletRequest("GET", "/api/products"), response, new MockFilterChain());

        assertThat(response.getHeader(TraceIdResponseFilter.HEADER)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    }

    @Test
    void omitsHeaderWithoutActiveTrace() throws Exception {
        var response = new MockHttpServletResponse();

        filter(mock(Tracer.class)).doFilter(new MockHttpServletRequest(), response, new MockFilterChain());

        assertThat(response.getHeader(TraceIdResponseFilter.HEADER)).isNull();
    }

    private static TraceIdResponseFilter filter(Tracer tracer) {
        var beans = new StaticListableBeanFactory();
        beans.addBean("tracer", tracer);
        return new TraceIdResponseFilter(beans.getBeanProvider(Tracer.class));
    }
}
