package br.com.ateliedigital.observability;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

/**
 * Liga o appender {@code OTEL} do {@code logback-spring.xml} ao SDK OpenTelemetry do Spring Boot: os logs vao ao
 * collector via OTLP com {@code TraceId}/{@code SpanId} nativos. Sem endpoint OTLP configurado o SDK nao exporta
 * nada (ex.: testes e IDE sem a stack de observabilidade).
 */
@Component
@ConditionalOnBean(OpenTelemetry.class)
class OpenTelemetryLogbackInstaller implements InitializingBean {
    private final OpenTelemetry openTelemetry;

    OpenTelemetryLogbackInstaller(OpenTelemetry openTelemetry) {
        this.openTelemetry = openTelemetry;
    }

    @Override
    public void afterPropertiesSet() {
        OpenTelemetryAppender.install(openTelemetry);
    }
}
