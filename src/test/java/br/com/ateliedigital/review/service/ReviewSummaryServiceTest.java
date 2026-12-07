package br.com.ateliedigital.review.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.integration.ia.IaApiProperties;
import br.com.ateliedigital.review.integration.ia.ReviewSummaryClient;
import br.com.ateliedigital.review.integration.ia.ReviewSummaryUnavailableException;
import br.com.ateliedigital.review.model.ReviewSummary;
import br.com.ateliedigital.review.repository.ReviewSummaryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReviewSummaryServiceTest {

    private static final UUID PRODUCT_ID = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    private static final Instant NOW = Instant.parse("2026-12-06T18:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);

    private final ReviewSummaryRepository repository = mock(ReviewSummaryRepository.class);
    private final ReviewSummaryClient client = mock(ReviewSummaryClient.class);
    private final ProductManagement productManagement = mock(ProductManagement.class);
    private final IaApiProperties properties = new IaApiProperties(
            "http://ia.test/api/v1",
            Duration.ofSeconds(2),
            Duration.ofSeconds(60),
            TTL
    );
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final ReviewSummaryService service = new ReviewSummaryService(
            repository,
            client,
            productManagement,
            properties,
            clock
    );

    @Test
    @DisplayName("Gera resumo na IA e salva no banco quando ainda nao existe")
    void generatesAndSavesWhenMissing() {
        when(repository.findById(PRODUCT_ID)).thenReturn(Optional.empty());
        when(client.summarize(PRODUCT_ID)).thenReturn("Resumo gerado pela IA.");

        ReviewSummaryResponse response = service.getSummary(PRODUCT_ID);

        assertThat(response).isEqualTo(new ReviewSummaryResponse(PRODUCT_ID, "Resumo gerado pela IA."));
        verify(productManagement).validateActiveProduct(PRODUCT_ID);
        verify(repository).saveSummary(PRODUCT_ID, "Resumo gerado pela IA.", NOW);
    }

    @Test
    @DisplayName("Retorna resumo salvo no banco sem chamar a IA quando dentro do TTL")
    void returnsSavedWhenFresh() {
        ReviewSummary saved = new ReviewSummary(PRODUCT_ID, "Resumo em cache.", NOW.minus(Duration.ofHours(23).plusMinutes(59)));
        when(repository.findById(PRODUCT_ID)).thenReturn(Optional.of(saved));

        ReviewSummaryResponse response = service.getSummary(PRODUCT_ID);

        assertThat(response).isEqualTo(new ReviewSummaryResponse(PRODUCT_ID, "Resumo em cache."));
        verifyNoInteractions(client);
        verify(repository, never()).saveSummary(PRODUCT_ID, "Resumo em cache.", NOW);
    }

    @Test
    @DisplayName("Regera resumo na IA e atualiza no banco quando o TTL expirou")
    void regeneratesAndUpdatesWhenExpired() {
        ReviewSummary expired = new ReviewSummary(PRODUCT_ID, "Resumo antigo.", NOW.minus(TTL));
        when(repository.findById(PRODUCT_ID)).thenReturn(Optional.of(expired));
        when(client.summarize(PRODUCT_ID)).thenReturn("Resumo atualizado.");

        ReviewSummaryResponse response = service.getSummary(PRODUCT_ID);

        assertThat(response).isEqualTo(new ReviewSummaryResponse(PRODUCT_ID, "Resumo atualizado."));
        verify(client).summarize(PRODUCT_ID);
        verify(repository).saveSummary(PRODUCT_ID, "Resumo atualizado.", NOW);
    }

    @Test
    @DisplayName("Propaga 404 sem consultar banco nem IA quando o produto nao esta ativo")
    void failsFastWhenProductInactive() {
        doThrow(new ResourceNotFoundException("Product not found"))
                .when(productManagement).validateActiveProduct(PRODUCT_ID);

        assertThatThrownBy(() -> service.getSummary(PRODUCT_ID))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(repository, client);
    }

    @Test
    @DisplayName("Nao grava no banco quando a IA falha")
    void doesNotSaveOnClientFailure() {
        when(repository.findById(PRODUCT_ID)).thenReturn(Optional.empty());
        when(client.summarize(PRODUCT_ID)).thenThrow(new ReviewSummaryUnavailableException());

        assertThatThrownBy(() -> service.getSummary(PRODUCT_ID))
                .isInstanceOf(ReviewSummaryUnavailableException.class);
        verify(repository, never()).saveSummary(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
