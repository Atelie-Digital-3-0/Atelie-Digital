package br.com.ateliedigital.product.service;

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
import br.com.ateliedigital.storage.event.StorageObjectDeletionHandler;
import br.com.ateliedigital.storage.event.StorageObjectDeletionPayload;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import br.com.ateliedigital.store.StoreManagement;

import br.com.ateliedigital.storage.service.StorageService;
import org.springframework.web.multipart.MultipartFile;


import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductVariationRepository variationRepository;
    private final ProductImageRepository imageRepository;
    private final StoreManagement storeManagement;

    private final ProductMapper productMapper;
    private final ProductVariationMapper variationMapper;
    private final ProductImageMapper imageMapper;

    private final OutboxManagement outboxManagement;

    private final StorageService storageService;

    private final ProductAuditTrail auditTrail;

    public ProductService(
            ProductRepository productRepository,
            ProductVariationRepository variationRepository,
            ProductImageRepository imageRepository,
            StoreManagement storeManagement,
            ProductMapper productMapper,
            ProductVariationMapper variationMapper,
            ProductImageMapper imageMapper,
            OutboxManagement outboxManagement,
            StorageService storageService,
            ProductAuditTrail auditTrail
    ) {
        this.productRepository = productRepository;
        this.variationRepository = variationRepository;
        this.imageRepository = imageRepository;
        this.storeManagement = storeManagement;
        this.productMapper = productMapper;
        this.variationMapper = variationMapper;
        this.imageMapper = imageMapper;
        this.outboxManagement = outboxManagement;
        this.storageService = storageService;
        this.auditTrail = auditTrail;
    }

    /**
     * Creates a product and its variations.
     */
    @Transactional
    public ProductResponses.ProductResponse createProduct(
            UUID artisanId,
            UUID storeId,
            ProductRequests.CreateProductRequest request
    ) {
        return createProduct(artisanId, storeId, request, List.of());
    }

    @Transactional
    public ProductResponses.ProductResponse createProduct(
            UUID artisanId,
            UUID storeId,
            ProductRequests.CreateProductRequest request,
            List<MultipartFile> images
    ) {
        storeManagement.validateStoreOwnership(storeId, artisanId);

        validatePrimaryVariation(request.variations());

        request.variations().forEach(
                variation -> validateSku(variation.sku())
        );

        ProductModel product = productMapper.toEntity(request);
        product.setStoreId(storeId);

        ProductModel savedProduct = productRepository.save(product);

        List<ProductVariationModel> variations =
                savedProduct.getVariations();

        variations.forEach(variation ->
                variation.setProduct(savedProduct)
        );

        variationRepository.saveAll(variations);

        if (images != null && !images.isEmpty()) {
            ProductVariationModel primaryVariation = variations.stream()
                    .filter(ProductVariationModel::isPrimary)
                    .findFirst()
                    .orElseThrow(() -> new VioletedRule(
                            "The product must have a primary variation"
                    ));

            addImages(
                    artisanId,
                    savedProduct.getId(),
                    primaryVariation.getId(),
                    images
            );
        }

        return toResponse(savedProduct);
    }

    /**
     * Retrieves an active product.
     */
    @Transactional(readOnly = true)
    public ProductResponses.ProductResponse getProductById(
            UUID productId
    ) {
        ProductModel product = findActiveProduct(productId);

        return toResponse(product);
    }

    /**
     * Lists active products from a store.
     */
    @Transactional(readOnly = true)
    public Page<ProductResponses.ProductResponse> getProductsByStore(
            UUID storeId,
            Pageable pageable
    ) {
        storeManagement.validateActiveStore(storeId);

        return productRepository.findActiveByStoreId(storeId, pageable)
                .map(this::toResponse);
    }

    /**
     * Updates product information.
     */
    @Transactional
    public ProductResponses.ProductResponse updateProduct(
            UUID artisanId,
            UUID productId,
            ProductRequests.UpdateProductRequest request
    ) {
        ProductModel product = findActiveProduct(productId);

        storeManagement.validateStoreOwnership(product.getStoreId(), artisanId);

        productMapper.updateEntity(request, product);

        ProductModel savedProduct = productRepository.save(product);

        return toResponse(savedProduct);
    }

    /**
     * Updates an existing product variation.
     */
    @Transactional
    public ProductResponses.ProductResponse updateVariation(
            UUID artisanId,
            UUID productId,
            UUID variationId,
            ProductRequests.UpdateProductVariationRequest request
    ) {
        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);



        ProductVariationModel variation = variationRepository
                .findActiveById(variationId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product variation not found"
                        )
                );

        if (!variation.getProduct().getId().equals(productId)) {
            throw new ResourceNotFoundException(
                    "Product variation not found"
            );
        }

        if (request.sku() != null
                && !request.sku().equals(variation.getSku())) {
            validateSku(request.sku(), variationId);
        }

        if (Boolean.TRUE.equals(request.primary())) {
            removePrimaryFromOtherVariations(product, variationId);
        }

        if (Boolean.FALSE.equals(request.primary())
                && variation.isPrimary()) {
            throw new VioletedRule(
                    "A product must have exactly one primary variation"
            );
        }

        Map<String, String> before = auditTrail.snapshot(variation);

        variationMapper.updateEntity(request, variation);

        variationRepository.save(variation);
        auditTrail.variationUpdated(before, variation);

        return toResponse(product);
    }

    /**
     * Soft deletes a product, its variations and its images.
     */
    @Transactional
    public void deleteProduct(
            UUID artisanId,
            UUID productId
    ) {
        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);

        List<ProductVariationModel> variations =
                variationRepository.findActiveByProductId(productId);

        for (ProductVariationModel variation : variations) {

            List<ProductImageModel> images =
                    imageRepository.findActiveByVariationId(
                            variation.getId()
                    );

            for (ProductImageModel image : images) {
                image.setDeleted(true);

                enqueueObjectDeletion(
                        image.getStorageKey(),
                        productId
                );
            }

            imageRepository.saveAll(images);

            variation.setDeleted(true);
        }

        variationRepository.saveAll(variations);

        product.setDeleted(true);

        productRepository.save(product);
        auditTrail.productDeleted(product);
    }


    public static final int MAX_IMAGES_PER_VARIATION = 6;

    /**
     * Uploads images to a product variation and persists their storage keys.
     */
    @Transactional
    public List<ProductResponses.ProductImageResponse> addImages(
            UUID artisanId,
            UUID productId,
            UUID variationId,
            List<MultipartFile> files
    ) {
        if (files == null || files.isEmpty()) {
            throw new VioletedRule("At least one image is required");
        }

        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);


        ProductVariationModel variation = findActiveVariation(
                productId,
                variationId
        );

        List<ProductImageModel> existingImages =
                imageRepository.findActiveByVariationId(variationId);

        if (existingImages.size() + files.size()
                > MAX_IMAGES_PER_VARIATION) {
            throw new VioletedRule(
                    "A product variation can have at most "
                            + MAX_IMAGES_PER_VARIATION
                            + " images"
            );
        }

        List<String> uploadedObjectKeys = new ArrayList<>();

        try {
            List<ProductImageModel> savedImages = new ArrayList<>();

            for (int index = 0; index < files.size(); index++) {
                String prefix = "products/" + productId
                        + "/variations/" + variationId;

                String objectKey = storageService.upload(
                        files.get(index),
                        prefix
                );
                uploadedObjectKeys.add(objectKey);
                registerRollbackCleanup(objectKey);

                ProductImageModel image = new ProductImageModel();
                image.setVariation(variation);
                image.setStorageKey(objectKey);
                image.setDisplayOrder(existingImages.size() + index);

                savedImages.add(image);
            }

            List<ProductImageModel> persistedImages =
                    imageRepository.saveAll(savedImages);

            return persistedImages.stream()
                    .map(imageMapper::toResponse)
                    .toList();

        } catch (RuntimeException exception) {
            cleanupUploadedObjects(uploadedObjectKeys, exception);
            throw exception;
        }
    }

    /**
     * Backward-compatible upload: images are attached to the primary variation.
     */
    @Transactional
    public void uploadImage(
            UUID artisanId,
            UUID productId,
            MultipartFile image
    ) {
        ProductModel product = findActiveProduct(productId);

        validateProductOwnership(product, artisanId);


        ProductVariationModel primaryVariation =
                variationRepository.findActiveByProductId(productId).stream()
                        .filter(ProductVariationModel::isPrimary)
                        .findFirst()
                        .orElseThrow(() -> new VioletedRule(
                                "The product must have a primary variation"
                        ));

        addImages(
                artisanId,
                productId,
                primaryVariation.getId(),
                List.of(image)
        );
    }

    /**
     * Soft deletes an image and schedules its MinIO object for removal.
     */
    @Transactional
    public void deleteImage(
            UUID artisanId,
            UUID productId,
            UUID variationId,
            UUID imageId
    ) {
        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);


        findActiveVariation(productId, variationId);

        ProductImageModel image = imageRepository.findActiveById(imageId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product image not found")
                );

        if (!image.getVariation().getId().equals(variationId)
                || !image.getVariation().getProduct().getId().equals(productId)) {
            throw new ResourceNotFoundException("Product image not found");
        }

        image.setDeleted(true);
        imageRepository.save(image);

        enqueueObjectDeletion(image.getStorageKey(), productId);

        normalizeImageDisplayOrders(variationId);
    }

    /**
     * Backward-compatible bulk image deletion.
     */
    @Transactional
    public void deleteImage(
            UUID artisanId,
            UUID productId,
            List<UUID> imageIds
    ) {
        if (imageIds == null || imageIds.isEmpty()) {
            throw new VioletedRule("At least one image is required");
        }

        ProductModel product = findActiveProduct(productId);


        validateProductOwnership(product, artisanId);


        for (UUID imageId : imageIds) {
            ProductImageModel image = imageRepository.findActiveById(imageId)
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Product image not found")
                    );

            if (!image.getVariation().getProduct().getId().equals(productId)) {
                throw new ResourceNotFoundException("Product image not found");
            }

            UUID variationId = image.getVariation().getId();
            deleteImage(artisanId, productId, variationId, imageId);
        }
    }

    private ProductModel findActiveProduct(UUID productId) {
        ProductModel product = productRepository.findActiveById(productId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product not found")
                );

        storeManagement.validateActiveStore(product.getStoreId());

        return product;
    }


    private void validatePrimaryVariation(
            List<ProductRequests.ProductVariationRequest> variations
    ) {
        long primaryCount = variations.stream()
                .filter(variation ->
                        Boolean.TRUE.equals(variation.primary())
                )
                .count();

        if (primaryCount != 1) {
            throw new VioletedRule(
                    "A product must have exactly one primary variation"
            );
        }
    }

    private void validateSku(String sku) {
        if (sku != null && !sku.isBlank()
                && variationRepository.existsBySkuIncludingDeleted(sku)) {
            throw new RuleConflit(
                    "This SKU is already registered"
            );
        }
    }

    private void validateSku(
            String sku,
            UUID variationId
    ) {
        if (sku != null && !sku.isBlank()
                && variationRepository
                .existsBySkuAndIdNotIncludingDeleted(sku, variationId)) {
            throw new RuleConflit(
                    "This SKU is already registered"
            );
        }
    }

    private void removePrimaryFromOtherVariations(
            ProductModel product,
            UUID currentVariationId
    ) {
        List<ProductVariationModel> variations =
                variationRepository.findActiveByProductId(product.getId());

        for (ProductVariationModel variation : variations) {
            if (!variation.getId().equals(currentVariationId)
                    && variation.isPrimary()) {
                variation.setPrimary(false);
                variationRepository.save(variation);
            }
        }
    }

    private ProductResponses.ProductResponse toResponse(
            ProductModel product
    ) {
        ProductResponses.ProductResponse response =
                productMapper.toResponse(product);

        List<ProductResponses.ProductVariationResponse> variations =
                variationRepository.findActiveByProductId(product.getId())
                        .stream()
                        .map(variation -> {
                            ProductResponses.ProductVariationResponse
                                    variationResponse =
                                    variationMapper.toResponse(variation);

                            List<ProductResponses.ProductImageResponse>
                                    images =
                                    imageRepository.findActiveByVariationId(
                                                    variation.getId()
                                            )
                                            .stream()
                                            .map(imageMapper::toResponse)
                                            .toList();

                            return new ProductResponses.ProductVariationResponse(
                                    variationResponse.id(),
                                    variationResponse.price(),
                                    variationResponse.weight(),
                                    variationResponse.length(),
                                    variationResponse.width(),
                                    variationResponse.height(),
                                    variationResponse.sku(),
                                    variationResponse.stock(),
                                    variationResponse.color(),
                                    variationResponse.size(),
                                    variationResponse.primary(),
                                    images,
                                    variationResponse.createdAt(),
                                    variationResponse.updatedAt()
                            );
                        })
                        .toList();

        return new ProductResponses.ProductResponse(
                response.id(),
                response.storeId(),
                response.name(),
                response.description(),
                variations,
                response.createdAt(),
                response.updatedAt()
        );
    }

    private void enqueueObjectDeletion(
            String objectKey,
            UUID productId
    ) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }

        StorageObjectDeletionPayload payload =
                new StorageObjectDeletionPayload(objectKey);

        outboxManagement.enqueue(
                "PRODUCT",
                productId,
                StorageObjectDeletionHandler.EVENT_TYPE,
                payload
        );
    }



    private ProductVariationModel findActiveVariation(
            UUID productId,
            UUID variationId
    ) {
        ProductVariationModel variation = variationRepository
                .findActiveById(variationId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product variation not found")
                );

        if (!variation.getProduct().getId().equals(productId)) {
            throw new ResourceNotFoundException("Product variation not found");
        }

        return variation;
    }

    private void normalizeImageDisplayOrders(UUID variationId) {
        List<ProductImageModel> images =
                imageRepository.findActiveByVariationId(variationId);

        for (int index = 0; index < images.size(); index++) {
            if (!indexEquals(images.get(index).getDisplayOrder(), index)) {
                images.get(index).setDisplayOrder(index);
            }
        }

        if (!images.isEmpty()) {
            imageRepository.saveAll(images);
        }
    }

    private boolean indexEquals(Integer displayOrder, int index) {
        return displayOrder != null && displayOrder == index;
    }

    private void cleanupUploadedObjects(
            List<String> objectKeys,
            RuntimeException originalException
    ) {
        for (String objectKey : objectKeys) {
            try {
                storageService.delete(objectKey);
            } catch (RuntimeException cleanupException) {
                originalException.addSuppressed(cleanupException);
            }
        }
    }

    private void registerRollbackCleanup(String objectKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                            try {
                                storageService.delete(objectKey);
                            } catch (RuntimeException ignored) {
                                // A falha de limpeza não deve ocultar a falha original.
                            }
                        }
                    }
                }
        );
    }
    private void validateProductOwnership(
            ProductModel product,
            UUID artisanId
    ) {
        storeManagement.validateStoreOwnership(
                product.getStoreId(),
                artisanId
        );
    }

    /**
     * Backward-compatible search: lists active products from a store.
     */
    @Transactional(readOnly = true)
    public Page<ProductResponses.ProductResponse> searchProducts(
            String q,
            UUID categoryId,
            BigDecimal maxPrice,
            Pageable pageable
    ) {
        if (maxPrice != null && maxPrice.signum() < 0) {
            throw new VioletedRule("The maximum price cannot be negative");
        }

        String namePattern = null;
        if (q != null && !q.isBlank()) {
            namePattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        }

        return productRepository.search(namePattern, categoryId, maxPrice, pageable)
                .map(this::toResponse);
    }

    /**
     * Lists available products from a store.
     */
    @Transactional(readOnly = true)
    public Page<ProductResponses.ProductResponse> getAvailableProductsByStore(
            UUID storeId,
            Pageable pageable
    ) {
        storeManagement.validateActiveStore(storeId);

        return productRepository.findAvailableByStoreId(storeId, pageable)
                .map(this::toResponse);
    }
}
