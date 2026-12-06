package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.integration.abacatepay.AbacatePaySubAccountGateway;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SubAccountLookupTest {
    @Test void locatesOnlyAnExactCorrelatedSubaccount() {
        var builder = RestClient.builder().baseUrl("https://api.abacatepay.com/v2");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.abacatepay.com/v2/sub-accounts/list?externalId=store-42"))
                .andRespond(withSuccess("""
                        {"success":true,"data":[{"id":"sacc_1","taxId":"11144477735","externalId":"store-42",
                        "balance":{"available":7000,"blocked":0},"devMode":true}],
                        "pagination":{"hasMore":false}}
                        """, MediaType.APPLICATION_JSON));
        var result = new AbacatePaySubAccountGateway(builder.build(), true).findByExternalId("store-42");
        assertEquals("sacc_1", result.orElseThrow().providerId());
        server.verify();
    }
}
