package br.com.ateliedigital.product.integration;

import br.com.ateliedigital.product.dto.requests.ProductRequests.CreateProductRequest;
import br.com.ateliedigital.product.dto.requests.ProductRequests.ProductVariationRequest;
import br.com.ateliedigital.product.dto.requests.ProductRequests.UpdateProductRequest;
import br.com.ateliedigital.product.dto.requests.ProductRequests.UpdateProductVariationRequest;
import br.com.ateliedigital.product.dto.responses.ProductResponses.ProductResponse;
import br.com.ateliedigital.product.service.ProductService;
import br.com.ateliedigital.support.AuditLogs;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.StoreFixture;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Auditoria de product contra um Postgres real. */
class ProductAuditIntegrationTest extends PostgresIntegrationTest {

    @Autowired ProductService productService;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TransactionTemplate transaction;

    private TestUser artisan;
    private UUID productId;
    private UUID variationId;
    private long logsBefore;

    @BeforeEach
    void createProduct() {
        artisan = TestUser.random();
        SecurityContextHolder.getContext().setAuthentication(artisan.token());
        StoreFixture store = StoreFixture.insert(jdbc, artisan.keycloakId());
        logsBefore = AuditLogs.total(jdbc);
        ProductResponse product = productService.createProduct(artisan.keycloakId(), store.storeId(),
                new CreateProductRequest("Vaso artesanal", "Barro", List.of(new ProductVariationRequest(
                        new BigDecimal("10.00"), null, null, null, null, null, 5, null, null, true))));
        productId = product.id();
        variationId = product.variations().get(0).id();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void productCreationIsNotAudited() {
        assertEquals(logsBefore, AuditLogs.total(jdbc));
    }

    @Test
    void priceAndStockChangesProduceOneLogWithTheContract() {
        update(new BigDecimal("12.5"), 3, "Azul");

        List<JsonNode> logs = logs(variationId);
        assertEquals(1, logs.size());
        JsonNode log = logs.get(0);
        assertEquals("Core", log.get("microservice").asString());
        assertEquals("UPDATE", log.get("action").asString());
        assertEquals("product_variations", log.get("resource").asString());
        assertEquals(variationId.toString(), log.get("resource_id").asString());
        assertEquals(artisan.keycloakId().toString(), log.get("actor").get("user_id").asString());
        assertEquals("Atualização de registro em product_variations.", log.get("reason").asString());
        JsonNode changes = log.get("changes");
        // A cor nao e monitorada.
        assertEquals(List.of("price", "stock"), changes.propertyNames().stream().sorted().toList());
        assertChange(changes, "price", "10.00", "12.50");
        assertChange(changes, "stock", "5", "3");
    }

    @Test
    void onlyTheChangedFieldIsLogged() {
        update(null, 8, null);

        JsonNode changes = logs(variationId).get(0).get("changes");
        assertEquals(1, changes.size());
        assertChange(changes, "stock", "5", "8");
    }

    @Test
    void sameValuesOrUnmonitoredFieldsAreNotLogged() {
        // 10 e 10.00 sao o mesmo preco.
        update(new BigDecimal("10"), 5, "Verde");
        productService.updateProduct(artisan.keycloakId(), productId,
                new UpdateProductRequest("Vaso grande", null));

        assertEquals(logsBefore, AuditLogs.total(jdbc));
    }

    @Test
    void softDeleteProducesASingleProductLog() {
        productService.deleteProduct(artisan.keycloakId(), productId);

        List<JsonNode> logs = logs(productId);
        assertEquals(1, logs.size());
        JsonNode log = logs.get(0);
        assertEquals("UPDATE", log.get("action").asString());
        assertEquals("products", log.get("resource").asString());
        assertEquals(artisan.keycloakId().toString(), log.get("actor").get("user_id").asString());
        assertEquals("Exclusão lógica de registro em products.", log.get("reason").asString());
        assertEquals(1, log.get("changes").size());
        assertChange(log.get("changes"), "is_deleted", "false", "true");
        assertEquals(logsBefore + 1, AuditLogs.total(jdbc));
    }

    @Test
    void deletingOneVariationIsNotLoggedAsProductDeletion() {
        StoreFixture store = StoreFixture.insert(jdbc, artisan.keycloakId());
        ProductResponse product = productService.createProduct(artisan.keycloakId(), store.storeId(),
                new CreateProductRequest("Prato", "Barro", List.of(
                        new ProductVariationRequest(new BigDecimal("10.00"), null, null, null, null, null, 5, null, null, true),
                        new ProductVariationRequest(new BigDecimal("11.00"), null, null, null, null, null, 5, null, null, false))));

        productService.deleteVariation(artisan.keycloakId(), product.id(), product.variations().get(1).id());

        assertEquals(0, logs(product.id()).size(), "o produto nao foi excluido");
    }

    @Test
    void rollbackLeavesNoLog() {
        transaction.executeWithoutResult(status -> {
            update(new BigDecimal("99.90"), 1, null);
            productService.deleteProduct(artisan.keycloakId(), productId);
            status.setRollbackOnly();
        });

        assertEquals(logsBefore, AuditLogs.total(jdbc));
    }

    private void update(BigDecimal price, Integer stock, String color) {
        productService.updateVariation(artisan.keycloakId(), productId, variationId,
                new UpdateProductVariationRequest(price, null, null, null, null, null, stock, color, null, null));
    }

    private List<JsonNode> logs(UUID resourceId) {
        return AuditLogs.of(jdbc, objectMapper, resourceId);
    }

    private static void assertChange(JsonNode changes, String field, String oldValue, String newValue) {
        assertEquals(oldValue, changes.get(field).get("old_value").asString(), field);
        assertEquals(newValue, changes.get(field).get("new_value").asString(), field);
    }
}
