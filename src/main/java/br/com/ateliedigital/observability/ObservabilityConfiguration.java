package br.com.ateliedigital.observability;

import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration(proxyBeanMethods = false)
class ObservabilityConfiguration {

    /** Logo apos o ServerHttpObservationFilter (HIGHEST_PRECEDENCE + 1), que abre o span HTTP. */
    @Bean
    FilterRegistrationBean<TraceIdResponseFilter> traceIdResponseFilter(ObjectProvider<Tracer> tracer) {
        var registration = new FilterRegistrationBean<>(new TraceIdResponseFilter(tracer));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        return registration;
    }

    /** Depois do Spring Security, com o JWT ja validado. */
    @Bean
    FilterRegistrationBean<ActorContextFilter> actorContextFilter(ObjectProvider<Tracer> tracer) {
        var registration = new FilterRegistrationBean<>(new ActorContextFilter(tracer));
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 1);
        return registration;
    }
}
