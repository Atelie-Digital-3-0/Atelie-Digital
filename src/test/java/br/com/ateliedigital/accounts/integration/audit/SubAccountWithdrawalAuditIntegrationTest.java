package br.com.ateliedigital.accounts.integration.audit;

import br.com.ateliedigital.accounts.audit.SubAccountAuditTrail;
import br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalEventRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.accounts.service.SubAccountReconciliationServiceImpl;
import br.com.ateliedigital.accounts.service.SubAccountServiceImpl;
import br.com.ateliedigital.accounts.service.WithdrawalServiceImpl;
import br.com.ateliedigital.accounts.service.WithdrawalWebhookIngestionImpl;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.store.service.StoreOwnership;
import br.com.ateliedigital.support.AuditLogs;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Auditoria de subcontas e saques contra um Postgres real, ate a outbox. */
class SubAccountWithdrawalAuditIntegrationTest extends PostgresIntegrationTest {
    private static final String WEBHOOK_SECRET = "0123456789abcdef0123456789abcdef";
    private static final String SIGNING_KEY = "signature-key";
    private static final String CPF = "11144477735";

    @Autowired SubAccountRepository subAccounts;
    @Autowired WithdrawalRepository withdrawals;
    @Autowired WithdrawalEventRepository events;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired SubAccountAuditTrail subAccountAudit;
    @Autowired WithdrawalAuditTrail withdrawalAudit;

    private final StoreOwnership ownership = mock(StoreOwnership.class);
    private final AccountRepository owners = mock(AccountRepository.class);
    private final SubAccountGateway remoteAccounts = mock(SubAccountGateway.class);
    private final WithdrawalGateway gateway = mock(WithdrawalGateway.class);
    private TestUser owner;
    private UUID storeId;

