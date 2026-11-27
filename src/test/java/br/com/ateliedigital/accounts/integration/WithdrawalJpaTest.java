package br.com.ateliedigital.accounts.integration;

import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class WithdrawalJpaTest extends PostgresIntegrationTest {
    @Autowired EntityManager em;
    @Autowired WithdrawalRepository withdrawals;

    @Test @Transactional void persistsFeeAndCountsOnlyPendingReservations() {
        var account = new SubAccount(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
        account.activate("sacc_test_" + UUID.randomUUID());
        em.persist(account);
        var first = new Withdrawal(account.id(), "wd-" + UUID.randomUUID(), 700, Instant.now());
        var second = new Withdrawal(account.id(), "wd-" + UUID.randomUUID(), 500, Instant.now());
        em.persist(first); em.persist(second); em.flush();
        assertEquals(2, withdrawals.findBySubAccountIdOrderByCreatedAtDesc(account.id(),
                org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements());
        assertEquals(1200, withdrawals.reservedAmount(account.id()));
        first.apply("tran_" + UUID.randomUUID(), 80, "COMPLETE");
        em.flush(); em.clear();
        assertEquals(500, withdrawals.reservedAmount(account.id()));
        var restored = withdrawals.findById(first.id()).orElseThrow();
        assertEquals(620, restored.netAmount());
        assertEquals(Withdrawal.Status.COMPLETED, restored.status());
    }
}
