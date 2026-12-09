package br.com.ateliedigital.product.unit.mapper;

import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.mapper.ProductImageMapper;
import br.com.ateliedigital.product.mapper.ProductMapperImpl;
import br.com.ateliedigital.product.mapper.ProductVariationMapperImpl;
import br.com.ateliedigital.product.model.ProductImageModel;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import br.com.ateliedigital.storage.service.StorageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Mapeadores do produto (MapStruct + ProductImageMapper). Os testes usam as implementacoes geradas de verdade,
 * para garantir a configuracao dos {@code @Mapping}: campos ignorados, PATCH que preserva nulos e o vinculo
 * variacao -> produto feito no {@code @AfterMapping}.
 */
class ProductMappersTest {

    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID VARIATION_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID IMAGE_ID = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 2, 3, 4, 5, 6);

    private final ProductVariationMapperImpl variationMapper = new ProductVariationMapperImpl();
    private final ProductMapperImpl productMapper = productMapper(variationMapper);

    static ProductMapperImpl productMapper(ProductVariationMapperImpl variationMapper) {
        ProductMapperImpl mapper = new ProductMapperImpl();
        ReflectionTestUtils.setField(mapper, "productVariationMapper", variationMapper);
        return mapper;
    }

    private static ProductRequests.ProductVariationRequest variationRequest(String sku, Boolean primary) {
        return new ProductRequests.ProductVariationRequest(
                new BigDecimal("49.90"), new BigDecimal("0.350"), new BigDecimal("20.0"),
                new BigDecimal("15.0"), new BigDecimal("10.0"), sku, 8, "Azul", "M", primary);
    }

    private static ProductVariationModel fullVariation() {
        ProductVariationModel variation = new ProductVariationModel();
        variation.setId(VARIATION_ID);
        variation.setPrice(new BigDecimal("10.00"));
        variation.setWeight(new BigDecimal("1.000"));
        variation.setLength(new BigDecimal("2.0"));
        variation.setWidth(new BigDecimal("3.0"));
        variation.setHeight(new BigDecimal("4.0"));
        variation.setSku("SKU-OLD");
        variation.setStock(5);
        variation.setColor("Verde");
        variation.setSize("P");
        variation.setPrimary(true);
        variation.setCreatedAt(CREATED);
        variation.setUpdatedAt(UPDATED);
        return variation;
    }

    @Nested
    @DisplayName("ProductMapper")
    class ProductMapperTests {

        @Test
        @DisplayName("toEntity copia nome/descricao, converte variacoes e vincula cada uma ao produto")
        void toEntityMapsFieldsAndLinksVariations() {
            var request = new ProductRequests.CreateProductRequest("Vaso", "Ceramica",
                    List.of(variationRequest("SKU-1", true), variationRequest("SKU-2", false)));

            ProductModel product = productMapper.toEntity(request);

            assertThat(product.getId()).isNull();
            assertThat(product.getStoreId()).isNull();
            assertThat(product.getName()).isEqualTo("Vaso");
            assertThat(product.getDescription()).isEqualTo("Ceramica");
            assertThat(product.getVariations()).extracting(ProductVariationModel::getSku)
                    .containsExactly("SKU-1", "SKU-2");
            assertThat(product.getVariations()).extracting(ProductVariationModel::isPrimary)
                    .containsExactly(true, false);
            assertThat(product.getVariations())
                    .allSatisfy(variation -> assertThat(variation.getProduct()).isSameAs(product));
        }

        @Test
        @DisplayName("toEntity/toResponse com entrada nula devolvem nulo; lista de variacoes nula continua nula")
        void nullInputs() {
            assertThat(productMapper.toEntity(null)).isNull();
            assertThat(productMapper.toResponse(null)).isNull();

            ProductModel product = productMapper.toEntity(
                    new ProductRequests.CreateProductRequest("Vaso", null, null));

            assertThat(product.getVariations()).isNull();
        }

        @Test
        @DisplayName("toResponse copia os campos e deixa isFavorite e variations para o servico")
        void toResponseMapsFields() {
            ProductModel product = new ProductModel();
            product.setId(PRODUCT_ID);
            product.setStoreId(STORE_ID);
            product.setName("Vaso");
            product.setDescription("Ceramica");
            product.setCreatedAt(CREATED);
            product.setUpdatedAt(UPDATED);
            product.getVariations().add(fullVariation());

            ProductResponses.ProductResponse response = productMapper.toResponse(product);

            assertThat(response).isEqualTo(new ProductResponses.ProductResponse(
                    PRODUCT_ID, STORE_ID, "Vaso", "Ceramica", null, null, CREATED, UPDATED));
        }

        @Test
        @DisplayName("updateEntity (PATCH) altera so os campos informados")
        void updateEntityChangesOnlyProvidedFields() {
            ProductModel product = new ProductModel();
            product.setName("Antigo");
            product.setDescription("Desc antiga");

            productMapper.updateEntity(new ProductRequests.UpdateProductRequest("Novo", null), product);
            assertThat(product.getName()).isEqualTo("Novo");
            assertThat(product.getDescription()).isEqualTo("Desc antiga");

            productMapper.updateEntity(new ProductRequests.UpdateProductRequest(null, "Desc nova"), product);
            assertThat(product.getName()).isEqualTo("Novo");
            assertThat(product.getDescription()).isEqualTo("Desc nova");
        }

        @Test
        @DisplayName("updateEntity com requisicao nula nao altera nada")
        void updateEntityWithNullRequestIsNoOp() {
            ProductModel product = new ProductModel();
            product.setName("Antigo");
            ProductVariationModel orphan = new ProductVariationModel();
            product.getVariations().add(orphan);

            productMapper.updateEntity(null, product);

            assertThat(product.getName()).isEqualTo("Antigo");
            assertThat(orphan.getProduct()).isNull();
        }

        @Test
        @DisplayName("updateEntity revincula as variacoes ao produto (@AfterMapping)")
        void updateEntityRelinksVariations() {
            ProductModel product = new ProductModel();
            ProductVariationModel orphan = new ProductVariationModel();
            product.getVariations().add(orphan);

            productMapper.updateEntity(new ProductRequests.UpdateProductRequest("Nome", null), product);

            assertThat(orphan.getProduct()).isSameAs(product);
        }

        @Test
        @DisplayName("linkVariations tolera lista de variacoes nula")
        void linkVariationsToleratesNullList() {
            ProductModel product = new ProductModel();
            product.setVariations(null);

            productMapper.linkVariations(product);

            assertThat(product.getVariations()).isNull();
        }
    }

    @Nested
    @DisplayName("ProductVariationMapper")
    class VariationMapperTests {

        @Test
        @DisplayName("toEntity copia todos os campos e ignora id/produto/imagens")
        void toEntityMapsAllFields() {
            ProductVariationModel variation = variationMapper.toEntity(variationRequest("SKU-1", true));

            assertThat(variation.getId()).isNull();
            assertThat(variation.getProduct()).isNull();
            assertThat(variation.getImages()).isEmpty();
            assertThat(variation.getPrice()).isEqualByComparingTo("49.90");
            assertThat(variation.getWeight()).isEqualByComparingTo("0.350");
            assertThat(variation.getLength()).isEqualByComparingTo("20.0");
            assertThat(variation.getWidth()).isEqualByComparingTo("15.0");
            assertThat(variation.getHeight()).isEqualByComparingTo("10.0");
            assertThat(variation.getSku()).isEqualTo("SKU-1");
            assertThat(variation.getStock()).isEqualTo(8);
            assertThat(variation.getColor()).isEqualTo("Azul");
            assertThat(variation.getSize()).isEqualTo("M");
            assertThat(variation.isPrimary()).isTrue();
            assertThat(variation.isDeleted()).isFalse();
        }

        @Test
        @DisplayName("toEntity com primary nulo mantem o padrao false; entrada nula devolve nulo")
        void toEntityWithNullPrimaryAndNullRequest() {
            assertThat(variationMapper.toEntity(variationRequest("SKU-1", null)).isPrimary()).isFalse();
            assertThat(variationMapper.toEntity(null)).isNull();
            assertThat(variationMapper.toResponse(null)).isNull();
        }

        @Test
        @DisplayName("toResponse copia todos os campos e deixa images para o servico")
        void toResponseMapsAllFields() {
            ProductResponses.ProductVariationResponse response = variationMapper.toResponse(fullVariation());

            assertThat(response).isEqualTo(new ProductResponses.ProductVariationResponse(
                    VARIATION_ID, new BigDecimal("10.00"), new BigDecimal("1.000"), new BigDecimal("2.0"),
                    new BigDecimal("3.0"), new BigDecimal("4.0"), "SKU-OLD", 5, "Verde", "P", true,
                    null, CREATED, UPDATED));
        }

        @Test
        @DisplayName("updateEntity com todos os campos substitui todos")
        void updateEntityReplacesEveryProvidedField() {
            ProductVariationModel variation = fullVariation();

            variationMapper.updateEntity(new ProductRequests.UpdateProductVariationRequest(
                    new BigDecimal("20.00"), new BigDecimal("2.000"), new BigDecimal("5.0"),
                    new BigDecimal("6.0"), new BigDecimal("7.0"), "SKU-NEW", 9, "Roxo", "G", false), variation);

            assertThat(variation.getPrice()).isEqualByComparingTo("20.00");
            assertThat(variation.getWeight()).isEqualByComparingTo("2.000");
            assertThat(variation.getLength()).isEqualByComparingTo("5.0");
            assertThat(variation.getWidth()).isEqualByComparingTo("6.0");
            assertThat(variation.getHeight()).isEqualByComparingTo("7.0");
            assertThat(variation.getSku()).isEqualTo("SKU-NEW");
            assertThat(variation.getStock()).isEqualTo(9);
            assertThat(variation.getColor()).isEqualTo("Roxo");
            assertThat(variation.getSize()).isEqualTo("G");
            assertThat(variation.isPrimary()).isFalse();
            assertThat(variation.getId()).isEqualTo(VARIATION_ID);
        }

        @Test
        @DisplayName("updateEntity com todos os campos nulos preserva todos (PATCH)")
        void updateEntityWithAllNullsPreservesEverything() {
            ProductVariationModel variation = fullVariation();

            variationMapper.updateEntity(new ProductRequests.UpdateProductVariationRequest(
                    null, null, null, null, null, null, null, null, null, null), variation);

            assertThat(variationMapper.toResponse(variation))
                    .isEqualTo(variationMapper.toResponse(fullVariation()));
        }

        @Test
        @DisplayName("updateEntity com requisicao nula nao altera nada")
        void variationUpdateWithNullRequestIsNoOp() {
            ProductVariationModel variation = fullVariation();

            variationMapper.updateEntity(null, variation);

            assertThat(variationMapper.toResponse(variation))
                    .isEqualTo(variationMapper.toResponse(fullVariation()));
        }
    }

    @Nested
    @DisplayName("ProductImageMapper")
    class ImageMapperTests {

        private final StorageService storageService = mock(StorageService.class);
        private final ProductImageMapper imageMapper = new ProductImageMapper(storageService);

        @Test
        @DisplayName("toResponse troca a chave do storage pela URL publica")
        void toResponseUsesPublicUrl() {
            ProductImageModel image = new ProductImageModel();
            image.setId(IMAGE_ID);
            image.setStorageKey("products/p/variations/v/a.png");
            image.setDisplayOrder(2);
            image.setCreatedAt(CREATED);
            when(storageService.getPublicUrl("products/p/variations/v/a.png"))
                    .thenReturn("https://cdn.example.test/a.png");

            assertThat(imageMapper.toResponse(image)).isEqualTo(new ProductResponses.ProductImageResponse(
                    IMAGE_ID, "https://cdn.example.test/a.png", 2, CREATED));
        }

        @Test
        @DisplayName("toResponse com imagem nula devolve nulo sem consultar o storage")
        void toResponseWithNullImage() {
            assertThat(imageMapper.toResponse(null)).isNull();
            verifyNoInteractions(storageService);
        }
    }
}
