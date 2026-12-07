package br.com.ateliedigital.product.controller;

import br.com.ateliedigital.accounts.AccountManagement;
import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ProductController {

    private final ProductService productService;
    private final AccountManagement accountManagement;

    public ProductController(ProductService productService) {
        this(productService, null);
    }

    @Autowired
    public ProductController(
            ProductService productService,
            AccountManagement accountManagement
    ) {
        this.productService = productService;
        this.accountManagement = accountManagement;
    }

    @PostMapping(
            value = "/stores/{storeId}/products",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<ProductResponses.ProductResponse> createWithImages(
            JwtAuthenticationToken authentication,
            @PathVariable UUID storeId,
            @Parameter(description = "Dados do produto e das variações em JSON. imageIndexes referencia os arquivos do campo images, começando em zero.")
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            encoding = @Encoding(
                                    name = "request",
                                    contentType = MediaType.APPLICATION_JSON_VALUE
                            )
                    )
            )
            @Valid @RequestPart("request")
            ProductRequests.CreateProductRequest request,
            @RequestPart(value = "images", required = false)
            List<MultipartFile> images
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        ProductResponses.ProductResponse response =
                productService.createProduct(
                        artisanId,
                        storeId,
                        request,
                        images
                );

        URI uri = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/products/{productId}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(uri).body(response);
    }

    @GetMapping("/products/{productId}")
    public ResponseEntity<ProductResponses.ProductResponse> getById(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId
    ) {
        UUID accountId = resolveOptionalAccountId(authentication);
        ProductResponses.ProductResponse response = accountId != null
                ? productService.getProductById(productId, accountId)
                : productService.getProductById(productId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/stores/{storeId}/products")
    public ResponseEntity<Page<ProductResponses.ProductResponse>> getByStore(
            @PathVariable UUID storeId,
            @PageableDefault(
                    size = 20,
                    sort = "createdAt",
                    direction = Sort.Direction.DESC
            ) Pageable pageable
    ) {
        return ResponseEntity.ok(
                productService.getProductsByStore(storeId, pageable)
        );
    }

    @PatchMapping("/products/{productId}")
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<ProductResponses.ProductResponse> update(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @Valid @RequestBody ProductRequests.UpdateProductRequest request
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        return ResponseEntity.ok(
                productService.updateProduct(
                        artisanId,
                        productId,
                        request
                )
        );
    }

    @PatchMapping(
            value = "/products/{productId}/variations/{variationId}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<ProductResponses.ProductResponse> updateVariation(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @PathVariable UUID variationId,
            @Parameter(description = "Informe somente os campos da variação que deseja alterar; campos omitidos ou null permanecem iguais. Se images for enviado, substitui as imagens atuais dessa variação.")
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            encoding = @Encoding(
                                    name = "request",
                                    contentType = MediaType.APPLICATION_JSON_VALUE
                            )
                    )
            )
            @Valid @RequestPart("request")
            ProductRequests.UpdateProductVariationRequest request,
            @RequestPart(value = "images", required = false)
            List<MultipartFile> images
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        return ResponseEntity.ok(
                productService.updateVariation(
                        artisanId,
                        productId,
                        variationId,
                        request,
                        images
                )
        );
    }

    @PostMapping(value = "/products/{productId}/variations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<ProductResponses.ProductResponse> addVariation(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @Valid @RequestPart("request") ProductRequests.ProductVariationRequest request,
            @RequestPart(value = "images", required = false) List<MultipartFile> images
    ) {
        return ResponseEntity.ok(productService.addVariation(
                AccountManagement.keycloakId(authentication), productId, request, images));
    }

    @DeleteMapping("/products/{productId}")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(
            summary = "Excluir um produto completo",
            description = "Marca o produto, todas as suas variações e imagens como excluídos. A remoção dos arquivos de imagem do storage é processada em segundo plano.",
            responses = @ApiResponse(
                    responseCode = "204",
                    description = "Produto excluído com sucesso"
            )
    )
    public ResponseEntity<Void> delete(
            JwtAuthenticationToken authentication,
            @Parameter(description = "ID do produto a excluir")
            @PathVariable UUID productId
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        productService.deleteProduct(artisanId, productId);

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/products/{productId}/variations/{variationId}")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(
            summary = "Excluir somente uma variação",
            description = "Marca a variação e suas imagens como excluídas e agenda a remoção dos arquivos do storage. Se a variação excluída for a principal, outra variação ativa será promovida. Não permite excluir a última variação ativa do produto.",
            responses = {
                    @ApiResponse(
                            responseCode = "204",
                            description = "Variação excluída com sucesso"
                    ),
                    @ApiResponse(
                            responseCode = "404",
                            description = "Produto ou variação não encontrado"
                    ),
                    @ApiResponse(
                            responseCode = "409",
                            description = "Não é permitido excluir a última variação ativa do produto"
                    )
            }
    )
    public ResponseEntity<Void> deleteVariation(
            JwtAuthenticationToken authentication,
            @Parameter(description = "ID do produto que contém a variação")
            @PathVariable UUID productId,
            @Parameter(description = "ID da variação a excluir")
            @PathVariable UUID variationId
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        productService.deleteVariation(
                artisanId,
                productId,
                variationId
        );

        return ResponseEntity.noContent().build();
    }

    @PostMapping(
            value = "/products/{productId}/images",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<Void> uploadImage(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @RequestParam MultipartFile image
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        productService.uploadImage(artisanId, productId, image);

        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/products/{productId}/images")
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(
            summary = "Excluir imagens selecionadas do produto",
            description = "Exclui uma ou mais imagens pertencentes ao produto, mesmo que estejam em variações diferentes. Repita o parâmetro imageIds para cada imagem. A remoção dos arquivos do storage é processada em segundo plano.",
            responses = @ApiResponse(
                    responseCode = "204",
                    description = "Imagens excluídas com sucesso"
            )
    )
    public ResponseEntity<Void> deleteImage(
            JwtAuthenticationToken authentication,
            @Parameter(description = "ID do produto ao qual as imagens pertencem")
            @PathVariable UUID productId,
            @Parameter(
                    description = "IDs das imagens a excluir. Envie o parâmetro repetido para excluir várias; exemplo: ?imageIds=<uuid1>&imageIds=<uuid2>."
            )
            @RequestParam List<UUID> imageIds
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        productService.deleteImage(artisanId, productId, imageIds);

        return ResponseEntity.noContent().build();
    }

    @PostMapping(
            value = "/products/{productId}/variations/{variationId}/images",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('ARTISAN')")
    public ResponseEntity<List<ProductResponses.ProductImageResponse>> addImages(
            JwtAuthenticationToken authentication,
            @PathVariable UUID productId,
            @PathVariable UUID variationId,
            @RequestPart("images") List<MultipartFile> images
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        return ResponseEntity.ok(
                productService.addImages(
                        artisanId,
                        productId,
                        variationId,
                        images
                )
        );
    }

    @DeleteMapping(
            "/products/{productId}/variations/{variationId}/images/{imageId}"
    )
    @PreAuthorize("hasRole('ARTISAN')")
    @Operation(
            summary = "Excluir uma imagem específica de uma variação",
            description = "Exclui somente a imagem indicada, após validar que ela pertence à variação e ao produto informados. A remoção do arquivo do storage é processada em segundo plano.",
            responses = @ApiResponse(
                    responseCode = "204",
                    description = "Imagem excluída com sucesso"
            )
    )
    public ResponseEntity<Void> deleteImage(
            JwtAuthenticationToken authentication,
            @Parameter(description = "ID do produto")
            @PathVariable UUID productId,
            @Parameter(description = "ID da variação que contém a imagem")
            @PathVariable UUID variationId,
            @Parameter(description = "ID da imagem específica a excluir")
            @PathVariable UUID imageId
    ) {
        UUID artisanId = AccountManagement.keycloakId(authentication);

        productService.deleteImage(
                artisanId,
                productId,
                variationId,
                imageId
        );

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/products/search")
    public ResponseEntity<Page<ProductResponses.ProductResponse>> search(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) BigDecimal maxPrice,
            @PageableDefault(
                    size = 20,
                    sort = "createdAt",
                    direction = Sort.Direction.DESC
            ) Pageable pageable
    ) {
        UUID accountId = resolveOptionalAccountId(authentication);
        Page<ProductResponses.ProductResponse> response = accountId != null
                ? productService.searchProducts(q, categoryId, maxPrice, pageable, accountId)
                : productService.searchProducts(q, categoryId, maxPrice, pageable);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/products/me/favorites")
    @Operation(summary = "Listar produtos por lista de IDs com indicacao de favorito")
    public ResponseEntity<ProductResponses.ProductListResponse> getFavoriteProducts(
            JwtAuthenticationToken authentication,
            @RequestBody List<UUID> productIds
    ) {
        UUID accountId = resolveOptionalAccountId(authentication);
        return ResponseEntity.ok(
                productService.getProductsByIds(productIds, accountId)
        );
    }

    private UUID resolveOptionalAccountId(JwtAuthenticationToken authentication) {
        if (authentication == null || accountManagement == null) {
            return null;
        }
        return accountManagement.findAccountId(authentication).orElse(null);
    }
}
