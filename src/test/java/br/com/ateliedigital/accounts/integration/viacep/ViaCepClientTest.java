package br.com.ateliedigital.accounts.integration.viacep;

import br.com.ateliedigital.accounts.dto.AddressResponses.ZipCodeResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Testes unitarios do cliente ViaCEP de contas com {@link MockRestServiceServer} (sem rede e sem Docker).
 * <p>
 * Tecnica: <b>classes de equivalencia</b> da entrada (CEP valido com/sem mascara x CEP invalido, que nem chega a
 * consultar) e das respostas do servico (encontrado, {@code erro=true}, corpo vazio, 4xx, 5xx, timeout, JSON
 * malformado). O contrato do cliente e nunca lancar: qualquer falha vira {@code found=false}.
 */
class ViaCepClientTest {
    private static final String BASE_URL = "https://viacep.test";
    private MockRestServiceServer server;
    private ViaCepClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ViaCepClient(builder, BASE_URL);
    }

    @Test
    @DisplayName("CEP encontrado: devolve o endereco com found=true, removendo a mascara antes da consulta")
    void found() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"cep":"01001-000","logradouro":"Praca da Se","complemento":"lado impar",
                         "bairro":"Se","localidade":"Sao Paulo","uf":"SP"}
                        """, MediaType.APPLICATION_JSON));

        ZipCodeResponse response = client.lookup("01001-000");

        assertThat(response).isEqualTo(new ZipCodeResponse("01001-000", "Praca da Se", "lado impar", "Se",
                "Sao Paulo", "SP", true));
        server.verify();
    }

    @Test
    @DisplayName("erro=true (CEP inexistente): found=false com o CEP normalizado")
    void notFoundFlag() {
        server.expect(requestTo(BASE_URL + "/ws/99999999/json/"))
                .andRespond(withSuccess("{\"erro\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.lookup("99999-999"))
                .isEqualTo(new ZipCodeResponse("99999999", null, null, null, null, null, false));
    }

    @Test
    @DisplayName("erro=\"true\" (formato texto da API nova) tambem e tratado como nao encontrado")
    void notFoundFlagAsText() {
        server.expect(requestTo(BASE_URL + "/ws/99999999/json/"))
                .andRespond(withSuccess("{\"erro\":\"true\"}", MediaType.APPLICATION_JSON));

        assertThat(client.lookup("99999999").found()).isFalse();
    }

    @Test
    @DisplayName("erro=false explicito com endereco: found=true")
    void explicitErroFalse() {
        server.expect(requestTo(BASE_URL + "/ws/59900000/json/"))
                .andRespond(withSuccess("{\"cep\":\"59900-000\",\"localidade\":\"Pau dos Ferros\",\"uf\":\"RN\",\"erro\":false}",
                        MediaType.APPLICATION_JSON));

        ZipCodeResponse response = client.lookup("59900000");
        assertThat(response.found()).isTrue();
        assertThat(response.city()).isEqualTo("Pau dos Ferros");
    }

    @Test
    @DisplayName("corpo vazio: found=false")
    void emptyBody() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/")).andRespond(withSuccess());

        assertThat(client.lookup("01001000").found()).isFalse();
    }

    @Test
    @DisplayName("400 do ViaCEP: found=false (nao propaga a excecao)")
    void clientError() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/")).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThat(client.lookup("01001000"))
                .isEqualTo(new ZipCodeResponse("01001000", null, null, null, null, null, false));
    }

    @Test
    @DisplayName("500 do ViaCEP: found=false")
    void serverError() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/")).andRespond(withServerError());

        assertThat(client.lookup("01001000").found()).isFalse();
    }

    @Test
    @DisplayName("timeout de leitura: found=false")
    void timeout() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThat(client.lookup("01001000").found()).isFalse();
    }

    @Test
    @DisplayName("JSON malformado: found=false")
    void malformedJson() {
        server.expect(requestTo(BASE_URL + "/ws/01001000/json/"))
                .andRespond(withSuccess("{\"cep\":", MediaType.APPLICATION_JSON));

        assertThat(client.lookup("01001000").found()).isFalse();
    }

    @ParameterizedTest(name = "CEP \"{0}\" invalido: nao consulta o ViaCEP e devolve o valor original")
    @ValueSource(strings = {"", "123", "0100100", "010010000", "abcdefgh", "01001-00"})
    void invalidZipCodesDoNotCallService(String rawCep) {
        ZipCodeResponse response = client.lookup(rawCep);

        assertThat(response).isEqualTo(new ZipCodeResponse(rawCep, null, null, null, null, null, false));
        server.verify();
    }
}
