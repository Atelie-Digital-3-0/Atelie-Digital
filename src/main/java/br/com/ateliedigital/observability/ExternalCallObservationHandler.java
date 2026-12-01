package br.com.ateliedigital.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.springframework.http.client.observation.ClientRequestObservationContext;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * Metrica {@code atelie.external.call} (Timer) para toda chamada feita por um {@code RestClient} do Spring Boot:
 * labels {@code provider} (pelo host), {@code operation} (metodo HTTP) e {@code outcome} ({@code ok},
 * {@code client_error}, {@code server_error}, {@code timeout}, {@code error}). Nunca usa a URL como label: ela pode
 * conter IDs (spec 6.2).
 */
class ExternalCallObservationHandler implements ObservationHandler<ClientRequestObservationContext> {
    static final String METRIC = "atelie.external.call";
    private static final String SAMPLE_KEY = ExternalCallObservationHandler.class.getName() + ".sample";

    private final MeterRegistry meterRegistry;
    private final Map<String, String> providersByHost;

    /** @param providersByHost host (minusculo) -> provider; hosts fora do mapa caem na heuristica por nome. */
    ExternalCallObservationHandler(MeterRegistry meterRegistry, Map<String, String> providersByHost) {
        this.meterRegistry = meterRegistry;
        this.providersByHost = providersByHost;
    }

    @Override
    public boolean supportsContext(Observation.Context context) {
        return context instanceof ClientRequestObservationContext;
    }

    @Override
    public void onStart(ClientRequestObservationContext context) {
        context.put(SAMPLE_KEY, Timer.start(meterRegistry));
    }

    @Override
    public void onStop(ClientRequestObservationContext context) {
        Timer.Sample sample = context.get(SAMPLE_KEY);
        if (sample == null) {
            return;
        }
        String method = context.getCarrier() == null ? "UNKNOWN" : context.getCarrier().getMethod().name();
        sample.stop(Timer.builder(METRIC)
                .description("Chamadas HTTP a servicos externos")
                .tag("provider", provider(context))
                .tag("operation", method)
                .tag("outcome", outcome(context))
                .register(meterRegistry));
    }

    String provider(ClientRequestObservationContext context) {
        URI uri = context.getCarrier() == null ? null : context.getCarrier().getURI();
        String host = uri == null || uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String configured = providersByHost.get(host);
        if (configured != null) {
            return configured;
        }
        if (host.contains("abacatepay")) {
            return "abacatepay";
        }
        if (host.contains("melhorenvio")) {
            return "melhorenvio";
        }
        if (host.contains("viacep")) {
            return "viacep";
        }
        return "other";
    }

    static String outcome(ClientRequestObservationContext context) {
        Throwable error = context.getError();
        if (error != null) {
            return isTimeout(error) ? "timeout" : "error";
        }
        try {
            if (context.getResponse() == null) {
                return "error";
            }
            int status = context.getResponse().getStatusCode().value();
            if (status >= 500) {
                return "server_error";
            }
            return status >= 400 ? "client_error" : "ok";
        } catch (Exception exception) {
            return "error";
        }
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException
                    || current instanceof TimeoutException) {
                return true;
            }
        }
        return false;
    }
}
