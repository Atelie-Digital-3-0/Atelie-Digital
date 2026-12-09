package br.com.ateliedigital.orders.config;

import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.messaging.PaymentExpirationPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Duration;
import java.time.Instant;

/** Local provider replacements used only by the isolated browser E2E stack. */
@Configuration(proxyBeanMethods = false)
@Profile("e2e")
public class CheckoutE2EConfiguration {
    private static final String PIX_CODE = "00020101021226850014br.gov.bcb.pixE2E-LOCAL-ONLY";

    @Bean
    PaymentGateway checkoutE2EPaymentGateway() {
        return new PaymentGateway() {
            @Override
            public Pix create(CreatePix request) {
                return new Pix("e2e-" + request.correlationId(), request.amount(), "PENDING",
                        Instant.now().plusSeconds(900), PIX_CODE, null, null, true);
            }

            @Override
            public Observation get(String externalId) {
                return new Observation(externalId, "PENDING", Instant.now().plusSeconds(900));
            }
        };
    }

    @Bean
    ShippingGateway checkoutE2EShippingGateway() {
        return request -> java.util.List.of(new ShippingGateway.Quote(
                "e2e-standard", "Entrega de teste", 1850, 4,
                "{\"provider\":\"isolated-e2e\"}"));
    }

    @Bean
    PaymentExpirationPublisher checkoutE2EExpirationPublisher() {
        return new PaymentExpirationPublisher() {
            @Override public void publish(java.util.UUID paymentId, java.util.UUID checkoutId, Instant expiresAt) { }
            @Override public void retry(java.util.UUID paymentId, java.util.UUID checkoutId,
                                        Instant expiresAt, int attempt, Duration delay) { }
        };
    }
}
