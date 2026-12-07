package br.com.ateliedigital.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLogFormatter;
import org.springframework.core.env.Environment;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Log JSON de uma linha no schema do {@code atelie-observability} (spec 5.1): {@code timestamp} UTC ISO-8601,
 * {@code level}, {@code service.name}, {@code deployment.environment}, {@code trace_id}, {@code span_id},
 * {@code actor_id}, {@code logger}, {@code message} e demais chaves do MDC (ex.: {@code event_id}).
 * <p>
 * Ativado com {@code LOGGING_STRUCTURED_FORMAT_CONSOLE=br.com.ateliedigital.observability.AtelieJsonLogFormatter}
 * (containers). {@code trace_id}/{@code span_id} em snake_case fazem o {@code derivedFields} Loki -> Tempo funcionar.
 */
public class AtelieJsonLogFormatter implements StructuredLogFormatter<ILoggingEvent> {
    /** Chaves do MDC ja mapeadas para campos proprios (o Micrometer Tracing grava traceId/spanId em camelCase). */
    private static final Set<String> MAPPED_MDC_KEYS = Set.of("traceId", "spanId", ActorContextFilter.MDC_KEY);
    private static final String SYSTEM_ACTOR = "system";

    private final JsonWriter<ILoggingEvent> writer;

    public AtelieJsonLogFormatter(Environment environment) {
        String serviceName = environment.getProperty("spring.application.name", "atelie-core");
        String deploymentEnvironment = environment.getProperty("atelie.observability.environment", "dev");
        String serviceVersion = environment.getProperty("atelie.observability.version", "unknown");
        this.writer = JsonWriter.<ILoggingEvent>of((members) -> {
            members.add("timestamp", ILoggingEvent::getInstant).as(Object::toString);
            members.add("level", ILoggingEvent::getLevel).as(Object::toString);
            members.add("service.name", serviceName);
            members.add("service.version", serviceVersion);
            members.add("deployment.environment", deploymentEnvironment);
            members.add("trace_id", (event) -> event.getMDCPropertyMap().get("traceId")).whenHasLength();
            members.add("span_id", (event) -> event.getMDCPropertyMap().get("spanId")).whenHasLength();
            members.add("actor_id", (event) -> event.getMDCPropertyMap()
                    .getOrDefault(ActorContextFilter.MDC_KEY, SYSTEM_ACTOR));
            members.add("logger", ILoggingEvent::getLoggerName);
            members.add("thread", ILoggingEvent::getThreadName);
            members.add("message", ILoggingEvent::getFormattedMessage);
            members.addMapEntries(AtelieJsonLogFormatter::extraMdc);
            members.add("error.type", ILoggingEvent::getThrowableProxy).whenNotNull()
                    .as(IThrowableProxy::getClassName);
            members.add("error.stack_trace", ILoggingEvent::getThrowableProxy).whenNotNull()
                    .as(ThrowableProxyUtil::asString);
        }).withNewLineAtEnd();
    }

    @Override
    public String format(ILoggingEvent event) {
        return writer.writeToString(event);
    }

    private static Map<String, String> extraMdc(ILoggingEvent event) {
        Map<String, String> extra = new LinkedHashMap<>();
        event.getMDCPropertyMap().forEach((key, value) -> {
            if (!MAPPED_MDC_KEYS.contains(key)) {
                extra.put(key, value);
            }
        });
        return extra;
    }
}
