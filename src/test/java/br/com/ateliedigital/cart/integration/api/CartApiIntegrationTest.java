package br.com.ateliedigital.cart.integration.api;

import br.com.ateliedigital.product.ProductVariationDetails;
import br.com.ateliedigital.support.Payloads;
import br.com.ateliedigital.support.RedisIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fluxo HTTP completo do carrinho: seguranca (JWT + conta completa + papeis), Redis real, isolamento entre
 * usuarios e reconciliacao com o modulo product (mockado).
 */
class CartApiIntegrationTest extends RedisIntegrationTest {
    private static final String URL = "/api/carts";
    private static final String V10 = "00000000-0000-0000-0000-000000000010";
    private static final String V20 = "00000000-0000-0000-0000-000000000020";
    private static final String V30 = "00000000-0000-0000-0000-000000000030";
    private static final String V99 = "00000000-0000-0000-0000-000000000099";

    /** Variacoes vendaveis simuladas (ausente = inexistente/inativa). */
    private final Map<UUID, ProductVariationDetails> products = new ConcurrentHashMap<>();

    @BeforeEach
    void stubProducts() {
        when(productManagement.findAvailableVariation(any()))
                .thenAnswer(invocation -> Optional.ofNullable(products.get(invocation.<UUID>getArgument(0))));
        when(productManagement.findAvailableVariations(anyCollection())).thenAnswer(invocation -> {
            Map<UUID, ProductVariationDetails> result = new HashMap<>();
            invocation.<Collection<UUID>>getArgument(0).forEach(id -> {
                if (products.containsKey(id)) result.put(id, products.get(id));
            });
            return result;
        });
    }

    // ----------------------------------------------------------------- seguranca

    @Test
    @DisplayName("Cart not returned because request is anonymous")
    void getFailsWhenAnonymous() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Cart not returned because registration is not completed")
    void getFailsWhenRegistrationIsNotCompleted() throws Exception {
        mockMvc.perform(get(URL).with(TestUser.random().client()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("ACCOUNT_INCOMPLETE"));
    }

    @Test
    @DisplayName("Cart not returned because the role is not allowed")
    void getFailsWhenRoleIsNotAllowed() throws Exception {
        TestUser user = completedUser();

        mockMvc.perform(get(URL).with(user.withRole("VISITOR"))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL).with(user.withRole("ADMIN"))).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ fluxo

    @Test
    @DisplayName("Full flow: add, sum, update, remove and clear")
    void fullFlow() throws Exception {
        TestUser user = completedUser();
        products.put(UUID.fromString(V10), product(V10, "49.90", 10));
        products.put(UUID.fromString(V20), product(V20, "15.00", 5));

        addItem(user, V10, 2).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        addItem(user, V10, 1).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(3));
        addItem(user, V20, 1).andExpect(status().isCreated());

        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].product_variant_id").value(V10))
                .andExpect(jsonPath("$.items[0].subtotal").value(149.70))
                .andExpect(jsonPath("$.total_items").value(2))
                .andExpect(jsonPath("$.total_quantity").value(4))
                .andExpect(jsonPath("$.total_price").value(164.70));

        mockMvc.perform(patch(URL + "/items/" + V10).with(user.client())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(1));

        mockMvc.perform(delete(URL + "/items/" + V20).with(user.client())).andExpect(status().isNoContent());
        mockMvc.perform(delete(URL + "/items/" + V20).with(user.client())).andExpect(status().isNotFound());

        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.total_price").value(49.90));

