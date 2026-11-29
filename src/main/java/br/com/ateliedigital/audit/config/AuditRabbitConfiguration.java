package br.com.ateliedigital.audit.config;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Declara apenas o exchange; a fila pertence ao serviço de logs, que a consome. */
@Configuration
public class AuditRabbitConfiguration {
    @Bean
    TopicExchange auditLogExchange(@Value("${atelie.audit.exchange:logs.events}") String exchange) {
        return new TopicExchange(exchange, true, false);
    }
}
