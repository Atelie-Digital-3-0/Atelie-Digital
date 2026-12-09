package br.com.ateliedigital.orders.config;

import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.accounts.service.StorePaymentAccounts;
import br.com.ateliedigital.orders.audit.OrderAuditTrail;
import br.com.ateliedigital.orders.audit.PaymentAuditTrail;
import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.integrations.abacatepay.AbacatePayPaymentGateway;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioShippingGateway;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import br.com.ateliedigital.product.api.StockReservations;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.ShippingQuoteRepository;
import br.com.ateliedigital.orders.repositories.WebhookEventRepository;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import br.com.ateliedigital.orders.services.*;
import br.com.ateliedigital.store.service.StoreShippingOrigins;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.ChannelTopic;

import java.time.Clock;

@Configuration
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class OrdersCheckoutConfiguration {
    @Bean PaymentStatusEvents paymentStatusEvents(StringRedisTemplate redis) {
        return new PaymentStatusEvents(redis);
    }
    @Bean RedisMessageListenerContainer ordersPaymentStatusListener(RedisConnectionFactory connectionFactory,
                                                                     PaymentStatusEvents statusEvents) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener((message, pattern) ->
                statusEvents.deliver(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8)),
                new ChannelTopic(PaymentStatusEvents.CHANNEL));
        return container;
    }
    @Bean OrderReadService orderReadService(OrderRepository orders, StoreOwnership ownership, AccountRepository accounts) {
        return new OrderReadServiceImpl(orders, ownership, accounts);
    }
    @Bean ShipmentViewService shipmentViewService(OrderReadService orders, ShipmentRepository shipments) {
        return new ShipmentViewServiceImpl(orders, shipments);
    }
    @Bean
    @Profile("!e2e")
    PaymentGateway ordersPaymentGateway(@Value("${atelie.integrations.abacatepay.base-url}") String baseUrl,
                                        @Value("${atelie.integrations.abacatepay.token}") String token,
                                        @Value("${atelie.integrations.abacatepay.development:false}") boolean development,
                                        RestClient.Builder restClientBuilder) {
        if (baseUrl.isBlank() || token.isBlank()) throw new IllegalStateException("AbacatePay configuration required");
        // Builder do Spring Boot: spans/metricas de cliente HTTP, propagacao W3C e timeouts de spring.http.clients.
        return new AbacatePayPaymentGateway(restClientBuilder.clone().baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + token).build(), development);
    }

    @Bean
    CheckoutDraftService checkoutDraftService(CheckoutRepository checkouts, ShippingQuoteRepository quotes,
                                              CheckoutCatalogService catalog, StorePaymentAccounts accounts,
                                              StockReservations stock, EntityManager em,
                                              PlatformTransactionManager manager,
                                              @Value("${atelie.orders.expected-pix-fee-cents}") long expectedPixFee,
                                              OrderAuditTrail orderAudit, PaymentAuditTrail paymentAudit) {
        return new CheckoutDraftServiceImpl(checkouts, quotes, catalog, accounts, stock, em,
                new TransactionTemplate(manager), Clock.systemUTC(), expectedPixFee, orderAudit, paymentAudit);
    }

    @Bean
    CheckoutPixService checkoutPixService(CheckoutRepository checkouts, PaymentRepository payments,
                                          EntityManager em, PaymentGateway gateway, StockReservations stock,
                                          PlatformTransactionManager manager,
                                          PaymentExpirationPublisher expirationPublisher,
                                          OrderAuditTrail orderAudit, PaymentAuditTrail paymentAudit) {
        return new CheckoutPixServiceImpl(checkouts, payments, em, gateway, stock,
                new TransactionTemplate(manager), Clock.systemUTC(), expirationPublisher, orderAudit, paymentAudit);
    }

    @Bean
    CheckoutOperations checkoutOperations(CustomerAddressAccess addresses, CheckoutDraftService drafts,
                                          CheckoutPixService pix, CheckoutRepository checkouts,
                                          PaymentRepository payments, PaymentWebhookIngestion webhooks) {
        return new CheckoutOperationsImpl(addresses, drafts, pix, checkouts, payments, webhooks);
    }

    @Bean
    @Profile("!e2e")
    ShippingGateway ordersShippingGateway(@Value("${atelie.orders.melhorenvio.base-url}") String baseUrl,
                                          @Value("${atelie.orders.melhorenvio.quote-base-url:}") String quoteBaseUrl,
                                          @Value("${atelie.orders.melhorenvio.token}") String token,
                                          @Value("${atelie.orders.melhorenvio.user-agent}") String userAgent,
                                          tools.jackson.databind.ObjectMapper mapper,
                                          RestClient.Builder restClientBuilder) {
        if (baseUrl.isBlank() || token.isBlank() || userAgent.isBlank()) {
            throw new IllegalStateException("Melhor Envio configuration required");
        }
        String quoteUrl = quoteBaseUrl.isBlank() ? baseUrl : quoteBaseUrl;
        return new MelhorEnvioShippingGateway(restClientBuilder.clone().baseUrl(quoteUrl)
                .defaultHeader("Authorization", "Bearer " + token)
                .defaultHeader("User-Agent", userAgent).build(), mapper);
    }

    @Bean
    @ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.labels", name = "enabled", havingValue = "true")
    MelhorEnvioLabelGateway melhorEnvioLabelGateway(@Value("${atelie.orders.melhorenvio.base-url}") String baseUrl,
                                                    @Value("${atelie.orders.melhorenvio.token}") String token,
                                                    @Value("${atelie.orders.melhorenvio.user-agent}") String userAgent,
                                                    tools.jackson.databind.ObjectMapper mapper,
                                                    RestClient.Builder restClientBuilder) {
        if (baseUrl.isBlank() || token.isBlank() || userAgent.isBlank())
            throw new IllegalStateException("Melhor Envio label configuration required");
        return new MelhorEnvioLabelGateway(restClientBuilder.clone().baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + token)
                .defaultHeader("User-Agent", userAgent).build(), mapper);
    }

    @Bean
    ShippingQuoteService shippingQuoteService(CustomerAddressAccess destinations, StoreShippingOrigins origins,
                                              CheckoutCatalogService catalog, ShippingGateway gateway,
                                              ShippingQuoteRepository quotes,
                                              @Value("${atelie.orders.shipping-fallback-amount-cents:2500}") long fallbackAmount) {
        return new ShippingQuoteServiceImpl(destinations, origins, catalog, gateway, quotes, Clock.systemUTC(), fallbackAmount);
    }

    @Bean
    PaymentSettlementService paymentSettlementService(CheckoutRepository checkouts, PaymentRepository payments,
                                                      EntityManager em, PaymentGateway gateway,
                                                      StockReservations stock, PlatformTransactionManager manager,
                                                      OrderAuditTrail orderAudit, PaymentAuditTrail paymentAudit,
                                                      PaymentStatusEvents statusEvents) {
        return new PaymentSettlementServiceImpl(checkouts, payments, em, gateway, stock,
                new TransactionTemplate(manager), Clock.systemUTC(), orderAudit, paymentAudit, statusEvents);
    }

    @Bean
    PaymentWebhookIngestion paymentWebhookIngestion(WebhookEventRepository events, PaymentRepository payments,
                                                    PaymentSettlementService settlement,
                                                    tools.jackson.databind.ObjectMapper mapper,
                                                    @Value("${atelie.integrations.abacatepay.webhook-secret}") String secret,
                                                    @Value("${atelie.integrations.abacatepay.webhook-signing-key}") String signingKey,
                                                    @Value("${atelie.integrations.abacatepay.development:false}") boolean development) {
        return new PaymentWebhookIngestionImpl(events, payments, settlement, mapper,
                Clock.systemUTC(), secret, signingKey, development);
    }

    @Bean
    CheckoutCancellationService checkoutCancellationService(CheckoutRepository checkouts, PaymentRepository payments,
                                                            PaymentSettlementService settlement,
                                                            PlatformTransactionManager manager) {
        return new CheckoutCancellationServiceImpl(checkouts, payments, settlement,
                new TransactionTemplate(manager), Clock.systemUTC());
    }
}