        mockMvc.perform(delete(URL).with(user.client())).andExpect(status().isNoContent());
        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.total_price").value(0));
    }

    @Test
    @DisplayName("Artisans can use the cart and carts are isolated per user")
    void cartsAreIsolatedPerUser() throws Exception {
        TestUser artisan = completedUser();
        TestUser client = completedUser();
        products.put(UUID.fromString(V10), product(V10, "49.90", 10));

        mockMvc.perform(post(URL + "/items").with(artisan.withRole("ARTISAN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"product_variant_id\": \"%s\", \"quantity\": 1}".formatted(V10)))
                .andExpect(status().isCreated());

        mockMvc.perform(get(URL).with(client.client())).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(patch(URL + "/items/" + V10).with(client.client())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 2}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(URL).with(artisan.withRole("ARTISAN"))).andExpect(jsonPath("$.items", hasSize(1)));
    }

    // ------------------------------------------------------------ integridade

    @Test
    @DisplayName("Item not added because the product does not exist or the id is not a variation; "
            + "quantity above stock is adjusted to it and rejected only when the item already has all the stock")
    void addValidatesProductIntegrity() throws Exception {
        TestUser user = completedUser();
        products.put(UUID.fromString(V10), product(V10, "49.90", 2));

        addItem(user, V99, 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Product not found"));
        addItem(user, V10, 3).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(2));
        addItem(user, V10, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Insufficient stock: only 2 units available"));
        addItem(user, V10, 100).andExpect(status().isConflict());
        addItem(user, "not-a-uuid", 1).andExpect(status().isNotFound());

        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    @DisplayName("Quantity above the per-item limit (99) is adjusted to it; at the limit, adding is rejected")
    void addAdjustsToPerItemLimit() throws Exception {
        TestUser user = completedUser();
        products.put(UUID.fromString(V10), product(V10, "1.00", 500));

        addItem(user, V10, 98).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(98));
        addItem(user, V10, 5).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(99));
        addItem(user, V10, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Quantity per item cannot exceed 99"));

        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(jsonPath("$.items[0].quantity").value(99))
                .andExpect(jsonPath("$.total_quantity").value(99));
    }

    @Test
    @DisplayName("Reading the cart flags price/stock changes and removes products no longer available")
    void getReconcilesWithProducts() throws Exception {
        TestUser user = completedUser();
        products.put(UUID.fromString(V10), product(V10, "49.90", 10));
        products.put(UUID.fromString(V20), product(V20, "15.00", 5));
        products.put(UUID.fromString(V30), product(V30, "8.00", 5));
        addItem(user, V10, 2).andExpect(status().isCreated());
        addItem(user, V20, 3).andExpect(status().isCreated());
        addItem(user, V30, 1).andExpect(status().isCreated());

        products.put(UUID.fromString(V10), product(V10, "59.90", 10)); // preco subiu
        products.put(UUID.fromString(V20), product(V20, "15.00", 1));  // estoque caiu
        products.remove(UUID.fromString(V30));                     // produto excluido

        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].status").value("PRICE_CHANGED"))
                .andExpect(jsonPath("$.items[0].unit_price").value(59.90))
                .andExpect(jsonPath("$.items[0].previous_unit_price").value(49.90))
                .andExpect(jsonPath("$.items[1].status").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.items[1].available_stock").value(1))
                .andExpect(jsonPath("$.total_price").value(119.80))
                .andExpect(jsonPath("$.removed_items[0].product_variant_id").value(V30))
                .andExpect(jsonPath("$.removed_items[0].reason").value("PRODUCT_UNAVAILABLE"));

        // O item removido saiu do Redis; atualizar a quantidade "aceita" o novo preco.
        mockMvc.perform(patch(URL + "/items/" + V10).with(user.client())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\": 2}"))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        mockMvc.perform(get(URL).with(user.client()))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.removed_items", hasSize(0)));
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions addItem(TestUser user, String variantId, int quantity) throws Exception {
        return mockMvc.perform(post(URL + "/items").with(user.client())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"product_variant_id\": \"%s\", \"quantity\": %d}".formatted(variantId, quantity)));
    }

    private TestUser completedUser() throws Exception {
        TestUser user = TestUser.random();
        completeRegistration(user, Payloads.address("01001000", "Rua A", "10", true)).andExpect(status().isOk());
        return user;
    }

    private static ProductVariationDetails product(String id, String price, int stock) {
        return new ProductVariationDetails(UUID.fromString(id), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal(price), stock, "SKU-" + id, null, null);
    }
}
