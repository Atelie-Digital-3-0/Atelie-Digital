package br.com.ateliedigital.review.integration;

import br.com.ateliedigital.review.integration.ia.ReviewSummaryClient;
import br.com.ateliedigital.review.model.ReviewSummary;
import br.com.ateliedigital.review.repository.ReviewSummaryRepository;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.StoreFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReviewSummaryIntegrationTest extends PostgresIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReviewSummaryRepository summaryRepository;
    @MockitoBean private ReviewSummaryClient summaryClient;

    @Test
    void persistsSummaryAndReusesUntilTtlExpires() throws Exception {
        UUID productId = insertProduct(false);
        when(summaryClient.summarize(productId))
                .thenReturn("Acabamento impecavel e entrega rapida.")
                .thenReturn("Novo resumo apos expiracao do TTL.");

        // 1a chamada: consulta a IA e salva no banco
        mockMvc.perform(get("/api/products/{productId}/reviews/summary", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id", is(productId.toString())))
                .andExpect(jsonPath("$.summary", is("Acabamento impecavel e entrega rapida.")));

        ReviewSummary stored = summaryRepository.findById(productId).orElseThrow();
        assertThat(stored.getSummary()).isEqualTo("Acabamento impecavel e entrega rapida.");
        verify(summaryClient, times(1)).summarize(productId);

        // 2a chamada dentro do TTL: devolve do banco sem chamar a IA novamente
        mockMvc.perform(get("/api/products/{productId}/reviews/summary", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id", is(productId.toString())))
                .andExpect(jsonPath("$.summary", is("Acabamento impecavel e entrega rapida.")));

        verify(summaryClient, times(1)).summarize(productId);

        // Simula expiracao do TTL (25h atras) e verifica regeracao + atualizacao no banco
        Instant expiredAt = Instant.now().minus(25, ChronoUnit.HOURS);
        jdbc.update(
                "UPDATE product.review_summaries SET generated_at = ? WHERE product_id = ?",
                Timestamp.from(expiredAt),
                productId
        );

        mockMvc.perform(get("/api/products/{productId}/reviews/summary", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id", is(productId.toString())))
                .andExpect(jsonPath("$.summary", is("Novo resumo apos expiracao do TTL.")));

        verify(summaryClient, times(2)).summarize(productId);
        ReviewSummary refreshed = summaryRepository.findById(productId).orElseThrow();
        assertThat(refreshed.getSummary()).isEqualTo("Novo resumo apos expiracao do TTL.");
        assertThat(refreshed.getGeneratedAt()).isAfter(expiredAt);

        // Produto excluido logicamente retorna 404 mesmo tendo resumo salvo no banco
        jdbc.update("UPDATE product.products SET is_deleted = true WHERE id = ?", productId);
        mockMvc.perform(get("/api/products/{productId}/reviews/summary", productId))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsNotFoundWithoutCallingIaWhenProductDoesNotExist() throws Exception {
        UUID missingProductId = UUID.randomUUID();

        mockMvc.perform(get("/api/products/{productId}/reviews/summary", missingProductId))
                .andExpect(status().isNotFound());

        verifyNoInteractions(summaryClient);
    }

    private UUID insertProduct(boolean deleted) {
        StoreFixture store = StoreFixture.insert(jdbc, UUID.randomUUID());
        UUID productId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO product.products (id, store_id, name, is_deleted) VALUES (?, ?, ?, ?)",
                productId,
                store.storeId(),
                "Vaso Artesanal",
                deleted
        );
        return productId;
    }
}
