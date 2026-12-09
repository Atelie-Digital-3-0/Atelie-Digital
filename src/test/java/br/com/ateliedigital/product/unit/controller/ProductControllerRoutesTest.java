package br.com.ateliedigital.product.unit.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.product.controller.ProductController;
import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.service.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rotas do {@link ProductController} que nao tinham teste e a resolucao opcional da conta autenticada
 * (is_favorite): anonimo, autenticado com conta, autenticado sem conta concluida e controller sem
 * {@link AccountManagement} (construtor legado).
 */
class ProductControllerRoutesTest {

    private static final UUID ARTISAN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID PRODUCT = UUID.fromString("00000000-0000-0000-0000-000000000091");
    private static final UUID VARIATION = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID IMAGE = UUID.fromString("00000000-0000-0000-0000-000000000021");

    private final ProductService productService = mock(ProductService.class);
    private final AccountManagement accountManagement = mock(AccountManagement.class);
    private final JwtAuthenticationToken authentication = new JwtAuthenticationToken(
            Jwt.withTokenValue("t").header("alg", "none").subject(ARTISAN.toString()).build(),
            List.of(new SimpleGrantedAuthority("ROLE_ARTISAN")));

    private MockMvc mockMvc;
    private MockMvc legacyMockMvc;

    private static MockMvc build(ProductController controller) {
        return MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
                .build();
    }

    private static ProductResponses.ProductResponse response(Boolean favorite) {
        return new ProductResponses.ProductResponse(PRODUCT, null, "Vaso", null, favorite, List.of(), null, null);
    }

    @BeforeEach
    void setUp() {
        mockMvc = build(new ProductController(productService, accountManagement));
        legacyMockMvc = build(new ProductController(productService));
    }

