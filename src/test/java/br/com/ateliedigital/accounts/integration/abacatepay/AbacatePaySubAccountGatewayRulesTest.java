package br.com.ateliedigital.accounts.integration.abacatepay;

import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway.CreateSubAccount;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGatewayException.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Regras de validacao e de interpretacao de resposta de {@link AbacatePaySubAccountGateway} com
 * {@link MockRestServiceServer} (sem rede, sem Docker). Complementa o {@code AbacatePaySubAccountGatewayTest}.
 * <p>
 * Tecnicas: <b>classes de equivalencia</b> e <b>valores-limite</b> do pedido (CPF/CNPJ com 11 e 14 digitos x
 * 10/12/13 digitos, mascara, campos em branco), <b>tabela de decisao</b> do status HTTP de erro (4xx definitivo x
 * 408/409/429/5xx incerto) e das respostas malformadas (sucesso falso, erro preenchido, saldo negativo ou nao
 * numerico, ambiente trocado, id sem prefixo), alem da paginacao da busca por {@code externalId}.
 */
class AbacatePaySubAccountGatewayRulesTest {
    private static final String BASE = "https://api.abacatepay.test/v2";
    private final RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final AbacatePaySubAccountGateway gateway = new AbacatePaySubAccountGateway(builder.build(), true);

    private static String account(String id, String taxId, String externalId, String available, String blocked,
                                  String devMode) {
        return """
                {"id":"%s","taxId":"%s","externalId":"%s","balance":{"available":%s,"blocked":%s},"devMode":%s}
                """.formatted(id, taxId, externalId, available, blocked, devMode);
    }

    private static String ok(String data) {
        return "{\"success\":true,\"error\":null,\"data\":" + data + "}";
    }

    private static final String STORE_ACCOUNT = account("sacc_1", "11144477735", "store-1", "7000", "150", "true");

    @Nested
    @DisplayName("create: validacao do pedido (nao chama o provedor)")
    class CreateValidation {
        @ParameterizedTest(name = "taxId \"{0}\" invalido")
        @ValueSource(strings = {"1114447773", "111444777351", "1114447773512", "111444777351234", "abc.def.ghi-jk",
                "111 444 777 35"})
        void invalidTaxIds(String taxId) {
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", taxId, "store-1")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid subaccount request");
            server.verify();
        }

