package br.com.ateliedigital.accounts.integration.keycloak;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Testes unitarios do cliente da Admin API do Keycloak com {@link MockRestServiceServer} (sem Keycloak e sem Docker).
 * <p>
 * Cada operacao obtem antes um token de service account ({@code client_credentials}); os testes conferem o
 * formulario do token, o Bearer repassado, o corpo enviado e o tratamento de: sucesso, 409 (e-mail duplicado),
 * outros 4xx, 5xx, timeout e respostas incompletas (sem {@code access_token}, sem {@code Location}, lista nula).
 * Tecnicas: <b>classes de equivalencia</b> das respostas e <b>tabela de decisao</b> de grant/revoke
 * (papel disponivel/atribuido x ausente x usuario inexistente).
 */
class KeycloakAdminClientTest {
    private static final String BASE = "https://keycloak.test";
    private static final String TOKEN_URL = BASE + "/realms/atelie/protocol/openid-connect/token";
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final String USER_URL = BASE + "/admin/realms/atelie/users/" + USER_ID;
    private static final String TOKEN_JSON = "{\"access_token\":\"adm-token\",\"expires_in\":60}";
    private static final String ARTISAN_ROLE = "{\"id\":\"r-1\",\"name\":\"ARTISAN\"}";

    private MockRestServiceServer server;
    private KeycloakAdminClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new KeycloakAdminClient(new KeycloakProperties(BASE, "atelie", "atelie-roles", "s3cret"), builder);
    }

    private void expectToken() {
        server.expect(requestTo(TOKEN_URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE)))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "grant_type", "client_credentials", "client_id", "atelie-roles", "client_secret", "s3cret")))
                .andRespond(withSuccess(TOKEN_JSON, MediaType.APPLICATION_JSON));
    }

    @Nested
    @DisplayName("Token de administracao")
    class AdminToken {
        @Test
        @DisplayName("resposta sem access_token -> IllegalStateException e nenhuma chamada a Admin API")
        void missingAccessToken() {
            server.expect(requestTo(TOKEN_URL)).andRespond(withSuccess("{\"error\":\"x\"}", MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> client.deleteUser(USER_ID))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Could not obtain Keycloak admin token");
            server.verify();
        }

        @Test
        @DisplayName("corpo vazio no token -> IllegalStateException")
        void emptyTokenBody() {
            server.expect(requestTo(TOKEN_URL)).andRespond(withSuccess());

            assertThatThrownBy(() -> client.deleteUser(USER_ID)).isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("401 do endpoint de token (segredo errado) propaga como erro do cliente HTTP")
        void unauthorizedClient() {
            server.expect(requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

            assertThatThrownBy(() -> client.deleteUser(USER_ID)).isInstanceOf(HttpClientErrorException.Unauthorized.class);
        }

        @Test
        @DisplayName("timeout no Keycloak -> ResourceAccessException")
        void timeout() {
            server.expect(requestTo(TOKEN_URL)).andRespond(withException(new SocketTimeoutException("Read timed out")));

            assertThatThrownBy(() -> client.deleteUser(USER_ID)).isInstanceOf(ResourceAccessException.class);
        }

        @Test
        @DisplayName("JSON malformado no token -> RestClientException")
        void malformedTokenJson() {
            server.expect(requestTo(TOKEN_URL)).andRespond(withSuccess("{\"access_token\":", MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> client.deleteUser(USER_ID)).isInstanceOf(RestClientException.class);
        }
    }

    @Nested
    @DisplayName("createUser")
    class CreateUser {
        @Test
        @DisplayName("201: envia o usuario e devolve o id extraido do Location")
        void created() {
            expectToken();
            server.expect(requestTo(BASE + "/admin/realms/atelie/users")).andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer adm-token"))
                    .andExpect(jsonPath("$.username").value("maria@teste.dev"))
                    .andExpect(jsonPath("$.email").value("maria@teste.dev"))
                    .andExpect(jsonPath("$.firstName").value("Maria"))
                    .andExpect(jsonPath("$.lastName").value("Silva"))
                    .andExpect(jsonPath("$.enabled").value(true))
                    .andExpect(jsonPath("$.emailVerified").value(false))
                    .andRespond(withStatus(HttpStatus.CREATED).location(URI.create(USER_URL)));

            assertThat(client.createUser("maria@teste.dev", "Maria", "Silva")).isEqualTo(USER_ID);
            server.verify();
        }

        @Test
        @DisplayName("409: e-mail ja cadastrado vira RuleConflit")
        void conflict() {
            expectToken();
            server.expect(requestTo(BASE + "/admin/realms/atelie/users")).andRespond(withStatus(HttpStatus.CONFLICT));

            assertThatThrownBy(() -> client.createUser("maria@teste.dev", "Maria", "Silva"))
                    .isInstanceOf(RuleConflit.class).hasMessage("Email is already registered");
        }

        @Test
        @DisplayName("400 (dados recusados) nao e convertido em conflito")
        void badRequest() {
            expectToken();
            server.expect(requestTo(BASE + "/admin/realms/atelie/users")).andRespond(withStatus(HttpStatus.BAD_REQUEST));

            assertThatThrownBy(() -> client.createUser("maria@teste.dev", "Maria", "Silva"))
                    .isInstanceOf(HttpClientErrorException.BadRequest.class);
        }

        @Test
        @DisplayName("500 do Keycloak propaga como HttpServerErrorException")
        void serverError() {
            expectToken();
            server.expect(requestTo(BASE + "/admin/realms/atelie/users")).andRespond(withServerError());

            assertThatThrownBy(() -> client.createUser("maria@teste.dev", "Maria", "Silva"))
                    .isInstanceOf(HttpServerErrorException.class);
        }

        @Test
        @DisplayName("Location com id que nao e UUID -> IllegalArgumentException")
        void invalidLocation() {
            expectToken();
            server.expect(requestTo(BASE + "/admin/realms/atelie/users"))
                    .andRespond(withStatus(HttpStatus.CREATED).location(URI.create(BASE + "/admin/realms/atelie/users/abc")));

            assertThatThrownBy(() -> client.createUser("maria@teste.dev", "Maria", "Silva"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("updateEmail, deleteUser e sendAccountSetupEmail")
    class UserOperations {
        @Test
        @DisplayName("updateEmail envia o novo e-mail como nao verificado")
        void updateEmail() {
            expectToken();
            server.expect(requestTo(USER_URL)).andExpect(method(HttpMethod.PUT))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer adm-token"))
                    .andExpect(jsonPath("$.email").value("novo@teste.dev"))
                    .andExpect(jsonPath("$.emailVerified").value(false))
                    .andRespond(withStatus(HttpStatus.NO_CONTENT));

            client.updateEmail(USER_ID, "novo@teste.dev");
            server.verify();
        }

        @Test
        @DisplayName("updateEmail com 409 vira RuleConflit")
        void updateEmailConflict() {
            expectToken();
            server.expect(requestTo(USER_URL)).andRespond(withStatus(HttpStatus.CONFLICT));

            assertThatThrownBy(() -> client.updateEmail(USER_ID, "dup@teste.dev"))
                    .isInstanceOf(RuleConflit.class).hasMessage("Email is already registered");
        }

        @Test
        @DisplayName("updateEmail com 404 (usuario removido no Keycloak) propaga o erro HTTP")
        void updateEmailNotFound() {
            expectToken();
            server.expect(requestTo(USER_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

            assertThatThrownBy(() -> client.updateEmail(USER_ID, "x@teste.dev"))
                    .isInstanceOf(HttpClientErrorException.NotFound.class);
        }

        @Test
        @DisplayName("deleteUser chama DELETE com o Bearer")
        void deleteUser() {
            expectToken();
            server.expect(requestTo(USER_URL)).andExpect(method(HttpMethod.DELETE))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer adm-token"))
                    .andRespond(withStatus(HttpStatus.NO_CONTENT));

            client.deleteUser(USER_ID);
            server.verify();
        }

        @Test
        @DisplayName("deleteUser com 5xx propaga o erro (o chamador decide se suprime)")
        void deleteUserServerError() {
            expectToken();
            server.expect(requestTo(USER_URL)).andRespond(withServerError());

            assertThatThrownBy(() -> client.deleteUser(USER_ID)).isInstanceOf(HttpServerErrorException.class);
        }

        @Test
        @DisplayName("sendAccountSetupEmail pede VERIFY_EMAIL e UPDATE_PASSWORD")
        void setupEmail() {
            expectToken();
            server.expect(requestTo(USER_URL + "/execute-actions-email")).andExpect(method(HttpMethod.PUT))
                    .andExpect(content().json("[\"VERIFY_EMAIL\",\"UPDATE_PASSWORD\"]"))
                    .andRespond(withStatus(HttpStatus.NO_CONTENT));

            client.sendAccountSetupEmail(USER_ID);
            server.verify();
        }

        @Test
        @DisplayName("sendAccountSetupEmail com 500 (SMTP do realm fora) propaga o erro")
        void setupEmailFails() {
            expectToken();
            server.expect(requestTo(USER_URL + "/execute-actions-email")).andRespond(withServerError());

            assertThatThrownBy(() -> client.sendAccountSetupEmail(USER_ID)).isInstanceOf(HttpServerErrorException.class);
        }
    }

    @Nested
    @DisplayName("grantArtisanRole / revokeArtisanRole")
    class Roles {
        private static final String AVAILABLE = USER_URL + "/role-mappings/realm/available";
        private static final String ASSIGNED = USER_URL + "/role-mappings/realm";

        @Test
        @DisplayName("grant: papel disponivel -> atribui so o ARTISAN e devolve true")
        void grantAvailable() {
            expectToken();
            server.expect(requestTo(AVAILABLE)).andExpect(method(HttpMethod.GET))
                    .andRespond(withSuccess("[{\"id\":\"r-0\",\"name\":\"ADMIN\"}," + ARTISAN_ROLE + "]", MediaType.APPLICATION_JSON));
            server.expect(requestTo(ASSIGNED)).andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer adm-token"))
                    .andExpect(content().json("[" + ARTISAN_ROLE + "]", org.springframework.test.json.JsonCompareMode.STRICT))
                    .andRespond(withStatus(HttpStatus.NO_CONTENT));

            assertThat(client.grantArtisanRole(USER_ID)).isTrue();
            server.verify();
        }

        @Test
        @DisplayName("grant: papel ja atribuido (nao disponivel) -> false sem POST; um unico token reaproveitado")
        void grantAlreadyAssigned() {
            server.expect(ExpectedCount.once(), requestTo(TOKEN_URL)).andRespond(withSuccess(TOKEN_JSON, MediaType.APPLICATION_JSON));
            server.expect(requestTo(AVAILABLE)).andRespond(withSuccess("[{\"name\":\"ADMIN\"}]", MediaType.APPLICATION_JSON));

            assertThat(client.grantArtisanRole(USER_ID)).isFalse();
            server.verify();
        }

        @Test
        @DisplayName("grant: lista vazia -> false")
        void grantEmptyList() {
            expectToken();
            server.expect(requestTo(AVAILABLE)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

            assertThat(client.grantArtisanRole(USER_ID)).isFalse();
        }

        @Test
        @DisplayName("grant: corpo nulo -> ResourceNotFoundException")
        void grantUserNotFound() {
            expectToken();
            server.expect(requestTo(AVAILABLE)).andRespond(withSuccess());

            assertThatThrownBy(() -> client.grantArtisanRole(USER_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Keycloak user was not found: " + USER_ID);
        }

        @Test
        @DisplayName("grant: 404 do Keycloak propaga o erro HTTP")
        void grantNotFoundStatus() {
            expectToken();
            server.expect(requestTo(AVAILABLE)).andRespond(withStatus(HttpStatus.NOT_FOUND));

            assertThatThrownBy(() -> client.grantArtisanRole(USER_ID)).isInstanceOf(HttpClientErrorException.NotFound.class);
        }

        @Test
        @DisplayName("revoke: papel atribuido -> DELETE com o papel no corpo")
        void revokeAssigned() {
            expectToken();
            server.expect(requestTo(ASSIGNED)).andExpect(method(HttpMethod.GET))
                    .andRespond(withSuccess("[" + ARTISAN_ROLE + ",{\"name\":\"CLIENT\"}]", MediaType.APPLICATION_JSON));
            server.expect(requestTo(ASSIGNED)).andExpect(method(HttpMethod.DELETE))
                    .andExpect(content().json("[" + ARTISAN_ROLE + "]", org.springframework.test.json.JsonCompareMode.STRICT))
                    .andRespond(withStatus(HttpStatus.NO_CONTENT));

            client.revokeArtisanRole(USER_ID);
            server.verify();
        }

        @Test
        @DisplayName("revoke: papel nao atribuido -> nenhum DELETE")
        void revokeNotAssigned() {
            expectToken();
            server.expect(requestTo(ASSIGNED)).andRespond(withSuccess("[{\"name\":\"CLIENT\"}]", MediaType.APPLICATION_JSON));

            client.revokeArtisanRole(USER_ID);
            server.verify();
        }

        @Test
        @DisplayName("revoke: corpo nulo -> nada a fazer")
        void revokeNullBody() {
            expectToken();
            server.expect(requestTo(ASSIGNED)).andRespond(withSuccess());

            client.revokeArtisanRole(USER_ID);
            server.verify();
        }
    }
}
