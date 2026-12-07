package br.com.ateliedigital.product.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.exceptions.VioletedRule;
import br.com.ateliedigital.outbox.OutboxManagement;
import br.com.ateliedigital.product.audit.ProductAuditTrail;
import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.dto.responses.ProductResponses;
import br.com.ateliedigital.product.favorite.repository.FavoriteRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import br.com.ateliedigital.store.StoreManagement;

import br.com.ateliedigital.storage.service.StorageService;
import org.springframework.web.multipart.MultipartFile;


import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    private final FavoriteRepository favoriteRepository;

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
        this(
                productRepository,
                variationRepository,
                imageRepository,
                storeManagement,
                productMapper,
                variationMapper,
                imageMapper,
                outboxManagement,
                storageService,
                null,
                auditTrail
        );
    }

    @Autowired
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
            FavoriteRepository favoriteRepository,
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
        this.favoriteRepository = favoriteRepository;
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

        List<MultipartFile> imageFiles = images == null ? List.of() : images;
        boolean hasImageAssignments = request.variations().stream()
                .anyMatch(variation -> variation.imageIndexes() != null
                        && !variation.imageIndexes().isEmpty());

        if (hasImageAssignments) {
            validateImageAssignments(request.variations(), imageFiles);
        }

        ProductModel product = productMapper.toEntity(request);
        product.setStoreId(storeId);

        ProductModel savedProduct = productRepository.save(product);

        List<ProductVariationModel> variations =
                savedProduct.getVariations();

        variations.forEach(variation ->
                variation.setProduct(savedProduct)
        );

        variationRepository.saveAll(variations);

        if (!imageFiles.isEmpty()) {
            if (hasImageAssignments) {
                for (int variationIndex = 0;
                     variationIndex < request.variations().size();
                     variationIndex++) {
                    List<Integer> imageIndexes = request.variations()
                            .get(variationIndex).imageIndexes();
                    if (imageIndexes == null || imageIndexes.isEmpty()) {
                        continue;
                    }

                    List<MultipartFile> variationImages = imageIndexes.stream()
                            .map(imageFiles::get)
                            .toList();
                    addImages(
                            artisanId,
                            savedProduct.getId(),
                            variations.get(variationIndex).getId(),
                            variationImages
                    );
                }
            } else {
                // Compatibility for requests that omit imageIndexes: attach
                // all files to the primary variation, as before.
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
                        imageFiles
                );
            }
        }

        return toResponse(savedProduct);
    }

    private void validateImageAssignments(
            List<ProductRequests.ProductVariationRequest> variations,
            List<MultipartFile> images
    ) {
        if (images.isEmpty()) {
            throw new VioletedRule(
                    "Image indexes were provided but no image files were uploaded"
            );
        }

        Set<Integer> assignedIndexes = new HashSet<>();
        for (ProductRequests.ProductVariationRequest variation : variations) {
            List<Integer> indexes = variation.imageIndexes();
            if (indexes == null) {
                continue;
            }
            for (Integer index : indexes) {
                if (index < 0 || index >= images.size()) {
                    throw new VioletedRule(
                            "Image index " + index + " is outside the uploaded images array"
                    );
                }
                if (!assignedIndexes.add(index)) {
                    throw new VioletedRule(
                            "Each uploaded image can be assigned to only one variation"
                    );
                }
            }
        }

        if (assignedIndexes.size() != images.size()) {
            throw new VioletedRule(
                    "Every uploaded image must be assigned to a variation"
            );
        }
    }

    /**
     * Retrieves an active product.
     */
    @Transactional(readOnly = true)
    public ProductResponses.ProductResponse getProductById(
            UUID productId
    ) {
        return getProductById(productId, null);
    }

    /**
     * Retrieves an active product, computing {@code is_favorite} when an authenticated account is provided.
     */
    @Transactional(readOnly = true)
    public ProductResponses.ProductResponse getProductById(
            UUID productId,
            UUID accountId
    ) {
        ProductModel product = findActiveProduct(productId);
        Boolean isFavorite = (accountId != null && favoriteRepository != null)
                ? favoriteRepository.existsByUserIdAndProductId(accountId, productId)
                : null;

        return toResponse(product, isFavorite);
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

    @Transactional
    public ProductResponses.ProductResponse addVariation(
            UUID artisanId, UUID productId,
            ProductRequests.ProductVariationRequest request,
            List<MultipartFile> images
    ) {
        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);
        validateSku(request.sku());
        if (Boolean.TRUE.equals(request.primary())) {
            removePrimaryFromOtherVariations(product, null);
        }
        ProductVariationModel variation = variationMapper.toEntity(request);
        variation.setProduct(product);
        variation = variationRepository.saveAndFlush(variation);
        if (images != null && !images.isEmpty()) {
            addImages(artisanId, productId, variation.getId(), images);
        }
        return toResponse(product);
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
        return updateVariation(
                artisanId,
                productId,
                variationId,
                request,
                null
        );
    }

    /**
     * Partially updates a variation and replaces its images when files are supplied.
     */
    @Transactional
    public ProductResponses.ProductResponse updateVariation(
            UUID artisanId,
            UUID productId,
            UUID variationId,
            ProductRequests.UpdateProductVariationRequest request,
            List<MultipartFile> replacementImages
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

        replaceImagesIfProvided(
                artisanId,
                productId,
                variationId,
                replacementImages
        );

        return toResponse(product);
    }

    private void replaceImagesIfProvided(
            UUID artisanId,
            UUID productId,
            UUID variationId,
            List<MultipartFile> replacementImages
    ) {
        if (replacementImages == null || replacementImages.isEmpty()) {
            return;
        }

        List<MultipartFile> selectedImages = replacementImages.stream()
                .filter(image -> image != null && !image.isEmpty())
                .toList();
        if (selectedImages.isEmpty()) {
            return;
        }

        if (selectedImages.size() > MAX_IMAGES_PER_VARIATION) {
            throw new VioletedRule(
                    "A product variation can have at most "
                            + MAX_IMAGES_PER_VARIATION
                            + " images"
            );
        }

        List<ProductImageModel> currentImages =
                imageRepository.findActiveByVariationId(variationId);
        for (ProductImageModel image : currentImages) {
            image.setDeleted(true);
            enqueueObjectDeletion(image.getStorageKey(), productId);
        }
        imageRepository.saveAll(currentImages);

        addImages(
                artisanId,
                productId,
                variationId,
                selectedImages
        );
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

    /**
     * Soft deletes one variation and its images while keeping a primary
     * variation for the active product.
     */
    @Transactional
    public void deleteVariation(
            UUID artisanId,
            UUID productId,
            UUID variationId
    ) {
        ProductModel product = findActiveProduct(productId);
        validateProductOwnership(product, artisanId);

        ProductVariationModel variation = findActiveVariation(
                productId,
                variationId
        );
        List<ProductVariationModel> activeVariations =
                variationRepository.findActiveByProductId(productId);

        if (activeVariations.size() <= 1) {
            throw new VioletedRule(
                    "A product must have at least one active variation"
            );
        }

        if (variation.isPrimary()) {
            ProductVariationModel nextPrimary = activeVariations.stream()
                    .filter(candidate -> !candidate.getId().equals(variationId))
                    .findFirst()
                    .orElseThrow(() -> new VioletedRule(
                            "A product must have a primary variation"
                    ));
            nextPrimary.setPrimary(true);
            variationRepository.save(nextPrimary);
        }

        List<ProductImageModel> images =
                imageRepository.findActiveByVariationId(variationId);
        for (ProductImageModel image : images) {
            image.setDeleted(true);
            enqueueObjectDeletion(image.getStorageKey(), productId);
        }
        imageRepository.saveAll(images);

        variation.setDeleted(true);
        variationRepository.save(variation);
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
        return toResponse(product, null);
    }

    private ProductResponses.ProductResponse toResponse(
            ProductModel product,
            Boolean isFavorite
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
                isFavorite,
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
     * Backward-compatible search: lists active products matching filters.
     */
    @Transactional(readOnly = true)
    public Page<ProductResponses.ProductResponse> searchProducts(
            String q,
            UUID categoryId,
            BigDecimal maxPrice,
            Pageable pageable
    ) {
        return searchProducts(q, categoryId, maxPrice, pageable, null);
    }

    /**
     * Searches active products, computing {@code is_favorite} in a single batch query when authenticated.
     */
    @Transactional(readOnly = true)
    public Page<ProductResponses.ProductResponse> searchProducts(
            String q,
            UUID categoryId,
            BigDecimal maxPrice,
            Pageable pageable,
            UUID accountId
    ) {
        if (maxPrice != null && maxPrice.signum() < 0) {
            throw new VioletedRule("The maximum price cannot be negative");
        }

        String namePattern = null;
        if (q != null && !q.isBlank()) {
            namePattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        }

        Page<ProductModel> page = productRepository.search(namePattern, categoryId, maxPrice, pageable);
        Set<UUID> favoritedIds = resolveFavoritedProductIds(accountId, page.getContent());

        return page.map(product -> toResponse(
                product,
                accountId != null ? favoritedIds.contains(product.getId()) : null
        ));
    }

    /**
     * Retrieves active products by IDs (used by {@code POST /api/products/me/favorites}),
     * populating {@code is_favorite} when an authenticated account is provided.
     */
    @Transactional(readOnly = true)
    public ProductResponses.ProductListResponse getProductsByIds(
            List<UUID> productIds,
            UUID accountId
    ) {
        if (productIds == null || productIds.isEmpty()) {
            return new ProductResponses.ProductListResponse(List.of());
        }

        List<ProductModel> found = productRepository.findActiveByIdIn(productIds);
        Map<UUID, Boolean> storeActiveCache = new HashMap<>();
        List<ProductModel> activeProducts = found.stream()
                .filter(product -> storeActiveCache.computeIfAbsent(product.getStoreId(), this::isStoreActive))
                .toList();

        Set<UUID> favoritedIds = resolveFavoritedProductIds(accountId, activeProducts);
        List<ProductResponses.ProductResponse> responses = activeProducts.stream()
                .map(product -> toResponse(
                        product,
                        accountId != null ? favoritedIds.contains(product.getId()) : null
                ))
                .toList();

        return new ProductResponses.ProductListResponse(responses);
    }

    private Set<UUID> resolveFavoritedProductIds(UUID accountId, List<ProductModel> products) {
        if (accountId == null || favoriteRepository == null || products.isEmpty()) {
            return Set.of();
        }
        List<UUID> ids = products.stream()
                .map(ProductModel::getId)
                .toList();
        return favoriteRepository.findFavoritedProductIds(accountId, ids);
    }

    private boolean isStoreActive(UUID storeId) {
        try {
            storeManagement.validateActiveStore(storeId);
            return true;
        } catch (ResourceNotFoundException exception) {
            return false;
        }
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