        @Test
        @DisplayName("pedido nulo, nome nulo/em branco, taxId nulo e externalId nulo/em branco sao rejeitados")
        void missingFields() {
            assertThatThrownBy(() -> gateway.create(null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount(null, "11144477735", "s"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount(" ", "11144477735", "s"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", null, "s"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", "11144477735", null))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", "11144477735", " "))).isInstanceOf(IllegalArgumentException.class);
            server.verify();
        }

        @Test
        @DisplayName("CNPJ com mascara (14 digitos) e aceito e comparado sem mascara")
        void cnpjWithMask() {
            server.expect(requestTo(BASE + "/sub-accounts/create")).andExpect(method(HttpMethod.POST))
                    .andRespond(withSuccess(ok(account("sacc_2", "11222333000181", "store-2", "0", "0", "true")),
                            MediaType.APPLICATION_JSON));

            var created = gateway.create(new CreateSubAccount("Loja", "11.222.333/0001-81", "store-2"));

            assertThat(created).isEqualTo(new SubAccountGateway.SubAccount("sacc_2", "11222333000181", "store-2", 0, 0, true));
        }
    }

    @Nested
    @DisplayName("create: falhas do provedor")
    class CreateFailures {
        @ParameterizedTest(name = "HTTP {0} -> {1}")
        @CsvSource({"400,REJECTED", "403,REJECTED", "422,REJECTED", "408,UNKNOWN", "409,UNKNOWN", "429,UNKNOWN",
                "500,UNKNOWN", "503,UNKNOWN"})
        void statusOutcome(int status, Outcome outcome) {
            server.expect(requestTo(BASE + "/sub-accounts/create")).andRespond(withStatus(HttpStatus.valueOf(status)));

            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", "11144477735", "store-1")))
                    .isInstanceOfSatisfying(SubAccountGatewayException.class, e -> assertThat(e.outcome()).isEqualTo(outcome));
        }

        @Test
        @DisplayName("timeout -> UNKNOWN (resultado da criacao desconhecido)")
        void timeout() {
            server.expect(requestTo(BASE + "/sub-accounts/create")).andRespond(withException(new SocketTimeoutException("timeout")));

            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", "11144477735", "store-1")))
                    .isInstanceOfSatisfying(SubAccountGatewayException.class, e -> {
                        assertThat(e.outcome()).isEqualTo(Outcome.UNKNOWN);
                        assertThat(e).hasMessage("Subaccount creation result is unknown");
                    });
        }

        @ParameterizedTest(name = "resposta com outra identidade ({0}) -> IllegalStateException")
        @CsvSource({"99999999999,store-1", "11144477735,store-9"})
        void identityMismatch(String taxId, String externalId) {
            server.expect(requestTo(BASE + "/sub-accounts/create"))
                    .andRespond(withSuccess(ok(account("sacc_1", taxId, externalId, "0", "0", "true")), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.create(new CreateSubAccount("Loja", "111.444.777-35", "store-1")))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Subaccount identity mismatch");
        }
    }

    @Nested
    @DisplayName("decodificacao da resposta (get)")
    class Decode {
        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
                "success falso|{\"success\":false,\"error\":null,\"data\":{}}|Invalid subaccount response",
                "erro preenchido|{\"success\":true,\"error\":\"x\",\"data\":{}}|Invalid subaccount response",
                "data nao e objeto|{\"success\":true,\"error\":null,\"data\":[]}|Invalid subaccount response",
                "sem balance|{\"success\":true,\"error\":null,\"data\":{\"id\":\"sacc_1\",\"devMode\":true}}|Invalid subaccount response",
                "devMode ausente|{\"success\":true,\"error\":null,\"data\":{\"id\":\"sacc_1\",\"balance\":{}}}|Invalid subaccount response",
                "ambiente de producao numa conta de teste|{\"success\":true,\"error\":null,\"data\":{\"id\":\"sacc_1\",\"balance\":{},\"devMode\":false}}|Invalid subaccount response"})
        void invalidEnvelope(String description, String body, String message) {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_1")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.get("sacc_1")).isInstanceOf(IllegalStateException.class).hasMessage(message);
        }

        @ParameterizedTest(name = "available={0}, blocked={1} -> {2}")
        @CsvSource(delimiter = '|', value = {
                "-1|0|Invalid balance",
                "0|-5|Invalid balance",
                "\"7000\"|0|Invalid balance",
                "70.5|0|Invalid balance",
                "null|0|Invalid balance"})
        void invalidBalances(String available, String blocked, String message) {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_1")).andRespond(withSuccess(
                    ok(account("sacc_1", "11144477735", "store-1", available, blocked, "true")), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.get("sacc_1")).isInstanceOf(RuntimeException.class);
        }

