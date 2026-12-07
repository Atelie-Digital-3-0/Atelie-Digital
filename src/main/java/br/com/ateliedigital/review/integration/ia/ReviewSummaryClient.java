package br.com.ateliedigital.review.integration.ia;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Cliente HTTP da atelie-ia-api ({@code GET {base-url}/ia/reviews/summary/?product_id={id}}), que busca as avaliacoes
 * do produto no monolito ({@code GET /api/reviews/{productId}}) e devolve um resumo gerado por LLM no formato {@code {"content": "..."}}.
 */
@Component
public class ReviewSummaryClient {
    private static final Logger log = LoggerFactory.getLogger(ReviewSummaryClient.class);

    private final RestClient restClient;

    public ReviewSummaryClient(@Qualifier("iaApiRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public String summarize(UUID productId) {
        SummaryPayload payload;
        try {
            payload = restClient.get()
                    .uri(uri -> uri.path("/ia/reviews/summary/").queryParam("product_id", productId).build())
                    .retrieve()
                    .body(SummaryPayload.class);
        } catch (HttpClientErrorException.NotFound exception) {
            throw new ResourceNotFoundException("Product not found");
        } catch (RestClientException exception) {
            log.warn("Falha ao gerar o resumo das avaliacoes do produto {}: {}", productId, exception.toString());
            throw new ReviewSummaryUnavailableException(exception);
        }
        if (payload == null || payload.content() == null || payload.content().isBlank()) {
            log.warn("Resumo das avaliacoes do produto {} veio vazio da IA", productId);
            throw new ReviewSummaryUnavailableException();
        }
        return payload.content().strip();
    }

    /** Corpo de {@code GenerationResponse} da atelie-ia-api. */
    record SummaryPayload(String content) { }
}
