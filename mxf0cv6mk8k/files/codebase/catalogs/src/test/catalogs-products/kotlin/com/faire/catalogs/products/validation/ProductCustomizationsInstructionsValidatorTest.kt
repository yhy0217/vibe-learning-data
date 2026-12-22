package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.CustomizationTypeLabel
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.FailureReason
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.Outcome
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val INSTRUCTIONS = "Add the name to engrave"
private const val OTHER_INSTRUCTIONS = "Other"
private const val MAX_INSTRUCTIONS_CHARS = 250
private val OVER_LIMIT_INSTRUCTIONS = "a".repeat(MAX_INSTRUCTIONS_CHARS + 1)

@TagProductArea(ProductArea.PRODUCT_EDITOR)
@ExtendWith(TestMetricsExtension::class)
internal class ProductCustomizationsInstructionsValidatorTest : ProductCustomizationsValidatorBaseTest() {
    @Test
    fun `flag on accepts active fields with different instructions`() {
        validateNewProduct(
            listOf(textField(instructions = INSTRUCTIONS), textField(instructions = OTHER_INSTRUCTIONS)),
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on accepts instructions at the limit after trimming`() {
        validateNewProduct(listOf(textField(instructions = " ${"a".repeat(MAX_INSTRUCTIONS_CHARS)} "))) {
            assertThat(it).isEmpty()
        }
    }

    @Test
    fun `flag on rejects instructions one character over the limit`() {
        validateNewProduct(listOf(textField(instructions = OVER_LIMIT_INSTRUCTIONS))) {
            assertOnlyErrorType(it, CUSTOMIZATION_INSTRUCTIONS_TOO_LONG)
        }
    }

    @Test
    fun `flag on accepts over-limit instructions on an inactive field`() {
        validateNewProduct(
            listOf(textField(instructions = INSTRUCTIONS), textField(instructions = OVER_LIMIT_INSTRUCTIONS).copy(active = false)),
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects over-limit v2 instructions once against the first active field`() {
        validateNewProductV2(
            customizationsV2(
                instructions = OVER_LIMIT_INSTRUCTIONS,
                ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Logo", active = false),
                ProductCustomizationV2(
                    type = CustomizationType.LIST,
                    fieldName = listFieldName,
                    active = true,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionRed)),
                ),
                ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Font", active = true),
            ),
        ) { assertOnlyErrorType(it, CUSTOMIZATION_INSTRUCTIONS_TOO_LONG) }

        assertRecorded(Outcome.REJECTED, FailureReason.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG, CustomizationTypeLabel.LIST)
        assertRecorded(Outcome.ACCEPTED, FailureReason.NONE, CustomizationTypeLabel.TEXT)
    }

    @Test
    fun `flag on rejects over-limit v2 instructions when every field in the write is inactive`() {
        validateNewProductV2(
            customizationsV2(
                instructions = OVER_LIMIT_INSTRUCTIONS,
                ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Name", active = false),
                ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Font", active = false),
            ),
        ) { assertOnlyErrorType(it, CUSTOMIZATION_INSTRUCTIONS_TOO_LONG) }

        assertOnlyRecorded(Outcome.REJECTED, FailureReason.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG, CustomizationTypeLabel.TEXT)
    }

    @Test
    fun `flag on accepts v2 instructions at the limit`() {
        validateNewProductV2(
            customizationsV2(
                instructions = "a".repeat(MAX_INSTRUCTIONS_CHARS),
                ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Name", active = true),
            ),
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on records rejected fields in the validation metric`() {
        validateNewProduct(
            listOf(textField(instructions = OVER_LIMIT_INSTRUCTIONS), textField(instructions = OVER_LIMIT_INSTRUCTIONS)),
        ) { assertOnlyErrorType(it, CUSTOMIZATION_INSTRUCTIONS_TOO_LONG) }

        assertOnlyRecorded(
            Outcome.REJECTED,
            FailureReason.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG,
            CustomizationTypeLabel.TEXT,
            count = 2,
        )
    }

    private fun textField(instructions: String?): ProductCustomization = ProductCustomization(
        type = CustomizationType.TEXT,
        fieldName = "Name",
        active = true,
        instructions = instructions,
    )

    private fun customizationsV2(
        instructions: String,
        vararg customizations: ProductCustomizationV2,
    ): ProductCustomizationsV2 = ProductCustomizationsV2(
        instructions = instructions,
        customizations = customizations.toList(),
    )

    private fun validateNewProduct(
        customizations: List<ProductCustomization>,
        assertProvider: (BrandProductUpdateValidator.BrandProductUpdateValidationErrors) -> Unit,
    ) {
        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            assertProvider = assertProvider,
        )
    }

    private fun validateNewProductV2(
        customizationsV2: ProductCustomizationsV2,
        assertProvider: (BrandProductUpdateValidator.BrandProductUpdateValidationErrors) -> Unit,
    ) {
        val productUpdate = BrandProductUpdate(customizationsV2 = customizationsV2, brandToken = brandToken.id)
        assertProvider(validator.validate(productUpdate, FieldMaskTree.allFields()))
    }
}
