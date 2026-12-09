package br.com.ateliedigital.product.unit.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.exceptions.GlobalExceptionHandler;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.favorite.controller.FavoriteController;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses.FavoriteListResponse;
import br.com.ateliedigital.product.favorite.dto.FavoriteResponses.FavoriteResponse;
import br.com.ateliedigital.product.favorite.service.FavoriteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes unitarios da camada HTTP de favoritos ({@code /api/favorites}): MockMvc standalone, sem contexto Spring e
 * sem Docker, com {@link FavoriteService} e {@link AccountManagement} mockados e o {@link GlobalExceptionHandler} real.
 * <p>
 * Tecnicas: <b>classes de equivalencia</b> por rota (sucesso, produto inexistente, duplicidade, id invalido, conta
 * inexistente) e uma linha por status documentado (200/201/204/400/401/404/409). A rota e autenticada
 * ({@code anyRequest().authenticated()}); o fluxo completo com banco esta em {@code FavoriteAndReviewIntegrationTest}.
 */
class FavoriteControllerTest {
    private static final UUID SUB = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID FAVORITE_ID = UUID.fromString("00000000-0000-0000-0000-000000000f01");
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");

    private FavoriteService favorites;
    private AccountManagement accounts;
    private MockMvc mvc;
    private JwtAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        favorites = mock(FavoriteService.class);
        accounts = mock(AccountManagement.class);
        mvc = MockMvcBuilders.standaloneSetup(new FavoriteController(favorites, accounts))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder()
                        .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build()))
                .build();
        Jwt jwt = new Jwt("token", NOW, NOW.plusSeconds(3600), Map.of("alg", "none"), Map.of("sub", SUB.toString()));
        authentication = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        when(accounts.resolveAccountId(authentication)).thenReturn(USER_ID);
    }

    @Nested
    @DisplayName("POST /api/favorites/{productId}")
    class Add {
        @Test
        @DisplayName("201 com o favorito criado para a conta do JWT")
        void created() throws Exception {
            when(favorites.addFavorite(USER_ID, PRODUCT_ID)).thenReturn(new FavoriteResponse(FAVORITE_ID, USER_ID, PRODUCT_ID));

            mvc.perform(post("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(FAVORITE_ID.toString()))
                    .andExpect(jsonPath("$.user_id").value(USER_ID.toString()))
                    .andExpect(jsonPath("$.product_id").value(PRODUCT_ID.toString()));
            verify(favorites).addFavorite(USER_ID, PRODUCT_ID);
        }

        @Test
        @DisplayName("409 quando o produto ja esta nos favoritos")
        void duplicate() throws Exception {
            when(favorites.addFavorite(USER_ID, PRODUCT_ID)).thenThrow(new RuleConflit("Product already favorited"));

            mvc.perform(post("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.message").value("Product already favorited"))
                    .andExpect(jsonPath("$.path").value("/api/favorites/" + PRODUCT_ID));
        }

        @Test
        @DisplayName("404 quando o produto nao existe ou esta inativo")
        void productNotFound() throws Exception {
            when(favorites.addFavorite(USER_ID, PRODUCT_ID)).thenThrow(new ResourceNotFoundException("Product not found"));

            mvc.perform(post("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found"));
        }

        @ParameterizedTest(name = "productId \"{0}\" -> 400")
        @ValueSource(strings = {"abc", "123", "00000000-0000-0000-0000-00000000000g"})
        void invalidProductId(String productId) throws Exception {
            mvc.perform(post("/api/favorites/{id}", productId).principal(authentication))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
            verifyNoInteractions(favorites);
        }

        @Test
        @DisplayName("404 quando o usuario autenticado nao tem conta local (servico nao e chamado)")
        void accountNotFound() throws Exception {
            when(accounts.resolveAccountId(authentication)).thenThrow(new ResourceNotFoundException("Account not found"));

            mvc.perform(post("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Account not found"));
            verifyNoInteractions(favorites);
        }

        @Test
        @DisplayName("401 quando o sub do JWT nao e um UUID do Keycloak")
        void invalidSubject() throws Exception {
            when(accounts.resolveAccountId(authentication))
                    .thenThrow(new ResponseStatusException(UNAUTHORIZED, "JWT subject is not a Keycloak UUID"));

            mvc.perform(post("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("JWT subject is not a Keycloak UUID"));
            verifyNoInteractions(favorites);
        }
    }

    @Nested
    @DisplayName("DELETE /api/favorites/{productId}")
    class Remove {
        @Test
        @DisplayName("204 sem corpo e remove o favorito da conta do JWT")
        void removed() throws Exception {
            mvc.perform(delete("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNoContent())
                    .andExpect(content().string(""));
            verify(favorites).removeFavorite(USER_ID, PRODUCT_ID);
        }

        @Test
        @DisplayName("404 quando o produto nao existe")
        void notFound() throws Exception {
            doThrow(new ResourceNotFoundException("Product not found")).when(favorites).removeFavorite(USER_ID, PRODUCT_ID);

            mvc.perform(delete("/api/favorites/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found"));
        }

        @Test
        @DisplayName("400 quando o productId nao e UUID")
        void invalidId() throws Exception {
            mvc.perform(delete("/api/favorites/{id}", "nao-uuid").principal(authentication))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(favorites);
        }
    }

    @Nested
    @DisplayName("GET /api/favorites")
    class ListFavorites {
        @ParameterizedTest(name = "GET {0}")
        @ValueSource(strings = {"/api/favorites", "/api/favorites/"})
        @DisplayName("200 com os favoritos da conta (com e sem barra final)")
        void list(String path) throws Exception {
            when(favorites.listFavorites(USER_ID)).thenReturn(new FavoriteListResponse(List.of(
                    new FavoriteResponse(FAVORITE_ID, USER_ID, PRODUCT_ID))));

            mvc.perform(get(path).principal(authentication))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.favorites.length()").value(1))
                    .andExpect(jsonPath("$.favorites[0].product_id").value(PRODUCT_ID.toString()));
        }

        @Test
        @DisplayName("200 com lista vazia quando nao ha favoritos")
        void empty() throws Exception {
            when(favorites.listFavorites(USER_ID)).thenReturn(new FavoriteListResponse(List.of()));

            mvc.perform(get("/api/favorites").principal(authentication))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.favorites").isEmpty());
        }

        @Test
        @DisplayName("500 com mensagem generica quando o servico falha de forma inesperada")
        void unexpectedError() throws Exception {
            when(favorites.listFavorites(USER_ID)).thenThrow(new IllegalStateException("db down"));

            mvc.perform(get("/api/favorites").principal(authentication))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message").value("Internal error when processing the request"));
        }
    }
}
