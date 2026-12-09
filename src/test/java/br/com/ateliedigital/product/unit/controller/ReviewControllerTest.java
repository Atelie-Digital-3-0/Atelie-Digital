package br.com.ateliedigital.product.unit.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.exceptions.GlobalExceptionHandler;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.product.review.controller.ReviewController;
import br.com.ateliedigital.product.review.dto.ReviewRequests.CreateReviewRequest;
import br.com.ateliedigital.product.review.dto.ReviewRequests.UpdateReviewRequest;
import br.com.ateliedigital.product.review.dto.ReviewResponses.ReviewListResponse;
import br.com.ateliedigital.product.review.dto.ReviewResponses.ReviewResponse;
import br.com.ateliedigital.product.review.service.ReviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes unitarios da camada HTTP de avaliacoes ({@code /api/reviews}): MockMvc standalone, sem contexto Spring e sem
 * Docker, com {@link ReviewService} e {@link AccountManagement} mockados e o {@link GlobalExceptionHandler} real.
 * <p>
 * Tecnicas: <b>valores-limite</b> da nota (0, 1, 5, 6) e do comentario (500 x 501 caracteres), <b>classes de
 * equivalencia</b> do corpo (valido, ausente, malformado, nota ausente) e uma linha por status documentado
 * (200/201/204/400/403/404/409). A leitura ({@code GET}) e publica; as demais rotas exigem token.
 */
class ReviewControllerTest {
    private static final UUID SUB = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-00000000a001");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID REVIEW_ID = UUID.fromString("00000000-0000-0000-0000-000000000e01");
    private static final UUID VARIATION_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");

