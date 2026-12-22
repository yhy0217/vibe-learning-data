package com.faire.catalogs.products.validation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_TOO_LONG
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal class ProductCustomizationsFieldNameValidatorTest : ProductCustomizationsValidatorBaseTest() {
    @Test
    fun `flag on validates TEXT happy path`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = textFieldName,
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects new TEXT without fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects new TEXT with instructions and no fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                instructions = textFieldName,
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on does not treat new TEXT instructions over 200 characters as a long fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = textFieldName,
                instructions = "a".repeat(201),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects new TEXT with instructions over 200 characters and no fieldName as missing a fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                instructions = "a".repeat(201),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on allows existing TEXT with instructions over 200 characters when type is unchanged`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.TEXT,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.TEXT,
                instructions = "a".repeat(201),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects new TEXT with blank fieldName and blank instructions`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = " ",
                instructions = " ",
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects new LIST with instructions and no fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                instructions = listFieldName,
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects new TEXT with blank fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = "  ",
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects new customization without type or fieldName as TEXT`() {
        val customizations = listOf(
            ProductCustomization(active = true, retailerInputMaxChars = 10),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on allows TEXT fieldName at 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = "a".repeat(200),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects TEXT fieldName over 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = "a".repeat(201),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_TOO_LONG) }
    }

    @Test
    fun `flag on rejects LIST fieldName over 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = "a".repeat(201),
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_TOO_LONG) }
    }

    @Test
    fun `flag on rejects IMAGE fieldName over 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = "a".repeat(201),
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_TOO_LONG) }
    }

    @Test
    fun `flag on allows LIST fieldName at 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = "a".repeat(200),
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on allows IMAGE fieldName at 200 characters`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = "a".repeat(200),
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects existing TEXT renamed to over 200 characters`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.TEXT,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.TEXT,
                fieldName = "a".repeat(201),
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_TOO_LONG) }
    }

    @Test
    fun `flag on allows existing TEXT without fieldName when type is unchanged`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.TEXT,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.TEXT,
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects conversion from LIST to TEXT without fieldName`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.LIST,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.TEXT,
                fieldName = "",
                retailerInputMaxChars = 10,
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }
}
