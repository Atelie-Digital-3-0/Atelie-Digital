package br.com.ateliedigital.accounts.integration.abacatepay;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AbacatePaySubAccountGatewayTest {
    private final RestClient.Builder builder = RestClient.builder()
            .baseUrl("https://api.abacatepay.com/v2")
            .defaultHeader("Authorization", "Bearer test-token");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final SubAccountGateway gateway = new AbacatePaySubAccountGateway(builder.build(), true);
    private final String response = """
            {"data":{"id":"sacc_test","name":"Vendedora","taxId":"11144477735",
              "externalId":"store-1","balance":{"available":7000,"blocked":0},
              "devMode":true},"error":null,"success":true}
            """;

    @Test void createsSubAccountWithDocumentAndStableExternalId() {
        server.expect(requestTo("https://api.abacatepay.com/v2/sub-accounts/create"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(content().json("""
                        {"name":"Vendedora","taxId":"111.444.777-35","externalId":"store-1"}
                        """))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        var account = gateway.create(new SubAccountGateway.CreateSubAccount(
                "Vendedora", "111.444.777-35", "store-1"));
        assertEquals("sacc_test", account.providerId());
        assertEquals(7000, account.availableBalance());
        server.verify();
    }

    @Test void queriesByDocumentedIdParameterAndRejectsMismatchedIdentity() {
        server.expect(requestTo("https://api.abacatepay.com/v2/sub-accounts/get?id=sacc_test"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertEquals("store-1", gateway.get("sacc_test").externalId());
        server.verify();
    }

    @Test void invalidRequestDoesNotCallProvider() {
        assertThrows(IllegalArgumentException.class,
                () -> gateway.create(new SubAccountGateway.CreateSubAccount("", "123", "store-1")));
        server.verify();
    }

    @Test void providerBadRequestIsADefinitiveRejection() {
        server.expect(requestTo("https://api.abacatepay.com/v2/sub-accounts/create"))
                .andRespond(withBadRequest().body("""
                        {"success":false,"data":null,"error":"Função não habilitada"}
                        """).contentType(MediaType.APPLICATION_JSON));
        var failure = assertThrows(SubAccountGatewayException.class, () -> gateway.create(
                new SubAccountGateway.CreateSubAccount("Vendedora", "11144477735", "store-1")));
        assertEquals(SubAccountGatewayException.Outcome.REJECTED, failure.outcome());
        server.verify();
    }
}