    private ReviewService reviews;
    private AccountManagement accounts;
    private MockMvc mvc;
    private JwtAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        reviews = mock(ReviewService.class);
        accounts = mock(AccountManagement.class);
        mvc = MockMvcBuilders.standaloneSetup(new ReviewController(reviews, accounts))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder()
                        .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build()))
                .build();
        Jwt jwt = new Jwt("token", NOW, NOW.plusSeconds(3600), Map.of("alg", "none"), Map.of("sub", SUB.toString()));
        authentication = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        when(accounts.resolveAccountId(authentication)).thenReturn(USER_ID);
    }

    @Nested
    @DisplayName("POST /api/reviews/{productId}")
    class Create {
        @ParameterizedTest(name = "nota {0} -> 201")
        @ValueSource(ints = {1, 3, 5})
        void validRatings(int rating) throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenReturn(review(rating, "Lindo"));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":" + rating + ",\"comment\":\"Lindo\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(REVIEW_ID.toString()))
                    .andExpect(jsonPath("$.rating").value(rating))
                    .andExpect(jsonPath("$.user_name").value("Maria"))
                    .andExpect(jsonPath("$.user_profile_image_url").value("https://img/maria.png"))
                    .andExpect(jsonPath("$.variant_name").value("Azul"));
        }

        @Test
        @DisplayName("repassa nota, comentario e variacao ao servico")
        void forwardsBody() throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenReturn(review(4, "Bom"));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID),
                            "{\"rating\":4,\"comment\":\"Bom\",\"variation_id\":\"" + VARIATION_ID + "\"}"))
                    .andExpect(status().isCreated());

            ArgumentCaptor<CreateReviewRequest> captor = ArgumentCaptor.forClass(CreateReviewRequest.class);
            verify(reviews).createReview(eq(USER_ID), eq(PRODUCT_ID), captor.capture());
            assertThat(captor.getValue()).isEqualTo(new CreateReviewRequest(4, "Bom", VARIATION_ID));
        }

        @Test
        @DisplayName("comentario com exatamente 500 caracteres e aceito")
        void commentAtLimit() throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenReturn(review(5, "a".repeat(500)));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5,\"comment\":\"" + "a".repeat(500) + "\"}"))
                    .andExpect(status().isCreated());
        }

        @ParameterizedTest(name = "{0} -> 400 \"{1}\"")
        @CsvSource(delimiter = '|', value = {
                "{\"comment\":\"sem nota\"}|Rating is required",
                "{\"rating\":0}|Rating must be at least 1",
                "{\"rating\":-1}|Rating must be at least 1",
                "{\"rating\":6}|Rating must be at most 5"})
        void invalidRating(String body, String message) throws Exception {
            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(message));
            verifyNoInteractions(reviews);
        }

        @Test
        @DisplayName("comentario com 501 caracteres -> 400")
        void commentTooLong() throws Exception {
            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5,\"comment\":\"" + "a".repeat(501) + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Comment must have at most 500 characters"));
            verifyNoInteractions(reviews);
        }

        @Test
        @DisplayName("corpo malformado -> 400")
        void malformed() throws Exception {
            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Malformed or unreadable request body"));
            verifyNoInteractions(reviews);
        }

        @Test
        @DisplayName("403 quando o usuario nao comprou ou nao recebeu o produto")
        void notPurchased() throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenThrow(new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You can only review products you purchased and received"));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("You can only review products you purchased and received"));
        }

        @Test
        @DisplayName("409 quando o usuario ja avaliou o produto")
        void duplicate() throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any()))
                    .thenThrow(new RuleConflit("You have already reviewed this product"));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("You have already reviewed this product"));
        }

        @Test
        @DisplayName("404 quando o produto nao existe")
        void productNotFound() throws Exception {
            when(reviews.createReview(eq(USER_ID), eq(PRODUCT_ID), any()))
                    .thenThrow(new ResourceNotFoundException("Product not found"));

            mvc.perform(json(post("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("GET /api/reviews/{productId} (publico)")
    class ListReviews {
        @Test
        @DisplayName("200 com avaliacoes, total e media, sem consultar a conta")
        void list() throws Exception {
            when(reviews.listReviews(PRODUCT_ID)).thenReturn(new ReviewListResponse(
                    List.of(review(5, "Otimo"), review(4, "Bom")), 2, 4.5));

            mvc.perform(get("/api/reviews/{id}", PRODUCT_ID))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.reviews.length()").value(2))
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.average_rating").value(4.5));
            verifyNoInteractions(accounts);
        }

        @Test
        @DisplayName("200 com lista vazia e media zero")
        void empty() throws Exception {
            when(reviews.listReviews(PRODUCT_ID)).thenReturn(new ReviewListResponse(List.of(), 0, 0.0));

            mvc.perform(get("/api/reviews/{id}", PRODUCT_ID))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.reviews").isEmpty())
                    .andExpect(jsonPath("$.average_rating").value(0.0));
        }

        @Test
        @DisplayName("404 quando o produto nao existe; 400 quando o id nao e UUID")
        void notFoundAndInvalid() throws Exception {
            when(reviews.listReviews(PRODUCT_ID)).thenThrow(new ResourceNotFoundException("Product not found"));

            mvc.perform(get("/api/reviews/{id}", PRODUCT_ID)).andExpect(status().isNotFound());
            mvc.perform(get("/api/reviews/{id}", "xyz")).andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("PATCH /api/reviews/{productId}")
    class Update {
        @Test
        @DisplayName("200 alterando so o comentario: a nota nao e marcada como presente")
        void onlyComment() throws Exception {
            when(reviews.updateReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenReturn(review(4, "Mudou"));

            mvc.perform(json(patch("/api/reviews/{id}", PRODUCT_ID), "{\"comment\":\"Mudou\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.comment").value("Mudou"));

            ArgumentCaptor<UpdateReviewRequest> captor = ArgumentCaptor.forClass(UpdateReviewRequest.class);
            verify(reviews).updateReview(eq(USER_ID), eq(PRODUCT_ID), captor.capture());
            assertThat(captor.getValue().isCommentPresent()).isTrue();
            assertThat(captor.getValue().isRatingPresent()).isFalse();
            assertThat(captor.getValue().getComment()).isEqualTo("Mudou");
        }

        @Test
        @DisplayName("200 alterando a nota para o limite superior 5")
        void ratingAtUpperBound() throws Exception {
            when(reviews.updateReview(eq(USER_ID), eq(PRODUCT_ID), any())).thenReturn(review(5, "Lindo"));

            mvc.perform(json(patch("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":5}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rating").value(5));

            ArgumentCaptor<UpdateReviewRequest> captor = ArgumentCaptor.forClass(UpdateReviewRequest.class);
            verify(reviews).updateReview(eq(USER_ID), eq(PRODUCT_ID), captor.capture());
            assertThat(captor.getValue().isRatingPresent()).isTrue();
            assertThat(captor.getValue().isCommentPresent()).isFalse();
        }

        @ParameterizedTest(name = "nota {0} -> 400")
        @ValueSource(ints = {0, 6})
        void ratingOutOfRange(int rating) throws Exception {
            mvc.perform(json(patch("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":" + rating + "}"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(reviews);
        }

        @Test
        @DisplayName("400 quando a nota e enviada como null (IllegalArgumentException do servico)")
        void nullRating() throws Exception {
            when(reviews.updateReview(eq(USER_ID), eq(PRODUCT_ID), any()))
                    .thenThrow(new IllegalArgumentException("Rating cannot be null"));

            mvc.perform(json(patch("/api/reviews/{id}", PRODUCT_ID), "{\"rating\":null}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Rating cannot be null"));
        }

        @Test
        @DisplayName("404 quando o usuario nao tem avaliacao para o produto")
        void reviewNotFound() throws Exception {
            when(reviews.updateReview(eq(USER_ID), eq(PRODUCT_ID), any()))
                    .thenThrow(new ResourceNotFoundException("Review not found"));

            mvc.perform(json(patch("/api/reviews/{id}", PRODUCT_ID), "{\"comment\":\"x\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Review not found"));
        }
    }

    @Nested
    @DisplayName("DELETE /api/reviews/{productId}")
    class Delete {
        @Test
        @DisplayName("204 sem corpo")
        void deleted() throws Exception {
            mvc.perform(delete("/api/reviews/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNoContent())
                    .andExpect(content().string(""));
            verify(reviews).deleteReview(USER_ID, PRODUCT_ID);
        }

        @Test
        @DisplayName("404 quando nao ha avaliacao para remover")
        void notFound() throws Exception {
            doThrow(new ResourceNotFoundException("Review not found")).when(reviews).deleteReview(USER_ID, PRODUCT_ID);

            mvc.perform(delete("/api/reviews/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("404 quando o usuario autenticado nao tem conta local (servico nao e chamado)")
        void accountNotFound() throws Exception {
            when(accounts.resolveAccountId(authentication)).thenThrow(new ResourceNotFoundException("Account not found"));

            mvc.perform(delete("/api/reviews/{id}", PRODUCT_ID).principal(authentication))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Account not found"));
            verifyNoInteractions(reviews);
        }
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.principal(authentication).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static ReviewResponse review(int rating, String comment) {
        return new ReviewResponse(REVIEW_ID, USER_ID, PRODUCT_ID, rating, comment, "Maria", "https://img/maria.png", "Azul");
    }
}
