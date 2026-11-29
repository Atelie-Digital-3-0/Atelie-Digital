package br.com.ateliedigital.product.unit.requests;

import br.com.ateliedigital.product.dto.requests.ProductRequests;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductRequestsValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void createNameHonorsMinimumAndMaximumLength() {
        assertValid(createRequest("Vas", null, List.of(validVariation())));
        assertInvalid(createRequest("Va", null, List.of(validVariation())), "name");
        assertValid(createRequest("Vaso", null, List.of(validVariation())));
        assertValid(createRequest("N".repeat(149), null, List.of(validVariation())));
        assertValid(createRequest("N".repeat(150), null, List.of(validVariation())));
        assertInvalid(createRequest("N".repeat(151), null, List.of(validVariation())), "name");
        assertInvalid(createRequest("   ", null, List.of(validVariation())), "name");
    }

    @Test
    void createDescriptionHonorsMaximumLengthAndAllowsOmission() {
        assertValid(createRequest("Vaso", null, List.of(validVariation())));
        assertValid(createRequest("Vaso", "D".repeat(4999), List.of(validVariation())));
        assertValid(createRequest("Vaso", "D".repeat(5000), List.of(validVariation())));
        assertInvalid(createRequest("Vaso", "D".repeat(5001), List.of(validVariation())), "description");
    }

    @Test
    void createRequiresAtLeastOneNonNullVariation() {
        assertInvalid(createRequest("Vaso", null, List.of()), "variations");
        assertInvalid(createRequest("Vaso", null, java.util.Arrays.asList((ProductRequests.ProductVariationRequest) null)), "variations[0].<list element>");
        assertValid(createRequest("Vaso", null, List.of(validVariation())));
    }

    @Test
    void priceUsesInclusiveZeroAndAllowsAtMostTenIntegerAndTwoFractionDigits() {
        assertVariationValid(variationWithPrice("0.00"));
        assertVariationValid(variationWithPrice("0.01"));
        assertVariationInvalid(variationWithPrice("-0.01"), "price");
        assertVariationValid(variationWithPrice("9999999999.98"));
        assertVariationValid(variationWithPrice("9999999999.99"));
        assertVariationInvalid(variationWithPrice("10000000000.00"), "price");
        assertVariationInvalid(variationWithPrice("1.001"), "price");
    }

    @Test
    void physicalDimensionsUsePositiveValuesWithSevenIntegerAndThreeFractionDigits() {
        List<String> dimensions = List.of("weight", "length", "width", "height");
        for (String dimension : dimensions) {
            assertDimensionValid(dimension, "0.001");
            assertDimensionValid(dimension, "0.002");
            assertDimensionInvalid(dimension, "0.000", "0");
            assertDimensionInvalid(dimension, "-0.001", "must be greater than 0");
            assertDimensionInvalid(dimension, "0.0009", "fraction digits");
            assertDimensionValid(dimension, "9999999.998");
            assertDimensionValid(dimension, "9999999.999");
            assertDimensionInvalid(dimension, "10000000.000", "integer digits");
            assertDimensionInvalid(dimension, "9999999.9999", "fraction digits");
        }
    }

    @Test
    void stockHasZeroInclusiveMinimumAndNoDeclaredMaximum() {
        assertVariationValid(variationWithStock(0));
        assertVariationValid(variationWithStock(1));
        assertVariationValid(variationWithStock(Integer.MAX_VALUE));
        assertVariationInvalid(variationWithStock(-1), "stock");
        assertVariationInvalid(variationWithStock(null), "stock");
    }

    @Test
    void optionalTextFieldsRespectTheirMaximumLengths() {
        assertVariationValid(variationWithText("sku", "S".repeat(50)));
        assertVariationValid(variationWithText("sku", "S".repeat(49)));
        assertVariationInvalid(variationWithText("sku", "S".repeat(51)), "sku");
        assertVariationValid(variationWithText("color", "C".repeat(100)));
        assertVariationValid(variationWithText("color", "C".repeat(99)));
        assertVariationInvalid(variationWithText("color", "C".repeat(101)), "color");
        assertVariationValid(variationWithText("size", "M".repeat(100)));
        assertVariationValid(variationWithText("size", "M".repeat(99)));
        assertVariationInvalid(variationWithText("size", "M".repeat(101)), "size");
        assertVariationValid(variationWithText("sku", ""));
        assertVariationValid(variationWithText("color", null));
    }

    @Test
    void primaryIsRequiredForCreationButImageIndexesAreZeroBasedAndNonNegative() {
        assertVariationInvalid(variationWithPrimary(null), "primary");
        assertVariationValid(variationWithPrimary(true));
        assertVariationValid(variationWithPrimary(false));
        assertVariationValid(variationWithImageIndexes(List.of(0, 1)));
        assertVariationInvalid(variationWithImageIndexes(List.of(-1)), "imageIndexes");
        assertVariationInvalid(variationWithImageIndexes(java.util.Arrays.asList((Integer) null)), "imageIndexes");
    }

    @Test
    void productPatchValidatesNameAndDescriptionButAllowsOmittedFields() {
        assertValid(new ProductRequests.UpdateProductRequest(null, null));
        assertValid(new ProductRequests.UpdateProductRequest("Vas", null));
        assertInvalid(new ProductRequests.UpdateProductRequest("Va", null), "name");
        assertInvalid(new ProductRequests.UpdateProductRequest("   ", null), "name");
        assertValid(new ProductRequests.UpdateProductRequest("N".repeat(149), null));
        assertValid(new ProductRequests.UpdateProductRequest("N".repeat(150), null));
        assertInvalid(new ProductRequests.UpdateProductRequest("N".repeat(151), null), "name");
        assertValid(new ProductRequests.UpdateProductRequest(null, "D".repeat(4999)));
        assertValid(new ProductRequests.UpdateProductRequest(null, "D".repeat(5000)));
        assertInvalid(new ProductRequests.UpdateProductRequest(null, "D".repeat(5001)), "description");
    }

    @Test
    void variationPatchAcceptsOmittedFieldsAndAppliesTheSameNumericLimits() {
        assertValid(new ProductRequests.UpdateProductVariationRequest(
                null, null, null, null, null, null, null, null, null, null
        ));
        assertValid(new ProductRequests.UpdateProductVariationRequest(
                new BigDecimal("0.00"), null, null, null, null,
                null, 0, null, null, null
        ));
        assertInvalid(new ProductRequests.UpdateProductVariationRequest(
                new BigDecimal("10000000000.00"), null, null, null, null,
                null, null, null, null, null
        ), "price");
        assertInvalid(new ProductRequests.UpdateProductVariationRequest(
                null, BigDecimal.ZERO, null, null, null,
                null, null, null, null, null
        ), "weight");
        assertInvalid(new ProductRequests.UpdateProductVariationRequest(
                null, null, null, null, null,
                "S".repeat(51), null, null, null, null
        ), "sku");
    }

    private static ProductRequests.CreateProductRequest createRequest(
            String name,
            String description,
            List<ProductRequests.ProductVariationRequest> variations
    ) {
        return new ProductRequests.CreateProductRequest(name, description, variations);
    }

    private static ProductRequests.ProductVariationRequest validVariation() {
        return new ProductRequests.ProductVariationRequest(
                new BigDecimal("1.00"), new BigDecimal("1.000"),
                new BigDecimal("1.000"), new BigDecimal("1.000"),
                new BigDecimal("1.000"), "SKU", 0, "", "", true,
                List.of()
        );
    }

    private static ProductRequests.ProductVariationRequest variationWithPrice(String price) {
        ProductRequests.ProductVariationRequest base = validVariation();
        return new ProductRequests.ProductVariationRequest(
                new BigDecimal(price), base.weight(), base.length(), base.width(),
                base.height(), base.sku(), base.stock(), base.color(), base.size(),
                base.primary(), base.imageIndexes()
        );
    }

    private static ProductRequests.ProductVariationRequest variationWithStock(Integer stock) {
        ProductRequests.ProductVariationRequest base = validVariation();
        return new ProductRequests.ProductVariationRequest(
                base.price(), base.weight(), base.length(), base.width(), base.height(),
                base.sku(), stock, base.color(), base.size(), base.primary(), base.imageIndexes()
        );
    }

    private static ProductRequests.ProductVariationRequest variationWithPrimary(Boolean primary) {
        ProductRequests.ProductVariationRequest base = validVariation();
        return new ProductRequests.ProductVariationRequest(
                base.price(), base.weight(), base.length(), base.width(), base.height(),
                base.sku(), base.stock(), base.color(), base.size(), primary, base.imageIndexes()
        );
    }

    private static ProductRequests.ProductVariationRequest variationWithImageIndexes(List<Integer> indexes) {
        ProductRequests.ProductVariationRequest base = validVariation();
        return new ProductRequests.ProductVariationRequest(
                base.price(), base.weight(), base.length(), base.width(), base.height(),
                base.sku(), base.stock(), base.color(), base.size(), base.primary(), indexes
        );
    }

    private static ProductRequests.ProductVariationRequest variationWithText(String field, String value) {
        ProductRequests.ProductVariationRequest base = validVariation();
        String sku = field.equals("sku") ? value : base.sku();
        String color = field.equals("color") ? value : base.color();
        String size = field.equals("size") ? value : base.size();
        return new ProductRequests.ProductVariationRequest(
                base.price(), base.weight(), base.length(), base.width(), base.height(),
                sku, base.stock(), color, size, base.primary(), base.imageIndexes()
        );
    }

    private static void assertDimensionValid(String dimension, String value) {
        assertFalse(validator.validate(withDimension(dimension, new BigDecimal(value)))
                .stream().anyMatch(v -> v.getPropertyPath().toString().equals(dimension)),
                dimension + " should accept " + value);
    }

    private static void assertDimensionInvalid(String dimension, String value, String reason) {
        assertTrue(validator.validate(withDimension(dimension, new BigDecimal(value)))
                        .stream().anyMatch(v -> v.getPropertyPath().toString().equals(dimension)),
                dimension + " should reject " + value + " (" + reason + ")");
    }

    private static ProductRequests.ProductVariationRequest withDimension(String dimension, BigDecimal value) {
        ProductRequests.ProductVariationRequest base = validVariation();
        return new ProductRequests.ProductVariationRequest(
                base.price(),
                dimension.equals("weight") ? value : base.weight(),
                dimension.equals("length") ? value : base.length(),
                dimension.equals("width") ? value : base.width(),
                dimension.equals("height") ? value : base.height(),
                base.sku(), base.stock(), base.color(), base.size(), base.primary(), base.imageIndexes()
        );
    }

    private static void assertVariationValid(ProductRequests.ProductVariationRequest variation) {
        assertTrue(validator.validate(variation).isEmpty(),
                "Expected valid variation but got " + validator.validate(variation));
    }

    private static void assertVariationInvalid(
            ProductRequests.ProductVariationRequest variation,
            String property
    ) {
        assertTrue(validator.validate(variation).stream()
                        .anyMatch(v -> v.getPropertyPath().toString().startsWith(property)),
                "Expected violation for " + property + " but got " + validator.validate(variation));
    }

    private static void assertValid(Object value) {
        assertTrue(validator.validate(value).isEmpty(),
                "Expected valid request but got " + validator.validate(value));
    }

    private static void assertInvalid(Object value, String property) {
        Set<? extends ConstraintViolation<?>> violations = validator.validate(value);
        assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().startsWith(property)),
                "Expected violation for " + property + " but got " + violations);
    }
}