    @BeforeEach
    void authenticateOwner() {
        owner = TestUser.random();
        storeId = UUID.randomUUID();
        var account = new Account();
        account.setFirstName("Ana");
        account.setLastName("Silva");
        account.setCpf(CPF);
        when(owners.findByKeycloakId(owner.keycloakId())).thenReturn(Optional.of(account));
        when(ownership.ownerId(storeId)).thenReturn(owner.keycloakId());
        SecurityContextHolder.getContext().setAuthentication(owner.token());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private SubAccountServiceImpl subAccountService() {
        return new SubAccountServiceImpl(ownership, owners, subAccounts, remoteAccounts,
                new TransactionTemplate(manager), Clock.systemUTC(), subAccountAudit);
    }

    private WithdrawalServiceImpl withdrawalService() {
        return new WithdrawalServiceImpl(ownership, owners, subAccounts, withdrawals, remoteAccounts, gateway,
                new TransactionTemplate(manager), Clock.systemUTC(), withdrawalAudit);
    }

    private WithdrawalWebhookIngestionImpl webhook() {
        return new WithdrawalWebhookIngestionImpl(withdrawals, events, new TransactionTemplate(manager),
                objectMapper, WEBHOOK_SECRET, SIGNING_KEY, false, withdrawalAudit);
    }

    private String remoteTaxId() {
        return CPF;
    }

    private UUID provisionActiveSubAccount() {
        var providerId = "sacc_" + UUID.randomUUID();
        when(remoteAccounts.create(any())).thenReturn(
                new SubAccountGateway.SubAccount(providerId, remoteTaxId(), storeId.toString(), 0, 0, true));
        when(remoteAccounts.get(providerId)).thenReturn(
                new SubAccountGateway.SubAccount(providerId, remoteTaxId(), storeId.toString(), 10_000, 0, true));
        subAccountService().provision(storeId, owner.keycloakId());
        return subAccountId();
    }

    private UUID subAccountId() {
        return jdbc.queryForObject("select id from accounts.sub_accounts where store_id=?", UUID.class, storeId);
    }

    private UUID withdrawalId(UUID subAccountId) {
        return jdbc.queryForObject("select id from accounts.withdrawals where sub_account_id=?",
                UUID.class, subAccountId);
    }

    private List<JsonNode> logs(UUID resourceId) {
        return AuditLogs.of(jdbc, objectMapper, resourceId);
    }

    private static void assertChange(JsonNode changes, String field, String oldValue, String newValue) {
        if (oldValue == null) {
            assertTrue(changes.get(field).get("old_value").isNull(), field);
        } else {
            assertEquals(oldValue, changes.get(field).get("old_value").asString(), field);
        }
        assertEquals(newValue, changes.get(field).get("new_value").asString(), field);
    }

    private static List<String> fields(JsonNode changes) {
        return changes.propertyNames().stream().sorted().toList();
    }

    private void completeWithdrawalResponse() {
        when(gateway.withdraw(any())).thenAnswer(call -> {
            var request = call.getArgument(0, WithdrawalGateway.Request.class);
            return new WithdrawalGateway.Result("tran_" + UUID.randomUUID(), request.subAccountId(),
                    request.externalId(), request.amount(), 80, request.amount() - 80, "COMPLETE", true);
        });
    }

    @Test
    void provisioningLogsTheRequestAndTheActivationAndReplayLogsNothing() {
        var id = provisionActiveSubAccount();

        var subAccountLogs = logs(id);
        assertEquals(2, subAccountLogs.size());
        var insert = subAccountLogs.get(0);
        assertEquals("Core", insert.get("microservice").asString());
        assertEquals("INSERT", insert.get("action").asString());
        assertEquals("sub_accounts", insert.get("resource").asString());
        assertEquals(owner.keycloakId().toString(), insert.get("actor").get("user_id").asString());
        assertEquals(List.of("correlation_id", "status", "store_id"), fields(insert.get("changes")));
        assertChange(insert.get("changes"), "store_id", null, storeId.toString());
        assertChange(insert.get("changes"), "status", null, "REQUESTED");

        var update = subAccountLogs.get(1);
        assertEquals("UPDATE", update.get("action").asString());
        assertEquals("Subconta ativada pelo provedor.", update.get("reason").asString());
        assertEquals(List.of("provider_external_id", "status"), fields(update.get("changes")));
        assertChange(update.get("changes"), "status", "REQUESTED", "ACTIVE");
        assertTrue(update.get("changes").get("provider_external_id").get("new_value").asString().startsWith("sacc_"));

        long before = AuditLogs.total(jdbc);
        subAccountService().provision(storeId, owner.keycloakId());
        assertEquals(before, AuditLogs.total(jdbc));
    }

    @Test
    void uncertainProvisioningIsLoggedAndReconciliationRecoversItAsSystem() {
        when(remoteAccounts.create(any())).thenThrow(new IllegalStateException("timeout"));
        subAccountService().provision(storeId, owner.keycloakId());
        var id = subAccountId();

        var afterTimeout = logs(id);
        assertEquals(2, afterTimeout.size());
        assertEquals("INSERT", afterTimeout.get(0).get("action").asString());
        var unknown = afterTimeout.get(1);
        assertEquals("UPDATE", unknown.get("action").asString());
        assertEquals(owner.keycloakId().toString(), unknown.get("actor").get("user_id").asString());
        assertEquals(List.of("status"), fields(unknown.get("changes")));
        assertChange(unknown.get("changes"), "status", "REQUESTED", "UNKNOWN");

        SecurityContextHolder.clearContext();
        var providerId = "sacc_" + UUID.randomUUID();
        when(remoteAccounts.findByExternalId(storeId.toString())).thenReturn(Optional.of(
                new SubAccountGateway.SubAccount(providerId, remoteTaxId(), storeId.toString(), 0, 0, true)));
        var reconciliation = new SubAccountReconciliationServiceImpl(ownership, owners, subAccounts, remoteAccounts,
                new TransactionTemplate(manager), true, subAccountAudit);
        assertTrue(reconciliation.reconcile(50) >= 1);

        var recovered = logs(id).get(2);
        assertEquals("system", recovered.get("actor").get("user_id").asString());
        assertEquals("Subconta localizada no provedor pela conciliação.", recovered.get("reason").asString());
        assertChange(recovered.get("changes"), "status", "UNKNOWN", "ACTIVE");
        assertChange(recovered.get("changes"), "provider_external_id", null, providerId);
    }

    @Test
    void withdrawalLogsTheReservationAndTheProviderResponseAndReplayLogsNothing() {
        var subAccountId = provisionActiveSubAccount();
        completeWithdrawalResponse();

        withdrawalService().request(storeId, owner.keycloakId(), "audit-wd-1", 700);

        var withdrawalLogs = logs(withdrawalId(subAccountId));
        assertEquals(2, withdrawalLogs.size());
        var insert = withdrawalLogs.get(0);
        assertEquals("INSERT", insert.get("action").asString());
        assertEquals("withdrawals", insert.get("resource").asString());
        assertEquals(owner.keycloakId().toString(), insert.get("actor").get("user_id").asString());
        assertEquals(List.of("amount", "external_id", "status", "sub_account_id"), fields(insert.get("changes")));
        assertChange(insert.get("changes"), "amount", null, "700");
        assertChange(insert.get("changes"), "status", null, "REQUESTED");
        assertChange(insert.get("changes"), "sub_account_id", null, subAccountId.toString());
        assertTrue(insert.get("changes").get("external_id").get("new_value").asString().startsWith("wd_"));

        var update = withdrawalLogs.get(1);
        assertEquals("UPDATE", update.get("action").asString());
        assertEquals("Resposta do provedor à solicitação de saque.", update.get("reason").asString());
        assertEquals(List.of("fee", "net_amount", "provider_external_id", "status"), fields(update.get("changes")));
        assertChange(update.get("changes"), "status", "REQUESTED", "COMPLETED");
        assertChange(update.get("changes"), "fee", null, "80");
        assertChange(update.get("changes"), "net_amount", null, "620");

        long before = AuditLogs.total(jdbc);
        withdrawalService().request(storeId, owner.keycloakId(), "audit-wd-1", 700);
        assertEquals(before, AuditLogs.total(jdbc));
        verify(gateway, times(1)).withdraw(any());
    }

    @Test
    void rejectedRequestChangesNothingAndLogsNothing() {
        provisionActiveSubAccount();
        long before = AuditLogs.total(jdbc);

        assertThrows(RuleConflit.class,
                () -> withdrawalService().request(storeId, owner.keycloakId(), "audit-wd-rich", 50_000));

        assertEquals(before, AuditLogs.total(jdbc));
        verifyNoInteractions(gateway);
    }

    @Test
    void uncertainWithdrawalIsLoggedAndTheWebhookConfirmsItAsSystemOnlyOnce() throws Exception {
        var subAccountId = provisionActiveSubAccount();
        when(gateway.withdraw(any())).thenThrow(new IllegalStateException("timeout"));

        withdrawalService().request(storeId, owner.keycloakId(), "audit-wd-unknown", 700);
        var id = withdrawalId(subAccountId);

        var afterTimeout = logs(id);
        assertEquals(2, afterTimeout.size());
        var unknown = afterTimeout.get(1);
        assertEquals(owner.keycloakId().toString(), unknown.get("actor").get("user_id").asString());
        assertEquals(List.of("status"), fields(unknown.get("changes")));
        assertChange(unknown.get("changes"), "status", "REQUESTED", "UNKNOWN");

        SecurityContextHolder.clearContext();
        var externalId = jdbc.queryForObject("select external_id from accounts.withdrawals where id=?",
                String.class, id);
        var providerId = "tran_" + UUID.randomUUID();
        var body = """
                {"id":"log_%s","event":"transfer.completed","apiVersion":2,"devMode":false,
                 "data":{"transfer":{"id":"%s","externalId":"%s","amount":700,
                 "status":"COMPLETE","method":"PIX","platformFee":80}}}
                """.formatted(UUID.randomUUID(), providerId, externalId).getBytes(StandardCharsets.UTF_8);
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SIGNING_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        var signature = Base64.getEncoder().encodeToString(mac.doFinal(body));

        webhook().receive(body, WEBHOOK_SECRET, signature);

        var confirmed = logs(id);
        assertEquals(3, confirmed.size());
        var update = confirmed.get(2);
        assertEquals("UPDATE", update.get("action").asString());
        assertEquals("system", update.get("actor").get("user_id").asString());
        assertEquals("Situação do saque confirmada pelo evento do provedor.", update.get("reason").asString());
        assertEquals(List.of("fee", "net_amount", "provider_external_id", "status"), fields(update.get("changes")));
        assertChange(update.get("changes"), "status", "UNKNOWN", "COMPLETED");
        assertChange(update.get("changes"), "provider_external_id", null, providerId);
        assertChange(update.get("changes"), "fee", null, "80");
        assertChange(update.get("changes"), "net_amount", null, "620");

        webhook().receive(body, WEBHOOK_SECRET, signature);
        assertEquals(3, logs(id).size());
    }
}
