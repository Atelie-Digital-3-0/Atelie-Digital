package br.com.ateliedigital.product.dto.responses;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public class ProductResponses {
    public record ProductResponse(
            UUID id,
            UUID storeId,
            String name,
            String description,
            @JsonProperty("is_favorite")
            Boolean isFavorite,
            List<ProductVariationResponse> variations,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public ProductResponse(
                UUID id,
                UUID storeId,
                String name,
                String description,
                List<ProductVariationResponse> variations,
                LocalDateTime createdAt,
                LocalDateTime updatedAt
        ) {
            this(id, storeId, name, description, null, variations, createdAt, updatedAt);
        }
    }

    public record ProductListResponse(
            List<ProductResponse> products
    ) {}

    public record ProductVariationResponse(
            UUID id,
            BigDecimal price,
            BigDecimal weight,
            BigDecimal length,
            BigDecimal width,
            BigDecimal height,
            String sku,
            Integer stock,
            String color,
            String size,
            boolean primary,
            List<ProductImageResponse> images,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    public record ProductImageResponse(
            UUID id,
            String url,
            Integer displayOrder,
            LocalDateTime createdAt
    ) {}
}
