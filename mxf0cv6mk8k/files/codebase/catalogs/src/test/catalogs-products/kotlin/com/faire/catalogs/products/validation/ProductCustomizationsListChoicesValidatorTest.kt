package com.faire.catalogs.products.validation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal class ProductCustomizationsListChoicesValidatorTest : ProductCustomizationsValidatorBaseTest() {
    @Test
    fun `flag on rejects LIST with allowed values that are duplicates after trimming`() {
        val customizations = listOf(
            listCustomizationWithValues(listOf(listOptionRed, "$listOptionRed ")),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES) }
    }

    @Test
    fun `flag on rejects LIST with whitespace-only allowed value`() {
        val customizations = listOf(
            listCustomizationWithValues(listOf(listOptionRed, "   ")),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUES_REQUIRED) }
    }

    @Test
    fun `flag on allows LIST with max allowed values`() {
        val customizations = listOf(
            listCustomizationWithValues(List(50) { "Option $it" }),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects LIST with more than max allowed values`() {
        val customizations = listOf(
            listCustomizationWithValues(List(51) { "Option $it" }),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES) }
    }

    @Test
    fun `flag on allows LIST allowed value at max length after trimming`() {
        val customizations = listOf(
            listCustomizationWithValues(listOf(" ${"a".repeat(100)} ")),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects LIST allowed value longer than max length`() {
        val customizations = listOf(
            listCustomizationWithValues(listOf(listOptionRed, "a".repeat(101))),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG) }
    }

    private fun listCustomizationWithValues(values: List<String>): ProductCustomization {
        return ProductCustomization(
            active = true,
            type = CustomizationType.LIST,
            fieldName = listFieldName,
            allowedValues = values.map { ProductCustomizationAllowedValue(value_ = it) },
        )
    }
}
