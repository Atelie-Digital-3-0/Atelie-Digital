package br.com.ateliedigital.accounts.integration;

import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SubAccountJpaTest extends PostgresIntegrationTest {
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    @Test @Transactional void provisioningPersistsOneSubAccountPerStore() {
        var store = UUID.randomUUID();
        var account = new SubAccount(store, UUID.randomUUID(), Instant.now());
        em.persist(account);
        em.flush();
        em.clear();
        var persisted = em.find(SubAccount.class, account.id());
        assertEquals(SubAccount.Status.REQUESTED, persisted.status());
        persisted.activate("sacc_abc");
        em.flush();
        assertEquals("sacc_abc", jdbc.queryForObject(
                "select provider_external_id from accounts.sub_accounts where store_id=?",
                String.class, store));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into accounts.sub_accounts(id,store_id,correlation_id,status,created_at) values (?,?,?,'REQUESTED',now())",
                UUID.randomUUID(), store, UUID.randomUUID()));
    }
}
