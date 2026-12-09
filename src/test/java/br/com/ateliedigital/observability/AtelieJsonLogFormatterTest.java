package br.com.ateliedigital.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Teste unitario do formato de log JSON (schema do atelie-observability): evento do Logback montado a mao com
 * instante fixo e MDC controlado, saida lida de volta como JSON.
 * <p>
 * Tecnica: <b>classes de equivalencia</b> do evento (com/sem trace, com/sem ator, com/sem excecao, MDC extra) e
 * dos valores de configuracao (definidos x padrao).
 */
class AtelieJsonLogFormatterTest {
    private static final Instant AT = Instant.parse("2026-11-20T12:00:00.123Z");
    private final LoggerContext context = new LoggerContext();
    private final JsonMapper json = JsonMapper.builder().build();

    private LoggingEvent event(Map<String, String> mdc, Throwable error) {
        LoggingEvent event = new LoggingEvent(AtelieJsonLogFormatterTest.class.getName(),
                context.getLogger("br.com.ateliedigital.orders.Checkout"), Level.WARN, "pedido {} pago", error,
                new Object[]{"d1"});
        event.setInstant(AT);
        event.setThreadName("http-nio-1");
        event.setMDCPropertyMap(mdc);
        return event;
    }

    @Test
    @DisplayName("evento completo: trace/span em snake_case, ator do MDC, MDC extra e erro com tipo e stack trace")
    void fullEvent() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.application.name", "atelie-api")
                .withProperty("atelie.observability.environment", "prod")
                .withProperty("atelie.observability.version", "1.4.0");
        Map<String, String> mdc = new LinkedHashMap<>();
        mdc.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        mdc.put("spanId", "00f067aa0ba902b7");
        mdc.put("actor_id", "user-1");
        mdc.put("event_id", "evt-9");

        String line = new AtelieJsonLogFormatter(environment).format(event(mdc, new IllegalStateException("boom")));

        assertThat(line).endsWith("\n").doesNotContain("\n{");
        JsonNode log = json.readTree(line);
        assertThat(log.get("timestamp").asString()).isEqualTo("2026-11-20T12:00:00.123Z");
        assertThat(log.get("level").asString()).isEqualTo("WARN");
        assertThat(log.get("service.name").asString()).isEqualTo("atelie-api");
        assertThat(log.get("service.version").asString()).isEqualTo("1.4.0");
        assertThat(log.get("deployment.environment").asString()).isEqualTo("prod");
        assertThat(log.get("trace_id").asString()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(log.get("span_id").asString()).isEqualTo("00f067aa0ba902b7");
        assertThat(log.get("actor_id").asString()).isEqualTo("user-1");
        assertThat(log.get("logger").asString()).isEqualTo("br.com.ateliedigital.orders.Checkout");
        assertThat(log.get("thread").asString()).isEqualTo("http-nio-1");
        assertThat(log.get("message").asString()).isEqualTo("pedido d1 pago");
        assertThat(log.get("event_id").asString()).isEqualTo("evt-9");
        assertThat(log.has("traceId")).isFalse();
        assertThat(log.has("spanId")).isFalse();
        assertThat(log.get("error.type").asString()).isEqualTo("java.lang.IllegalStateException");
        assertThat(log.get("error.stack_trace").asString()).contains("IllegalStateException: boom");
    }

    @Test
    @DisplayName("sem configuracao, trace, ator ou erro: valores padrao e campos opcionais omitidos")
    void defaults() {
        String line = new AtelieJsonLogFormatter(new MockEnvironment()).format(event(Map.of(), null));

        JsonNode log = json.readTree(line);
        assertThat(log.get("service.name").asString()).isEqualTo("atelie-core");
        assertThat(log.get("service.version").asString()).isEqualTo("unknown");
        assertThat(log.get("deployment.environment").asString()).isEqualTo("dev");
        assertThat(log.get("actor_id").asString()).isEqualTo("system");
        assertThat(log.has("trace_id")).isFalse();
        assertThat(log.has("span_id")).isFalse();
        assertThat(log.has("error.type")).isFalse();
        assertThat(log.has("error.stack_trace")).isFalse();
    }

    @Test
    @DisplayName("trace vazio no MDC e omitido (whenHasLength)")
    void emptyTraceIsOmitted() {
        String line = new AtelieJsonLogFormatter(new MockEnvironment())
                .format(event(Map.of("traceId", "", "spanId", ""), null));

        JsonNode log = json.readTree(line);
        assertThat(log.has("trace_id")).isFalse();
        assertThat(log.has("span_id")).isFalse();
    }
}
