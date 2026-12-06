package br.com.ateliedigital.review.integration.ia;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A atelie-ia-api nao respondeu, respondeu com erro ou devolveu um resumo vazio. Vira {@code 503} pelo handler
 * de {@link ResponseStatusException}.
 */
public class ReviewSummaryUnavailableException extends ResponseStatusException {
    private static final String REASON = "Review summary is temporarily unavailable";

    public ReviewSummaryUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, REASON);
    }

    public ReviewSummaryUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, REASON, cause);
    }
}
