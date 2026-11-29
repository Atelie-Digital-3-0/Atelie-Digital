package br.com.ateliedigital.store.integration.audit;

import br.com.ateliedigital.storage.service.StorageService;
import br.com.ateliedigital.store.dto.requests.StoreAddressRequests.AddressRequest;
import br.com.ateliedigital.store.dto.requests.StoreAddressRequests.AddressUpdateRequest;
import br.com.ateliedigital.store.dto.requests.StoreRequests.CreateStoreRequest;
import br.com.ateliedigital.store.dto.requests.StoreRequests.UpdateStoreRequest;
import br.com.ateliedigital.store.dto.responses.StoreResponses.StorePublicResponse;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreClient;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreResponse;
import br.com.ateliedigital.store.service.StoreService;
import br.com.ateliedigital.support.AuditLogs;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.StoreFixture;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Auditoria de store contra um Postgres real. */
class StoreAuditIntegrationTest extends PostgresIntegrationTest {

    @Autowired StoreService storeService;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionTemplate transaction;

    @MockitoBean ViaCepStoreClient viaCepStoreClient;
    @MockitoBean StorageService storageService;

    private TestUser artisan;
    private StoreFixture store;

    @BeforeEach
    void createStore() {
        artisan = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(artisan.token());
        store = StoreFixture.insert(jdbc, artisan.keycloakId());
        when(viaCepStoreClient.find(anyString()))
                .thenReturn(new ViaCepStoreResponse(null, null, null, null, null, null, null));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void addressUpdateLogsOnlyChangedFieldsWithTheContract() {
        update(new AddressUpdateRequest("Rua Nova", "100", null, null, null, "59010-100", "Sala 2"));

        List<JsonNode> logs = logs();
        assertEquals(1, logs.size());
        JsonNode log = logs.get(0);
        assertEquals(List.of("log_id", "timestamp", "microservice", "actor", "action", "resource", "resource_id",
                "changes", "reason").stream().sorted().toList(), log.propertyNames().stream().sorted().toList());
        assertEquals("Core", log.get("microservice").asString());
        assertEquals("UPDATE", log.get("action").asString());
        assertEquals("store_addresses", log.get("resource").asString());
        assertEquals(store.addressId().toString(), log.get("resource_id").asString());
        assertEquals(artisan.keycloakId().toString(), log.get("actor").get("user_id").asString());
        assertEquals("Atualização de registro em store_addresses.", log.get("reason").asString());
        JsonNode changes = log.get("changes");
        assertEquals(List.of("complement", "street", "zip_code"),
                changes.propertyNames().stream().sorted().toList());
        assertEquals("Rua das Flores", changes.get("street").get("old_value").asString());
        assertEquals("Rua Nova", changes.get("street").get("new_value").asString());
        assertEquals("59010-100", changes.get("zip_code").get("new_value").asString());
        assertTrue(changes.get("complement").get("old_value").isNull());
    }

    @Test
    void updateWithoutAddressChangeIsNotLogged() {
        // O CEP sem hifen e formatado antes da comparacao.
        update(new AddressUpdateRequest("Rua das Flores", null, null, null, null, "59000000", null));
        storeService.updateStore(store.storeId(), artisan.keycloakId(),
                new UpdateStoreRequest("Nova descrição", null, null, null), null, null);

        assertEquals(List.of(), logs());
    }

    @Test
    void storeCreatedByTheServiceLogsOnlyTheLaterAddressUpdate() {
        TestUser owner = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(owner.token());
        UUID categoryId = jdbc.queryForObject(
                "SELECT category_id FROM store.stores WHERE id = ?", UUID.class, store.storeId());
        when(storageService.upload(any(), anyString())).thenReturn("stores/image", "stores/banner");
        long logsBefore = AuditLogs.total(jdbc);
        MockMultipartFile file = new MockMultipartFile("image", "a.png", "image/png", new byte[]{1});

        StorePublicResponse created = storeService.createStore(owner.keycloakId(),
                new CreateStoreRequest("Atelie Novo", "(84) 99999-9999", "novo@teste.dev", null, categoryId,
                        new AddressRequest("Rua A", "1", "Centro", "Natal", "RN", "59000-000", null)),
                file, file);

        assertEquals(logsBefore, AuditLogs.total(jdbc), "store creation is not audited");

        storeService.updateStore(created.id(), owner.keycloakId(), new UpdateStoreRequest(null, null, null,
                new AddressUpdateRequest(null, "2", null, null, null, null, null)), null, null);

        UUID addressId = jdbc.queryForObject(
                "SELECT address_id FROM store.stores WHERE id = ?", UUID.class, created.id());
        List<JsonNode> logs = AuditLogs.of(jdbc, objectMapper, addressId);
        assertEquals(1, logs.size());
        assertEquals(owner.keycloakId().toString(), logs.get(0).get("actor").get("user_id").asString());
        assertEquals(List.of("number"), logs.get(0).get("changes").propertyNames().stream().toList());
        assertEquals("2", logs.get(0).get("changes").get("number").get("new_value").asString());
    }

    @Test
    void rollbackLeavesNoLog() {
        transaction.executeWithoutResult(status -> {
            update(new AddressUpdateRequest("Rua Nova", null, null, null, null, null, null));
            status.setRollbackOnly();
        });

        assertEquals(List.of(), logs());
    }

    private void update(AddressUpdateRequest address) {
        storeService.updateStore(store.storeId(), artisan.keycloakId(),
                new UpdateStoreRequest(null, null, null, address), null, null);
    }

    private List<JsonNode> logs() {
        return AuditLogs.of(jdbc, objectMapper, store.addressId());
    }
}
