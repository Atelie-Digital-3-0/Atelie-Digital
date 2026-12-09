package br.com.ateliedigital.security;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.accounts.security.AccountCompletionInterceptor;
import br.com.ateliedigital.product.favorite.controller.FavoriteController;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses.FavoriteListResponse;
import br.com.ateliedigital.product.favorite.service.FavoriteService;
import br.com.ateliedigital.product.review.controller.ReviewController;
import br.com.ateliedigital.product.review.dto.ReviewResponses.ReviewListResponse;
import br.com.ateliedigital.product.review.service.ReviewService;
import br.com.ateliedigital.review.controller.ReviewSummaryController;
import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.service.ReviewSummaryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cadeia de seguranca real ({@link SecurityConfiguration}) com MockMvc ({@code @WebMvcTest}, sem Docker): rotas
 * publicas x autenticadas x restritas a ADMIN, CORS do SPA e a conversao dos papeis do Keycloak a partir de um
 * Bearer token de verdade (o {@link JwtDecoder} e mockado, o conversor e o da aplicacao).
 * <p>
 * Tecnica: <b>tabela de decisao</b> metodo x rota x credencial -> status esperado.
 */
@WebMvcTest(controllers = {FavoriteController.class, ReviewController.class, ReviewSummaryController.class})
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "atelie.security.cors.allowed-origins=http://localhost:5173")
class SecurityFilterChainTest {
    private static final UUID SUB = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final Instant ISSUED = Instant.parse("2026-11-20T12:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean FavoriteService favorites;
    @MockitoBean ReviewService reviews;
    @MockitoBean AccountManagement accounts;
    @MockitoBean ReviewSummaryService summaries;
    @MockitoBean AccountCompletionInterceptor accountCompletion;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() throws Exception {
        when(accountCompletion.preHandle(any(), any(), any())).thenReturn(true);
        when(accounts.resolveAccountId(any())).thenReturn(ACCOUNT_ID);
        when(reviews.listReviews(PRODUCT_ID)).thenReturn(new ReviewListResponse(List.of(), 0, 0.0));
        when(favorites.listFavorites(ACCOUNT_ID)).thenReturn(new FavoriteListResponse(List.of()));
    }

    @Nested
    @DisplayName("Rotas publicas x autenticadas")
    class Routes {
        @Test
        @DisplayName("GET /api/reviews/{id} e publico")
        void publicReviewList() throws Exception {
            mvc.perform(get("/api/reviews/{id}", PRODUCT_ID))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.average_rating").value(0.0));
        }

        @Test
        @DisplayName("GET do resumo por IA e publico (vitrine) e responde em snake_case")
        void publicReviewSummary() throws Exception {
            when(summaries.getSummary(PRODUCT_ID)).thenReturn(new ReviewSummaryResponse(PRODUCT_ID, "Clientes elogiam."));

            mvc.perform(get("/api/products/{id}/reviews/summary", PRODUCT_ID))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.product_id").value(PRODUCT_ID.toString()))
                    .andExpect(jsonPath("$.summary").value("Clientes elogiam."));
        }

        @Test
        @DisplayName("resumo por IA: 404 para produto inexistente e 502 quando a IA esta fora")
        void reviewSummaryErrors() throws Exception {
            UUID missing = UUID.fromString("00000000-0000-0000-0000-000000000999");
            when(summaries.getSummary(missing))
                    .thenThrow(new br.com.ateliedigital.exceptions.ResourceNotFoundException("Product not found"));
            when(summaries.getSummary(PRODUCT_ID)).thenThrow(new RestClientException("ia down"));

            mvc.perform(get("/api/products/{id}/reviews/summary", missing))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/products/{id}/reviews/summary", PRODUCT_ID))
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.message").value("External service unavailable or rejected the request"));
        }

        @ParameterizedTest(name = "{0} {1} sem token -> 401")
        @CsvSource({
                "GET,/api/favorites",
                "POST,/api/favorites/00000000-0000-0000-0000-000000000101",
                "DELETE,/api/favorites/00000000-0000-0000-0000-000000000101",
                "POST,/api/reviews/00000000-0000-0000-0000-000000000101",
                "PATCH,/api/reviews/00000000-0000-0000-0000-000000000101",
                "DELETE,/api/reviews/00000000-0000-0000-0000-000000000101"})
        void writeRoutesRequireToken(String method, String path) throws Exception {
            var request = switch (method) {
                case "GET" -> get(path);
                case "POST" -> post(path);
                case "PATCH" -> patch(path);
                default -> delete(path);
            };
            mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
            verifyNoInteractions(favorites, accounts);
        }

        @Test
        @DisplayName("com token: GET /api/favorites -> 200")
        void authenticatedFavorites() throws Exception {
            mvc.perform(get("/api/favorites").with(jwt().jwt(j -> j.subject(SUB.toString()))
                            .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.favorites").isEmpty());
        }

        @Test
        @DisplayName("Bearer invalido -> 401 (decoder rejeita)")
        void invalidBearer() throws Exception {
            when(jwtDecoder.decode("expirado")).thenThrow(new BadJwtException("expired"));

            mvc.perform(get("/api/favorites").header(HttpHeaders.AUTHORIZATION, "Bearer expirado"))
                    .andExpect(status().isUnauthorized());
            verifyNoInteractions(favorites);
        }
    }

    @Nested
    @DisplayName("Area administrativa: papeis vindos do Keycloak pelo conversor da aplicacao")
    class Admin {
        @ParameterizedTest(name = "{0} com papel de realm CLIENT -> 403")
        @CsvSource({"/api/admin/anything", "/api/audit/logs"})
        void clientIsForbidden(String path) throws Exception {
            bearer("tok-client", Map.of("realm_access", Map.of("roles", List.of("CLIENT"))));

            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer tok-client"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("papel de realm ADMIN passa pela autorizacao (sem handler -> 404)")
        void realmAdminIsAllowed() throws Exception {
            bearer("tok-admin", Map.of("realm_access", Map.of("roles", List.of("ADMIN"))));

            mvc.perform(get("/api/admin/anything").header(HttpHeaders.AUTHORIZATION, "Bearer tok-admin"))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("papel ADMIN de um client (resource_access) tambem passa")
        void clientRoleAdminIsAllowed() throws Exception {
            bearer("tok-res-admin", Map.of("resource_access", Map.of("atelie-web", Map.of("roles", List.of("ADMIN")))));

            mvc.perform(get("/api/audit/logs").header(HttpHeaders.AUTHORIZATION, "Bearer tok-res-admin"))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("sem token -> 401")
        void anonymous() throws Exception {
            mvc.perform(get("/api/admin/anything")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("CORS do atelie-web")
    class Cors {
        @Test
        @DisplayName("preflight de origem permitida -> 200 com os cabecalhos CORS, sem token")
        void allowedPreflight() throws Exception {
            mvc.perform(options("/api/favorites")
                            .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,traceparent"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, org.hamcrest.Matchers.containsString("POST")));
        }

        @Test
        @DisplayName("preflight de origem desconhecida -> 403")
        void rejectedPreflight() throws Exception {
            mvc.perform(options("/api/favorites")
                            .header(HttpHeaders.ORIGIN, "https://malicioso.example")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("resposta publica expoe X-Trace-Id para a origem permitida")
        void exposesHeadersOnActualRequest() throws Exception {
            mvc.perform(get("/api/reviews/{id}", PRODUCT_ID).header(HttpHeaders.ORIGIN, "http://localhost:5173"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                            org.hamcrest.Matchers.containsString("X-Trace-Id")));
        }
    }

    private void bearer(String value, Map<String, Object> claims) {
        Jwt jwt = Jwt.withTokenValue(value).header("alg", "none").subject(SUB.toString())
                .issuedAt(ISSUED).expiresAt(ISSUED.plusSeconds(3600)).claims(c -> c.putAll(claims)).build();
        when(jwtDecoder.decode(value)).thenReturn(jwt);
    }
}
