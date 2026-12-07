package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.ShippingQuote;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShippingQuoteJpaTest extends PostgresIntegrationTest {
    @Autowired EntityManager em;

    @Test @Transactional void quoteIsBoundToCustomerStoreAddressCompositionServiceAndExpiry() {
        UUID customer = UUID.randomUUID();
        UUID store = UUID.randomUUID();
        UUID address = UUID.randomUUID();
        Instant expiry = Instant.parse("2026-11-27T12:15:00Z");
        var quote = new ShippingQuote(customer, store, address, "a".repeat(64), "1", 2135,
                "origin", "destination", "provider quote and packages", expiry);
        em.persist(quote);
        em.flush();
        em.clear();
        var saved = em.find(ShippingQuote.class, quote.id());
        assertTrue(saved.matches(customer, store, address, "a".repeat(64), "1", expiry.minusSeconds(1)));
        assertFalse(saved.matches(UUID.randomUUID(), store, address, "a".repeat(64), "1", expiry.minusSeconds(1)));
        assertFalse(saved.matches(customer, store, address, "b".repeat(64), "1", expiry.minusSeconds(1)));
        assertFalse(saved.matches(customer, store, address, "a".repeat(64), "2", expiry.minusSeconds(1)));
        assertFalse(saved.matches(customer, store, address, "a".repeat(64), "1", expiry));
    }
}
