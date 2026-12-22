package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ExistingProductOptionDetails
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionPrepackValidator
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_PRODUCT_UPDATE_DETAILS = ProductUpdateDetails(
    brandToken = "b_123".toToken(),
    preorderable = null,
    lifecycleState = null,
    merchandisingType = null,
    state = null,
    keepActivePastOrderByDate = null,
)
private val ALL_PRODUCT_UPDATE_MASK = FieldMaskTree.allFields<BrandProductUpdate>()

private val VAR_1 = ProductVariation(name = "Variation 1")
private val VAR_2 = ProductVariation(name = "Variation 2")

@TagProductArea(ProductArea.PREPACKS)
internal class ProductOptionPrepackValidatorTest {
    private val validator = ProductOptionPrepackValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `validate should skip if product option is not sold in prepacks`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations)
            .withValue(listOf(VAR_2)) // Variations are being "updated"
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(VAR_1), // Existing variations
                soldInPrePacks = false,
            ),
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `validate should error if variations are changed for a prepack option (V1 to V2)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations).withValue(listOf(VAR_2)) // New variations
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(VAR_1), // Existing different variations
                soldInPrePacks = true,
            ),
        )
        errors.assertVariationsUpdatedError()
    }

    @Test
    fun `validate should error if variations are added to a prepack option (empty to V1)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations).withValue(listOf(VAR_1)) // Adding VAR_1
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(), // Was empty
                soldInPrePacks = true,
            ),
        )
        errors.assertVariationsUpdatedError()
    }

    @Test
    fun `validate should error if variations are removed from a prepack option (V1 to empty)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations).withValue(listOf()) // Setting to empty
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(VAR_1), // Had VAR_1
                soldInPrePacks = true,
            ),
        )
        errors.assertVariationsUpdatedError()
    }

    @Test
    fun `validate should error if variations are set to null for a prepack option (V1 to null)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto, // variations field is null
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(VAR_1), // Had VAR_1
                soldInPrePacks = true,
            ),
        )
        errors.assertVariationsUpdatedError()
    }

    @Test
    fun `validate should pass if variations are not changed for a prepack option (V1 to V1)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations).withValue(listOf(VAR_1)) // Same variations
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(VAR_1), // Existing same variations
                soldInPrePacks = true,
            ),
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `validate should pass if variations are not changed for a prepack option (empty to empty)`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations).withValue(listOf()) // Empty variations
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = ExistingProductOptionDetails(
                variations = listOf(), // Existing empty variations
                soldInPrePacks = true,
            ),
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `validate should skip if there is no existing product option`() {
        val (optionUpdateProto, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::variations)
            .withValue(listOf(VAR_2)) // Variations are being "updated"
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdateProto,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_UPDATE_MASK,
            existingProductOptionDetails = null, // No existing product option
        )
        assertThat(errors).isEmpty()
    }
}

private fun List<ProductValidationException>.assertVariationsUpdatedError() {
    assertThat(this).singleElement().satisfies { error ->
        with(error) {
            assertThat(type).isEqualTo(PREPACK_OPTION_CANNOT_HAVE_VARIATIONS_UPDATED)
            assertThat(fieldName).isEqualTo("options")
        }
    }
}
