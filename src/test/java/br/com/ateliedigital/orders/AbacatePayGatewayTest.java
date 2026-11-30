package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.integrations.*;
import br.com.ateliedigital.orders.integrations.abacatepay.AbacatePayPaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AbacatePayGatewayTest {
    final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.abacatepay.com/v2")
            .defaultHeader("Authorization","Bearer test-token");
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    final PaymentGateway gateway = new AbacatePayPaymentGateway(builder.build(), true);
    final UUID correlation = UUID.randomUUID();
    PaymentGateway.CreatePix request() {
        return new PaymentGateway.CreatePix(correlation,11000,List.of(new PaymentGateway.Split("sacc_test",9500)));
    }
    String response(long amount, boolean dev) {
        return """
                {"data":{"id":"pix_test","amount":%d,"status":"PENDING","devMode":%s,
                "brCode":"synthetic-code","brCodeBase64":"synthetic-image","platformFee":80,
                "expiresAt":"2026-11-26T12:15:00Z"},"error":null,"success":{"message":"ok"}}
                """.formatted(amount,dev);
    }
    @Test void createsV2PixWithSecondsCorrelationAndExactSplits() {
        server.expect(requestTo("https://api.abacatepay.com/v2/transparents/create"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("Authorization","Bearer test-token"))
                .andExpect(content().json("""
                        {"method":"PIX","data":{"amount":11000,"expiresIn":900,"externalId":"%s",
                        "splits":[{"subAccountId":"sacc_test","amount":9500}]}}
                        """.formatted(correlation)))
                .andRespond(withSuccess(response(11000,true),MediaType.APPLICATION_JSON));
        var pix = gateway.create(request());
        assertEquals("pix_test",pix.externalId());
        assertEquals(11000,pix.amount());
        assertEquals(80L,pix.actualFee());
        assertEquals("synthetic-code",pix.brCode());
        server.verify();
    }
    @Test void serverFailureIsUnknownAndIsNotRetried() {
        server.expect(requestTo("https://api.abacatepay.com/v2/transparents/create")).andRespond(withServerError());
        assertEquals(PaymentGatewayException.Outcome.UNKNOWN,
                assertThrows(PaymentGatewayException.class, () -> gateway.create(request())).outcome());
        server.verify();
    }
    @Test void mismatchedAmountAndEnvironmentAreUnknownNotSafeFailures() {
        server.expect(requestTo("https://api.abacatepay.com/v2/transparents/create"))
                .andRespond(withSuccess(response(10000,true),MediaType.APPLICATION_JSON));
        assertEquals(PaymentGatewayException.Outcome.UNKNOWN,
                assertThrows(PaymentGatewayException.class, () -> gateway.create(request())).outcome());
        server.verify();
    }
    @Test void rejectsWrongEnvironment() {
        server.expect(requestTo("https://api.abacatepay.com/v2/transparents/create"))
                .andRespond(withSuccess(response(11000,false),MediaType.APPLICATION_JSON));
        assertEquals(PaymentGatewayException.Outcome.UNKNOWN,
                assertThrows(PaymentGatewayException.class, () -> gateway.create(request())).outcome());
        server.verify();
    }
    @Test void queryUsesPixCheckAndAcceptsDocumentedMinimalResponse() {
        server.expect(requestTo("https://api.abacatepay.com/v2/transparents/check?id=pix_test"))
                .andExpect(method(HttpMethod.GET)).andRespond(withSuccess("""
                        {"data":{"id":"pix_test","status":"PENDING","expiresAt":"2026-11-26T12:15:00Z"},
                         "error":null,"success":true}
                        """,MediaType.APPLICATION_JSON));
        var observed = gateway.get("pix_test");
        assertEquals("pix_test", observed.externalId());
        assertEquals("PENDING", observed.status());
        server.verify();
    }
    @Test void invalidSplitsFailBeforeHttp() {
        assertThrows(IllegalArgumentException.class, () -> gateway.create(new PaymentGateway.CreatePix(correlation,100,
                List.of(new PaymentGateway.Split("sacc_test",101)))));
        server.verify();
    }
}
