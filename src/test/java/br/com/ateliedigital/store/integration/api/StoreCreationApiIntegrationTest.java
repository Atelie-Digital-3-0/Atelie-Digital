package br.com.ateliedigital.store.integration.api;

import br.com.ateliedigital.outbox.model.OutboxEvent;
import br.com.ateliedigital.outbox.model.OutboxStatus;
import br.com.ateliedigital.outbox.repository.OutboxEventRepository;
import br.com.ateliedigital.storage.service.StorageService;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreClient;
import br.com.ateliedigital.store.integration.viacep.ViaCepStoreResponse;
import br.com.ateliedigital.store.model.CategoryModel;
import br.com.ateliedigital.store.model.StoreModel;
import br.com.ateliedigital.store.repository.CategoryRepository;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.support.Payloads;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Exercises store creation over HTTP with real PostgreSQL and MinIO services. */
class StoreCreationApiIntegrationTest extends PostgresIntegrationTest {

    private static final String ACCESS_KEY = "store-test-access";
    private static final String SECRET_KEY = "store-test-secret-12345";
    private static final String BUCKET = "store-api-integration-tests";
    private static final GenericContainer<?> MINIO = new GenericContainer<>(
            DockerImageName.parse("cgr.dev/chainguard/minio:latest"))
            .withExposedPorts(9000)
            .withEnv("MINIO_ROOT_USER", ACCESS_KEY)
            .withEnv("MINIO_ROOT_PASSWORD", SECRET_KEY)
            .withCommand("server", "/data", "--console-address", ":9001")
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000).forStatusCode(200));

    @Autowired private CategoryRepository categoryRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private StorageService storageService;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private ViaCepStoreClient viaCepStoreClient;

    private TestUser owner;
    private CategoryModel category;

    static {
        MINIO.start();
    }

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        String endpoint = "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000);
        registry.add("atelie.storage.endpoint", () -> endpoint);
        registry.add("atelie.storage.public-url", () -> endpoint);
        registry.add("atelie.storage.access-key", () -> ACCESS_KEY);
        registry.add("atelie.storage.secret-key", () -> SECRET_KEY);
        registry.add("atelie.storage.bucket", () -> BUCKET);
        registry.add("atelie.storage.max-file-size", () -> "5MB");
    }

    @BeforeAll
    static void createBucket() throws Exception {
        String endpoint = "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000);
        try (MinioClient client = MinioClient.builder().endpoint(endpoint)
                .credentials(ACCESS_KEY, SECRET_KEY).build()) {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(BUCKET).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(BUCKET).build());
            }
        }
    }

    @BeforeEach
    void prepareUniqueScenario() throws Exception {
        owner = TestUser.random();
        completeRegistration(owner, Payloads.address("01001000", "Praça da Sé", "100", true))
                .andExpect(status().is2xxSuccessful());

        category = new CategoryModel();
        category.setName("E2E " + UUID.randomUUID());
        category = categoryRepository.saveAndFlush(category);

        when(viaCepStoreClient.find(anyString())).thenReturn(
                new ViaCepStoreResponse(null, null, null, null, null, null, null));
    }

    @Test
    void clientCreatesStoreAndPersistsAddressImagesAndActivationEvent() throws Exception {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        String storeName = "Loja " + UUID.randomUUID();
        String body = """
                {"name":"%s","phone":"(11) 99999-9999","email":"loja@teste.dev",
                 "description":"Cadastro integrado","category_id":"%s",
                 "address":{"street":"Rua E2E","number":"42","neighborhood":"Centro",
                 "city":"Sao Paulo","state":"SP","zip_code":"01001-000","complement":"Sala 2"}}
                """.formatted(storeName, category.getId());

        var requestPart = new MockMultipartFile("request", "request.json",
                MediaType.APPLICATION_JSON_VALUE, body.getBytes());
        var image = new MockMultipartFile("image", "store.png", "image/png", png);
        var banner = new MockMultipartFile("banner", "banner.png", "image/png", png);

        MvcResult result = mockMvc.perform(multipart("/api/stores")
                        .file(requestPart).file(image).file(banner).with(owner.client()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/api/stores/")))
                .andExpect(jsonPath("$.name").value(storeName))
                .andExpect(jsonPath("$.artisan_id").value(owner.keycloakId().toString()))
                .andExpect(jsonPath("$.category.id").value(category.getId().toString()))
                .andExpect(jsonPath("$.address.street").value("Rua E2E"))
                .andReturn();

        UUID storeId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString())
                .get("id").asString());

        StoreModel persisted = storeRepository.findByArtisanIdAndDeletedAtIsNull(owner.keycloakId().toString())
                .orElseThrow();
        assertEquals(storeId, persisted.getId());
        assertEquals("01001-000", persisted.getAddress().getZipCode());
        assertTrue(storageService.exists(persisted.getImage()));
        assertTrue(storageService.exists(persisted.getBanner()));

        OutboxEvent event = outboxEventRepository.findAll().stream()
                .filter(candidate -> "STORE_CREATED".equals(candidate.getEventType()))
                .filter(candidate -> storeId.equals(candidate.getAggregateId()))
                .findFirst().orElseThrow();
        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(owner.keycloakId().toString(), event.getPayload().get("keycloak_id").toString());

        mockMvc.perform(get("/api/stores/me").with(owner.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(storeId.toString()))
                .andExpect(jsonPath("$.image").value(org.hamcrest.Matchers.containsString("/" + BUCKET + "/stores/")));
    }
}
