package br.com.ateliedigital.observability;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalCallObservationHandlerTest {
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ExternalCallObservationHandler handler =
            new ExternalCallObservationHandler(registry, Map.of("auth.example.com", "keycloak_admin"));

    @Test
    void recordsProviderMethodAndOutcomeWithoutTheUrl() {
        call("https://api.abacatepay.com/v2/pixQrCode/create?id=123", HttpStatus.OK, null);
        call("https://auth.example.com/admin/realms/atelie/users/550e8400", HttpStatus.SERVICE_UNAVAILABLE, null);
        call("https://viacep.com.br/ws/01001000/json", null, new SocketTimeoutException("read timed out"));

        assertThat(registry.get(ExternalCallObservationHandler.METRIC)
                .tags("provider", "abacatepay", "operation", "POST", "outcome", "ok").timer().count()).isEqualTo(1);
        assertThat(registry.get(ExternalCallObservationHandler.METRIC)
                .tags("provider", "keycloak_admin", "outcome", "server_error").timer().count()).isEqualTo(1);
        assertThat(registry.get(ExternalCallObservationHandler.METRIC)
                .tags("provider", "viacep", "outcome", "timeout").timer().count()).isEqualTo(1);
        assertThat(registry.getMeters()).allSatisfy(meter -> meter.getId().getTags()
                .forEach(tag -> assertThat(tag.getValue()).doesNotContain("/", "550e8400")));
    }

    private void call(String url, HttpStatus status, Throwable error) {
        var context = new ClientRequestObservationContext(new MockClientHttpRequest(HttpMethod.POST, URI.create(url)));
        if (status != null) {
            context.setResponse(new MockClientHttpResponse(new byte[0], status));
        }
        context.setError(error);
        handler.onStart(context);
        handler.onStop(context);
    }
}