    @Test
    @DisplayName("GET produto autenticado com conta: usa a conta para is_favorite")
    void getByIdAuthenticated() throws Exception {
        when(accountManagement.findAccountId(authentication)).thenReturn(Optional.of(ACCOUNT));
        when(productService.getProductById(PRODUCT, ACCOUNT)).thenReturn(response(true));

        mockMvc.perform(get("/api/products/{id}", PRODUCT).principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_favorite").value(true));

        verify(productService, never()).getProductById(PRODUCT);
    }

    @Test
    @DisplayName("GET produto anonimo, sem conta concluida ou sem AccountManagement: caminho anonimo")
    void getByIdAnonymousPaths() throws Exception {
        when(productService.getProductById(PRODUCT)).thenReturn(response(null));
        when(accountManagement.findAccountId(authentication)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/products/{id}", PRODUCT)).andExpect(status().isOk());
        mockMvc.perform(get("/api/products/{id}", PRODUCT).principal(authentication)).andExpect(status().isOk());
        legacyMockMvc.perform(get("/api/products/{id}", PRODUCT).principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(PRODUCT.toString()));
        legacyMockMvc.perform(get("/api/products/{id}", PRODUCT)).andExpect(status().isOk());

        verify(productService, org.mockito.Mockito.times(4)).getProductById(PRODUCT);
        verify(productService, never()).getProductById(eq(PRODUCT), any());
        // requisicao anonima nem chega ao modulo accounts
        verify(accountManagement).findAccountId(authentication);
        verifyNoMoreInteractions(accountManagement);
    }

    @Test
    @DisplayName("busca autenticada repassa a conta; anonima usa a sobrecarga sem conta")
    void searchWithAndWithoutAccount() throws Exception {
        when(accountManagement.findAccountId(authentication)).thenReturn(Optional.of(ACCOUNT));
        when(productService.searchProducts(eq("vaso"), any(), any(), any(), eq(ACCOUNT)))
                .thenReturn(new PageImpl<>(List.of(response(true)), PageRequest.of(0, 20), 1));
        when(productService.searchProducts(eq("vaso"), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response(null)), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/products/search").param("q", "vaso").principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].is_favorite").value(true));
        mockMvc.perform(get("/api/products/search").param("q", "vaso"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].is_favorite").doesNotExist());
    }

    @Test
    @DisplayName("POST /products/me/favorites devolve os produtos pedidos com a conta resolvida")
    void favoriteProducts() throws Exception {
        when(accountManagement.findAccountId(authentication)).thenReturn(Optional.of(ACCOUNT));
        when(productService.getProductsByIds(List.of(PRODUCT), ACCOUNT))
                .thenReturn(new ProductResponses.ProductListResponse(List.of(response(true))));

        mockMvc.perform(post("/api/products/me/favorites").principal(authentication)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[\"" + PRODUCT + "\"]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(PRODUCT.toString()))
                .andExpect(jsonPath("$.products[0].is_favorite").value(true));
    }

    @Test
    @DisplayName("POST imagens da variacao devolve a lista de imagens criadas")
    void addImagesReturnsBody() throws Exception {
        when(productService.addImages(eq(ARTISAN), eq(PRODUCT), eq(VARIATION), anyList())).thenReturn(List.of(
                new ProductResponses.ProductImageResponse(IMAGE, "https://cdn/x.png", 3, null)));

        mockMvc.perform(multipart("/api/products/{p}/variations/{v}/images", PRODUCT, VARIATION)
                        .file(new MockMultipartFile("images", "x.png", "image/png", new byte[]{1}))
                        .principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].url").value("https://cdn/x.png"))
                .andExpect(jsonPath("$[0].displayOrder").value(3));
    }

    @Test
    @DisplayName("POST variacao (multipart) repassa artesao, produto, requisicao e imagens")
    void addVariation() throws Exception {
        when(productService.addVariation(eq(ARTISAN), eq(PRODUCT), any(), anyList())).thenReturn(response(null));
        String json = """
                {"price": 19.90, "sku": "SKU-2", "stock": 4, "primary": false}
                """;

        mockMvc.perform(multipart("/api/products/{p}/variations", PRODUCT)
                        .file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                                json.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("images", "v.png", "image/png", new byte[]{1}))
                        .principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(PRODUCT.toString()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MultipartFile>> files = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<ProductRequests.ProductVariationRequest> request =
                ArgumentCaptor.forClass(ProductRequests.ProductVariationRequest.class);
        verify(productService).addVariation(eq(ARTISAN), eq(PRODUCT), request.capture(), files.capture());
        assertThat(request.getValue().sku()).isEqualTo("SKU-2");
        assertThat(request.getValue().price()).isEqualByComparingTo(new BigDecimal("19.90"));
        assertThat(files.getValue()).extracting(MultipartFile::getOriginalFilename).containsExactly("v.png");
    }

    @Test
    @DisplayName("DELETE produto responde 204 e exclui com o artesao do token")
    void deleteProduct() throws Exception {
        mockMvc.perform(delete("/api/products/{p}", PRODUCT).principal(authentication))
                .andExpect(status().isNoContent());

        verify(productService).deleteProduct(ARTISAN, PRODUCT);
    }

    @Test
    @DisplayName("DELETE imagens em lote responde 204 com os ids informados")
    void deleteImagesInBulk() throws Exception {
        mockMvc.perform(delete("/api/products/{p}/images", PRODUCT)
                        .param("imageIds", IMAGE.toString())
                        .principal(authentication))
                .andExpect(status().isNoContent());

        verify(productService).deleteImage(ARTISAN, PRODUCT, List.of(IMAGE));
    }

    @Test
    @DisplayName("POST imagem legada responde 200 e anexa a variacao principal")
    void legacyUploadImage() throws Exception {
        mockMvc.perform(multipart("/api/products/{p}/images", PRODUCT)
                        .file(new MockMultipartFile("image", "capa.png", "image/png", new byte[]{1}))
                        .principal(authentication))
                .andExpect(status().isOk());

        verify(productService).uploadImage(eq(ARTISAN), eq(PRODUCT), any(MultipartFile.class));
        verifyNoInteractions(accountManagement);
    }
}
