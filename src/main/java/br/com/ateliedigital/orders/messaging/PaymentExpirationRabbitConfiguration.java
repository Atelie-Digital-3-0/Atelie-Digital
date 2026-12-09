package br.com.ateliedigital.orders.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Qualifier;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import br.com.ateliedigital.orders.services.PaymentSettlementService;

@Configuration
@Profile("!e2e")
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class PaymentExpirationRabbitConfiguration {
    @Bean DirectExchange ordersPaymentDelayExchange() {
        return new DirectExchange("orders.payment.delay", true, false);
    }
    @Bean DirectExchange ordersPaymentReadyExchange() {
        return new DirectExchange("orders.payment.ready", true, false);
    }
    @Bean DirectExchange ordersPaymentDeadExchange() {
        return new DirectExchange("orders.payment.dead", true, false);
    }
    @Bean Queue ordersPaymentDelayQueue() {
        return QueueBuilder.durable("orders.payment.delay")
                .deadLetterExchange("orders.payment.ready").deadLetterRoutingKey("expired").build();
    }
    @Bean Queue ordersPaymentReadyQueue() {
        return QueueBuilder.durable("orders.payment.expiration")
                .deadLetterExchange("orders.payment.dead").deadLetterRoutingKey("failed").build();
    }
    @Bean Queue ordersPaymentDeadQueue() {
        return QueueBuilder.durable("orders.payment.dead").build();
    }
    @Bean Binding ordersPaymentDelayBinding(@Qualifier("ordersPaymentDelayQueue") Queue ordersPaymentDelayQueue,
                                            @Qualifier("ordersPaymentDelayExchange") DirectExchange ordersPaymentDelayExchange) {
        return BindingBuilder.bind(ordersPaymentDelayQueue).to(ordersPaymentDelayExchange).with("wait");
    }
    @Bean Binding ordersPaymentReadyBinding(@Qualifier("ordersPaymentReadyQueue") Queue ordersPaymentReadyQueue,
                                            @Qualifier("ordersPaymentReadyExchange") DirectExchange ordersPaymentReadyExchange) {
        return BindingBuilder.bind(ordersPaymentReadyQueue).to(ordersPaymentReadyExchange).with("expired");
    }
    @Bean Binding ordersPaymentDeadBinding(@Qualifier("ordersPaymentDeadQueue") Queue ordersPaymentDeadQueue,
                                           @Qualifier("ordersPaymentDeadExchange") DirectExchange ordersPaymentDeadExchange) {
        return BindingBuilder.bind(ordersPaymentDeadQueue).to(ordersPaymentDeadExchange).with("failed");
    }
    @Bean PaymentExpirationPublisher ordersExpirationPublisher(ConnectionFactory connectionFactory, ObjectMapper mapper,
                                                               ApplicationContext applicationContext) {
        var rabbit = new RabbitTemplate(connectionFactory);
        rabbit.setMandatory(true);
        // Template criado manualmente nao recebe a configuracao do Boot: sem isto o envio nao gera span PRODUCER
        // nem injeta traceparent/tracestate nos headers AMQP. O contexto fornece o ObservationRegistry.
        rabbit.setObservationEnabled(true);
        rabbit.setApplicationContext(applicationContext);
        return new RabbitPaymentExpirationPublisher(rabbit, mapper, Clock.systemUTC());
    }
    @Bean PaymentExpirationConsumer ordersPaymentExpirationConsumer(PaymentSettlementService settlement,
                                                                     PaymentExpirationPublisher publisher,
                                                                     ObjectMapper mapper) {
        return new PaymentExpirationConsumer(settlement, publisher, mapper, Clock.systemUTC());
    }
}
