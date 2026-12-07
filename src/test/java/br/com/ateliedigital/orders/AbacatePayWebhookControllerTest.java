package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.controllers.AbacatePayWebhookController;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AbacatePayWebhookControllerTest {
    @Test void passesOriginalBytesAndAuthenticationHeadersToIngestion() {
        var ingestion = mock(PaymentWebhookIngestion.class);
        var body = "{ \"id\": \"log_1\" }".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        new AbacatePayWebhookController(ingestion).receive(body, "secret", null, "signature");
        verify(ingestion).receive(body, "secret", "signature");
    }
    @Test void rejectedAuthenticationReturnsUnauthorized() {
        var ingestion = mock(PaymentWebhookIngestion.class);
        var body = "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        doThrow(new SecurityException("Invalid webhook signature")).when(ingestion).receive(body, "secret", "bad");
        var controller = new AbacatePayWebhookController(ingestion);
        var error = assertThrows(ResponseStatusException.class, () -> controller.receive(body, "secret", null, "bad"));
        assertEquals(401, error.getStatusCode().value());
    }
}
