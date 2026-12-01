package br.com.ateliedigital.product.unit.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.outbox.OutboxManagement;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.mapper.ProductImageMapper;
import br.com.ateliedigital.product.mapper.ProductMapper;
import br.com.ateliedigital.product.mapper.ProductVariationMapper;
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
import org.springframework.security.access.AccessDeniedException;


import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import br.com.ateliedigital.store.StoreManagement;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductVariationRepository variationRepository;

    @Mock
    private ProductImageRepository imageRepository;

    @Mock
    private StoreManagement storeManagement;

    @Mock
    private ProductMapper productMapper;

    @Mock
    private ProductVariationMapper variationMapper;

    @Mock
    private ProductImageMapper imageMapper;

    @Mock
    private OutboxManagement outboxManagement;

    @Mock
    private StorageService storageService;

    @Mock
    private ProductAuditTrail auditTrail;

    @InjectMocks
    private ProductService productService;

    private UUID artisanId;
    private UUID anotherArtisanId;
    private UUID storeId;
    private UUID productId;
    private UUID variationId;


    private ProductModel product;
    private ProductVariationModel variation;

    private ProductResponses.ProductResponse response;
    private ProductResponses.ProductVariationResponse variationResponse;

    @BeforeEach
    void setUp() {
        artisanId = UUID.randomUUID();
        anotherArtisanId = UUID.randomUUID();
        storeId = UUID.randomUUID();
        productId = UUID.randomUUID();
        variationId = UUID.randomUUID();

        product = new ProductModel();
        product.setId(productId);
        product.setStoreId(storeId);
        product.setName("Vaso artesanal");
        product.setDescription("Vaso produzido manualmente");

        variation = new ProductVariationModel();
        variation.setId(variationId);
        variation.setProduct(product);
        variation.setPrice(new BigDecimal("50.00"));
        variation.setStock(10);
        variation.setSku("VASO-001");
        variation.setPrimary(true);

        product.setVariations(List.of(variation));

        variationResponse =
                new ProductResponses.ProductVariationResponse(
                        variationId,
                        new BigDecimal("50.00"),
                        null,
                        null,
                        null,
                        null,
                        "VASO-001",
                        10,
                        null,
                        null,
                        true,
                        List.of(),
                        null,
                        null
                );

        response = new ProductResponses.ProductResponse(
                productId,
                storeId,
                "Vaso artesanal",
                "Vaso produzido manualmente",
                List.of(),
                null,
                null
        );
    }

    // CREATE PRODUCT

    @Test
    void shouldCreateProductSuccessfully() {
        ProductRequests.CreateProductRequest request = createRequest();

        mockStoreOwnedBy(artisanId);

        when(variationRepository.existsBySkuIncludingDeleted("VASO-001"))
                .thenReturn(false);

        when(productMapper.toEntity(request)).thenReturn(product);
        when(productRepository.save(product)).thenReturn(product);

        mockProductResponse();

        ProductResponses.ProductResponse result =
                productService.createProduct(artisanId, storeId, request);

        assertNotNull(result);
        assertEquals(productId, result.id());
        assertEquals(storeId, result.storeId());

        assertEquals(storeId, product.getStoreId());
        assertSame(product, variation.getProduct());

        verify(productRepository).save(product);
        verify(variationRepository).saveAll(product.getVariations());
        verify(storeManagement).validateStoreOwnership(storeId, artisanId);
    }

    @Test
    void shouldThrowExceptionWhenStoreDoesNotExistDuringCreation() {
        ProductRequests.CreateProductRequest request = createRequest();

        doThrow(new ResourceNotFoundException("Store not found"))
                .when(storeManagement)
                .validateStoreOwnership(storeId, artisanId);

        assertThrows(
                ResourceNotFoundException.class,
                () -> productService.createProduct(
                        artisanId, storeId, request
                )
        );

        verifyNoInteractions(productMapper);
        verifyNoInteractions(productRepository);
        verifyNoInteractions(variationRepository);
    }

    @Test
    void shouldRejectCreationWhenArtisanIsNotStoreOwner() {
        ProductRequests.CreateProductRequest request = createRequest();

        mockStoreOwnedBy(anotherArtisanId);

        assertThrows(
                AccessDeniedException.class,
                () -> productService.createProduct(
                        artisanId, storeId, request
                )
        );

        verifyNoInteractions(productMapper);
        verifyNoInteractions(productRepository);
        verifyNoInteractions(variationRepository);
    }

    @Test
    void shouldRejectCreationWhenProductHasNoPrimaryVariation() {
        ProductRequests.CreateProductRequest request =
                new ProductRequests.CreateProductRequest(
                        "Vaso artesanal",
                        "Descrição",
                        List.of(variationRequest(false))
                );

        mockStoreOwnedBy(artisanId);

        assertThrows(
                VioletedRule.class,
                () -> productService.createProduct(
                        artisanId, storeId, request
                )
        );

        verifyNoInteractions(productMapper);
        verifyNoInteractions(productRepository);
    }

    @Test
    void shouldRejectCreationWhenProductHasMultiplePrimaryVariations() {
        ProductRequests.CreateProductRequest request =
                new ProductRequests.CreateProductRequest(
                        "Vaso artesanal",
                        "Descrição",
                        List.of(
                                variationRequest(true),
                                variationRequest(true)
                        )
                );

        mockStoreOwnedBy(artisanId);

        assertThrows(
                VioletedRule.class,
                () -> productService.createProduct(
                        artisanId, storeId, request
                )
        );

        verifyNoInteractions(productMapper);
        verifyNoInteractions(productRepository);
    }

    @Test
    void shouldRejectCreationWhenSkuIsAlreadyRegistered() {
        ProductRequests.CreateProductRequest request = createRequest();

        mockStoreOwnedBy(artisanId);

        when(variationRepository.existsBySkuIncludingDeleted("VASO-001"))
                .thenReturn(true);

        assertThrows(
                RuleConflit.class,
                () -> productService.createProduct(
                        artisanId, storeId, request
                )
        );

        verifyNoInteractions(productMapper);
        verifyNoInteractions(productRepository);
    }

    // GET PRODUCT

    @Test
    void shouldReturnProductWhenItExistsAndIsActive() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockProductResponse();

        ProductResponses.ProductResponse result =
                productService.getProductById(productId);

        assertNotNull(result);
        assertEquals(productId, result.id());

        verify(productRepository).findActiveById(productId);
        verify(variationRepository).findActiveByProductId(productId);
    }

    @Test
    void shouldThrowExceptionWhenProductDoesNotExist() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> productService.getProductById(productId)
        );

        verifyNoInteractions(productMapper);
    }

    @Test
    void shouldReturnAllVariationsIncludingVariationWithoutStock() {
        ProductVariationModel secondVariation = new ProductVariationModel();
        secondVariation.setId(UUID.randomUUID());
        secondVariation.setProduct(product);
        secondVariation.setPrice(new BigDecimal("75.00"));
        secondVariation.setStock(0);
        secondVariation.setSku("VASO-002");
        secondVariation.setPrimary(false);

        ProductResponses.ProductVariationResponse secondVariationResponse =
                new ProductResponses.ProductVariationResponse(
                        secondVariation.getId(),
                        new BigDecimal("75.00"),
                        null,
                        null,
                        null,
                        null,
                        "VASO-002",
                        0,
                        null,
                        null,
                        false,
                        List.of(),
                        null,
                        null
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        when(productMapper.toResponse(product)).thenReturn(response);
        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation, secondVariation));
        when(variationMapper.toResponse(variation)).thenReturn(variationResponse);
        when(variationMapper.toResponse(secondVariation)).thenReturn(secondVariationResponse);
        when(imageRepository.findActiveByVariationId(variationId)).thenReturn(List.of());
        when(imageRepository.findActiveByVariationId(secondVariation.getId())).thenReturn(List.of());

        ProductResponses.ProductResponse result =
                productService.getProductById(productId);

        assertEquals(2, result.variations().size());
        assertTrue(result.variations().stream()
                .anyMatch(item -> item.stock() == 0));
        verify(variationRepository).findActiveByProductId(productId);
    }

    // LIST PRODUCTS

    @Test
    void shouldReturnActiveProductsFromStore() {
        PageRequest pageable = PageRequest.of(0, 10);

        Page<ProductModel> products =
                new PageImpl<>(List.of(product));

        doNothing().when(storeManagement)
                .validateActiveStore(storeId);

        when(productRepository.findActiveByStoreId(storeId, pageable))
                .thenReturn(products);

        mockProductResponse();

        Page<ProductResponses.ProductResponse> result =
                productService.getProductsByStore(storeId, pageable);

        assertEquals(1, result.getTotalElements());
        assertEquals(productId, result.getContent().getFirst().id());

        verify(productRepository)
                .findActiveByStoreId(storeId, pageable);
    }

    @Test
    void shouldThrowExceptionWhenListingProductsFromNonexistentStore() {
        PageRequest pageable = PageRequest.of(0, 10);

        doThrow(new ResourceNotFoundException("Store not found"))
                .when(storeManagement)
                .validateActiveStore(storeId);

        assertThrows(
                ResourceNotFoundException.class,
                () -> productService.getProductsByStore(storeId, pageable)
        );


        verifyNoInteractions(productRepository);
    }

    @Test
    void shouldReturnOnlyAvailableProductsFromStoreVitrine() {
        PageRequest pageable = PageRequest.of(0, 10);
        Page<ProductModel> products = new PageImpl<>(List.of(product));

        doNothing().when(storeManagement)
                .validateActiveStore(storeId);

        when(productRepository.findAvailableByStoreId(storeId, pageable))
                .thenReturn(products);
        mockProductResponse();

        Page<ProductResponses.ProductResponse> result =
                productService.getAvailableProductsByStore(storeId, pageable);

        assertEquals(1, result.getTotalElements());
        assertEquals(productId, result.getContent().getFirst().id());
        verify(productRepository)
                .findAvailableByStoreId(storeId, pageable);
    }

    // UPDATE PRODUCT

    @Test
    void shouldUpdateProductWhenRequesterIsOwner() {
        ProductRequests.UpdateProductRequest request =
                new ProductRequests.UpdateProductRequest(
                        "Novo nome",
                        "Nova descrição"
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(productRepository.save(product)).thenReturn(product);

        mockProductResponse();

        ProductResponses.ProductResponse result =
                productService.updateProduct(
                        artisanId, productId, request
                );

        assertNotNull(result);

        verify(productMapper).updateEntity(request, product);
        verify(productRepository).save(product);
    }

    @Test
    void shouldRejectUpdateWhenRequesterIsNotOwner() {
        ProductRequests.UpdateProductRequest request =
                new ProductRequests.UpdateProductRequest(
                        "Novo nome",
                        null
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        // A loja pertence a outro artesão.
        mockStoreOwnedBy(anotherArtisanId);

        assertThrows(
                AccessDeniedException.class,
                () -> productService.updateProduct(
                        artisanId, productId, request
                )
        );

        verifyNoInteractions(productMapper);
        verify(productRepository, never()).save(any());
    }

    // UPDATE VARIATION

    @Test
    void shouldUpdateVariationWhenRequesterIsOwner() {
        ProductRequests.UpdateProductVariationRequest request =
                new ProductRequests.UpdateProductVariationRequest(
                        new BigDecimal("75.00"),
                        null,
                        null,
                        null,
                        null,
                        null,
                        20,
                        null,
                        null,
                        null
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));

        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));

        mockProductResponse();

        ProductResponses.ProductResponse result =
                productService.updateVariation(
                        artisanId,
                        productId,
                        variationId,
                        request
                );

        assertNotNull(result);

        var order = inOrder(auditTrail, variationMapper, variationRepository);
        order.verify(auditTrail).snapshot(variation);
        order.verify(variationMapper).updateEntity(request, variation);
        order.verify(variationRepository).save(variation);
        order.verify(auditTrail).variationUpdated(anyMap(), same(variation));
    }

    @Test
    void shouldReplaceVariationImagesWhenUpdatingVariation() {
        ProductRequests.UpdateProductVariationRequest request =
                new ProductRequests.UpdateProductVariationRequest(
                        new BigDecimal("75.00"),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                );
        MockMultipartFile replacement = new MockMultipartFile(
                "images",
                "vaso-atualizado.png",
                MediaType.IMAGE_PNG_VALUE,
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}
        );
        ProductImageModel oldImage = new ProductImageModel();
        oldImage.setId(UUID.randomUUID());
        oldImage.setStorageKey("products/old-image.png");
        ProductImageModel newImage = new ProductImageModel();
        newImage.setId(UUID.randomUUID());
        ProductResponses.ProductImageResponse newImageResponse =
                new ProductResponses.ProductImageResponse(
                        newImage.getId(),
                        "http://localhost/new-image.png",
                        0,
                        null
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of(oldImage), List.of(), List.of(newImage));
        when(storageService.upload(
                replacement,
                "products/" + productId + "/variations/" + variationId
        )).thenReturn("products/new-image.png");
        when(imageRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(productMapper.toResponse(product)).thenReturn(response);
        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));
        when(variationMapper.toResponse(variation))
                .thenReturn(variationResponse);
        when(imageMapper.toResponse(any(ProductImageModel.class)))
                .thenReturn(newImageResponse);

        ProductResponses.ProductResponse updated =
                productService.updateVariation(
                        artisanId,
                        productId,
                        variationId,
                        request,
                        List.of(replacement)
                );

        assertNotNull(updated);
        assertTrue(oldImage.isDeleted());
        verify(variationMapper).updateEntity(request, variation);
        verify(storageService).upload(eq(replacement), anyString());
        verify(outboxManagement).enqueue(
                eq("PRODUCT"),
                eq(productId),
                eq(StorageObjectDeletionHandler.EVENT_TYPE),
                eq(new StorageObjectDeletionPayload("products/old-image.png"))
        );
        verify(imageRepository, times(2)).saveAll(anyList());
        var order = inOrder(auditTrail, variationMapper, variationRepository);
        order.verify(auditTrail).snapshot(variation);
        order.verify(variationMapper).updateEntity(request, variation);
        order.verify(variationRepository).save(variation);
        order.verify(auditTrail).variationUpdated(anyMap(), same(variation));
    }

    @Test
    void shouldRejectVariationUpdateWhenVariationBelongsToAnotherProduct() {
        UUID anotherProductId = UUID.randomUUID();

        ProductModel anotherProduct = new ProductModel();
        anotherProduct.setId(anotherProductId);

        variation.setProduct(anotherProduct);

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));

        ProductRequests.UpdateProductVariationRequest request =
                new ProductRequests.UpdateProductVariationRequest(
                        null, null, null, null, null,
                        null, null, null, null, null
                );

        assertThrows(
                ResourceNotFoundException.class,
                () -> productService.updateVariation(
                        artisanId,
                        productId,
                        variationId,
                        request
                )
        );

        verify(variationRepository, never()).save(any());
    }

    @Test
    void shouldNotRemoveTheOnlyPrimaryVariation() {
        ProductRequests.UpdateProductVariationRequest request =
                new ProductRequests.UpdateProductVariationRequest(
                        null, null, null, null, null,
                        null, null, null, null, false
                );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));

        assertThrows(
                VioletedRule.class,
                () -> productService.updateVariation(
                        artisanId,
                        productId,
                        variationId,
                        request
                )
        );

        verify(variationRepository, never()).save(any());
    }

    // DELETE PRODUCT

    @Test
    void shouldSoftDeleteProductAndItsVariations() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));

        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of());

        productService.deleteProduct(artisanId, productId);

        assertTrue(product.isDeleted());
        assertTrue(variation.isDeleted());

        verify(variationRepository).saveAll(List.of(variation));
        verify(productRepository).save(product);
        verify(auditTrail).productDeleted(product);
    }

    @Test
    void shouldDeleteVariationAndPromoteAnotherPrimary() {
        ProductVariationModel nextVariation = new ProductVariationModel();
        nextVariation.setId(UUID.randomUUID());
        nextVariation.setProduct(product);
        nextVariation.setPrimary(false);

        ProductImageModel image = new ProductImageModel();
        image.setVariation(variation);
        image.setStorageKey("products/" + productId
                + "/variations/" + variationId + "/image.png");

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation, nextVariation));
        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of(image));

        productService.deleteVariation(artisanId, productId, variationId);

        assertTrue(variation.isDeleted());
        assertTrue(image.isDeleted());
        assertTrue(nextVariation.isPrimary());
        verify(variationRepository).save(nextVariation);
        verify(variationRepository).save(variation);
        verify(imageRepository).saveAll(List.of(image));
        verify(outboxManagement).enqueue(
                eq("PRODUCT"),
                eq(productId),
                eq(StorageObjectDeletionHandler.EVENT_TYPE),
                eq(new StorageObjectDeletionPayload(image.getStorageKey()))
        );
    }

    @Test
    void shouldRejectDeletingTheLastActiveVariation() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));

        assertThrows(
                VioletedRule.class,
                () -> productService.deleteVariation(
                        artisanId,
                        productId,
                        variationId
                )
        );

        assertFalse(variation.isDeleted());
        verifyNoInteractions(imageRepository);
        verify(variationRepository, never()).save(any());
        verify(auditTrail).productDeleted(product);
    }

    @Test
    void shouldRejectDeletionWhenRequesterIsNotOwner() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        // A loja pertence a outro artesão.
        mockStoreOwnedBy(anotherArtisanId);

        assertThrows(
                AccessDeniedException.class,
                () -> productService.deleteProduct(
                        artisanId, productId
                )
        );

        assertFalse(product.isDeleted());

        verify(variationRepository, never())
                .findActiveByProductId(any());

        verify(productRepository, never()).save(any());
        verifyNoInteractions(auditTrail);
    }

    @Test
    void shouldEnqueueImageDeletionWhenDeletingProduct() {
        ProductImageModel image = new ProductImageModel();
        image.setStorageKey("products/" + productId + "/image.webp");

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));

        mockStoreOwnedBy(artisanId);

        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));

        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of(image));

        productService.deleteProduct(artisanId, productId);

        assertTrue(image.isDeleted());

        verify(outboxManagement).enqueue(
                eq("PRODUCT"),
                eq(productId),
                eq(StorageObjectDeletionHandler.EVENT_TYPE),
                eq(new StorageObjectDeletionPayload(image.getStorageKey()))
        );

        verify(imageRepository).saveAll(List.of(image));
    }

    @Test
    void shouldAllowPublicListingOfProductsFromStore() {
        PageRequest pageable = PageRequest.of(0, 10);


        Page<ProductModel> products =
                new PageImpl<>(List.of(product));

        doNothing().when(storeManagement)
                .validateActiveStore(storeId);

        when(productRepository.findActiveByStoreId(storeId, pageable))
                .thenReturn(products);

        mockProductResponse();

        Page<ProductResponses.ProductResponse> result =
                productService.getProductsByStore(storeId, pageable);

        assertEquals(1, result.getTotalElements());
    }

    // IMAGE UPLOAD

    @Test
    void shouldUploadAndPersistProductVariationImages() {
        MockMultipartFile first = new MockMultipartFile(
                "images",
                "primeira.png",
                MediaType.IMAGE_PNG_VALUE,
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}
        );
        MockMultipartFile second = new MockMultipartFile(
                "images",
                "segunda.webp",
                "image/webp",
                new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}
        );

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of());
        when(storageService.upload(first, "products/" + productId
                + "/variations/" + variationId))
                .thenReturn("products/" + productId
                        + "/variations/" + variationId + "/first.png");
        when(storageService.upload(second, "products/" + productId
                + "/variations/" + variationId))
                .thenReturn("products/" + productId
                        + "/variations/" + variationId + "/second.webp");

        when(imageRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ProductResponses.ProductImageResponse firstResponse =
                new ProductResponses.ProductImageResponse(
                        UUID.randomUUID(),
                        "http://localhost/first.png",
                        0,
                        null
                );
        when(imageMapper.toResponse(any(ProductImageModel.class)))
                .thenReturn(firstResponse);

        List<ProductResponses.ProductImageResponse> responses =
                productService.addImages(
                        artisanId,
                        productId,
                        variationId,
                        List.of(first, second)
                );

        assertEquals(2, responses.size());
        verify(storageService).upload(eq(first), anyString());
        verify(storageService).upload(eq(second), anyString());
        verify(imageRepository).saveAll(anyList());
    }

    @Test
    void shouldAcceptExactlyMaximumImagesForVariation() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of());
        when(storageService.upload(any(), anyString()))
                .thenAnswer(invocation -> "products/" + productId + "/" +
                        ((org.springframework.web.multipart.MultipartFile) invocation.getArgument(0)).getOriginalFilename());
        when(imageRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(imageMapper.toResponse(any(ProductImageModel.class)))
                .thenAnswer(invocation -> new ProductResponses.ProductImageResponse(
                        UUID.randomUUID(), "http://localhost/image", 0, null));

        List<org.springframework.web.multipart.MultipartFile> images = java.util.stream.IntStream
                .range(0, ProductService.MAX_IMAGES_PER_VARIATION)
                .mapToObj(index -> (org.springframework.web.multipart.MultipartFile) new MockMultipartFile(
                        "images", "image-" + index + ".png", MediaType.IMAGE_PNG_VALUE,
                        new byte[]{1, 2, 3}))
                .toList();

        List<ProductResponses.ProductImageResponse> result = productService.addImages(
                artisanId, productId, variationId, images);

        assertEquals(ProductService.MAX_IMAGES_PER_VARIATION, result.size());
        verify(storageService, times(ProductService.MAX_IMAGES_PER_VARIATION))
                .upload(any(), anyString());
    }

    @Test
    void shouldRejectUploadWhenVariationExceedsImageLimit() {
        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));

        List<ProductImageModel> existingImages = java.util.stream.IntStream
                .range(0, ProductService.MAX_IMAGES_PER_VARIATION)
                .mapToObj(index -> new ProductImageModel())
                .toList();

        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(existingImages);

        MockMultipartFile image = new MockMultipartFile(
                "images",
                "nova.png",
                MediaType.IMAGE_PNG_VALUE,
                new byte[]{1, 2, 3}
        );

        assertThrows(
                VioletedRule.class,
                () -> productService.addImages(
                        artisanId,
                        productId,
                        variationId,
                        List.of(image)
                )
        );

        verifyNoInteractions(storageService);
        verify(imageRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldDeleteVariationImageAndEnqueueMinioRemoval() {
        ProductImageModel image = new ProductImageModel();
        image.setId(UUID.randomUUID());
        image.setVariation(variation);
        image.setStorageKey("products/" + productId
                + "/variations/" + variationId + "/image.png");

        when(productRepository.findActiveById(productId))
                .thenReturn(Optional.of(product));
        mockStoreOwnedBy(artisanId);
        when(variationRepository.findActiveById(variationId))
                .thenReturn(Optional.of(variation));
        when(imageRepository.findActiveById(image.getId()))
                .thenReturn(Optional.of(image));
        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of());

        productService.deleteImage(
                artisanId,
                productId,
                variationId,
                image.getId()
        );

        assertTrue(image.isDeleted());
        verify(imageRepository).save(image);
        verify(outboxManagement).enqueue(
                eq("PRODUCT"),
                eq(productId),
                eq(StorageObjectDeletionHandler.EVENT_TYPE),
                eq(new StorageObjectDeletionPayload(image.getStorageKey()))
        );
    }

    // HELPERS

    private ProductRequests.CreateProductRequest createRequest() {
        return new ProductRequests.CreateProductRequest(
                "Vaso artesanal",
                "Vaso produzido manualmente",
                List.of(variationRequest(true))
        );
    }

    private ProductRequests.ProductVariationRequest variationRequest(
            boolean primary
    ) {
        return new ProductRequests.ProductVariationRequest(
                new BigDecimal("50.00"),
                null,
                null,
                null,
                null,
                "VASO-001",
                10,
                null,
                null,
                primary
        );
    }

    private void mockProductResponse() {
        when(productMapper.toResponse(product))
                .thenReturn(response);

        when(variationRepository.findActiveByProductId(productId))
                .thenReturn(List.of(variation));

        when(variationMapper.toResponse(variation))
                .thenReturn(variationResponse);

        when(imageRepository.findActiveByVariationId(variationId))
                .thenReturn(List.of());
    }
    private void mockStoreOwnedBy(UUID ownerId) {
        if (ownerId.equals(artisanId)) {
            doNothing().when(storeManagement)
                    .validateStoreOwnership(storeId, artisanId);
        } else {
            doThrow(new AccessDeniedException("You do not own this store"))
                    .when(storeManagement)
                    .validateStoreOwnership(storeId, artisanId);
        }
    }

    @Test
    void shouldSearchActiveProductsWithFilters() {
        PageRequest pageable = PageRequest.of(0, 10);
        UUID categoryId = UUID.randomUUID();
        BigDecimal maxPrice = new BigDecimal("80.00");

        Page<ProductModel> products = new PageImpl<>(List.of(product));

        when(productRepository.search("%vaso%", categoryId, maxPrice, pageable))
                .thenReturn(products);
        mockProductResponse();

        Page<ProductResponses.ProductResponse> result =
                productService.searchProducts("  Vaso  ", categoryId, maxPrice, pageable);

        assertEquals(1, result.getTotalElements());
        assertEquals(productId, result.getContent().getFirst().id());
        verify(productRepository)
                .search("%vaso%", categoryId, maxPrice, pageable);
    }

    @Test
    void shouldSearchProductsWithoutOptionalFilters() {
        PageRequest pageable = PageRequest.of(0, 20);
        Page<ProductModel> products = new PageImpl<>(List.of(product));

        when(productRepository.search(null, null, null, pageable))
                .thenReturn(products);
        mockProductResponse();

        Page<ProductResponses.ProductResponse> result =
                productService.searchProducts("   ", null, null, pageable);

        assertEquals(1, result.getTotalElements());
        verify(productRepository).search(null, null, null, pageable);
    }

    @Test
    void shouldRejectNegativeMaximumPrice() {
        assertThrows(
                VioletedRule.class,
                () -> productService.searchProducts(
                        null,
                        null,
                        new BigDecimal("-1.00"),
                        PageRequest.of(0, 20)
                )
        );

        verifyNoInteractions(productRepository);
    }
}
