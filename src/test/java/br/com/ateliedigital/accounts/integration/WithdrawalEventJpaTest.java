package br.com.ateliedigital.accounts.integration;

import br.com.ateliedigital.accounts.model.WithdrawalEvent;
import br.com.ateliedigital.accounts.repository.WithdrawalEventRepository;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class WithdrawalEventJpaTest extends PostgresIntegrationTest {
    @Autowired WithdrawalEventRepository events;
    @Test @Transactional void persistsMinimalEvidenceForRecovery() {
        var id = "log_" + UUID.randomUUID();
        var event = events.saveAndFlush(new WithdrawalEvent(id, "a".repeat(64), "wd-123", "tran_123",
                7000, 80, "COMPLETE", Instant.now()));
        assertSame(event, events.findByEventId(id).orElseThrow());
        assertTrue(events.findByProcessedAtIsNullOrderByReceivedAtAsc(PageRequest.of(0, 100)).contains(event));
        event.processed(Instant.now());
        events.flush();
        assertFalse(events.findByProcessedAtIsNullOrderByReceivedAtAsc(PageRequest.of(0, 100)).contains(event));
    }
}
