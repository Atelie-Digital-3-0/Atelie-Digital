package br.com.ateliedigital.product.unit.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.outbox.OutboxManagement;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.favorite.repository.FavoriteRepository;
import br.com.ateliedigital.product.mapper.ProductImageMapper;
import br.com.ateliedigital.product.mapper.ProductMapperImpl;
import br.com.ateliedigital.product.mapper.ProductVariationMapperImpl;
import br.com.ateliedigital.product.model.ProductImageModel;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.product.repository.ProductImageRepository;
import br.com.ateliedigital.product.repository.ProductRepository;
import br.com.ateliedigital.product.repository.ProductVariationRepository;
import br.com.ateliedigital.product.service.ProductService;
import br.com.ateliedigital.storage.event.StorageObjectDeletionHandler;
import br.com.ateliedigital.storage.event.StorageObjectDeletionPayload;
import br.com.ateliedigital.storage.service.StorageService;
import br.com.ateliedigital.store.StoreManagement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Regras de negocio do {@link ProductService} que a suite original nao exercitava (ou exercitava sem verificar
 * o efeito), escritas para matar os mutantes sobreviventes do PIT.
 *
 * <p>Os repositorios sao mocks com comportamento de "repositorio em memoria" (ids sequenciais e
 * deterministicos, consultas {@code findActive*} que respeitam a exclusao logica), e os mapeadores sao os reais
 * (MapStruct + {@link ProductImageMapper}), para que as asserções olhem o resultado observavel: resposta,
 * entidades salvas, arquivos enviados ao storage e eventos do outbox.</p>
 */
class ProductServiceRulesTest {

    private static final UUID ARTISAN = uuid(0xA1);
    private static final UUID STORE = uuid(0x51);
    private static final UUID OTHER_STORE = uuid(0x52);
    private static final UUID PRODUCT = uuid(0x91);
    private static final UUID OTHER_PRODUCT = uuid(0x92);
    private static final UUID ACCOUNT = uuid(0xC1);

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final ProductVariationRepository variationRepository = mock(ProductVariationRepository.class);
    private final ProductImageRepository imageRepository = mock(ProductImageRepository.class);
    private final StoreManagement storeManagement = mock(StoreManagement.class);
    private final OutboxManagement outbox = mock(OutboxManagement.class);
    private final StorageService storageService = mock(StorageService.class);
    private final FavoriteRepository favoriteRepository = mock(FavoriteRepository.class);
    private final ProductAuditTrail auditTrail = mock(ProductAuditTrail.class);

    private final ProductVariationMapperImpl variationMapper = new ProductVariationMapperImpl();
    private final ProductMapperImpl productMapper = new ProductMapperImpl();
    private final ProductImageMapper imageMapper = new ProductImageMapper(storageService);

    private ProductService service;

    /** "Tabelas" em memoria consultadas pelos mocks. */
    private final Map<UUID, ProductVariationModel> variations = new LinkedHashMap<>();
    private final Map<UUID, ProductImageModel> images = new LinkedHashMap<>();
    /** Chaves enviadas ao storage, na ordem. */
    private final List<String> uploads = new ArrayList<>();
    private long sequence = 0x1000;

    private ProductModel product;

    private static UUID uuid(long value) {
        return new UUID(0L, value);
    }

    private UUID nextId() {
        return uuid(sequence++);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(productMapper, "productVariationMapper", variationMapper);
        service = newService(favoriteRepository);

        product = product(PRODUCT, STORE);
        when(productRepository.findActiveById(PRODUCT)).thenReturn(Optional.of(product));
        when(productRepository.save(any(ProductModel.class))).thenAnswer(invocation -> invocation.getArgument(0));

        when(variationRepository.findActiveById(any())).thenAnswer(invocation ->
                Optional.ofNullable(variations.get(invocation.<UUID>getArgument(0)))
                        .filter(variation -> !variation.isDeleted()));
        when(variationRepository.findActiveByProductId(any())).thenAnswer(invocation ->
                variations.values().stream()
                        .filter(variation -> !variation.isDeleted())
                        .filter(variation -> variation.getProduct().getId().equals(invocation.getArgument(0)))
                        .toList());
        when(variationRepository.save(any(ProductVariationModel.class)))
                .thenAnswer(invocation -> storeVariation(invocation.getArgument(0)));
        when(variationRepository.saveAndFlush(any(ProductVariationModel.class)))
                .thenAnswer(invocation -> storeVariation(invocation.getArgument(0)));
        when(variationRepository.saveAll(anyList())).thenAnswer(invocation -> {
            List<ProductVariationModel> saved = invocation.getArgument(0);
            saved.forEach(this::storeVariation);
            return saved;
        });

        when(imageRepository.findActiveById(any())).thenAnswer(invocation ->
                Optional.ofNullable(images.get(invocation.<UUID>getArgument(0)))
                        .filter(image -> !image.isDeleted()));
        when(imageRepository.findActiveByVariationId(any())).thenAnswer(invocation ->
                images.values().stream()
                        .filter(image -> !image.isDeleted())
                        .filter(image -> image.getVariation().getId().equals(invocation.getArgument(0)))
                        .toList());
        when(imageRepository.save(any(ProductImageModel.class)))
                .thenAnswer(invocation -> storeImage(invocation.getArgument(0)));
        when(imageRepository.saveAll(anyList())).thenAnswer(invocation -> {
            List<ProductImageModel> saved = invocation.getArgument(0);
            saved.forEach(this::storeImage);
            return saved;
        });

        when(storageService.upload(any(MultipartFile.class), anyString())).thenAnswer(invocation -> {
            String key = invocation.<String>getArgument(1) + "/"
                    + invocation.<MultipartFile>getArgument(0).getOriginalFilename();
            uploads.add(key);
            return key;
        });
        when(storageService.getPublicUrl(anyString())).thenAnswer(invocation ->
                "https://cdn.example.test/" + invocation.getArgument(0));
    }

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private ProductService newService(FavoriteRepository favorites) {
        if (favorites == null) {
            return new ProductService(productRepository, variationRepository, imageRepository, storeManagement,
                    productMapper, variationMapper, imageMapper, outbox, storageService, auditTrail);
        }
        return new ProductService(productRepository, variationRepository, imageRepository, storeManagement,
                productMapper, variationMapper, imageMapper, outbox, storageService, favorites, auditTrail);
    }