        @Test
        @DisplayName("saldo zero e o limite inferior valido")
        void zeroBalanceIsValid() {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_1")).andRespond(withSuccess(
                    ok(account("sacc_1", "11144477735", "store-1", "0", "0", "true")), MediaType.APPLICATION_JSON));

            assertThat(gateway.get("sacc_1").availableBalance()).isZero();
        }

        @Test
        @DisplayName("campo obrigatorio em branco -> Missing subaccount field")
        void blankField() {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_1")).andRespond(withSuccess(
                    ok(account("sacc_1", " ", "store-1", "0", "0", "true")), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.get("sacc_1")).hasMessage("Missing subaccount field");
        }

        @Test
        @DisplayName("id devolvido sem o prefixo sacc_ -> Invalid subaccount ID")
        void idWithoutPrefix() {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_1")).andRespond(withSuccess(
                    ok(account("acc_1", "11144477735", "store-1", "0", "0", "true")), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.get("sacc_1")).hasMessage("Invalid subaccount ID");
        }

        @Test
        @DisplayName("get devolve outra subconta -> Subaccount identity mismatch")
        void getMismatch() {
            server.expect(requestTo(BASE + "/sub-accounts/get?id=sacc_9")).andRespond(withSuccess(ok(STORE_ACCOUNT),
                    MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.get("sacc_9")).hasMessage("Subaccount identity mismatch");
        }

        @ParameterizedTest(name = "id \"{0}\" invalido nao chama o provedor")
        @ValueSource(strings = {"acc_1", "SACC_1", ""})
        void invalidProviderId(String id) {
            assertThatThrownBy(() -> gateway.get(id)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.get(null)).isInstanceOf(IllegalArgumentException.class);
            server.verify();
        }
    }

    @Nested
    @DisplayName("findByExternalId: paginacao")
    class FindByExternalId {
        private static String page(String items, String pagination) {
            return "{\"success\":true,\"error\":null,\"data\":[" + items + "],\"pagination\":" + pagination + "}";
        }

        @Test
        @DisplayName("primeira pagina sem mais resultados e sem itens -> vazio")
        void notFound() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("", "{\"hasMore\":false}"), MediaType.APPLICATION_JSON));

            assertThat(gateway.findByExternalId("store-1")).isEmpty();
        }

        @Test
        @DisplayName("percorre o cursor ate a ultima pagina e devolve a unica correspondencia")
        void followsCursor() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("", "{\"hasMore\":true,\"next\":\"c1\"}"), MediaType.APPLICATION_JSON));
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1&after=c1"))
                    .andRespond(withSuccess(page(STORE_ACCOUNT, "{\"hasMore\":false}"), MediaType.APPLICATION_JSON));

            assertThat(gateway.findByExternalId("store-1")).get()
                    .extracting(SubAccountGateway.SubAccount::providerId).isEqualTo("sacc_1");
            server.verify();
        }

        @Test
        @DisplayName("duas subcontas com o mesmo externalId -> ambiguo")
        void ambiguous() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1")).andRespond(withSuccess(
                    page(STORE_ACCOUNT + "," + account("sacc_2", "11144477735", "store-1", "0", "0", "true"),
                            "{\"hasMore\":false}"), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Ambiguous subaccount correlation");
        }

        @Test
        @DisplayName("item de outro externalId -> correlacao invalida")
        void correlationMismatch() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1")).andRespond(withSuccess(
                    page(account("sacc_2", "11144477735", "store-2", "0", "0", "true"), "{\"hasMore\":false}"),
                    MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Subaccount correlation mismatch");
        }

        @ParameterizedTest(name = "paginacao {0} -> invalida")
        @ValueSource(strings = {"{\"hasMore\":true}", "{\"hasMore\":true,\"next\":\" \"}", "{\"hasMore\":\"talvez\"}",
                "{\"hasMore\":true,\"next\":7}"})
        void invalidPagination(String pagination) {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("", pagination), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Invalid subaccount pagination");
        }

        @Test
        @DisplayName("cursor repetido -> paginacao invalida (evita laco infinito)")
        void repeatedCursor() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("", "{\"hasMore\":true,\"next\":\"c1\"}"), MediaType.APPLICATION_JSON));
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1&after=c1"))
                    .andRespond(withSuccess(page("", "{\"hasMore\":true,\"next\":\"c1\"}"), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Invalid subaccount pagination");
        }

        @Test
        @DisplayName("mais de 20 paginas -> limite excedido")
        void pageLimit() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("", "{\"hasMore\":true,\"next\":\"c0\"}"), MediaType.APPLICATION_JSON));
            for (int i = 0; i < 19; i++) {
                server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1&after=c" + i))
                        .andRespond(withSuccess(page("", "{\"hasMore\":true,\"next\":\"c" + (i + 1) + "\"}"),
                                MediaType.APPLICATION_JSON));
            }

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Subaccount lookup exceeded page limit");
            server.verify();
        }

        @ParameterizedTest(name = "lista malformada {0}")
        @ValueSource(strings = {
                "{\"success\":false,\"error\":null,\"data\":[],\"pagination\":{}}",
                "{\"success\":true,\"error\":\"x\",\"data\":[],\"pagination\":{}}",
                "{\"success\":true,\"error\":null,\"data\":{},\"pagination\":{}}",
                "{\"success\":true,\"error\":null,\"data\":[],\"pagination\":[]}"})
        void invalidListEnvelope(String body) {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Invalid subaccount list response");
        }

        @Test
        @DisplayName("item da lista que nao e objeto -> invalido; externalId em branco nao consulta")
        void invalidItemAndBlankExternalId() {
            server.expect(requestTo(BASE + "/sub-accounts/list?externalId=store-1"))
                    .andRespond(withSuccess(page("\"sacc_1\"", "{\"hasMore\":false}"), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> gateway.findByExternalId("store-1")).hasMessage("Invalid subaccount list item");
            assertThatThrownBy(() -> gateway.findByExternalId(" ")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> gateway.findByExternalId(null)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
