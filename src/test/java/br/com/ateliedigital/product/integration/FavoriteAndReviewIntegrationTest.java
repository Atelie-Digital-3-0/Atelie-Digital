package br.com.ateliedigital.product.integration;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.CheckoutAmounts;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.OrderItem;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.store.model.AddressModel;
import br.com.ateliedigital.store.model.CategoryModel;
import br.com.ateliedigital.store.model.StoreModel;
import br.com.ateliedigital.store.repository.CategoryRepository;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.support.Payloads;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FavoriteAndReviewIntegrationTest extends PostgresIntegrationTest {

    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductVariationRepository variationRepository;
    @Autowired private CheckoutRepository checkoutRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transactionTemplate;

    @Test
    void favoritesLifecycleAndProductIntegration() throws Exception {
        TestUser buyer = TestUser.random();
        TestUser otherUser = TestUser.random();
        completeRegistration(buyer, Payloads.address("01310100", "Av Paulista", "1000", true)).andExpect(status().isOk());
        completeRegistration(otherUser, Payloads.address("01310100", "Av Paulista", "1001", true)).andExpect(status().isOk());
        Account buyerAccount = accountRepository.findByKeycloakId(buyer.keycloakId()).orElseThrow();

        ProductModel activeProduct = createProduct("Camiseta Artesanal", false);
        ProductModel secondProduct = createProduct("Bolsa de Croche", false);
        ProductModel deletedProduct = createProduct("Produto Deletado", true);

        // Unauthenticated requests -> 401
        mockMvc.perform(post("/api/favorites/{id}", activeProduct.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/favorites/{id}", activeProduct.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/favorites"))
                .andExpect(status().isUnauthorized());

        // Empty list (both without and with trailing slash)
        mockMvc.perform(get("/api/favorites").with(buyer.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites", hasSize(0)));
        mockMvc.perform(get("/api/favorites/").with(buyer.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites", hasSize(0)));

        // Non-existent and deleted product -> 404
        mockMvc.perform(post("/api/favorites/{id}", UUID.randomUUID()).with(buyer.client()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Product not found")));
        mockMvc.perform(post("/api/favorites/{id}", deletedProduct.getId()).with(buyer.client()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Product not found")));

        // Add favorite -> 201
        mockMvc.perform(post("/api/favorites/{id}", activeProduct.getId()).with(buyer.client()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user_id", is(buyerAccount.getId().toString())))
                .andExpect(jsonPath("$.product_id", is(activeProduct.getId().toString())));

        // Duplicate favorite -> 409
        mockMvc.perform(post("/api/favorites/{id}", activeProduct.getId()).with(buyer.client()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", is("Product already favorited")));

        // User isolation
        mockMvc.perform(get("/api/favorites").with(buyer.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites", hasSize(1)));
        mockMvc.perform(get("/api/favorites").with(otherUser.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites", hasSize(0)));

        // Product detail is_favorite: true for buyer, false for otherUser, null for anonymous
        mockMvc.perform(get("/api/products/{id}", activeProduct.getId()).with(buyer.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_favorite", is(true)));
        mockMvc.perform(get("/api/products/{id}", activeProduct.getId()).with(otherUser.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_favorite", is(false)));
        mockMvc.perform(get("/api/products/{id}", activeProduct.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_favorite", nullValue()));

        // POST /api/products/me/favorites authenticated and anonymous and empty
        String idsJson = "[\"" + activeProduct.getId() + "\",\"" + secondProduct.getId() + "\"]";
        mockMvc.perform(post("/api/products/me/favorites")
                        .with(buyer.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(idsJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products", hasSize(2)))
                .andExpect(jsonPath("$.products[?(@.id=='" + activeProduct.getId() + "')].is_favorite", contains(true)))
                .andExpect(jsonPath("$.products[?(@.id=='" + secondProduct.getId() + "')].is_favorite", contains(false)));

        // GET /api/products/search authenticated vs anonymous
        mockMvc.perform(get("/api/products/search")
                        .param("q", "Camiseta Artesanal")
                        .with(buyer.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + activeProduct.getId() + "')].is_favorite", contains(true)));
        mockMvc.perform(get("/api/products/search")
                        .param("q", "Camiseta Artesanal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + activeProduct.getId() + "')].is_favorite", contains(nullValue())));

        mockMvc.perform(post("/api/products/me/favorites")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(idsJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products", hasSize(2)))
                .andExpect(jsonPath("$.products[0].is_favorite", nullValue()));

        mockMvc.perform(post("/api/products/me/favorites")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products", hasSize(0)));

        // Other user cannot delete buyer's favorite -> 404
        mockMvc.perform(delete("/api/favorites/{id}", activeProduct.getId()).with(otherUser.client()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Favorite not found")));

        // Soft-delete product, buyer can still unfavorite it -> 204
        transactionTemplate.executeWithoutResult(status -> {
            ProductModel managed = productRepository.findById(activeProduct.getId()).orElseThrow();
            managed.setDeleted(true);
            productRepository.save(managed);
        });
        mockMvc.perform(delete("/api/favorites/{id}", activeProduct.getId()).with(buyer.client()))
                .andExpect(status().isNoContent());

        // Already removed -> 404
        mockMvc.perform(delete("/api/favorites/{id}", activeProduct.getId()).with(buyer.client()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Favorite not found")));
    }

    @Test
    void reviewsLifecycleAndPurchaseValidation() throws Exception {
        TestUser buyer1 = TestUser.random();
        TestUser buyer2 = TestUser.random();
        TestUser nonBuyer = TestUser.random();
        completeRegistration(buyer1, Payloads.address("01310100", "Av Paulista", "100", true)).andExpect(status().isOk());
        completeRegistration(buyer2, Payloads.address("01310100", "Av Paulista", "200", true)).andExpect(status().isOk());
        completeRegistration(nonBuyer, Payloads.address("01310100", "Av Paulista", "300", true)).andExpect(status().isOk());

        Account account1 = accountRepository.findByKeycloakId(buyer1.keycloakId()).orElseThrow();
        Account account2 = accountRepository.findByKeycloakId(buyer2.keycloakId()).orElseThrow();
        Account accountNonBuyer = accountRepository.findByKeycloakId(nonBuyer.keycloakId()).orElseThrow();

        ProductModel product = createProduct("Vaso de Barro", false);
        ProductModel deletedProduct = createProduct("Vaso Excluido", true);

        // Public GET reviews when empty -> 200 with average_rating = 0.0
        mockMvc.perform(get("/api/reviews/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews", hasSize(0)))
                .andExpect(jsonPath("$.total", is(0)))
                .andExpect(jsonPath("$.average_rating", is(0.0)));

        // GET reviews on deleted / unknown product -> 404
        mockMvc.perform(get("/api/reviews/{id}", deletedProduct.getId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Product not found")));
        mockMvc.perform(get("/api/reviews/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        // Unauthenticated POST/PATCH/DELETE -> 401
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/reviews/{id}", product.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/reviews/{id}", product.getId()))
                .andExpect(status().isUnauthorized());

        // Validation errors -> 400
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":0}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"" + "a".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());

        // Order NOT delivered (SHIPPED) -> 403
        createOrderForProduct(accountNonBuyer.getId(), product, false);
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(nonBuyer.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"Ainda nao chegou\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", is("You can only review products you have purchased")));

        // Delivered orders for buyer1 and buyer2
        createOrderForProduct(account1.getId(), product, true);
        createOrderForProduct(account2.getId(), product, true);

        // Create review with comment -> 201
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"Produto excelente!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user_id", is(account1.getId().toString())))
                .andExpect(jsonPath("$.product_id", is(product.getId().toString())))
                .andExpect(jsonPath("$.rating", is(5)))
                .andExpect(jsonPath("$.comment", is("Produto excelente!")));

        // Duplicate review by same user -> 409
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", is("You have already reviewed this product")));

        // Second user reviews without comment -> 201 with comment null
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer2.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating", is(3)))
                .andExpect(jsonPath("$.comment", nullValue()));

        // Public GET reviews -> total 2, average_rating 4.0
        mockMvc.perform(get("/api/reviews/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews", hasSize(2)))
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.average_rating", is(4.0)));

        // PATCH rating only preserves comment
        mockMvc.perform(patch("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating", is(4)))
                .andExpect(jsonPath("$.comment", is("Produto excelente!")));

        // PATCH comment only preserves rating
        mockMvc.perform(patch("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"Atualizado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating", is(4)))
                .andExpect(jsonPath("$.comment", is("Atualizado")));

        // PATCH invalid rating -> 400
        mockMvc.perform(patch("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6}"))
                .andExpect(status().isBadRequest());

        // PATCH non-existent review for nonBuyer -> 404
        mockMvc.perform(patch("/api/reviews/{id}", product.getId())
                        .with(nonBuyer.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Review not found")));

        // DELETE non-existent review -> 404
        mockMvc.perform(delete("/api/reviews/{id}", product.getId()).with(nonBuyer.client()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", is("Review not found")));

        // DELETE own review -> 204
        mockMvc.perform(delete("/api/reviews/{id}", product.getId()).with(buyer1.client()))
                .andExpect(status().isNoContent());

        // Can create a new review after deleting -> 201
        mockMvc.perform(post("/api/reviews/{id}", product.getId())
                        .with(buyer1.client())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"Nova avaliacao\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comment", is("Nova avaliacao")));
    }

    private ProductModel createProduct(String name, boolean deleted) {
        return transactionTemplate.execute(status -> {
            CategoryModel category = new CategoryModel();
            category.setName("Cat-" + UUID.randomUUID());
            category = categoryRepository.save(category);

            AddressModel address = new AddressModel();
            address.setStreet("Rua das Flores");
            address.setNumber("123");
            address.setNeighborhood("Centro");
            address.setCity("Sao Paulo");
            address.setState("SP");
            address.setZipCode("01310100");

            StoreModel store = new StoreModel();
            store.setArtisanId(UUID.randomUUID().toString());
            store.setName("Loja-" + UUID.randomUUID());
            store.setCategory(category);
            store.setEmail("loja." + UUID.randomUUID() + "@teste.dev");
            store.setPhone("11999999999");
            store.setAddress(address);
            store = storeRepository.save(store);

            ProductModel product = new ProductModel();
            product.setStoreId(store.getId());
            product.setName(name);
            product.setDescription("Descricao de " + name);
            product.setDeleted(deleted);
            product = productRepository.save(product);

            ProductVariationModel variation = new ProductVariationModel();
            variation.setProduct(product);
            variation.setPrice(new BigDecimal("99.90"));
            variation.setStock(10);
            variation.setPrimary(true);
            variation.setDeleted(deleted);
            variationRepository.save(variation);

            return product;
        });
    }

    private void createOrderForProduct(UUID customerAccountId, ProductModel product, boolean delivered) {
        transactionTemplate.executeWithoutResult(status -> {
            Instant now = Instant.now();
            CheckoutAmounts amounts = CheckoutAmounts.calculate(
                    List.of(new CheckoutAmounts.StoreAmount(product.getStoreId(), 9990L, 1500L)),
                    80L
            );
            CheckoutAmounts.StoreSplit split = amounts.splits().getFirst();
            Checkout checkout = checkoutRepository.save(
                    new Checkout(customerAccountId, "idem-" + UUID.randomUUID(), "a".repeat(64), now, amounts)
            );

            Order order = new Order(
                    checkout,
                    product.getStoreId(),
                    split,
                    1500L,
                    "{\"street\":\"Av Paulista\"}",
                    "{\"street\":\"Rua das Flores\"}",
                    now
            );
            order.markPaid();
            order.markProcessing();
            order.markShipped();
            if (delivered) {
                order.markDelivered();
            }
            order = orderRepository.save(order);

            OrderItem item = new OrderItem(
                    order,
                    product.getId(),
                    null,
                    product.getName(),
                    null,
                    9990L,
                    1
            );
            entityManager.persist(item);
            entityManager.flush();
        });
    }
}