    private ProductVariationModel storeVariation(ProductVariationModel variation) {
        if (variation.getId() == null) {
            variation.setId(nextId());
        }
        variations.put(variation.getId(), variation);
        return variation;
    }

    private ProductImageModel storeImage(ProductImageModel image) {
        if (image.getId() == null) {
            image.setId(nextId());
        }
        images.put(image.getId(), image);
        return image;
    }

    private static ProductModel product(UUID id, UUID storeId) {
        ProductModel model = new ProductModel();
        model.setId(id);
        model.setStoreId(storeId);
        model.setName("Vaso " + id.getLeastSignificantBits());
        model.setDescription("Ceramica");
        return model;
    }

    private ProductVariationModel variation(ProductModel owner, String sku, boolean primary) {
        ProductVariationModel variation = new ProductVariationModel();
        variation.setProduct(owner);
        variation.setSku(sku);
        variation.setPrice(new BigDecimal("10.00"));
        variation.setStock(5);
        variation.setPrimary(primary);
        return storeVariation(variation);
    }

    private ProductImageModel image(ProductVariationModel variation, String key, Integer order) {
        ProductImageModel image = new ProductImageModel();
        image.setVariation(variation);
        image.setStorageKey(key);
        image.setDisplayOrder(order);
        return storeImage(image);
    }

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile("images", name, "image/png", new byte[]{1, 2, 3});
    }

    private static List<MultipartFile> files(int count) {
        List<MultipartFile> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            result.add(file("img" + index + ".png"));
        }
        return result;
    }

    private static String prefix(UUID productId, UUID variationId) {
        return "products/" + productId + "/variations/" + variationId;
    }

    private List<String> uploadedKeys() {
        return uploads;
    }

    private List<ProductImageModel> activeImagesOf(ProductVariationModel variation) {
        return images.values().stream()
                .filter(image -> !image.isDeleted())
                .filter(image -> image.getVariation().getId().equals(variation.getId()))
                .toList();
    }

    // =====================================================================================================
    @Nested
    @DisplayName("createProduct")
    class CreateProduct {

        private ProductModel savedCopy;

        @BeforeEach
        void savedProductIsADifferentInstance() {
            // Como um merge do JPA: o produto salvo nao e a mesma instancia montada pelo mapper.
            when(productRepository.save(any(ProductModel.class))).thenAnswer(invocation -> {
                ProductModel source = invocation.getArgument(0);
                savedCopy = product(PRODUCT, source.getStoreId());
                savedCopy.setName(source.getName());
                savedCopy.setDescription(source.getDescription());
                savedCopy.setVariations(source.getVariations());
                return savedCopy;
            });
        }

        private ProductRequests.ProductVariationRequest variationRequest(String sku, boolean primary,
                                                                         List<Integer> imageIndexes) {
            return new ProductRequests.ProductVariationRequest(new BigDecimal("49.90"), null, null, null, null,
                    sku, 3, "Azul", null, primary, imageIndexes);
        }

        private ProductRequests.CreateProductRequest request(ProductRequests.ProductVariationRequest... items) {
            return new ProductRequests.CreateProductRequest("Vaso azul", "Feito a mao", List.of(items));
        }

        @Test
        @DisplayName("sem imagens (lista nula): grava loja, vincula variacoes ao produto salvo e nao usa o storage")
        void createsWithoutImages() {
            ProductResponses.ProductResponse response = service.createProduct(ARTISAN, STORE, request(
                    variationRequest("SKU-1", true, null),
                    variationRequest(null, false, List.of())), null);

            assertThat(response.id()).isEqualTo(PRODUCT);
            assertThat(response.storeId()).isEqualTo(STORE);
            assertThat(response.name()).isEqualTo("Vaso azul");
            assertThat(response.isFavorite()).isNull();
            assertThat(response.variations()).extracting(ProductResponses.ProductVariationResponse::sku)
                    .containsExactly("SKU-1", null);
            assertThat(variations.values())
                    .allSatisfy(variation -> assertThat(variation.getProduct()).isSameAs(savedCopy));
            verify(storeManagement).validateStoreOwnership(STORE, ARTISAN);
            verify(storageService, never()).upload(any(), anyString());
        }

        @Test
        @DisplayName("SKU em branco nao passa pela checagem de unicidade")
        void blankSkuIsNotCheckedForUniqueness() {
            when(variationRepository.existsBySkuIncludingDeleted(anyString())).thenReturn(true);

            assertThatCode(() -> service.createProduct(ARTISAN, STORE,
                    request(variationRequest("   ", true, null)), List.of()))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("SKU ja cadastrado (mesmo excluido) gera conflito e nada e salvo")
        void duplicatedSkuIsRejected() {
            when(variationRepository.existsBySkuIncludingDeleted("SKU-1")).thenReturn(true);

            assertThatThrownBy(() -> service.createProduct(ARTISAN, STORE,
                    request(variationRequest("SKU-1", true, null)), List.of()))
                    .isInstanceOf(RuleConflit.class);
            verify(productRepository, never()).save(any());
        }

        @Test
        @DisplayName("imagens sem imageIndexes vao todas para a variacao principal (compatibilidade)")
        void imagesWithoutIndexesGoToPrimaryVariation() {
            service.createProduct(ARTISAN, STORE, request(
                    variationRequest("SKU-1", false, null),
                    variationRequest("SKU-2", true, List.of())), files(2));

            ProductVariationModel primary = variations.values().stream()
                    .filter(ProductVariationModel::isPrimary).findFirst().orElseThrow();
            assertThat(uploadedKeys()).containsExactly(
                    prefix(PRODUCT, primary.getId()) + "/img0.png",
                    prefix(PRODUCT, primary.getId()) + "/img1.png");
        }

        @Test
        @DisplayName("imageIndexes distribui cada arquivo para a sua variacao, na ordem pedida")
        void imageIndexesDistributeFiles() {
            service.createProduct(ARTISAN, STORE, request(
                    variationRequest("SKU-1", true, null),
                    variationRequest("SKU-2", false, List.of()),
                    variationRequest("SKU-3", false, List.of(1, 0))), files(2));

            ProductVariationModel third = variations.values().stream()
                    .filter(variation -> "SKU-3".equals(variation.getSku())).findFirst().orElseThrow();
            assertThat(uploadedKeys()).containsExactly(
                    prefix(PRODUCT, third.getId()) + "/img1.png",
                    prefix(PRODUCT, third.getId()) + "/img0.png");
            assertThat(activeImagesOf(third)).extracting(ProductImageModel::getDisplayOrder)
                    .containsExactly(0, 1);
        }

        @Test
        @DisplayName("tabela de decisao de imageIndexes invalidos: nada e salvo nem enviado")
        void invalidImageAssignments() {
            record Case(List<Integer> indexes, int files, String message) {
            }
            List<Case> cases = List.of(
                    new Case(List.of(0), 0, "Image indexes were provided but no image files were uploaded"),
                    new Case(List.of(-1, 0), 1, "Image index -1 is outside the uploaded images array"),
                    new Case(List.of(0, 2), 2, "Image index 2 is outside the uploaded images array"),
                    new Case(List.of(0, 0), 1, "Each uploaded image can be assigned to only one variation"),
                    new Case(List.of(0), 2, "Every uploaded image must be assigned to a variation"));

            for (Case scenario : cases) {
                assertThatThrownBy(() -> service.createProduct(ARTISAN, STORE, request(
                        variationRequest("SKU-1", true, null),
                        variationRequest("SKU-2", false, scenario.indexes())), files(scenario.files())))
                        .as(scenario.toString())
                        .isInstanceOf(VioletedRule.class)
                        .hasMessage(scenario.message());
            }
            verify(productRepository, never()).save(any());
            verifyNoInteractions(storageService);
        }

        @Test
        @DisplayName("ultimo indice valido (tamanho - 1) e aceito")
        void lastValidIndexIsAccepted() {
            service.createProduct(ARTISAN, STORE, request(
                    variationRequest("SKU-1", true, List.of(2)),
                    variationRequest("SKU-2", false, List.of(0, 1))), files(3));

            assertThat(uploadedKeys()).hasSize(3);
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("getProductById")
    class GetProductById {

        @Test
        @DisplayName("anonimo: is_favorite nulo e favoritos nem sao consultados")
        void anonymousHasNullFavorite() {
            assertThat(service.getProductById(PRODUCT, null).isFavorite()).isNull();
            verifyNoInteractions(favoriteRepository);
        }

        @Test
        @DisplayName("autenticado: is_favorite reflete o repositorio de favoritos")
        void authenticatedHasFavoriteFlag() {
            when(favoriteRepository.existsByUserIdAndProductId(ACCOUNT, PRODUCT)).thenReturn(true);
            assertThat(service.getProductById(PRODUCT, ACCOUNT).isFavorite()).isTrue();

            when(favoriteRepository.existsByUserIdAndProductId(ACCOUNT, PRODUCT)).thenReturn(false);
            assertThat(service.getProductById(PRODUCT, ACCOUNT).isFavorite()).isFalse();
        }

        @Test
        @DisplayName("sem repositorio de favoritos (construtor legado): is_favorite nulo")
        void withoutFavoriteRepository() {
            assertThat(newService(null).getProductById(PRODUCT, ACCOUNT).isFavorite()).isNull();
        }

        @Test
        @DisplayName("resposta traz variacoes ativas com imagens em URL publica")
        void responseIncludesVariationsAndImages() {
            ProductVariationModel primary = variation(product, "SKU-1", true);
            ProductVariationModel deleted = variation(product, "SKU-X", false);
            deleted.setDeleted(true);
            image(primary, "products/k1.png", 0);

            ProductResponses.ProductResponse response = service.getProductById(PRODUCT);

            assertThat(response.variations()).hasSize(1);
            ProductResponses.ProductVariationResponse first = response.variations().getFirst();
            assertThat(first.id()).isEqualTo(primary.getId());
            assertThat(first.primary()).isTrue();
            assertThat(first.images()).extracting(ProductResponses.ProductImageResponse::url)
                    .containsExactly("https://cdn.example.test/products/k1.png");
        }

        @Test
        @DisplayName("loja inativa ou produto inexistente: 404")
        void inactiveStoreOrMissingProduct() {
            doThrow(new ResourceNotFoundException("Store not found"))
                    .when(storeManagement).validateActiveStore(STORE);
            assertThatThrownBy(() -> service.getProductById(PRODUCT))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Store not found");

            assertThatThrownBy(() -> service.getProductById(OTHER_PRODUCT))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product not found");
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("addVariation")
    class AddVariation {

        private ProductVariationModel currentPrimary;

        @BeforeEach
        void existingPrimary() {
            currentPrimary = variation(product, "SKU-1", true);
        }

        private ProductRequests.ProductVariationRequest request(String sku, Boolean primary) {
            return new ProductRequests.ProductVariationRequest(new BigDecimal("15.00"), null, null, null, null,
                    sku, 2, "Vermelho", "G", primary);
        }

        @Test
        @DisplayName("nova principal com imagens: desmarca a antiga, salva vinculada ao produto e envia as imagens")
        void newPrimaryWithImages() {
            ProductResponses.ProductResponse response =
                    service.addVariation(ARTISAN, PRODUCT, request("SKU-2", true), files(2));

            ProductVariationModel created = variations.values().stream()
                    .filter(variation -> "SKU-2".equals(variation.getSku())).findFirst().orElseThrow();
            assertThat(created.getProduct()).isSameAs(product);
            assertThat(created.isPrimary()).isTrue();
            assertThat(currentPrimary.isPrimary()).isFalse();
            verify(variationRepository).save(currentPrimary);
            assertThat(uploadedKeys()).containsExactly(
                    prefix(PRODUCT, created.getId()) + "/img0.png",
                    prefix(PRODUCT, created.getId()) + "/img1.png");
            assertThat(response.variations()).hasSize(2);
            verify(storeManagement, atLeastOnce()).validateStoreOwnership(STORE, ARTISAN);
        }

        @Test
        @DisplayName("variacao nao principal sem imagens (lista vazia ou nula) nao mexe na principal nem no storage")
        void nonPrimaryWithoutImages() {
            service.addVariation(ARTISAN, PRODUCT, request("SKU-2", false), List.of());
            service.addVariation(ARTISAN, PRODUCT, request("SKU-3", null), null);

            assertThat(currentPrimary.isPrimary()).isTrue();
            verify(variationRepository, never()).save(currentPrimary);
            verifyNoInteractions(storageService);
        }

        @Test
        @DisplayName("SKU duplicado ou artesao que nao e dono: nada e salvo")
        void rejectedRequests() {
            when(variationRepository.existsBySkuIncludingDeleted("SKU-1")).thenReturn(true);
            assertThatThrownBy(() -> service.addVariation(ARTISAN, PRODUCT, request("SKU-1", true), null))
                    .isInstanceOf(RuleConflit.class);

            doThrow(new AccessDeniedException("not owner"))
                    .when(storeManagement).validateStoreOwnership(STORE, ARTISAN);
            assertThatThrownBy(() -> service.addVariation(ARTISAN, PRODUCT, request("SKU-9", true), null))
                    .isInstanceOf(AccessDeniedException.class);

            verify(variationRepository, never()).saveAndFlush(any());
            assertThat(currentPrimary.isPrimary()).isTrue();
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("updateVariation")
    class UpdateVariation {

        private ProductVariationModel v1;
        private ProductVariationModel v2;
        private ProductVariationModel v3;

        @BeforeEach
        void threeVariations() {
            v1 = variation(product, "SKU-1", true);
            v2 = variation(product, "SKU-2", false);
            v3 = variation(product, "SKU-3", false);
        }

        private ProductRequests.UpdateProductVariationRequest request(String sku, Boolean primary) {
            return new ProductRequests.UpdateProductVariationRequest(null, null, null, null, null,
                    sku, null, null, null, primary);
        }

        @Test
        @DisplayName("SKU novo ja usado por outra variacao: conflito")
        void newSkuAlreadyUsed() {
            when(variationRepository.existsBySkuAndIdNotIncludingDeleted("SKU-9", v2.getId())).thenReturn(true);

            assertThatThrownBy(() -> service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request("SKU-9", null)))
                    .isInstanceOf(RuleConflit.class)
                    .hasMessage("This SKU is already registered");
            assertThat(v2.getSku()).isEqualTo("SKU-2");
        }

        @Test
        @DisplayName("SKU igual ao atual, nulo ou em branco nao passa pela checagem de unicidade")
        void unchangedNullOrBlankSkuIsNotChecked() {
            when(variationRepository.existsBySkuAndIdNotIncludingDeleted(anyString(), any())).thenReturn(true);

            assertThatCode(() -> {
                service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request("SKU-2", null));
                service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, null));
                service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request("  ", null));
            }).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("SKU novo livre e aceito")
        void newFreeSkuIsAccepted() {
            service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request("SKU-NEW", null));

            assertThat(v2.getSku()).isEqualTo("SKU-NEW");
            verify(variationRepository).existsBySkuAndIdNotIncludingDeleted("SKU-NEW", v2.getId());
        }

        @Test
        @DisplayName("primary=true troca a principal: so a antiga principal e desmarcada")
        void promotingVariationDemotesOnlyThePreviousPrimary() {
            service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, true));

            assertThat(v1.isPrimary()).isFalse();
            assertThat(v2.isPrimary()).isTrue();
            assertThat(v3.isPrimary()).isFalse();
            verify(variationRepository).save(v1);
            verify(variationRepository, never()).save(v3);
        }

        @Test
        @DisplayName("primary=true na propria principal nao a desmarca")
        void promotingCurrentPrimaryKeepsIt() {
            service.updateVariation(ARTISAN, PRODUCT, v1.getId(), request(null, true));

            assertThat(v1.isPrimary()).isTrue();
            assertThat(v2.isPrimary()).isFalse();
            verify(variationRepository, times(1)).save(v1);
        }

        @Test
        @DisplayName("primary omitido mantem a principal; primary=false em variacao comum e aceito")
        void omittedOrFalsePrimary() {
            service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, null));
            service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, false));

            assertThat(v1.isPrimary()).isTrue();
            assertThat(v2.isPrimary()).isFalse();
            verify(variationRepository, never()).save(v1);
        }

        @Test
        @DisplayName("audita com o retrato tirado antes da alteracao")
        void auditsWithSnapshotTakenBeforeUpdate() {
            Map<String, String> before = Map.of("price", "10.00", "stock", "5");
            when(auditTrail.snapshot(v2)).thenReturn(before);

            service.updateVariation(ARTISAN, PRODUCT, v2.getId(),
                    new ProductRequests.UpdateProductVariationRequest(new BigDecimal("12.00"),
                            null, null, null, null, null, 9, null, null, null));

            verify(auditTrail).variationUpdated(before, v2);
            assertThat(v2.getPrice()).isEqualByComparingTo("12.00");
            assertThat(v2.getStock()).isEqualTo(9);
        }

        @Test
        @DisplayName("variacao inexistente ou de outro produto: 404")
        void missingOrForeignVariation() {
            ProductVariationModel foreign = variation(product(OTHER_PRODUCT, STORE), "SKU-F", true);

            assertThatThrownBy(() -> service.updateVariation(ARTISAN, PRODUCT, uuid(0xDEAD), request(null, null)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product variation not found");
            assertThatThrownBy(() -> service.updateVariation(ARTISAN, PRODUCT, foreign.getId(), request(null, null)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Nested
        @DisplayName("troca de imagens")
        class ReplaceImages {

            private ProductImageModel old1;
            private ProductImageModel oldWithoutKey;
            private ProductImageModel oldBlankKey;

            @BeforeEach
            void currentImages() {
                old1 = image(v2, "products/old-1.png", 0);
                oldWithoutKey = image(v2, null, 1);
                oldBlankKey = image(v2, "  ", 2);
            }

            private void update(List<MultipartFile> replacement) {
                service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, null), replacement);
            }

            @Test
            @DisplayName("lista nula: imagens atuais intactas")
            void nullListKeepsImages() {
                update(null);
                service.updateVariation(ARTISAN, PRODUCT, v2.getId(), request(null, null));

                assertThat(activeImagesOf(v2)).containsExactly(old1, oldWithoutKey, oldBlankKey);
                verifyNoInteractions(outbox);
                verify(storageService, never()).upload(any(), anyString());
            }

            @Test
            @DisplayName("so arquivos vazios/nulos: nada e trocado")
            void onlyEmptyFilesKeepsImages() {
                MockMultipartFile empty = new MockMultipartFile("images", "vazio.png", "image/png", new byte[0]);

                update(Arrays.asList(empty, null));

                assertThat(activeImagesOf(v2)).containsExactly(old1, oldWithoutKey, oldBlankKey);
                verifyNoInteractions(outbox);
                verify(imageRepository, never()).saveAll(anyList());
            }

            @Test
            @DisplayName("arquivos validos substituem as atuais; so chaves preenchidas vao para o outbox")
            void validFilesReplaceImages() {
                MockMultipartFile empty = new MockMultipartFile("images", "vazio.png", "image/png", new byte[0]);

                update(Arrays.asList(null, empty, file("novo.png")));

                assertThat(old1.isDeleted()).isTrue();
                assertThat(oldWithoutKey.isDeleted()).isTrue();
                assertThat(oldBlankKey.isDeleted()).isTrue();
                assertThat(uploadedKeys()).containsExactly(prefix(PRODUCT, v2.getId()) + "/novo.png");
                assertThat(activeImagesOf(v2)).extracting(ProductImageModel::getDisplayOrder).containsExactly(0);
                verify(outbox).enqueue("PRODUCT", PRODUCT, StorageObjectDeletionHandler.EVENT_TYPE,
                        new StorageObjectDeletionPayload("products/old-1.png"));
                verifyNoMoreInteractions(outbox);
            }

            @Test
            @DisplayName("exatamente 6 arquivos e aceito; 7 e recusado sem apagar as atuais (valor-limite)")
            void maxImagesBoundary() {
                update(files(6));
                assertThat(activeImagesOf(v2)).hasSize(6);

                List<ProductImageModel> afterSix = activeImagesOf(v2);
                assertThatThrownBy(() -> update(files(7)))
                        .isInstanceOf(VioletedRule.class)
                        .hasMessage("A product variation can have at most 6 images");
                assertThat(activeImagesOf(v2)).containsExactlyElementsOf(afterSix);
            }
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("deleteVariation")
    class DeleteVariation {

        @Test
        @DisplayName("unica variacao ativa nao pode ser excluida (valor-limite 1)")
        void lastActiveVariationCannotBeDeleted() {
            ProductVariationModel only = variation(product, "SKU-1", true);

            assertThatThrownBy(() -> service.deleteVariation(ARTISAN, PRODUCT, only.getId()))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("A product must have at least one active variation");
            assertThat(only.isDeleted()).isFalse();
        }

        @Test
        @DisplayName("com duas ativas, excluir a comum mantem a principal sem regrava-la (valor-limite 2)")
        void deletingNonPrimaryKeepsPrimary() {
            ProductVariationModel primary = variation(product, "SKU-1", true);
            ProductVariationModel other = variation(product, "SKU-2", false);
            ProductImageModel img = image(other, "products/other.png", 0);

            service.deleteVariation(ARTISAN, PRODUCT, other.getId());

            assertThat(other.isDeleted()).isTrue();
            assertThat(img.isDeleted()).isTrue();
            assertThat(primary.isPrimary()).isTrue();
            verify(variationRepository, never()).save(primary);
            verify(outbox).enqueue("PRODUCT", PRODUCT, StorageObjectDeletionHandler.EVENT_TYPE,
                    new StorageObjectDeletionPayload("products/other.png"));
        }

        @Test
        @DisplayName("excluir a principal promove a proxima variacao ativa")
        void deletingPrimaryPromotesNext() {
            ProductVariationModel primary = variation(product, "SKU-1", true);
            ProductVariationModel next = variation(product, "SKU-2", false);

            service.deleteVariation(ARTISAN, PRODUCT, primary.getId());

            assertThat(primary.isDeleted()).isTrue();
            assertThat(next.isPrimary()).isTrue();
            verify(variationRepository).save(next);
        }

        @Test
        @DisplayName("variacao de outro produto: 404")
        void foreignVariation() {
            variation(product, "SKU-1", true);
            variation(product, "SKU-2", false);
            ProductVariationModel foreign = variation(product(OTHER_PRODUCT, STORE), "SKU-F", false);

            assertThatThrownBy(() -> service.deleteVariation(ARTISAN, PRODUCT, foreign.getId()))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product variation not found");
            assertThat(foreign.isDeleted()).isFalse();
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("addImages / uploadImage")
    class AddImages {

        private ProductVariationModel primary;

        @BeforeEach
        void primaryVariation() {
            primary = variation(product, "SKU-1", true);
        }

        @Test
        @DisplayName("lista nula ou vazia: recusa antes de consultar qualquer coisa")
        void nullOrEmptyFiles() {
            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, primary.getId(), null))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("At least one image is required");
            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, primary.getId(), List.of()))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("At least one image is required");
            verifyNoInteractions(productRepository, storageService);
        }

        @Test
        @DisplayName("novas imagens continuam a ordem das existentes e devolvem URL publica")
        void displayOrderContinuesAfterExisting() {
            image(primary, "products/a.png", 0);
            image(primary, "products/b.png", 1);

            List<ProductResponses.ProductImageResponse> response =
                    service.addImages(ARTISAN, PRODUCT, primary.getId(), files(2));

            List<ProductImageModel> created = activeImagesOf(primary).subList(2, 4);
            assertThat(created).extracting(ProductImageModel::getDisplayOrder).containsExactly(2, 3);
            assertThat(created).allSatisfy(image -> assertThat(image.getVariation()).isSameAs(primary));
            assertThat(created).extracting(ProductImageModel::getStorageKey).containsExactly(
                    prefix(PRODUCT, primary.getId()) + "/img0.png",
                    prefix(PRODUCT, primary.getId()) + "/img1.png");
            assertThat(response).extracting(ProductResponses.ProductImageResponse::url).containsExactly(
                    "https://cdn.example.test/" + prefix(PRODUCT, primary.getId()) + "/img0.png",
                    "https://cdn.example.test/" + prefix(PRODUCT, primary.getId()) + "/img1.png");
            assertThat(response).extracting(ProductResponses.ProductImageResponse::displayOrder)
                    .containsExactly(2, 3);
        }

        @Test
        @DisplayName("rollback da transacao apaga do storage o objeto enviado; commit nao apaga")
        void rollbackRemovesUploadedObject() {
            TransactionSynchronizationManager.initSynchronization();

            service.addImages(ARTISAN, PRODUCT, primary.getId(), files(1));

            List<TransactionSynchronization> synchronizations =
                    TransactionSynchronizationManager.getSynchronizations();
            assertThat(synchronizations).hasSize(1);
            String key = prefix(PRODUCT, primary.getId()) + "/img0.png";

            synchronizations.getFirst().afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            verify(storageService, never()).delete(anyString());

            synchronizations.getFirst().afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            verify(storageService).delete(key);

            doThrow(new IllegalStateException("minio fora")).when(storageService).delete(key);
            assertThatCode(() -> synchronizations.getFirst()
                    .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("falha no envio do 2o arquivo apaga o 1o e repassa a falha original")
        void uploadFailureCleansUpPreviousObjects() {
            RuntimeException failure = new IllegalStateException("upload falhou");
            String firstKey = prefix(PRODUCT, primary.getId()) + "/img0.png";
            doReturn(firstKey).doThrow(failure)
                    .when(storageService).upload(any(MultipartFile.class), anyString());

            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, primary.getId(), files(2)))
                    .isSameAs(failure);
            verify(storageService).delete(firstKey);
            verify(imageRepository, never()).saveAll(anyList());
        }

        @Test
        @DisplayName("falha tambem na limpeza fica como suprimida na excecao original")
        void cleanupFailureIsSuppressed() {
            RuntimeException failure = new IllegalStateException("upload falhou");
            RuntimeException cleanup = new IllegalStateException("delete falhou");
            doReturn("k0").doThrow(failure)
                    .when(storageService).upload(any(MultipartFile.class), anyString());
            doThrow(cleanup).when(storageService).delete("k0");

            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, primary.getId(), files(2)))
                    .isSameAs(failure)
                    .satisfies(thrown -> assertThat(thrown.getSuppressed()).containsExactly(cleanup));
        }

        @Test
        @DisplayName("variacao inexistente ou de outro produto: 404 sem envio")
        void foreignOrMissingVariation() {
            ProductVariationModel foreign = variation(product(OTHER_PRODUCT, STORE), "SKU-F", true);

            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, foreign.getId(), files(1)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product variation not found");
            assertThatThrownBy(() -> service.addImages(ARTISAN, PRODUCT, uuid(0xDEAD), files(1)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(storageService, never()).upload(any(), anyString());
        }

        @Test
        @DisplayName("uploadImage (legado) anexa a imagem a variacao principal")
        void legacyUploadUsesPrimary() {
            variation(product, "SKU-2", false);

            service.uploadImage(ARTISAN, PRODUCT, file("capa.png"));

            assertThat(uploadedKeys()).containsExactly(prefix(PRODUCT, primary.getId()) + "/capa.png");
        }

        @Test
        @DisplayName("uploadImage de quem nao e dono: recusa antes de consultar variacoes ou enviar arquivo")
        void legacyUploadChecksOwnershipFirst() {
            doThrow(new AccessDeniedException("not owner"))
                    .when(storeManagement).validateStoreOwnership(STORE, ARTISAN);

            assertThatThrownBy(() -> service.uploadImage(ARTISAN, PRODUCT, file("capa.png")))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(variationRepository, storageService);
        }

        @Test
        @DisplayName("uploadImage sem variacao principal: recusa")
        void legacyUploadWithoutPrimary() {
            primary.setPrimary(false);

            assertThatThrownBy(() -> service.uploadImage(ARTISAN, PRODUCT, file("capa.png")))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("The product must have a primary variation");
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("deleteImage")
    class DeleteImage {

        private ProductVariationModel v1;

        @BeforeEach
        void variationWithImages() {
            v1 = variation(product, "SKU-1", true);
        }

        @Test
        @DisplayName("exclui, agenda remocao no storage e renumera as restantes (inclusive ordem nula)")
        void deletesAndNormalizesOrder() {
            ProductImageModel i0 = image(v1, "k0", 0);
            ProductImageModel i1 = image(v1, "k1", 1);
            ProductImageModel i2 = image(v1, "k2", 2);
            ProductImageModel i3 = image(v1, "k3", null);

            service.deleteImage(ARTISAN, PRODUCT, v1.getId(), i1.getId());

            assertThat(i1.isDeleted()).isTrue();
            verify(imageRepository).save(i1);
            verify(outbox).enqueue("PRODUCT", PRODUCT, StorageObjectDeletionHandler.EVENT_TYPE,
                    new StorageObjectDeletionPayload("k1"));
            assertThat(List.of(i0, i2, i3)).extracting(ProductImageModel::getDisplayOrder)
                    .containsExactly(0, 1, 2);
            verify(imageRepository).saveAll(List.of(i0, i2, i3));
        }

        @Test
        @DisplayName("excluir a ultima imagem nao regrava lista vazia")
        void deletingLastImage() {
            ProductImageModel only = image(v1, "k0", 0);

            service.deleteImage(ARTISAN, PRODUCT, v1.getId(), only.getId());

            assertThat(only.isDeleted()).isTrue();
            verify(imageRepository, never()).saveAll(anyList());
        }

        @Test
        @DisplayName("imagem inexistente, de outra variacao ou de outro produto: 404 e nada muda")
        void foreignImages() {
            ProductVariationModel v2 = variation(product, "SKU-2", false);
            ProductImageModel ofOtherVariation = image(v2, "k-v2", 0);
            ProductVariationModel sameIdOtherProduct = new ProductVariationModel();
            sameIdOtherProduct.setId(v1.getId());
            sameIdOtherProduct.setProduct(product(OTHER_PRODUCT, STORE));
            ProductImageModel ofOtherProduct = image(sameIdOtherProduct, "k-other", 0);

            for (UUID imageId : List.of(uuid(0xDEAD), ofOtherVariation.getId(), ofOtherProduct.getId())) {
                assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, v1.getId(), imageId))
                        .isInstanceOf(ResourceNotFoundException.class)
                        .hasMessage("Product image not found");
            }
            assertThat(ofOtherVariation.isDeleted()).isFalse();
            assertThat(ofOtherProduct.isDeleted()).isFalse();
            verifyNoInteractions(outbox);
        }

        @Test
        @DisplayName("exclusao em lote: lista nula/vazia recusada; imagem de outro produto 404")
        void bulkValidation() {
            assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, (List<UUID>) null))
                    .isInstanceOf(VioletedRule.class)
                    .hasMessage("At least one image is required");
            assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, List.of()))
                    .isInstanceOf(VioletedRule.class);

            ProductVariationModel foreign = variation(product(OTHER_PRODUCT, STORE), "SKU-F", true);
            ProductImageModel foreignImage = image(foreign, "k-f", 0);
            assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, List.of(foreignImage.getId())))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Product image not found");
            assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, List.of(uuid(0xDEAD))))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThat(foreignImage.isDeleted()).isFalse();
        }

        @Test
        @DisplayName("exclusao em lote de quem nao e dono: recusa antes de consultar as imagens")
        void bulkChecksOwnershipFirst() {
            ProductImageModel a = image(v1, "ka", 0);
            doThrow(new AccessDeniedException("not owner"))
                    .when(storeManagement).validateStoreOwnership(STORE, ARTISAN);

            assertThatThrownBy(() -> service.deleteImage(ARTISAN, PRODUCT, List.of(a.getId())))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(imageRepository, outbox);
            assertThat(a.isDeleted()).isFalse();
        }

        @Test
        @DisplayName("exclusao em lote apaga cada imagem pela sua variacao")
        void bulkDeletesEachImage() {
            ProductVariationModel v2 = variation(product, "SKU-2", false);
            ProductImageModel a = image(v1, "ka", 0);
            ProductImageModel b = image(v2, "kb", 0);

            service.deleteImage(ARTISAN, PRODUCT, List.of(a.getId(), b.getId()));

            assertThat(a.isDeleted()).isTrue();
            assertThat(b.isDeleted()).isTrue();
            verify(outbox, times(2)).enqueue(eq("PRODUCT"), eq(PRODUCT), eq(StorageObjectDeletionHandler.EVENT_TYPE), any());
        }
    }

    // =====================================================================================================
    @Nested
    @DisplayName("searchProducts / getProductsByIds")
    class SearchAndFavorites {

        private final PageRequest pageable = PageRequest.of(0, 20);
        private final ProductModel p1 = product(uuid(0x101), STORE);
        private final ProductModel p2 = product(uuid(0x102), STORE);

        private void searchReturns(List<ProductModel> content) {
            when(productRepository.search(any(), any(), any(), eq(pageable)))
                    .thenReturn(new PageImpl<>(content, pageable, content.size()));
        }

        @Test
        @DisplayName("termo nulo vira filtro nulo; preco maximo zero e aceito (valor-limite)")
        void nullTermAndZeroPrice() {
            searchReturns(List.of(p1));

            Page<ProductResponses.ProductResponse> page =
                    service.searchProducts(null, null, BigDecimal.ZERO, pageable);

            assertThat(page.getContent()).extracting(ProductResponses.ProductResponse::id).containsExactly(p1.getId());
            verify(productRepository).search(null, null, BigDecimal.ZERO, pageable);
        }

        @Test
        @DisplayName("preco maximo negativo e recusado")
        void negativePrice() {
            assertThatThrownBy(() -> service.searchProducts("x", null, new BigDecimal("-0.01"), pageable))
                    .isInstanceOf(VioletedRule.class);
            verifyNoInteractions(productRepository);
        }

        @Test
        @DisplayName("autenticado: is_favorite por produto em uma unica consulta")
        void authenticatedSearchMarksFavorites() {
            searchReturns(List.of(p1, p2));
            when(favoriteRepository.findFavoritedProductIds(eq(ACCOUNT), any())).thenReturn(Set.of(p1.getId()));

            Page<ProductResponses.ProductResponse> page =
                    service.searchProducts("vaso", null, null, pageable, ACCOUNT);

            assertThat(page.getContent()).extracting(ProductResponses.ProductResponse::isFavorite)
                    .containsExactly(true, false);
            verify(favoriteRepository).findFavoritedProductIds(ACCOUNT, List.of(p1.getId(), p2.getId()));
        }

        @Test
        @DisplayName("anonimo: is_favorite nulo e sem consulta de favoritos")
        void anonymousSearch() {
            searchReturns(List.of(p1));

            Page<ProductResponses.ProductResponse> page = service.searchProducts("vaso", null, null, pageable, null);

            assertThat(page.getContent().getFirst().isFavorite()).isNull();
            verifyNoInteractions(favoriteRepository);
        }

        @Test
        @DisplayName("pagina vazia ou sem repositorio de favoritos: nao consulta favoritos")
        void emptyPageOrNoFavoriteRepository() {
            searchReturns(List.of());
            assertThat(service.searchProducts("vaso", null, null, pageable, ACCOUNT).getContent()).isEmpty();
            verifyNoInteractions(favoriteRepository);

            searchReturns(List.of(p1));
            assertThat(newService(null).searchProducts("vaso", null, null, pageable, ACCOUNT)
                    .getContent().getFirst().isFavorite()).isFalse();
        }

        @Test
        @DisplayName("getProductsByIds: lista nula ou vazia devolve vazio sem consultar")
        void emptyIds() {
            assertThat(service.getProductsByIds(null, ACCOUNT).products()).isEmpty();
            assertThat(service.getProductsByIds(List.of(), ACCOUNT).products()).isEmpty();
            verifyNoInteractions(productRepository, favoriteRepository);
        }

        @Test
        @DisplayName("getProductsByIds: descarta loja inativa, consulta cada loja uma vez e marca favoritos")
        void idsFilterInactiveStoresWithCache() {
            ProductModel p3 = product(uuid(0x103), OTHER_STORE);
            List<UUID> ids = List.of(p1.getId(), p2.getId(), p3.getId());
            when(productRepository.findActiveByIdIn(ids)).thenReturn(List.of(p1, p2, p3));
            doThrow(new ResourceNotFoundException("Store not found"))
                    .when(storeManagement).validateActiveStore(OTHER_STORE);
            when(favoriteRepository.findFavoritedProductIds(eq(ACCOUNT), any())).thenReturn(Set.of(p2.getId()));

            ProductResponses.ProductListResponse response = service.getProductsByIds(ids, ACCOUNT);

            assertThat(response.products()).extracting(ProductResponses.ProductResponse::id)
                    .containsExactly(p1.getId(), p2.getId());
            assertThat(response.products()).extracting(ProductResponses.ProductResponse::isFavorite)
                    .containsExactly(false, true);
            verify(storeManagement, times(1)).validateActiveStore(STORE);
            verify(storeManagement, times(1)).validateActiveStore(OTHER_STORE);
            verify(favoriteRepository).findFavoritedProductIds(ACCOUNT, List.of(p1.getId(), p2.getId()));
        }

        @Test
        @DisplayName("getProductsByIds anonimo: is_favorite nulo")
        void idsAnonymous() {
            when(productRepository.findActiveByIdIn(List.of(p1.getId()))).thenReturn(List.of(p1));

            assertThat(service.getProductsByIds(List.of(p1.getId()), null).products())
                    .extracting(ProductResponses.ProductResponse::isFavorite)
                    .containsExactly((Boolean) null);
            verifyNoInteractions(favoriteRepository);
        }
    }
}
