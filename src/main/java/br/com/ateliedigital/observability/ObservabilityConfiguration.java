package br.com.ateliedigital.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.quartz.autoconfigure.SchedulerFactoryBeanCustomizer;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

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

    @Bean
    ExternalCallObservationHandler externalCallObservationHandler(
            MeterRegistry meterRegistry,
            @Value("${atelie.keycloak.base-url:}") String keycloakBaseUrl) {
        Map<String, String> providers = new HashMap<>();
        host(keycloakBaseUrl).ifPresent(host -> providers.put(host, "keycloak_admin"));
        return new ExternalCallObservationHandler(meterRegistry, providers);
    }

    @Bean
    @ConditionalOnClass(name = "org.quartz.Scheduler")
    SchedulerFactoryBeanCustomizer jobMetricsSchedulerCustomizer(MeterRegistry meterRegistry) {
        return factory -> factory.setGlobalJobListeners(new JobMetricsListener(meterRegistry));
    }

    private static java.util.Optional<String> host(String url) {
        try {
            return java.util.Optional.ofNullable(URI.create(url).getHost()).map(h -> h.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return java.util.Optional.empty();
        }
    }
}
