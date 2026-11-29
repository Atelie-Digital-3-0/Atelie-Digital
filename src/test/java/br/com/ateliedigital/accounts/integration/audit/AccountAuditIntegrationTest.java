package br.com.ateliedigital.accounts.integration.audit;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.accounts.dto.AccountRequests.CompleteAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountRequests.CreateAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountRequests.UpdateAccountRequest;
import br.com.ateliedigital.accounts.dto.AccountResponses.AccountResponse;
import br.com.ateliedigital.accounts.dto.AddressRequests.AddressRequest;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.accounts.service.AddressService;
import br.com.ateliedigital.outbox.worker.OutboxEventProcessor;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Auditoria de accounts contra um Postgres real: outbox, historico do Envers e reversao no Keycloak. */
class AccountAuditIntegrationTest extends PostgresIntegrationTest {

    @Autowired AccountService accountService;
    @Autowired AddressService addressService;
    @Autowired AccountManagement accountManagement;
    @Autowired OutboxEventProcessor processor;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionTemplate transaction;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void newAccountProducesInsertLogsWithTheContract() {
        TestUser user = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(user.token());

        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));

        JsonNode log = single(account.id());
        assertEquals(List.of("log_id", "timestamp", "microservice", "actor", "action", "resource", "resource_id",
                "changes", "reason").stream().sorted().toList(), log.propertyNames().stream().sorted().toList());
        assertEquals("INSERT", log.get("action").asString());
        assertEquals("accounts", log.get("resource").asString());
        assertEquals("Core", log.get("microservice").asString());
        assertEquals(account.id().toString(), log.get("resource_id").asString());
        assertEquals(user.keycloakId().toString(), log.get("actor").get("user_id").asString());
        assertTrue(log.get("timestamp").asString().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"));
        assertTrue(log.get("changes").isEmpty());

        UUID addressId = account.addresses().get(0).id();
        assertEquals("INSERT", single(addressId).get("action").asString());

        assertEquals(user.keycloakId().toString(), jdbc.queryForObject("""
                SELECT r.actor_id FROM audit.accounts_aud a JOIN audit.revinfo r ON r.rev = a.rev WHERE a.id = ?
                """, String.class, account.id()));
        assertEquals(1, count("SELECT count(*) FROM audit.addresses_aud WHERE id = ? AND revtype = 0", addressId));
    }

    @Test
    void cpfChangeIsMaskedInTheLogAndAbsentFromHistory() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete("12345678901", "Rua A"));
        String newCpf = "98765432100";

        accountService.completeCurrent(user.token(), complete(newCpf, "Rua A"));

        List<JsonNode> logs = logs(account.id());
        assertEquals(2, logs.size());
        JsonNode changes = logs.get(1).get("changes");
        assertEquals("***.456.789-**", changes.get("cpf").get("old_value").asString());
        assertEquals("***.654.321-**", changes.get("cpf").get("new_value").asString());
        assertEquals(1, changes.size());
        assertEquals(0, count("""
                SELECT count(*) FROM integration.outbox_event
                WHERE payload::text LIKE '%12345678901%' OR payload::text LIKE '%98765432100%'
                """));
        assertEquals(0, count("""
                SELECT count(*) FROM information_schema.columns WHERE table_schema = 'audit' AND column_name = 'cpf'
                """));
    }

    @Test
    void updateLogsOnlyChangedFieldsWithNullAsJsonNull() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));
        jdbc.update("UPDATE accounts.accounts SET bio = NULL WHERE id = ?", account.id());

        accountService.updateCurrent(user.token(), new UpdateAccountRequest("Ana", null, null, null, null, "bio nova"));
        accountService.updateCurrent(user.token(), new UpdateAccountRequest("Ana", null, null, null, null, null));

        List<JsonNode> logs = logs(account.id());
        assertEquals(2, logs.size(), "update without changes must not be logged");
        JsonNode changes = logs.get(1).get("changes");
        assertEquals(2, changes.size());
        assertEquals("Ana", changes.get("first_name").get("new_value").asString());
        assertTrue(changes.get("bio").get("old_value").isNull());
    }

    @Test
    void addressFlowsLogEveryAffectedAddress() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));
        UUID first = account.addresses().get(0).id();

        UUID second = addressService.create(user.token(), address("Rua B", true)).id();
        addressService.delete(user.token(), second);

        assertEquals(List.of("INSERT", "UPDATE", "UPDATE"), actions(first));
        assertEquals("false", logs(first).get(1).get("changes").get("is_main").get("new_value").asString());
        assertEquals(List.of("INSERT", "DELETE"), actions(second));
        // Exclusao guarda os dados do registro no historico.
        assertEquals("Rua B", jdbc.queryForObject(
                "SELECT street FROM audit.addresses_aud WHERE id = ? AND revtype = 2", String.class, second));
    }

    @Test
    void completingWithAnotherMainAddressLogsInsertAndDemotion() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));

        AccountResponse updated = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua B"));

        UUID added = updated.addresses().stream().filter(a -> a.street().equals("Rua B")).findFirst()
                .orElseThrow().id();
        assertEquals(List.of("INSERT"), actions(added));
        assertEquals(List.of("INSERT", "UPDATE"), actions(account.addresses().get(0).id()));
    }

    @Test
    void artisanRoleIsLoggedOnlyWhenGranted() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));
        when(keycloak.grantArtisanRole(user.keycloakId())).thenReturn(true, false);

        accountManagement.grantArtisanRole(user.keycloakId());
        accountManagement.grantArtisanRole(user.keycloakId());

        List<JsonNode> logs = logs(account.id());
        assertEquals(2, logs.size());
        assertEquals("ARTISAN", logs.get(1).get("changes").get("role").get("new_value").asString());
        assertEquals("system", logs.get(1).get("actor").get("user_id").asString());
        verify(keycloak, never()).revokeArtisanRole(user.keycloakId());
    }

    @Test
    void rollbackLeavesNoLogAndRevertsKeycloak() {
        TestUser created = TestUser.random();
        when(keycloak.createUser(created.email(), "Maria", "Silva")).thenReturn(created.keycloakId());
        TestUser existing = TestUser.random();
        AccountResponse account = accountService.completeCurrent(existing.token(), complete(existing.cpf(), "Rua A"));
        when(keycloak.grantArtisanRole(existing.keycloakId())).thenReturn(true);
        long logsBefore = count("SELECT count(*) FROM integration.outbox_event");
        long revisionsBefore = count("SELECT count(*) FROM audit.revinfo");

        transaction.executeWithoutResult(status -> {
            accountService.create(new CreateAccountRequest("Maria", "Silva", "11999999999",
                    LocalDate.of(1990, 5, 20), created.cpf(), created.email()));
            accountService.updateCurrent(existing.token(),
                    new UpdateAccountRequest(null, null, null, null, "new." + existing.email(), null));
            accountManagement.grantArtisanRole(existing.keycloakId());
            status.setRollbackOnly();
        });

        assertEquals(logsBefore, count("SELECT count(*) FROM integration.outbox_event"));
        assertEquals(revisionsBefore, count("SELECT count(*) FROM audit.revinfo"));
        assertEquals(1, logs(account.id()).size());
        verify(keycloak).deleteUser(created.keycloakId());
        verify(keycloak).updateEmail(existing.keycloakId(), existing.email());
        verify(keycloak).revokeArtisanRole(existing.keycloakId());
    }

    @Test
    void auditLogsStayPendingWhilePublicationIsDisabled() {
        TestUser user = TestUser.random();
        AccountResponse account = accountService.completeCurrent(user.token(), complete(user.cpf(), "Rua A"));

        processor.processPending();

        assertEquals(1, count("""
                SELECT count(*) FROM integration.outbox_event
                WHERE aggregate_id = ? AND status = 'PENDING' AND attempts = 0
                """, account.id()));
    }

    private JsonNode single(UUID resourceId) {
        List<JsonNode> logs = logs(resourceId);
        assertEquals(1, logs.size());
        return logs.get(0);
    }

    private List<JsonNode> logs(UUID resourceId) {
        return jdbc.queryForList("""
                        SELECT payload::text FROM integration.outbox_event
                        WHERE aggregate_id = ? AND event_type = 'AUDIT_LOG_REGISTER' ORDER BY created_at
                        """, String.class, resourceId)
                .stream().map(objectMapper::readTree).toList();
    }

    private List<String> actions(UUID resourceId) {
        return logs(resourceId).stream().map(log -> log.get("action").asString()).toList();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static AddressRequest address(String street, boolean main) {
        return new AddressRequest("01001000", street, "10", null, "Centro", "Sao Paulo", "SP", main);
    }

    private static CompleteAccountRequest complete(String cpf, String street) {
        return new CompleteAccountRequest("Maria", "Silva", "11999999999",
                LocalDate.of(1990, 5, 20), cpf, "bio", address(street, true));
    }
}
