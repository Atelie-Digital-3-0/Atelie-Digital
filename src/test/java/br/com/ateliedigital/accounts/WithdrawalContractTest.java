package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.integration.abacatepay.AbacatePayWithdrawalGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class WithdrawalContractTest {
    @Test void sendsDocumentedSubaccountWithdrawalAndRecordsActualFee() {
        var builder = RestClient.builder().baseUrl("https://api.abacatepay.com/v2");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.abacatepay.com/v2/sub-accounts/withdraw"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().json("""
                        {"id":"sacc_123","amount":7000,"externalId":"wd-123"}
                        """))
                .andRespond(withSuccess("""
                        {"success":true,"error":null,"data":{"id":"tran_123","subAccountId":"sacc_123",
                        "status":"COMPLETE","devMode":true,"amount":7000,"platformFee":80,"externalId":"wd-123"}}
                        """, MediaType.APPLICATION_JSON));
        var gateway = new AbacatePayWithdrawalGateway(builder.build(), true);
        var result = gateway.withdraw(new WithdrawalGateway.Request("sacc_123", 7000, "wd-123"));
        assertEquals(80, result.fee());
        assertEquals(6920, result.netAmount());
        server.verify();
    }
}
