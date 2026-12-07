package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioShippingGateway;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class MelhorEnvioShippingGatewayTest {
    private final RestClient.Builder builder = RestClient.builder()
            .baseUrl("https://sandbox.melhorenvio.com.br/api/v2/me")
            .defaultHeader("Authorization", "Bearer sandbox-token")
            .defaultHeader("User-Agent", "Atelie Digital (dev@example.test)");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ShippingGateway gateway = new MelhorEnvioShippingGateway(builder.build(), new ObjectMapper());

    @Test void quotesProductsUsingDocumentedUnitsAndCustomPrice() {
        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer sandbox-token"))
                .andExpect(header("User-Agent", "Atelie Digital (dev@example.test)"))
                .andExpect(header("Accept", "application/json"))
                .andExpect(content().json("""
                        {"from":{"postal_code":"60000000"},"to":{"postal_code":"01018020"},
                         "products":[{"id":"product-1","width":10,"height":12,"length":15,
                         "weight":0.5,"insurance_value":100.00,"quantity":2}]}
                        """))
                .andRespond(withSuccess("""
                        [{"id":1,"name":"PAC","company":{"name":"Correios"},
                          "price":"20.00","custom_price":"21.35","custom_delivery_time":6,
                          "packages":[{"price":"21.35"}]}]
                        """, MediaType.APPLICATION_JSON));
        var quotes = gateway.quote(new ShippingGateway.QuoteRequest("60000000", "01018020", List.of(
                new ShippingGateway.Product("product-1", 100, 120, 150, 500, 10_000, 2))));
        assertEquals(1, quotes.size());
        assertEquals(2_135, quotes.getFirst().priceInCents());
        assertEquals("1", quotes.getFirst().serviceId());
        assertEquals("Correios", quotes.getFirst().carrier());
        assertEquals(6, quotes.getFirst().deliveryDays());
        assertTrue(quotes.getFirst().providerSnapshot().contains("packages"));
        server.verify();
    }

    @Test void rejectsInvalidDimensionsBeforeHttp() {
        assertThrows(IllegalArgumentException.class, () -> gateway.quote(new ShippingGateway.QuoteRequest(
                "60000000", "01018020", List.of(new ShippingGateway.Product("x", 0, 100, 100, 500, 1000, 1)))));
        server.verify();
    }
}
