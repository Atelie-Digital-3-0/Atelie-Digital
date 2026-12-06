package br.com.ateliedigital.review.service;

import br.com.ateliedigital.product.ProductManagement;
import br.com.ateliedigital.review.dto.ReviewSummaryResponse;
import br.com.ateliedigital.review.integration.ia.IaApiProperties;
import br.com.ateliedigital.review.integration.ia.ReviewSummaryClient;
import br.com.ateliedigital.review.model.ReviewSummary;
import br.com.ateliedigital.review.repository.ReviewSummaryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Busca o resumo das avaliacoes de um produto no banco quando ainda estiver dentro do TTL configurado
 * ({@code atelie.ia.summary-ttl}); caso ausente ou expirado, gera um novo resumo na atelie-ia-api e o persiste.
 */
@Service
public class ReviewSummaryService {

    private final ReviewSummaryRepository summaryRepository;
    private final ReviewSummaryClient summaryClient;
    private final ProductManagement productManagement;
    private final IaApiProperties properties;
    private final Clock clock;

    @Autowired
    public ReviewSummaryService(
            ReviewSummaryRepository summaryRepository,
            ReviewSummaryClient summaryClient,
            ProductManagement productManagement,
            IaApiProperties properties
    ) {
        this(summaryRepository, summaryClient, productManagement, properties, Clock.systemUTC());
    }

    public ReviewSummaryService(
            ReviewSummaryRepository summaryRepository,
            ReviewSummaryClient summaryClient,
            ProductManagement productManagement,
            IaApiProperties properties,
            Clock clock
    ) {
        this.summaryRepository = summaryRepository;
        this.summaryClient = summaryClient;
        this.productManagement = productManagement;
        this.properties = properties;
        this.clock = clock;
    }

    public ReviewSummaryResponse getSummary(UUID productId) {
        productManagement.validateActiveProduct(productId);

        Instant now = clock.instant();
        Optional<ReviewSummary> cached = summaryRepository.findById(productId);
        if (cached.isPresent() && cached.get().isFresh(now, properties.summaryTtl())) {
            return new ReviewSummaryResponse(productId, cached.get().getSummary());
        }

        String generated = summaryClient.summarize(productId);
        summaryRepository.saveSummary(productId, generated, clock.instant());
        return new ReviewSummaryResponse(productId, generated);
    }
}
