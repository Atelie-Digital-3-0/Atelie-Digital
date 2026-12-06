package br.com.ateliedigital.observability;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Liga o appender {@code OTEL} do {@code logback-spring.xml} ao SDK OpenTelemetry do Spring Boot: os logs vao ao
 * collector via OTLP com {@code TraceId}/{@code SpanId} nativos. Sem endpoint OTLP configurado o SDK nao exporta
 * nada (ex.: testes e IDE sem a stack de observabilidade).
 *
 * <p>Sem {@code @ConditionalOnBean}: em classes de component scan essa condicao e avaliada antes das
 * auto-configuracoes registrarem o bean {@link OpenTelemetry}, entao o instalador nunca era criado e nenhum log
 * chegava ao Loki. O bean e resolvido de forma opcional depois que todos os singletons existem.
 */
@Component
class OpenTelemetryLogbackInstaller implements SmartInitializingSingleton {
    private final ObjectProvider<OpenTelemetry> openTelemetry;

    OpenTelemetryLogbackInstaller(ObjectProvider<OpenTelemetry> openTelemetry) {
        this.openTelemetry = openTelemetry;
    }

    @Override
    public void afterSingletonsInstantiated() {
        openTelemetry.ifAvailable(OpenTelemetryAppender::install);
    }
}
