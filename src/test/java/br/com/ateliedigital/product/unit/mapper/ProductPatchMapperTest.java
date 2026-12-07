package br.com.ateliedigital.product.unit.mapper;

import br.com.ateliedigital.product.dto.requests.ProductRequests;
import br.com.ateliedigital.product.mapper.ProductMapper;
import br.com.ateliedigital.product.mapper.ProductVariationMapper;
import br.com.ateliedigital.product.model.ProductModel;
import br.com.ateliedigital.product.model.ProductVariationModel;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProductPatchMapperTest {

    private final ProductMapper productMapper = Mappers.getMapper(ProductMapper.class);
    private final ProductVariationMapper variationMapper = Mappers.getMapper(ProductVariationMapper.class);

    @Test
    void productPatchChangesProvidedFieldAndPreservesOmittedField() {
        ProductModel product = new ProductModel();
        product.setName("Nome original");
        product.setDescription("Descrição original");

        productMapper.updateEntity(
                new ProductRequests.UpdateProductRequest("Nome novo", null), product);

        assertEquals("Nome novo", product.getName());
        assertEquals("Descrição original", product.getDescription());
    }

    @Test
    void variationPatchChangesProvidedFieldsAndPreservesOmittedFields() {
        ProductVariationModel variation = new ProductVariationModel();
        variation.setPrice(new BigDecimal("20.00"));
        variation.setStock(8);
        variation.setSku("SKU-ORIGINAL");
        variation.setColor("Azul");

        variationMapper.updateEntity(
                new ProductRequests.UpdateProductVariationRequest(
                        new BigDecimal("25.50"), null, null, null, null,
                        null, 0, null, null, null), variation);

        assertEquals(new BigDecimal("25.50"), variation.getPrice());
        assertEquals(0, variation.getStock());
        assertEquals("SKU-ORIGINAL", variation.getSku());
        assertEquals("Azul", variation.getColor());
    }
}
