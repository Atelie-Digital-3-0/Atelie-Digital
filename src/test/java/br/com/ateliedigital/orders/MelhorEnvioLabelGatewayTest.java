package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MelhorEnvioLabelGatewayTest {
    @Test void sendsCartPurchaseGenerateAndParsesPrintAndStatus() {
        var builder = RestClient.builder().baseUrl("https://sandbox.melhorenvio.com.br/api/v2/me");
        var server = MockRestServiceServer.bindTo(builder).build();
        var gateway = new MelhorEnvioLabelGateway(builder.build(), new ObjectMapper());
        String base = "https://sandbox.melhorenvio.com.br/api/v2/me";
        server.expect(requestTo(base + "/cart")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"abc\",\"price\":\"12.50\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + "/shipment/checkout")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + "/shipment/generate")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + "/shipment/print")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"url\":\"https://example.com/label.pdf\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + "/orders/abc")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status\":\"Delivered\"}", MediaType.APPLICATION_JSON));

        assertEquals(1250, gateway.addToCart(Map.of("service", 1)).priceInCents());
        gateway.purchase("abc");
        gateway.generate("abc");
        assertEquals("https://example.com/label.pdf", gateway.printUrl("abc"));
        assertEquals("delivered", gateway.status("abc"));
        server.verify();
    }
}
