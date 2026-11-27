package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.WebhookEvent;
import br.com.ateliedigital.orders.repositories.WebhookEventRepository;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class WebhookEventJpaTest extends PostgresIntegrationTest {
    @Autowired WebhookEventRepository events;
    @Autowired PlatformTransactionManager manager;

    @Test void providerEventIdIsUniqueAndOnlyMinimalMetadataIsPersisted() {
        var id = "log_" + java.util.UUID.randomUUID();
        var first = new WebhookEvent(id, "a".repeat(64), "pix_123", Instant.now());
        var second = new WebhookEvent(id, "a".repeat(64), "pix_123", Instant.now());
        new TransactionTemplate(manager).execute(tx -> events.saveAndFlush(first));
        assertThrows(DataIntegrityViolationException.class, () ->
                new TransactionTemplate(manager).execute(tx -> events.saveAndFlush(second)));
        assertEquals(id, events.findByEventId(id).orElseThrow().eventId());
    }
}
